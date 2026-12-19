package app.dumulbungkus.browser.tools

import app.dumulbungkus.adblock.AdBlock

/**
 * v0.36.246: penyusun teks laporan "Diagnosa iklan melayang", dipindah dari [BrowserActivity]. Hanya merangkai teks dari data
 * yang sudah diambil pemanggil; tidak menyentuh WebView maupun papan klip.
 */
internal object DiagReport {
    /** Batas panjang laporan yang disalin ke papan klip. */
    const val MAX_CHARS = 6000

    fun build(
        url: String?,
        fbReport: String,
        jsReport: String?,
        navReport: String,
        requests: List<NetLog.Entry>,
        pageHost: String,
        hostOf: (String) -> String = { AdBlock.hostOf(it) },
        sameSite: (String, String) -> Boolean = { a, b -> AdBlock.sameSite(a, b) },
        shadowScoreOf: (Int) -> Int = { AdBlock.shadowScoreOf(it) },
        shadowWouldBlock: (Int) -> Boolean = { AdBlock.shadowWouldBlock(it) },
        shadowReasons: (Int) -> String = { AdBlock.shadowReasons(it) },
    ): String {
        val sb = StringBuilder()
        sb.append("Halaman: ").append(url).append('\n')
        sb.append("--- watchdog beranda FB ---\n").append(fbReport).append('\n')
        sb.append(jsReport ?: "(JS tidak membalas)").append('\n')
        sb.append("--- navigasi halaman utama (terbaru; g=ketukan r=lompatan server L=pada tautan) ---\n").append(navReport).append('\n')
        sb.append("--- iframe/dokumen non-utama (jaringan) ---\n")
        val docs = requests.filter { !it.main && it.type == "dok" }
        if (docs.isEmpty()) sb.append("(tidak ada)\n")
        docs.takeLast(15).forEach { sb.append(if (it.blocked) "[X] " else "").append(it.url.take(140)).append('\n') }
        appendShadow(sb, requests, hostOf, shadowScoreOf, shadowWouldBlock, shadowReasons)
        sb.append("--- host pihak ketiga ---\n")
        val third = requests.filter { !it.main }.groupBy { hostOf(it.url) }
            .filterKeys { it.isNotEmpty() && !sameSite(it, pageHost) }
        third.entries.sortedByDescending { it.value.size }.take(25).forEach { (h, l) ->
            sb.append(h).append(" x").append(l.size).append(if (l.any { it.blocked }) " [X]" else "").append('\n')
        }
        return sb.toString().take(MAX_CHARS)
    }

    /**
     * v0.36.396: ringkasan skor bayangan ([AdBlock.shadowScore]); belum memblokir apa pun. Hanya dicetak kalau ada entri bernilai
     * (supaya keluaran tanpa skor tetap sama persis) dan diletakkan SEBELUM daftar host pihak ketiga, karena laporan dipotong di
     * [MAX_CHARS] dari ekor. Host saja, tanpa path/query (aman ditempel ke chat).
     * Titik buta: fetch yang digagalkan JS sebelum sampai pencegat tidak tercatat, jadi ketiadaan host di sini bukan bukti bersih.
     */
    private fun appendShadow(
        sb: StringBuilder,
        requests: List<NetLog.Entry>,
        hostOf: (String) -> String,
        scoreOf: (Int) -> Int,
        wouldBlock: (Int) -> Boolean,
        reasons: (Int) -> String,
    ) {
        val rated = requests.filter { !it.main && it.shadow >= 0 }
        if (rated.isEmpty()) return
        val pass = IntArray(3)
        val held = IntArray(3)
        for (e in rated) {
            val s = scoreOf(e.shadow)
            val b = if (s < AdBlock.SHADOW_WATCH) 0 else if (s < AdBlock.SHADOW_BLOCK) 1 else 2
            if (e.blocked) held[b]++ else pass[b]++
        }
        sb.append("--- shadow score (belum memblokir) ---\n")
        sb.append("lolos 0-39=").append(pass[0]).append(" 40-69=").append(pass[1]).append(" 70+=").append(pass[2]).append('\n')
        sb.append("diblokir 0-39=").append(held[0]).append(" 40-69=").append(held[1]).append(" 70+=").append(held[2]).append('\n')
        val hits = rated.filter { !it.blocked && wouldBlock(it.shadow) }.groupBy { hostOf(it.url) }.filterKeys { it.isNotEmpty() }
        if (hits.isEmpty()) {
            sb.append("would-block: (tidak ada)\n")
            return
        }
        sb.append("would-block (host, skor maks, jumlah, alasan):\n")
        hits.entries
            .map { (h, l) -> Triple(h, l.maxByOrNull { scoreOf(it.shadow) }!!, l.size) }
            .sortedWith(compareByDescending<Triple<String, NetLog.Entry, Int>> { scoreOf(it.second.shadow) }.thenByDescending { it.third })
            .take(SHADOW_HOSTS)
            .forEach { (h, top, n) ->
                sb.append(h).append(" s").append(scoreOf(top.shadow)).append(" x").append(n).append(' ').append(reasons(top.shadow)).append('\n')
            }
    }

    private const val SHADOW_HOSTS = 15
}
