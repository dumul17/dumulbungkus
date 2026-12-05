package app.dumulbungkus

/** Mencari link sumber yang didukung ([Sources]) di dalam teks bebas (hasil Bagikan / clipboard sering berisi teks lain). */
object LinkFinder {
    private val URL = Regex("https?://\\S+")

    fun find(text: String?): String? {
        if (text.isNullOrBlank()) return null
        return URL.findAll(text)
            .map { it.value.trimEnd('.', ',', ')', ']', '>', '"', '\'') }
            .firstOrNull { Sources.forUrl(it) != null }
    }
}
