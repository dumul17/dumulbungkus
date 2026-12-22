package app.dumulbungkus.adblock

/**
 * v0.36.511: morfem host majemuk, MODE BAYANGAN: hanya dicetak di Diagnosa, tidak pernah memblokir. Ketat: satu label harus habis
 * terpecah jadi minimal dua morfem dan salah satunya inti iklan (awal/akhir label saja tidak cukup).
 */
internal object AdMorph {
    private val CORE = setOf("ad", "ads", "adv", "banner", "popunder", "track", "pixel")
    private val PARTS = CORE + setOf(
        "server", "serve", "serving", "network", "net", "delivery", "system", "systems", "media", "zone", "traffic", "exchange",
        "tag", "click", "clicks", "pop", "push", "cdn", "native", "market",
    )

    private fun split(s: String, from: Int, count: Int, core: Boolean, out: MutableList<String>): Boolean {
        if (from == s.length) return core && count >= 2
        for (end in s.length downTo from + 2) {
            val w = s.substring(from, end)
            if (w !in PARTS) continue
            out.add(w)
            if (split(s, end, count + 1, core || w in CORE, out)) return true
            out.removeAt(out.size - 1)
        }
        return false
    }

    /** `ad+server` untuk label pertama [host] yang cocok (TLD tidak dinilai); kosong kalau tidak ada. */
    fun match(host: String): String {
        val labels = host.lowercase().split('.')
        for (i in 0 until labels.size - 1) {
            val out = ArrayList<String>()
            if (labels[i].length <= 30 && split(labels[i], 0, 0, false, out)) return out.joinToString("+")
        }
        return ""
    }
}
