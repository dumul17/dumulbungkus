package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** v0.36.130: rujukan ke sesuatu di Pixeldrain: satu file (`/u/ID`) atau satu daftar (`/l/ID`). */
data class PixeldrainRef(val id: String, val isList: Boolean)

/** Membaca link Pixeldrain. Murni (tanpa jaringan). */
object PixeldrainLinks {
    private val HOSTS = setOf("pixeldrain.com", "pixeldrain.net", "pixeldrain.dev", "pixeldra.in")
    private val ID = Regex("[A-Za-z0-9_-]{4,32}")

    /** Bentuk yang dikenal: /u/ID, /l/ID, /api/file/ID, /api/list/ID (boleh diikuti bagian lain, mis. /info atau #item=2). */
    fun parse(url: String): PixeldrainRef? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        val host = u.host.lowercase().removePrefix("www.")
        if (host !in HOSTS) return null
        val seg = u.pathSegments.filter { it.isNotEmpty() }
        val (kind, id) = when {
            seg.size >= 2 && seg[0] == "u" -> "u" to seg[1]
            seg.size >= 2 && seg[0] == "l" -> "l" to seg[1]
            seg.size >= 3 && seg[0] == "api" && seg[1] == "file" -> "u" to seg[2]
            seg.size >= 3 && seg[0] == "api" && seg[1] == "list" -> "l" to seg[2]
            else -> return null
        }
        if (!ID.matches(id)) return null // daftar ID dipisah koma di API tidak didukung
        return PixeldrainRef(id, kind == "l")
    }

    private const val API = "https://pixeldrain.com/api"

    fun downloadUrl(id: String): String = "$API/file/$id?download"
    fun thumbUrl(id: String): String = "$API/file/$id/thumbnail"
    fun infoUrl(id: String): String = "$API/file/$id/info"
    fun listUrl(id: String): String = "$API/list/$id"

    /** ID file dari alamat unduh buatan [downloadUrl]. */
    fun idOf(downloadUrl: String): String? = Regex("/api/file/([A-Za-z0-9_-]+)").find(downloadUrl)?.groupValues?.get(1)

    /** Batas entri satu daftar yang dibaca (Pixeldrain sendiri membatasi daftar sampai 10 ribu file); sisanya diabaikan. */
    const val MAX_LIST_ENTRIES = 10_000

    /** ID file/daftar yang aman dipasang ke alamat API: sama aturannya dengan ID di link ([parse]). */
    fun validId(id: String): Boolean = ID.matches(id)

    /**
     * v0.36.155 (audit #13): nama dari server dibersihkan: pemisah path dan karakter kontrol jadi `_`, panjang dibatasi, dan nama yang
     * hanya titik (`.`, `..`) dibuang (kosong, pemanggil memakai ID) supaya tidak jadi entri zip `..`.
     */
    fun safeName(raw: String): String {
        val n = raw.map { if (it == '/' || it == '\\' || it.isISOControl()) '_' else it }.joinToString("").trim().take(200).trim()
        return if (n.all { it == '.' }) "" else n
    }

    /** Lama tunggu (md) dari header `Retry-After` berbentuk detik, dibatasi 1..30 detik; selain itu 0 (pakai jeda bawaan). */
    fun retryAfterMs(header: String?): Long {
        val sec = header?.trim()?.toLongOrNull() ?: return 0L
        return if (sec <= 0L) 0L else minOf(sec, 30L) * 1000L
    }

    /**
     * v0.36.155 (audit #6): alamat unduh membalas halaman web. Pixeldrain menjawab captcha/kuota dengan halaman HTML berstatus 200;
     * tanpa penjagaan ini halaman itu ditulis ke `.part` sebagai isi file, lalu sambungan berikutnya menempelkan byte aslinya di belakangnya.
     */
    fun explainHtml(@Suppress("UNUSED_PARAMETER") page: String): String =
        "Pixeldrain membalas halaman web, bukan file (kemungkinan captcha atau kuota unduhan); buka link-nya di browser, selesaikan captcha, lalu coba lagi"

    /** Alasan yang bisa dibaca user dari kode galat Pixeldrain (`value`); kode asing dipakai apa adanya. */
    fun explain(value: String, message: String = ""): String = when (value) {
        "not_found" -> "file atau daftar tidak ditemukan (sudah dihapus atau kedaluwarsa)"
        "file_rate_limited_captcha_required" ->
            "file ini kebanyakan diunduh dibanding dilihat, jadi Pixeldrain minta captcha (buka link-nya di browser, selesaikan captcha, lalu coba lagi)"
        "ip_download_limited_captcha_required" -> "IP ini terlalu banyak mengunduh dalam 24 jam; tunggu atau selesaikan captcha di browser"
        "server_overload_captcha_required" -> "server Pixeldrain sedang padat dan minta captcha"
        "virus_detected_captcha_required" -> "file ini ditandai berbahaya, Pixeldrain minta captcha"
        "hotlink_detected" -> "Pixeldrain menolak sebagai hotlink (hanya untuk akun premium)"
        else -> message.ifEmpty { value }
    }
}

/** [LinkSource] untuk Pixeldrain: tanpa login. */
object PixeldrainSource : LinkSource {
    override val id: String = "pixeldrain"
    override val label: String = "Pixeldrain"
    override val needsLogin: Boolean = false
    override fun canHandle(url: String): Boolean = PixeldrainLinks.parse(url) != null
    override fun keyOf(url: String): String {
        val r = PixeldrainLinks.parse(url) ?: return "pixeldrain:" + url.trim().lowercase()
        return "pixeldrain:" + (if (r.isList) "l:" else "u:") + r.id
    }
}
