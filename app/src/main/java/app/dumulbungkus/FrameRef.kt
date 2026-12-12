package app.dumulbungkus

import android.util.Log
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * v0.36.48: asal frame (origin) untuk alamat media yang diminta dari dalam iframe.
 *
 * Masalah: player di iframe lintas situs (halaman utama a.com, player di b.com, playlist di c.com) meminta playlist dengan
 * `Referer: https://b.com/` dan `Origin: https://b.com`. `shouldInterceptRequest` tidak memberi tahu frame mana yang meminta, dan
 * header Referer sering tidak ikut di `requestHeaders`, jadi pengintai memakai alamat halaman utama (a.com) sebagai Referer.
 * CDN yang memeriksa Referer/Origin membalas HTTP 403 padahal halamannya tidak perlu login.
 *
 * Cara kerjanya: skrip awal-dokumen di SEMUA frame membungkus `fetch` dan `XMLHttpRequest.open`, lalu melaporkan alamat yang mirip
 * playlist/media lewat WebMessageListener (yang memberi origin frame pengirimnya, tidak bisa dipalsukan oleh isi pesan).
 * [originOf] dipakai `BrowserActivity.headersFor`. Tanpa dukungan WebView, atau alamat belum pernah dilaporkan, perilaku lama
 * tetap dipakai. Pesan dari frame hanya dipakai sebagai petunjuk Referer/Origin, tidak pernah dijalankan.
 */
object FrameRef {
    private const val NAME = "dumulFrame"
    private const val MAX = 300

    /** v0.36.59: batas panjang alamat yang dilaporkan frame. Alamat video bertoken bisa lebih dari 2000 karakter (2,6 KB terlihat). */
    private const val MAX_URL = 8000

