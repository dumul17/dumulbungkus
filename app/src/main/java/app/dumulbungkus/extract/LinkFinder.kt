package app.dumulbungkus.extract

/** Mencari link sumber yang didukung ([Sources]) di dalam teks bebas (hasil Bagikan / clipboard sering berisi teks lain). */
object LinkFinder {
    private val URL = Regex("https?://\\S+")

    private fun urls(text: String): List<String> =
        URL.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '>', '"', '\'') }.toList()

    /**
     * Link pertama yang dikenali. TeraBox dan Drive didahulukan di seluruh teks; baru kalau tidak ada, link yang jelas file
     * ([DirectLinks.looksLikeFile], v0.35.110). Link halaman web biasa tidak dihitung, supaya tawaran clipboard tidak muncul
     * untuk tiap alamat yang disalin.
     */
    fun find(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val all = urls(text)
        return all.firstOrNull { it.isSpecific() } ?: all.firstOrNull { DirectLinks.looksLikeFile(it) }
    }

    /** Untuk menu Bagikan (user memang sengaja mengirim): [find], kalau kosong alamat http(s) pertama apa pun bentuknya. */
    fun findAny(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return find(text) ?: urls(text).firstOrNull { DirectLinks.parse(it) != null }
    }

    private fun String.isSpecific(): Boolean = Sources.forUrl(this)?.let { it !== DirectSource } == true
}
