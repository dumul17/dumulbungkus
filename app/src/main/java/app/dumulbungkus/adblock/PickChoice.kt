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

    private val GENERIC = setOf("img", "images", "image", "static", "uploads", "upload", "media", "thumbs", "thumb", "assets", "files", "data", "pic", "pics")

    private fun pathOf(url: String): String =
        ("/" + url.substringAfter("://").substringAfter('/', "")).substringBefore('?').substringBefore('#').lowercase()

    /**
     * v0.36.515: awalan path bersama keluarga banner sehalaman, atau null kalau sendirian/generik.
     * Calon dari batas segmen dan awalan nama berkas sebelum angka; keluarga minimal 3 gambar lain
     * sehost yang cocok; segmen terakhir generik tidak pernah cukup (uji contoh-lawan: /thumbs/
     * menangkap thumbnail konten, /thumbs/nov_ tidak). Hasil: awalan + jumlah gambar cocok.
     */
    fun prefixPath(marked: String, page: List<String>): Pair<String, Int>? {
        val host = marked.substringAfter("://").substringBefore('/').lowercase()
        val mine = pathOf(marked)
        if (IMAGE.none { mine.endsWith(it) }) return null
        val others = page.filter { it != marked && it.substringAfter("://").substringBefore('/').lowercase() == host }
            .map { pathOf(it) }.filter { p -> IMAGE.any { p.endsWith(it) } }
        val segs = mine.trim('/').split('/')
        val cands = LinkedHashSet<String>()
        for (i in 1 until segs.size) cands.add("/" + segs.take(i).joinToString("/") + "/")
        val file = segs.last()
        val cut = file.indexOfFirst { it.isDigit() }
        if (cut >= 3) cands.add("/" + segs.dropLast(1).joinToString("/").let { if (it.isEmpty()) "" else "$it/" } + file.take(cut))
        var best: Pair<String, Int>? = null
        for (c in cands) {
            val last = c.trim('/').substringAfterLast('/')
            if (last in GENERIC || c.length < 6) continue
            val n = others.count { it.startsWith(c) }
            if (n >= 3 && (best == null || c.length > best.first.length)) best = c to n + 1
        }
        return best?.let { (c, n) -> AdRules.cleanPath(c)?.let { it to n } }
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
