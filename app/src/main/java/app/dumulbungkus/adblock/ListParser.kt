package app.dumulbungkus.adblock

/**
 * v0.36.299: parser baris daftar adblock (hosts, ABP, kosmetik) beserta daftar host penting yang tidak boleh diblokir.
 * Dipindah verbatim dari [AdBlock]. Murni: tanpa state, prefs, Uri, maupun IO (baca/unduh berkas tetap di AdBlock).
 */
internal object ListParser {
    /** Domain yang tidak boleh diblokir daftar unduhan (beserta semua subdomainnya): TeraBox, Google, dan CDN umum. */
    internal val NEVER = listOf(
        "terabox.com", "1024tera.com", "teraboxapp.com", "4funbox.com", "mirrobox.com", "nephobox.com", "momerybox.com",
        "tibibox.com", "1024terabox.com", "terasharelink.com", "google.com", "googleusercontent.com", "gstatic.com",
        "googlevideo.com", "youtube.com", "ytimg.com", "facebook.com", "fbcdn.net", "github.com", "githubusercontent.com",
        "jsdelivr.net", "cloudflare.com", "cdnjs.cloudflare.com",
    )

    /** Domain induk CDN besar: hanya dirinya sendiri yang dibuang (subdomain spesifik di daftar iklan tetap dipakai). */
    internal val NEVER_EXACT = setOf("cloudfront.net", "amazonaws.com", "fastly.net", "akamaihd.net", "akamaized.net", "azureedge.net")

    private val WHITESPACE = Regex("\\s+")

    /** Diri atau subdomain [NEVER], atau persis salah satu induk CDN. Pintu publiknya [AdBlock.isNever]. */
    fun isNever(host: String): Boolean = host in NEVER_EXACT || isNeverDomain(host)

    /** Hanya [NEVER] (diri + subdomain), TANPA induk CDN: dipakai jalur tahan-pengalihan. Jangan disamakan dengan [isNever]. */
    fun isNeverDomain(host: String): Boolean = NEVER.any { host == it || host.endsWith(".$it") }

    /**
     * Satu baris format hosts ("0.0.0.0 host", "127.0.0.1 host", atau host saja) jadi host, atau null kalau tidak layak dipakai.
     * v0.36.121: internal supaya bisa diuji unit test.
     */
    fun parseHostLine(raw: String): String? {
        val line = raw.trimStart('\uFEFF').substringBefore('#').trim().lowercase() // v0.36.122: BOM di awal berkas tidak menggugurkan baris pertama
        if (line.isEmpty()) return null
        val parts = line.split(WHITESPACE)
        val host = (if (parts.size >= 2 && (parts[0].first().isDigit() || parts[0].contains(':'))) parts[1] else parts[0]).removePrefix("www.")
        if (host == "localhost" || !host.contains('.') || host.contains('/') || host.contains(':')) return null
        if (isNever(host)) return null
        // v0.36.107: satu baris `co.id` atau `github.io` dari daftar unduhan (atau yang rusak) tidak boleh mematikan semua subdomainnya
        if (!HostList.valid(host)) return null
        return host
    }

    /**
     * v0.36.92: satu baris ABP (`||host^`, `||host^$third-party`, `||host^$popup`) jadi host, atau null. Hanya aturan domain polos:
     * yang punya path, wildcard, pengecualian (`@@`), `domain=`, atau jenis permintaan tertentu ($script, $image, ...) dilewati,
     * karena app ini memblokir per host, bukan per jenis permintaan. Penyaring host penting ikut lewat [parseHostLine].
     * v0.36.121: internal (bukan private) supaya parser-nya bisa diuji unit test; perilaku tidak berubah.
     */
    fun parseAbpHostLine(raw: String): String? {
        val line = raw.trimStart('\uFEFF').trim()
        if (!line.startsWith("||")) return null
        val end = line.indexOf('^')
        if (end < 3) return null
        val host = line.substring(2, end).lowercase()
        val rest = line.substring(end + 1)
        if (rest.isNotEmpty()) {
            if (!rest.startsWith("$")) return null // ada path setelah ^: aturan path, bukan host
            if (rest.substring(1).split(',').any { it.trim().lowercase() !in ABP_OPTS_OK }) return null
        }
        if (!ABP_HOST.matches(host)) return null
        return parseHostLine(host)
    }

    private val ABP_OPTS_OK = setOf("third-party", "3p", "popup")
    private val ABP_HOST = Regex("[a-z0-9][a-z0-9.-]*\\.[a-z0-9-]+")

    /**
     * v0.36.121: satu baris [R.raw.adcss] jadi (daftar domain, selektor); domain kosong = semua situs. Null kalau barisnya
     * kosong, komentar `!`, bukan aturan `##`, selektornya kosong/berkurung kurawal, atau butuh skrip ([UNSUPPORTED]).
     * Dipakai [CosmeticJs] saat memuat CSS bawaan.
     */
    fun parseCssLine(raw: String): Pair<List<String>, String>? {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("!")) return null
        val i = line.indexOf("##")
        if (i < 0) return null
        val sel = line.substring(i + 2).trim()
        if (sel.isEmpty() || sel.contains('{') || sel.contains('}')) return null
        if (UNSUPPORTED.any { sel.contains(it) }) return null
        val domains = line.substring(0, i).split(',')
            .map { it.trim().lowercase().removePrefix("www.") }
            .filter { it.isNotEmpty() }
        return domains to sel
    }

    private val UNSUPPORTED = listOf(":-abp-", ":has-text(", ":xpath(", ":matches-", ":style(", ":remove(", ":contains(")
}
