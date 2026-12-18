package app.dumulbungkus.extract

/** Domain TeraBox dan cara mematikan cookie-nya satu per satu ([android.webkit.CookieManager] tidak punya hapus per domain). */
internal object TeraBoxCookies {
    val ROOTS = listOf(
        "terabox.com", "1024terabox.com", "1024tera.com", "1024tera.co", "4funbox.com", "4funbox.co", "freeterabox.com",
        "gibibox.com", "mirrobox.com", "momerybox.com", "nephobox.com", "terabox.app", "terabox.fun", "terabox1024.com",
        "teraboxapp.com", "teraboxlink.com", "teraboxshare.com", "teraboxurl.com", "terafileshare.com", "terasharefile.com",
        "terasharelink.com", "tibibox.com",
    )

    private val SAFE_VALUE = Regex("[A-Za-z0-9._~%+/=-]{1,512}")

    /**
     * v0.36.366: nilai `ndus` (tanda login) dari string cookie gabungan atau satu per alamat; null kalau tidak ada atau bentuknya
     * tidak aman dipasang ulang sebagai cookie. Login dibuat di terabox.com, sedangkan halaman share di domain lain
     * (mis. 1024terabox.com) tidak pernah menerimanya dari WebView, jadi ndus-nya dioper ke sana ([bridgeCookie]).
     */
    fun ndusOf(raw: String?): String? =
        raw.orEmpty().split(";").map { it.trim() }
            .firstOrNull { it.startsWith("ndus=") }
            ?.substringAfter('=')
            ?.takeIf { SAFE_VALUE.matches(it) }

    /** Set-Cookie untuk memasang [ndus] di [root] dan subdomainnya (sama bentuknya dengan pemulihan cookie lain). */
    fun bridgeCookie(ndus: String, root: String): String = "ndus=$ndus; Domain=.$root; Path=/; Secure"

    fun urls(root: String): List<String> = listOf("https://$root", "https://www.$root", "https://dm.$root")

    /** Nilai Set-Cookie yang mematikan tiap cookie di [header], versi domain dan versi host saja. */
    fun expire(header: String, root: String): List<String> =
        header.split(";").map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.distinct().flatMap { name ->
            val dead = "$name=; Max-Age=0; Path=/; Secure"
            listOf("$dead; Domain=.$root", dead)
        }
}
