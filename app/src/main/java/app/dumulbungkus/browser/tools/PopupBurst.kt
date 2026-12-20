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

/**
 * v0.36.447 (WOD adaptif): pelacak pasangan popup untuk menandai situs yang membuka popup BERLEBIH. Sekelas [PopupBurst]: murni, satu slot
 * peristiwa terakhir, jendela yang sama ([PopupBurst.WINDOW_MS]); jam dan kunci situs dikirim dari
 * [app.dumulbungkus.browser.shell.PopupWindows]. Satu popup buruk sendirian TIDAK menandai (window-open-defuser tidak mengubah nasib popup
 * pertama; bisa OAuth, share, atau smartlink sekali); buktinya harus kelebihan: popup susulan ([held], vonis [PopupBurst]) atau pasangan
 * dari situs pembuka yang sama dalam jendela dengan salah satunya buruk.
 */
internal class PopupTrail(private val windowMs: Long = PopupBurst.WINDOW_MS) {
    private var lastSite = ""
    private var lastAt = NONE
    private var lastBad = false

    /**
     * [site] = kunci tanda situs pembuka ("" = tidak layak/tidak boleh dicatat: gerbang menutup, penyamaran, situs diizinkan);
     * [bad] = vonis AD, SCRIPT, atau pola ([app.dumulbungkus.browser.tools.AdShape]); [held] = ditahan sebagai susulan satu ketukan;
     * [marked] = [site] sudah bertanda. true = tandai (atau perpanjang). Peristiwa terakhir SELALU diganti yang sekarang.
     */
    fun note(site: String, bad: Boolean, held: Boolean, marked: Boolean, nowMs: Long): Boolean {
        val prevSite = lastSite
        val prevAt = lastAt
        val prevBad = lastBad
        lastSite = site
        lastAt = nowMs
        lastBad = bad
        if (site.isEmpty()) return false
        val gap = nowMs - prevAt
        val pair = prevAt != NONE && prevSite == site && gap >= 0 && gap <= windowMs
        if (pair && (held || bad || prevBad)) return true
        return marked && (bad || held)
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}
