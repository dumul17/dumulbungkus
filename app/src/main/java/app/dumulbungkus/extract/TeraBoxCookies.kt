package app.dumulbungkus.extract

/** Domain TeraBox dan cara mematikan cookie-nya satu per satu ([android.webkit.CookieManager] tidak punya hapus per domain). */
internal object TeraBoxCookies {
    val ROOTS = listOf(
        "terabox.com", "1024terabox.com", "1024tera.com", "1024tera.co", "4funbox.com", "4funbox.co", "freeterabox.com",
        "gibibox.com", "mirrobox.com", "momerybox.com", "nephobox.com", "terabox.app", "terabox.fun", "terabox1024.com",
        "teraboxapp.com", "teraboxlink.com", "teraboxshare.com", "teraboxurl.com", "terafileshare.com", "terasharefile.com",
        "terasharelink.com", "tibibox.com",
    )

    fun urls(root: String): List<String> = listOf("https://$root", "https://www.$root", "https://dm.$root")

    /** Nilai Set-Cookie yang mematikan tiap cookie di [header], versi domain dan versi host saja. */
    fun expire(header: String, root: String): List<String> =
        header.split(";").map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.distinct().flatMap { name ->
            val dead = "$name=; Max-Age=0; Path=/; Secure"
            listOf("$dead; Domain=.$root", dead)
        }
}
