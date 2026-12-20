package app.dumulbungkus.browser.tools

/**
 * v0.36.440: satu ketukan satu tab. Tombol download situs seperti sfile memanggil `window.open` berkali-kali dari satu ketukan
 * (sebagian unduhan sah, sebagian perantara iklan), dan tiap panggilan membuka tab sampai batas `MAX_TABS`. Popup pertama yang lolos
 * jadi tab seperti biasa; popup susulan dari halaman pembuka yang sama dalam [windowMs] ditahan jadi spanduk Buka (tidak hilang,
 * user tetap bisa membukanya). Murni (tanpa Android): jam dan kunci pembuka dikirim dari [app.dumulbungkus.browser.shell.PopupWindows].
 * Hanya vonis TAB yang ditanya ke sini; vonis AD/SCRIPT tidak lewat sini dan tidak mengisi jendela.
 */
internal class PopupBurst(private val windowMs: Long = WINDOW_MS) {
    private var lastKey = 0
    private var lastAt = NONE

    /**
     * true = popup ini boleh jadi tab dan jendela dimulai dari [nowMs]; false = susulan dalam jendela, tahan.
     * Jendela tidak diperpanjang oleh popup yang ditahan. Pembuka lain ([key] beda) atau jam mundur dianggap popup baru.
     */
    fun admit(key: Int, nowMs: Long): Boolean {
        val prev = lastAt
        val fresh = prev == NONE || key != lastKey || nowMs < prev || nowMs - prev > windowMs
        if (fresh) {
            lastKey = key
            lastAt = nowMs
        }
        return fresh
    }

    companion object {
        /** Keputusan rasa: lompatan beruntun dari satu ketukan selesai jauh di bawah ini; dua ketukan sengaja tidak secepat ini. */
        const val WINDOW_MS = 3_000L

        /** Baris di Diagnosa. */
        const val LABEL = "POPUP-SUSULAN"

        private const val NONE = Long.MIN_VALUE
    }
}
