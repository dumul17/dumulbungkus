package app.dumulbungkus.browser.sniff

import org.json.JSONObject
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
        if (t == "text/event-stream") return false // v0.36.153 (audit #14): aliran SSE bukan berkas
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

    /**
     * Bytes isi alamat `data:` yang bukan base64 (persen-kode). v0.36.152 (audit #4): `%XX` jadi byte aslinya langsung. Dulu
     * didekode lewat String UTF-8 (URLDecoder), jadi biner seperti `%FF%FE` rusak jadi karakter pengganti. Huruf non-ASCII yang
     * ditulis apa adanya (bukan persen-kode) tetap UTF-8; `+` tetap `+`; `%` yang tidak diikuti dua heksa dianggap huruf biasa.
     */
    fun percentBytes(payload: String): ByteArray {
        val out = java.io.ByteArrayOutputStream(payload.length)
        var i = 0
        while (i < payload.length) {
            val ch = payload[i]
            if (ch == '%' && i + 2 < payload.length) {
                val h = Character.digit(payload[i + 1], 16)
                val l = Character.digit(payload[i + 2], 16)
                if (h >= 0 && l >= 0) {
                    out.write((h shl 4) or l)
                    i += 3
                    continue
                }
            }
            if (ch.code < 0x80) {
                out.write(ch.code)
                i++
            } else {
                val cp = payload.codePointAt(i)
                out.write(String(Character.toChars(cp)).toByteArray(Charsets.UTF_8))
                i += Character.charCount(cp)
            }
        }
        return out.toByteArray()
    }

    /**
     * Jumlah byte yang dihasilkan [percentBytes] untuk [payload], dihitung tanpa mengalokasikan hasilnya (v0.36.167). Aturannya
     * sama persis: `%XX` sah = 1 byte, ASCII = 1 byte, non-ASCII apa adanya = panjang UTF-8-nya (surrogate tunggal jadi `?`, 1 byte).
     */
    fun percentLength(payload: String): Long {
        var n = 0L
        var i = 0
        while (i < payload.length) {
            val ch = payload[i]
            if (ch == '%' && i + 2 < payload.length &&
                Character.digit(payload[i + 1], 16) >= 0 && Character.digit(payload[i + 2], 16) >= 0
            ) {
                n++
                i += 3
                continue
            }
            if (ch.code < 0x80) {
                n++
                i++
            } else {
                val cp = payload.codePointAt(i)
                n += when {
                    cp in 0xD800..0xDFFF -> 1 // surrogate tunggal: toByteArray(UTF_8) menggantinya dengan '?'
                    cp < 0x800 -> 2
                    cp < 0x10000 -> 3
                    else -> 4
                }
                i += Character.charCount(cp)
            }
        }
        return n
    }

    /**
     * v0.36.152 (audit #4): `data:` juga dibatasi [BLOB_MAX_BYTES] (dulu hanya blob). Base64 = 3 byte per 4 huruf. v0.36.167:
     * persen-kode dihitung dari byte hasil dekodenya ([percentLength]), bukan jumlah huruf; dulu `%XX` (3 huruf per byte) yang sah
     * bisa ditolak dan non-ASCII mentah (sampai 4 byte per huruf) bisa lolos melewati batas. Blob yang diambil lewat [blobJs] sudah
     * dibatasi di halaman, jadi hasilnya yang lewat sini tidak pernah ditolak.
     */
    fun dataTooBig(d: DataUrl): Boolean =
        if (d.base64) d.payload.length / 4L * 3L > BLOB_MAX_BYTES else percentLength(d.payload) > BLOB_MAX_BYTES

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
    fun nameFor(disposition: String?, mime: String?, fallback: String): String {
        var name = (MediaSniffer.dispositionName(disposition) ?: "").replace(ILLEGAL, "_").trim().take(120)
        if (name.isEmpty()) name = fallback
        val hasExt = name.substringAfterLast('.', "").let { it.isNotEmpty() && it.length <= 8 }
        if (!hasExt) {
            val m = mime?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val ext = EXT_BY_MIME[m] ?: if (m.startsWith("text/")) "txt" else "bin"
            name += ".$ext"
        }
        return name
    }

    /**
     * v0.36.132: nama dari atribut `download` tautan blob ([HOOK_JS] mencatatnya, [blobJs] menyerahkannya), dibersihkan seperti
     * [nameFor]; ekstensi dari [mime] kalau namanya belum punya. Null kalau atributnya kosong.
     */
    fun nameFromAttr(attr: String?, mime: String?, fallback: String): String? {
        val a = attr?.replace("\"", "")?.trim().orEmpty()
        if (a.isEmpty()) return null
        return nameFor("attachment; filename=\"$a\"", mime, fallback)
    }

    /** Berapa Blob terakhir yang ditahan [HOOK_JS] (tiap Blob paling besar [BLOB_MAX_BYTES]). */
    const val BLOB_KEEP = 6

    /**
     * v0.36.153 (audit #14): Blob yang alamatnya sudah dicabut situs (`URL.revokeObjectURL`) hanya ditahan segini lama (md), cukup
     * untuk pendengar unduhan dan antrean [blobJs] yang menunggu giliran, lalu dilepas supaya memori halaman tidak tertahan terus.
     */
    const val REVOKE_KEEP_MS = 120_000L

    /**
     * v0.36.132: dipasang di halaman (onPageStarted dan onPageFinished; aman dipasang berulang). Mencatat Blob yang dibuat lewat
     * `URL.createObjectURL`, supaya isinya masih bisa dibaca ([blobJs]) walaupun situs sudah mencabut alamat blob-nya. Hanya Blob
     * sungguhan (bukan MediaSource), dan hanya [BLOB_KEEP] terakhir yang tidak lebih besar dari [BLOB_MAX_BYTES], supaya memori halaman tidak tertahan.
     * v0.36.153 (audit #14): peta nama punya batas di kedua jalurnya, dan catatan Blob yang sudah dicabut dilepas sesudah [REVOKE_KEEP_MS].
     */
    val HOOK_JS: String =
        "(function(){if(window.__dumulBlobHook)return;window.__dumulBlobHook=1;" +
            "var M=window.__dumulBlobs=new Map();var N=window.__dumulBlobNames=new Map();var c=URL.createObjectURL;var rv=URL.revokeObjectURL;" +
            "function cap(m,n){while(m.size>n)m.delete(m.keys().next().value)}" +
            // nama dari atribut download tautan blob (WebView sering tidak meneruskannya lewat Content-Disposition)
            "var ac=HTMLAnchorElement.prototype.click;" +
            "HTMLAnchorElement.prototype.click=function(){try{if(this.download&&/^blob:/.test(this.href)){N.set(this.href,this.download);" +
            "cap(N," + (BLOB_KEEP * 4) + ")}}catch(e){}return ac.apply(this,arguments)};" +
            "document.addEventListener('click',function(e){try{var a=e.target&&e.target.closest&&e.target.closest('a[download]');" +
            "if(a&&/^blob:/.test(a.href)){N.set(a.href,a.download);cap(N," + (BLOB_KEEP * 4) + ")}}catch(x){}},true);" +
            "URL.createObjectURL=function(o){var u=c.apply(this,arguments);" +
            "try{if(o instanceof Blob&&o.size<=" + BLOB_MAX_BYTES + "){M.set(u,o);cap(M," + BLOB_KEEP + ")}}catch(e){}return u};" +
            // catatan Blob yang dicabut ditahan sebentar (pendengar unduhan datang sesudah klik), lalu dilepas
            "URL.revokeObjectURL=function(u){try{var k=String(u);setTimeout(function(){M.delete(k);N.delete(k)}," + REVOKE_KEEP_MS + ")}catch(e){}" +
            "return rv.apply(this,arguments)}" +
            "})();0"

    /**
     * Skrip untuk halaman: ambil isi blob [url] lalu taruh sebagai data URL di `window.__dumulBlob` (string kosong = belum selesai,
     * "BIG:ukuran" = lebih besar dari [BLOB_MAX_BYTES], "ERR:..." = gagal). Hasilnya dibaca berulang oleh pemanggil.
     *
     * v0.36.153 (audit #4): [token] milik satu unduhan. Hanya unduhan yang tokennya masih tercatat di `window.__dumulBlobTok` boleh
     * menulis slot; unduhan yang sudah ditinggalkan (waktu habis) lalu selesai belakangan tidak lagi bisa menimpa isi unduhan berikutnya.
     * Pemanggil mengosongkan token lewat [CLEAR_JS] saat selesai.
     */
    fun blobJs(url: String, token: String): String =
        "(function(){var u=" + JSONObject.quote(url) + ",t=" + JSONObject.quote(token) + ";window.__dumulBlobTok=t;window.__dumulBlob='';" +
            "function ok(){return window.__dumulBlobTok===t}" +
            // v0.36.132: Blob yang dicatat [HOOK_JS] dipakai dulu; fetch(blob:) gagal kalau alamatnya sudah dicabut (revokeObjectURL
            // langsung sesudah klik, seperti tombol unduh GitHub) atau kalau CSP situs (connect-src) tidak mengizinkan blob:
            "window.__dumulBlobName=(window.__dumulBlobNames&&window.__dumulBlobNames.get(u))||'';" +
            "var k=window.__dumulBlobs&&window.__dumulBlobs.get(u);" +
            "(k?Promise.resolve(k):fetch(u).then(function(r){return r.blob()})).then(function(b){" +
            "if(!ok())return;" +
            "if(b.size>" + BLOB_MAX_BYTES + "){window.__dumulBlob='BIG:'+b.size;return}" +
            "var fr=new FileReader();" +
            "fr.onload=function(){if(ok())window.__dumulBlob=String(fr.result)};" +
            "fr.onerror=function(){if(ok())window.__dumulBlob='ERR:baca'};" +
            "fr.readAsDataURL(b)" +
            "}).catch(function(e){if(ok())window.__dumulBlob='ERR:'+e})})();0"

    /** Dijalankan pemanggil di halaman saat satu unduhan blob selesai (berhasil, gagal, atau waktu habis): kosongkan slot dan token. */
    const val CLEAR_JS = "(function(){delete window.__dumulBlob;window.__dumulBlobTok=''})();0"
}
