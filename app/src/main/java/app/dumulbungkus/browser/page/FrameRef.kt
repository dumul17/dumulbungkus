package app.dumulbungkus.browser.page

import android.content.Context
import android.webkit.WebView
import androidx.webkit.WebViewFeature
import app.dumulbungkus.core.UrlHost
import app.dumulbungkus.download.note
import app.dumulbungkus.script.BridgeEntry
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import app.dumulbungkus.storage.BrowserPrefs
import app.dumulbungkus.storage.SniffHeaders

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
    const val DEFAULT_HIDE_AV1 = true

    private const val NAME = "dumulFrame"
    private const val MAX = 300

    /** v0.36.59: batas panjang alamat yang dilaporkan frame. Alamat video bertoken bisa lebih dari 2000 karakter (2,6 KB terlihat). */
    private const val MAX_URL = 8000

    // v0.36.682: peta asal frame dipisah per mode. Kunci URL saja membuat laporan tab penyamaran
    // terbaca tab biasa (dan sebaliknya): Referer/Origin sesi privat ikut permintaan mode lain.
    private fun petaBaru() = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX
    }
    private val mapBiasa = petaBaru()
    private val mapPenyamaran = petaBaru()
    private fun peta(incognito: Boolean) = if (incognito) mapPenyamaran else mapBiasa

    // v0.36.810 (#5): alamat yang diketahui pengintai sebagai playlist (termasuk yang disamarkan .txt/.css/dst.), per mode
    private val playlistBiasa = petaBaru()
    private val playlistPenyamaran = petaBaru()
    private fun playlist(incognito: Boolean) = if (incognito) playlistPenyamaran else playlistBiasa

    /** [url] playlist (atau calonnya): [headersFor] ikut menitipkan Origin walau ekstensinya bukan playlist. */
    fun markPlaylist(url: String, incognito: Boolean) {
        if (url.length > MAX_URL) return
        val m = playlist(incognito)
        synchronized(m) { m[SniffHeaders.keyOf(url)] = "" }
    }

    private fun isPlaylist(url: String, incognito: Boolean): Boolean {
        val m = playlist(incognito)
        return synchronized(m) { m.containsKey(SniffHeaders.keyOf(url)) }
    }

    /** Sesi penyamaran berakhir: laporan asal frame privat dibuang, peta biasa tidak disentuh. */
    fun clearIncognito() {
        synchronized(mapPenyamaran) { mapPenyamaran.clear() }
        synchronized(playlistPenyamaran) { playlistPenyamaran.clear() }
    }

    // hanya playlist dan file media utuh; segmen (.ts/.m4s) tidak dilaporkan supaya pesan tidak membanjir
    private const val JS = """
(function () {
  if (window.__dumulFR) return;
  window.__dumulFR = 1;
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

    /**
     * v0.36.62: pembohong AV1 dipisah dari [JS] supaya bisa dimatikan ([setHideAv1]). Nyala (bawaan, seperti v0.36.61): situs diberi tahu
     * AV1 tidak didukung, jadi player memilih H.264. File lebih besar tapi ringan didekode, dan hasil unduhan mudah diputar. Mati: situs
     * boleh memilih AV1 (file lebih kecil, buffer lebih cepat di jaringan lambat, tapi HP tanpa dekoder perangkat keras bisa macet).
     */
    private const val AV1_JS = """
