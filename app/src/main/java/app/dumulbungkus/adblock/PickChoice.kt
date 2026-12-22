package app.dumulbungkus.adblock

import app.dumulbungkus.core.Site

/** v0.36.509: pilihan bawaan "Tandai iklan". Murni (tanpa Android) supaya bisa dikunci test. */
object PickChoice {
    private val IMAGE = listOf(".gif", ".jpg", ".jpeg", ".png", ".webp", ".avif")

    private fun brand(host: String): String = Site.of(host).substringBefore('.').filter { it in 'a'..'z' }

    /**
     * true kalau [host] "kembaran" situs halaman: nama domainnya sama atau saling memuat (kingbokep.tv vs assets.kingbokep.video).
     * Sumber seperti ini sering menyimpan gambar asli situsnya, jadi blokirnya tidak boleh tercentang sendiri.
     */
    fun isTwin(host: String, pageHost: String): Boolean {
        val a = brand(host)
        val b = brand(pageHost)
        if (a.length < 4 || b.length < 4) return false
        if (a == b) return true
        val (short, long) = if (a.length <= b.length) a to b else b to a
        return short.length >= 5 && short in long
    }

    /** Path gambar [url] untuk aturan path, atau null kalau bukan gambar atau tidak ada potongan yang cukup khas. */
    fun imagePath(url: String): String? {
        val path = "/" + url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
        if (IMAGE.none { path.endsWith(it, ignoreCase = true) }) return null
        AdRules.cleanPath(path)?.let { return it }
        val file = "/" + path.substringAfterLast('/')
        return if (file.length >= 12) AdRules.cleanPath(file) else null
    }
}
