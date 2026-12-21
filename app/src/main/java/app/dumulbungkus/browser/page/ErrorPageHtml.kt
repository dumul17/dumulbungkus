package app.dumulbungkus.browser.page

import app.dumulbungkus.R

/**
 * v0.36.390: bahan halaman galat custom (`assets/error_page.html`, animasi pixel-art 16-bit). Murni, tanpa Android, supaya bisa dites:
 * klasifikasi galat WebView jadi [kind] + id resource teks (diisi pemanggil lewat resolver [render]), dan pengisian token `{{...}}`
 * di templat (semua nilai di-escape HTML).
 */
internal object ErrorPageHtml {
    /** Judul dokumen halaman galat; dipakai [PageEvents.finished] untuk tidak mencatatnya ke riwayat. */
    const val TITLE = "Halaman tidak tersedia"

    class Msg(val titleRes: Int, val textRes: Int, val hintRes: Int)

    fun isErrorTitle(t: String?): Boolean = t == TITLE

    /** ERROR_UNSUPPORTED_SCHEME: ditangani NavGuard/intent, bukan galat yang perlu halaman ini. */
    fun skip(code: Int): Boolean = code == -10

    /** Jenis galat: off, dns, conn, time, ssl, http, loop, x. [desc] contoh `net::ERR_NAME_NOT_RESOLVED`. */
    fun kind(code: Int, desc: String): String {
        val d = desc.uppercase()
        return when {
            "INTERNET_DISCONNECTED" in d || "NETWORK_CHANGED" in d || "ADDRESS_UNREACHABLE" in d || "NETWORK_ACCESS_DENIED" in d -> "off"
            "HTTP_RESPONSE_CODE_FAILURE" in d || code == -15 -> "http"
            "NAME_NOT_RESOLVED" in d || code == -2 -> "dns"
            "TIMED_OUT" in d || code == -8 -> "time"
            "SSL" in d || "CERT" in d || code == -11 -> "ssl"
            "REDIRECT" in d || code == -9 -> "loop"
            "CONNECTION" in d || code == -6 || code == -7 -> "conn"
            else -> "x"
        }
    }

    fun message(kind: String, http: Int): Msg = when (kind) {
        "off" -> Msg(R.string.br_errpage_off_title, R.string.br_errpage_off_text, R.string.br_errpage_off_hint)
        "dns" -> Msg(R.string.br_errpage_dns_title, R.string.br_errpage_dns_text, R.string.br_errpage_dns_hint)
        "time" -> Msg(R.string.br_errpage_time_title, R.string.br_errpage_time_text, R.string.br_errpage_time_hint)
        "ssl" -> Msg(R.string.br_errpage_ssl_title, R.string.br_errpage_ssl_text, R.string.br_errpage_ssl_hint)
        "loop" -> Msg(R.string.br_errpage_loop_title, R.string.br_errpage_loop_text, R.string.br_errpage_loop_hint)
        "conn" -> Msg(R.string.br_errpage_conn_title, R.string.br_errpage_conn_text, R.string.br_errpage_conn_hint)
        "http" -> when {
            http == 429 || http == -15 -> Msg(R.string.br_errpage_http429_title, R.string.br_errpage_http429_text, R.string.br_errpage_http429_hint)
            http == 401 -> Msg(R.string.br_errpage_http401_title, R.string.br_errpage_http401_text, R.string.br_errpage_http401_hint)
            http == 403 -> Msg(R.string.br_errpage_http403_title, R.string.br_errpage_http403_text, R.string.br_errpage_http403_hint)
            http == 404 || http == 410 -> Msg(R.string.br_errpage_http404_title, R.string.br_errpage_http404_text, R.string.br_errpage_http404_hint)
            http in 500..599 -> Msg(R.string.br_errpage_http5xx_title, R.string.br_errpage_http5xx_text, R.string.br_errpage_http5xx_hint)
            http > 0 -> Msg(R.string.br_errpage_httpreject_title, R.string.br_errpage_httpreject_text_http, R.string.br_errpage_httpreject_hint)
            else -> Msg(R.string.br_errpage_httpreject_title, R.string.br_errpage_httpreject_text, R.string.br_errpage_httpreject_hint)
        }
        else -> Msg(R.string.br_errpage_generic_title, R.string.br_errpage_generic_text, R.string.br_errpage_generic_hint)
    }

    fun esc(s: String): String {
        val b = StringBuilder(s.length + 16)
        for (c in s) when (c) {
            '&' -> b.append("&amp;")
            '<' -> b.append("&lt;")
            '>' -> b.append("&gt;")
            '"' -> b.append("&quot;")
            '\'' -> b.append("&#39;")
            else -> b.append(c)
        }
        return b.toString()
    }

    fun hostOf(url: String): String {
        val a = url.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val e = url.indexOfAny(charArrayOf('/', '?', '#'), a).let { if (it < 0) url.length else it }
        return url.substring(a, e).ifEmpty { url }
    }

    /** Isi token templat. [http] <= 0 = tidak diketahui. */
    fun render(template: String, url: String, code: Int, desc: String, http: Int, text: (Int) -> String): String {
        val k = kind(code, desc)
        val m = message(k, http)
        val u = url.take(2000)
        val vals = mapOf(
            "TITLE" to text(m.titleRes), "MSG" to text(m.textRes), "HINT" to text(m.hintRes), "URL" to u, "HOST" to hostOf(u),
            "CODE" to code.toString(), "DESC" to desc.take(200), "HTTP" to if (http > 0) http.toString() else "-", "KIND" to k,
        )
        var out = template
        for ((key, v) in vals) out = out.replace("{{$key}}", esc(v))
        return out
    }
}
