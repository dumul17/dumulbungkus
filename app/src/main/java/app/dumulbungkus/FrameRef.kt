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

    private val map = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX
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
  try {
    var f = window.fetch;
    if (f) window.fetch = function (i) { try { note(i && i.url ? i.url : i); } catch (e) {} return f.apply(this, arguments); };
  } catch (e) {}
  try {
    var o = XMLHttpRequest.prototype.open;
    XMLHttpRequest.prototype.open = function (m, u) { try { note(u); } catch (e) {} return o.apply(this, arguments); };
  } catch (e) {}
})();
"""

    /** Pasang pendengar pesan dan skrip awal-dokumen di [w]. Aman dipanggil sekali per WebView; diam kalau WebView tidak mendukung. */
    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        ) return
        try {
            WebViewCompat.addWebMessageListener(w, NAME, setOf("*")) { _, message, sourceOrigin, _, _ ->
                note(message.data, sourceOrigin.toString())
            }
            WebViewCompat.addDocumentStartJavaScript(w, JS, setOf("*"))
        } catch (_: Exception) {
        }
    }

    private fun note(url: String?, origin: String) {
        if (url == null || url.length > 2000 || !origin.startsWith("http", ignoreCase = true)) return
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