    private val map = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX
    }

    // hanya playlist dan file media utuh; segmen (.ts/.m4s) tidak dilaporkan supaya pesan tidak membanjir
    private const val JS = """
(function () {
  if (window.__dumulFR) return;
  window.__dumulFR = 1;
  // v0.36.61: bilang ke situs bahwa AV1 tidak didukung, supaya player memilih H.264. HP tanpa dekoder AV1 perangkat keras memutar AV1
  // lewat perangkat lunak: macet dan buffer lama, dan file AV1 yang diunduh juga sulit diputar di banyak pemutar.
  try {
    var av1 = /av01|av1/i;
    if (window.MediaSource && MediaSource.isTypeSupported) {
      var ts = MediaSource.isTypeSupported.bind(MediaSource);
      MediaSource.isTypeSupported = function (t) { try { if (av1.test(String(t))) return false; } catch (e) {} return ts(t); };
    }
    var cp = HTMLMediaElement.prototype.canPlayType;
    HTMLMediaElement.prototype.canPlayType = function (t) { try { if (av1.test(String(t))) return ''; } catch (e) {} return cp.apply(this, arguments); };
    var mc = navigator.mediaCapabilities;
    if (mc && mc.decodingInfo) {
      var di = mc.decodingInfo.bind(mc);
      mc.decodingInfo = function (c) {
        try { if (av1.test(JSON.stringify(c))) return Promise.resolve({supported: false, smooth: false, powerEfficient: false}); } catch (e) {}
        return di(c);
      };
    }
  } catch (e) {}
  var P = window.dumulFrame;
  if (!P || !P.postMessage) return;
  var RE = /\.(m3u8|mpd|mp4|webm|m4v|mov|mkv|mp3|m4a|aac|flac|ogg)(?![a-z0-9])/i, seen = {}, n = 0;
  function note(u) {
    try {
      u = new URL(String(u), location.href).href;
      if (!/^https?:/i.test(u) || !RE.test(u) || seen[u] || n > 200) return;
      seen[u] = 1;
      n++;
      P.postMessage(u);
    } catch (e) {}
  }
  // v0.36.58: temuan dari elemen media dan dari jenis isi, untuk alamat tanpa ekstensi (mis. https://cdn/s/<token>):
  // "m|v|alamat" (video), "m|a|alamat" (audio), "m|h|alamat" (playlist HLS)
  function rep(k, u) {
    try {
      u = new URL(String(u), location.href).href;
      if (!/^https?:/i.test(u) || seen['m' + u] || n > 200) return;
      seen['m' + u] = 1;
      n++;
      P.postMessage('m|' + k + '|' + u);
    } catch (e) {}
  }
  function onMedia(ev) {
    try {
      var e = ev.target, t = e && e.tagName ? e.tagName.toLowerCase() : '';
      if (t !== 'video' && t !== 'audio') return;
      if (e.loop && (e.muted || e.defaultMuted) && !e.controls) return; // spanduk iklan: berulang dan tanpa suara
      var u = e.currentSrc || e.src || '';
      if (u) rep(t === 'audio' ? 'a' : 'v', u);
    } catch (x) {}
  }
  document.addEventListener('loadstart', onMedia, true);
  document.addEventListener('loadedmetadata', onMedia, true);
  function ctype(u, c) {
    try { if (u && c && /mpegurl/i.test(c)) rep('h', u); } catch (x) {}
  }
  try {
    var f = window.fetch;
    if (f) window.fetch = function (i) {
      try { note(i && i.url ? i.url : i); } catch (e) {}
      var p = f.apply(this, arguments);
      try { p.then(function (r) { try { ctype(r.url || (i && i.url) || i, r.headers.get('content-type')); } catch (e) {} }, function () {}); } catch (e) {}
      return p;
    };
  } catch (e) {}
  try {
    var o = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (m, u) {
      try { note(u); } catch (e) {}
      try {
        var x = this;
        x.addEventListener('readystatechange', function () {
          try { if (x.readyState === 2) ctype(x.responseURL || u, x.getResponseHeader('content-type')); } catch (e) {}
        });
      } catch (e) {}
      return o.apply(this, arguments);
    };
  } catch (e) {}
})();
"""

    /** Pasang pendengar pesan dan skrip awal-dokumen di [w]. Aman dipanggil sekali per WebView; diam kalau WebView tidak mendukung. */
    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        try {
            WebViewCompat.addWebMessageListener(w, NAME, setOf("*")) { view, message, sourceOrigin, isMainFrame, _ ->
                val data = message.data
                when {
                    data != null && data.startsWith("m|") -> media(view, data, sourceOrigin.toString())
                    // v0.36.60: hasil "Tandai iklan"; hanya dari halaman utama dan hanya sebesar yang wajar
                    data != null && data.startsWith("p|") -> if (isMainFrame && data.length < 40_000) onPick?.invoke(view, data.substring(2))
                    else -> note(data, sourceOrigin.toString())
                }
            }
            WebViewCompat.addDocumentStartJavaScript(w, JS, setOf("*"))
        } catch (_: Exception) {
        }
    }

    /**
     * v0.36.58: dipanggil (utas utama) saat sebuah frame melaporkan media yang diputar: WebView pelapor, alamat, jenis
     * ('v' video, 'a' audio, 'h' playlist HLS), dan origin frame-nya. Dipasang oleh [BrowserActivity].
     */
    /** v0.36.60: hasil pemilih iklan ([AdRules.PICK_JS]) dari halaman utama; diperiksa dan dikonfirmasi pengguna oleh [BrowserActivity]. */
    @Volatile
    var onPick: ((WebView, String) -> Unit)? = null

    @Volatile
    var onMedia: ((WebView, String, Char, String) -> Unit)? = null

    private fun media(view: WebView, data: String, origin: String) {
        // bentuk: m|<jenis>|<alamat>
        if (data.length < 5 || data.length > MAX_URL || data[3] != '|' || !origin.startsWith("http", ignoreCase = true)) return
        val kind = data[2]
        if (kind != 'v' && kind != 'a' && kind != 'h') return
        val url = data.substring(4)
        if (!url.startsWith("http", ignoreCase = true)) return
        note(url, origin) // Referer/Origin untuk permintaan ulang (ukuran, gambar mini, unduhan)
        onMedia?.invoke(view, url, kind, origin.trimEnd('/'))
    }

    private fun note(url: String?, origin: String) {
        if (url == null || url.length > MAX_URL || !origin.startsWith("http", ignoreCase = true)) return
        synchronized(map) { map[SniffHeaders.keyOf(url)] = origin.trimEnd('/') }
    }

    /** Origin frame yang meminta [url] (mis. "https://luplaylu.com"), atau null kalau tidak pernah dilaporkan. */
    fun originOf(url: String): String? = synchronized(map) { map[SniffHeaders.keyOf(url)] }

    /** "skema://host[:port]" dari [url], atau null kalau bukan alamat http(s). */
    fun webOrigin(url: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        return u.scheme + "://" + u.host + if (u.port != HttpUrl.defaultPort(u.scheme)) ":" + u.port else ""
    }

    /** Header Referer/Origin untuk [url] bila frame peminta diketahui dan beda situs dengan halaman utama [pageUrl]; kalau tidak, kosong. */
    fun headersFor(url: String, pageUrl: String): Map<String, String> {
        val fo = originOf(url) ?: return emptyMap()
        val po = webOrigin(pageUrl)
        if (fo == po) return emptyMap() // satu origin dengan halaman utama: Referer halaman penuh yang lama sudah benar
        val out = LinkedHashMap<String, String>()
        out["Referer"] = "$fo/"
        if (webOrigin(url) != fo) out["Origin"] = fo // minta lintas origin (CORS): browser mengirim Origin
        Log.d("FrameRef", "$url -> Referer=${out["Referer"]} Origin=${out["Origin"]}")
        return out
    }
}
