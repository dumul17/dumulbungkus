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

    /**
     * v0.36.647 r3: host Google sesudah normalisasi (userinfo/port/titik akhir/backslash dibuang), untuk MENYARING
     * header rahasia dari pemutar luar. Ini kebalikan [cookieAllowed]: allowlist kirim yang sempit tidak boleh
     * dipakai terbalik, karena cookie `.google.com` ikut terbawa hasil endus di subdomain Google mana pun
     * (termasuk bentuk titik akhir `drive.google.com.` yang ditolak [cookieAllowed]).
     */
    fun googleHost(url: String): Boolean {
        val m = PARTS.find(url.trim().replace('\\', '/')) ?: return false
        val host = m.groupValues[1].substringAfterLast('@').substringBefore(':').trimEnd('.').lowercase()
        return host == "google.com" || host.endsWith(".google.com")
    }

    /**
     * v0.36.647: cookie login browser mini hanya boleh dikirim ke HTTPS host Drive persis ini.
     * Host mirip, subdomain lain, http, dan userinfo ditolak; redirect beda situs dibersihkan RedirectGuard.
     */
    fun cookieAllowed(url: String): Boolean {
        val m = PARTS.find(url.trim()) ?: return false
        if (!url.trim().startsWith("https://", ignoreCase = true)) return false
        val authority = m.groupValues[1]
        if ('@' in authority || ':' in authority || '\\' in url) return false
        return authority.lowercase() in HOSTS
    }
}

/** [LinkSource] untuk Google Drive publik: tanpa login. */
object DriveSource : LinkSource {
    override val id: String = "drive"
    override val label: String = "Google Drive"
    // true: file privat bisa memakai login Google di browser mini. Link publik tetap jalan tanpa login.
    override val needsLogin: Boolean = true
    override fun canHandle(url: String): Boolean = DriveLinks.parse(url) != null
    override fun keyOf(url: String): String = "drive:" + (DriveLinks.parse(url)?.id ?: url.trim().lowercase())

    /** Alasan yang bisa dibaca user kalau Drive membalas halaman web (bukan file) pada alamat unduh. */
    fun explainHtml(page: String): String = when {
        page.contains("quota", ignoreCase = true) || page.contains("too many users", ignoreCase = true) ->
            "kuota unduhan Google Drive untuk file ini habis (biasanya pulih dalam sekitar 24 jam)"
        page.contains("download-form") || page.contains("Virus scan warning", ignoreCase = true) ->
            "Drive menampilkan peringatan pindai virus yang bentuknya belum dikenali app"
        page.contains("accounts.google.com") || page.contains("ServiceLogin") || page.contains("Sign in", ignoreCase = true) ->
            "file ini tidak publik (login Google dulu di browser mini dengan akun yang punya akses, lalu Cek lagi)"
        else -> "Drive membalas halaman web, bukan file (link tidak publik atau file sudah dihapus)"
    }
}
