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
        sb.append("--- host pihak ketiga ---\n")
        val third = requests.filter { !it.main }.groupBy { hostOf(it.url) }
            .filterKeys { it.isNotEmpty() && !sameSite(it, pageHost) }
        third.entries.sortedByDescending { it.value.size }.take(25).forEach { (h, l) ->
            sb.append(h).append(" x").append(l.size).append(if (l.any { it.blocked }) " [X]" else "").append('\n')
        }
        return sb.toString().take(MAX_CHARS)
    }
}