(function () {
  if (window.__dumulNoAv1) return;
  window.__dumulNoAv1 = 1;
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
})();
"""

    private const val KEY_AV1 = "hide_av1"

    @Volatile
    var hideAv1 = DEFAULT_HIDE_AV1
        private set

    private var av1Loaded = false
    private val av1Webs = java.util.Collections.newSetFromMap(java.util.WeakHashMap<WebView, Boolean>())

    /**
     * v0.36.177 (Fase 1c): kedua skrip awal dokumen FrameRef sebagai entri [ScriptRegistry]. [ENTRY] (pelapor asal frame media)
     * sekarang punya pegangan tersimpan sehingga bisa dilepas; [AV1_ENTRY] diselaraskan lewat [ScriptRegistry.sync].
     */
    internal val ENTRY = ScriptEntry("frame-ref", JS, setOf("*"))
    internal val AV1_ENTRY = ScriptEntry("hide-av1", AV1_JS, setOf("*"))

    /** v0.36.183 (Fase 1e): jembatan pelapor asal frame; berorigin "*" lewat daftar sadar [BridgeEntry.WIDE_ALLOWED]. */
    internal val BRIDGE = BridgeEntry(NAME, setOf("*"))

    /** Pasang (atau lepas) skrip AV1 di [w] sesuai setelan. Utas utama. */
    @Synchronized
    private fun applyAv1(w: WebView) {
        if (!av1Loaded) {
            av1Loaded = true
            hideAv1 = try {
                BrowserPrefs.sp(w.context).getBoolean(KEY_AV1, DEFAULT_HIDE_AV1)
            } catch (_: Exception) {
                true
            }
        }
        av1Webs.add(w)
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        try {
            ScriptRegistry.sync(w, AV1_ENTRY.name, if (hideAv1) AV1_ENTRY else null)
        } catch (_: Exception) {
        }
    }

    /** Nyalakan/matikan penyembunyian AV1 untuk semua tab; berlaku di muatan halaman berikutnya. */
    @Synchronized
    fun setHideAv1(ctx: Context, on: Boolean) {
        hideAv1 = on
        av1Loaded = true
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_AV1, on).apply()
        for (w in ArrayList(av1Webs)) applyAv1(w)
    }

    /** Pasang pendengar pesan dan skrip awal-dokumen di [w]. Aman dipanggil sekali per WebView; diam kalau WebView tidak mendukung. */
    fun install(w: WebView, incognito: Boolean = false) {
        applyAv1(w)
        if (!ScriptRegistry.bridgeSupported() || !ScriptRegistry.supported()) return
        try {
            ScriptRegistry.installBridge(w, BRIDGE) { view, message, sourceOrigin, isMainFrame, _ ->
                val data = message.data
                when {
                    data != null && data.startsWith("m|") -> media(view, data, sourceOrigin.toString(), isMainFrame, incognito)
                    else -> note(data, sourceOrigin.toString(), incognito)
                }
            }
            if (!ScriptRegistry.hasBridge(w, NAME)) return // gagal pasang jembatan: jangan pasang skripnya tanpa jembatan
            ScriptRegistry.install(w, ENTRY)
        } catch (_: Exception) {
        }
    }

    /**
     * v0.36.58: dipanggil (utas utama) saat sebuah frame melaporkan media yang diputar: WebView pelapor, alamat, jenis
     * ('v' video, 'a' audio, 'h' playlist HLS), origin frame-nya, dan apakah frame itu frame utama. Dipasang oleh [BrowserActivity].
     */
    @Volatile
    var onMedia: ((WebView, String, Char, String, Boolean) -> Unit)? = null // v0.36.118: Boolean terakhir = laporan dari frame utama

    private fun media(view: WebView, data: String, origin: String, isMainFrame: Boolean, incognito: Boolean) {
        // bentuk: m|<jenis>|<alamat>
        if (data.length < 5 || data.length > MAX_URL || data[3] != '|' || !origin.startsWith("http", ignoreCase = true)) return
        val kind = data[2]
        if (kind != 'v' && kind != 'a' && kind != 'h') return
        val url = data.substring(4)
        if (!url.startsWith("http", ignoreCase = true)) return
        note(url, origin, incognito) // Referer/Origin untuk permintaan ulang (ukuran, gambar mini, unduhan)
        onMedia?.invoke(view, url, kind, origin.trimEnd('/'), isMainFrame)
    }

    private fun note(url: String?, origin: String, incognito: Boolean) {
        if (url == null || url.length > MAX_URL || !origin.startsWith("http", ignoreCase = true)) return
        val m = peta(incognito)
        synchronized(m) { m[SniffHeaders.keyOf(url)] = origin.trimEnd('/') }
    }

    /** Origin frame yang meminta [url] (mis. "https://luplaylu.com"), atau null kalau tidak pernah dilaporkan. */
    fun originOf(url: String, incognito: Boolean = false): String? {
        val m = peta(incognito)
        return synchronized(m) { m[SniffHeaders.keyOf(url)] }
    }

    /**
     * Header Referer/Origin untuk [url]. Frame player beda origin dengan halaman utama [pageUrl]:
     * Referer/Origin milik frame itu. Player di frame utama (atau alamat belum dilaporkan frame):
     * Referer halaman penuh yang lama sudah benar, tapi Origin halaman dititipkan untuk playlist
     * lintas origin saja — pemutaran fetch/XHR playlist membawanya, dan CDN anti-hotlink membalas
     * 403 tanpanya (v0.36.747). File biasa tidak dikasih Origin: <video src> umumnya tidak
     * mengirimnya dan CDN ketat bisa menolak. Origin tidak pernah turun HTTPS ke HTTP, dan tidak
     * dikirim ke tujuan seorigin. [pageUrl] beku milik pemanggil; peta laporan tetap terpisah
     * per mode penyamaran.
     */
    fun headersFor(url: String, pageUrl: String, incognito: Boolean = false): Map<String, String> {
        val po = UrlHost.webOrigin(pageUrl)
        val fo = originOf(url, incognito) ?: po ?: return emptyMap()
        val target = UrlHost.webOrigin(url) ?: return emptyMap()
        val downgrade = fo.startsWith("https://") && target.startsWith("http://")
        if (fo == po) {
            val path = url.substringBefore('?').substringBefore('#').lowercase()
            val playlist = path.endsWith(".m3u8") || path.endsWith(".m3u") || path.endsWith(".mpd") || isPlaylist(url, incognito)
            return if (playlist && target != fo && !downgrade) mapOf("Origin" to fo) else emptyMap()
        }
        val out = LinkedHashMap<String, String>()
        out["Referer"] = "$fo/"
        if (target != fo && !downgrade) out["Origin"] = fo // minta lintas origin (CORS): browser mengirim Origin
        // v0.36.682: tidak ada logcat di sini; URL penuh + Referer/Origin sesi privat tidak boleh bocor ke log
        return out
    }
}
