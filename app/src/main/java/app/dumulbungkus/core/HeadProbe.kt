package app.dumulbungkus.core

/** HEAD tanpa mengikuti redirect: isi header `Location`, atau null kalau tidak ada atau gagal. Disediakan pengunduh. */
fun interface HeadProbe {
    fun location(url: String, headers: Map<String, String>): String?
}
