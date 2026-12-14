package app.dumulbungkus

import org.json.JSONObject
import java.net.URLDecoder
import java.util.Locale

/**
 * v0.36.131: berkas yang tidak lewat jalur unduhan jaringan di browser mini. Murni (tanpa Context), jadi bisa diuji.
 *
 * Dua kasus:
 * 1. Halaman yang isinya berkas teks (.md, .json, .txt, .csv yang dilabeli text/plain, dst.): WebView menampilkannya sebagai
 *    halaman, jadi pendengar unduhan tidak pernah terpanggil. [isRawText] mengenalinya (dari `document.contentType`) supaya
 *    Simpan halaman mengunduh berkas apa adanya, bukan membungkusnya jadi .mhtml.
 * 2. Tombol Export/Download di halaman yang membuat berkas di dalam browser (`blob:` atau `data:`): tidak ada alamat jaringan
 *    untuk diantrekan. Isinya dibaca dari halaman ([blobJs]) atau diuraikan dari alamatnya ([parseDataUrl]) lalu ditulis ke folder simpan.
 */
object InlineFile {
    /** Batas ukuran blob yang diambil lewat skrip (isinya melewati satu string base64 di memori; HP RAM kecil jadi alasan batas rendah). */
    const val BLOB_MAX_BYTES = 6L * 1024 * 1024

    private val RAW_APP_TYPES = setOf(
        "application/json", "application/xml", "application/javascript", "application/x-javascript",
        "application/x-yaml", "application/yaml", "application/toml", "application/x-ndjson",
    )

    /** Tipe isi halaman yang sebenarnya berkas (bukan halaman web): teks selain HTML, JSON, XML, dan sejenisnya. */
    fun isRawText(contentType: String?): Boolean {
        val t = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (t.isEmpty() || t == "text/html" || t == "application/xhtml+xml") return false
        if (t.startsWith("text/")) return true
        if (t in RAW_APP_TYPES) return true
        return t.endsWith("+json") || (t.endsWith("+xml") && t != "application/xhtml+xml")
    }

    /** Hasil uraian alamat `data:`. [payload] belum didekode: base64 kalau [base64], selain itu persen-kode. */
    class DataUrl(val mime: String, val base64: Boolean, val payload: String)

    fun parseDataUrl(url: String): DataUrl? {
        if (!url.startsWith("data:", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma < 0) return null
        val head = url.substring(5, comma).split(';').map { it.trim() }
        val base64 = head.any { it.equals("base64", ignoreCase = true) }
        val mime = head.firstOrNull()?.takeIf { it.contains('/') }?.lowercase(Locale.ROOT) ?: "text/plain"
        return DataUrl(mime, base64, url.substring(comma + 1))
    }

    /** Bytes isi alamat `data:` yang bukan base64 (persen-kode, UTF-8). */
    fun percentBytes(payload: String): ByteArray =
        try {
            URLDecoder.decode(payload.replace("+", "%2B"), "UTF-8").toByteArray(Charsets.UTF_8)
        } catch (_: Exception) {
            payload.toByteArray(Charsets.UTF_8)
        }

    private val ILLEGAL = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    private val EXT_BY_MIME = mapOf(
        "text/csv" to "csv", "application/csv" to "csv", "text/tab-separated-values" to "tsv",
        "text/markdown" to "md", "text/x-markdown" to "md", "text/plain" to "txt",
        "application/json" to "json", "application/x-ndjson" to "ndjson", "application/xml" to "xml", "text/xml" to "xml",
        "application/x-yaml" to "yaml", "application/yaml" to "yaml", "text/yaml" to "yaml",
        "text/html" to "html", "image/svg+xml" to "svg", "text/calendar" to "ics", "text/vcard" to "vcf",
        "application/pdf" to "pdf", "application/zip" to "zip",
        "image/png" to "png", "image/jpeg" to "jpg", "image/webp" to "webp", "image/gif" to "gif",
    )

    /**
     * Nama berkas untuk unduhan `blob:` / `data:`: dari Content-Disposition (atribut `download` halaman) kalau ada, selain itu
     * "unduhan"; ekstensi ditambah dari tipe MIME kalau namanya belum punya. Nama dibersihkan dari karakter terlarang.
     */
    fun nameFor(disposition: String?, mime: String?): String {
        var name = (MediaSniffer.dispositionName(disposition) ?: "").replace(ILLEGAL, "_").trim().take(120)
        if (name.isEmpty()) name = "unduhan"
        val hasExt = name.substringAfterLast('.', "").let { it.isNotEmpty() && it.length <= 8 }
        if (!hasExt) {
            val m = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val ext = EXT_BY_MIME[m] ?: if (m.startsWith("text/")) "txt" else "bin"
            name += ".$ext"
        }
        return name
    }

    /**
     * Skrip untuk halaman: ambil isi blob [url] lalu taruh sebagai data URL di `window.__dumulBlob` (string kosong = belum selesai,
     * "BIG:ukuran" = lebih besar dari [BLOB_MAX_BYTES], "ERR:..." = gagal). Hasilnya dibaca berulang oleh pemanggil.
     */
    fun blobJs(url: String): String =
        "(function(){var u=" + JSONObject.quote(url) + ";window.__dumulBlob='';" +
            "fetch(u).then(function(r){return r.blob()}).then(function(b){" +
            "if(b.size>" + BLOB_MAX_BYTES + "){window.__dumulBlob='BIG:'+b.size;return}" +
            "var fr=new FileReader();" +
            "fr.onload=function(){window.__dumulBlob=String(fr.result)};" +
            "fr.onerror=function(){window.__dumulBlob='ERR:baca'};" +
            "fr.readAsDataURL(b)" +
            "}).catch(function(e){window.__dumulBlob='ERR:'+e})})();0"
}
