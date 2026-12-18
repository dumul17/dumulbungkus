package app.dumulbungkus.core

import java.net.URLEncoder

/** Rujukan ke sesuatu di Google Drive. [kind] belum tentu diketahui untuk link `open?id=`. */
data class DriveRef(val id: String, val kind: Kind, val resourceKey: String = "") {
    enum class Kind { FILE, FOLDER, UNKNOWN, NATIVE }
}

/** Membaca link Google Drive publik. Murni (tanpa jaringan). */
object DriveLinks {
    private val HOSTS = setOf("drive.google.com", "docs.google.com", "drive.usercontent.google.com")
    private val PARTS = Regex("^https?://([^/?#]+)([^?#]*)(?:\\?([^#]*))?", RegexOption.IGNORE_CASE)
    private val FOLDER = Regex("/folders/([A-Za-z0-9_-]+)")
    private val FILE = Regex("/file/(?:u/\\d+/)?d/([A-Za-z0-9_-]+)")
    private val NATIVE = Regex("^/(?:document|spreadsheets|presentation|forms|drawings)/(?:u/\\d+/)?d/([A-Za-z0-9_-]+)")

    private fun valid(id: String) = id.length >= 10 && id.all { it.isLetterOrDigit() && it.code < 128 || it == '_' || it == '-' }

    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        return raw.split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i) to it.substring(i + 1)
        }.toMap()
    }

    fun parse(url: String): DriveRef? {
        val m = PARTS.find(url.trim()) ?: return null
        val host = m.groupValues[1].lowercase().substringBefore(':')
        if (host !in HOSTS) return null
        val path = m.groupValues[2]
        val q = query(m.groupValues[3])
        val rk = q["resourcekey"].orEmpty()

        FOLDER.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.FOLDER, rk) else null }
        FILE.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.FILE, rk) else null }
        if (host == "docs.google.com") {
            NATIVE.find(path)?.let { return if (valid(it.groupValues[1])) DriveRef(it.groupValues[1], DriveRef.Kind.NATIVE) else null }
        }
        val id = q["id"] ?: return null
        if (!valid(id)) return null
        val kind = when {
            path.startsWith("/open") -> DriveRef.Kind.UNKNOWN
            path.startsWith("/uc") || path.endsWith("/download") -> DriveRef.Kind.FILE
            else -> return null
        }
        return DriveRef(id, kind, rk)
    }

    private fun rk(resourceKey: String) = if (resourceKey.isEmpty()) "" else "&resourcekey=" + URLEncoder.encode(resourceKey, "UTF-8")

    /** Alamat unduh langsung. `confirm=t` melewati halaman peringatan virus untuk file besar (terbukti di E0b). */
    fun downloadUrl(id: String, resourceKey: String = ""): String =
        "https://drive.usercontent.google.com/download?id=$id&export=download&confirm=t" + rk(resourceKey)

    /** Cadangan: alamat lama yang dialihkan ke alamat di atas. */
    fun legacyUrl(id: String): String = "https://drive.google.com/uc?export=download&confirm=t&id=$id"

    fun listUrl(id: String, resourceKey: String = ""): String = "https://drive.google.com/embeddedfolderview?id=$id" + rk(resourceKey)

    /** ID file dari alamat unduh yang dibuat [downloadUrl]. */
    fun idOf(downloadUrl: String): String? = Regex("[?&]id=([A-Za-z0-9_-]+)").find(downloadUrl)?.groupValues?.get(1)
}

/** [LinkSource] untuk Google Drive publik: tanpa login. */
object DriveSource : LinkSource {
    override val id: String = "drive"
    override val label: String = "Google Drive"
    // true: ikon akun di top bar muncul untuk link Drive (login Google untuk file privat). Link publik tetap jalan tanpa login.
    override val needsLogin: Boolean = true
    override fun canHandle(url: String): Boolean = DriveLinks.parse(url) != null
    override fun keyOf(url: String): String = "drive:" + (DriveLinks.parse(url)?.id ?: url.trim().lowercase())

    /** Alasan yang bisa dibaca user kalau Drive membalas halaman web (bukan file) pada alamat unduh. */
    fun explainHtml(page: String): String = when {
        page.contains("quota", ignoreCase = true) || page.contains("too many users", ignoreCase = true) ->
            "kuota unduhan Google Drive untuk file ini habis (biasanya pulih dalam sekitar 24 jam)"
        page.contains("accounts.google.com") || page.contains("ServiceLogin") || page.contains("Sign in", ignoreCase = true) ->
            "file ini tidak publik (butuh login Google)"
        else -> "Drive membalas halaman web, bukan file (link tidak publik atau file sudah dihapus)"
    }
}
