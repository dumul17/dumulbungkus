package app.dumulbungkus.extract

/**
 * Pengenal halaman untuk browser mini ([BrowserActivity]): halaman yang sedang dibuka ini link share yang dikenal ekstraktor?
 * Murni (tanpa jaringan dan tanpa Context). Sengaja memakai [Sources] yang sama dengan Beranda dan menu Bagikan, jadi
 * "dikenal" di browser berarti persis "dikenal" di tempat lain.
 *
 * Hanya sumber khusus (TeraBox, Drive, Pixeldrain) yang dihitung. Alamat http(s) biasa jatuh ke [DirectSource], dan itu tidak ditawarkan:
 * file langsung dan m3u8 sudah ditangani pengintai ([MediaSniffer]) dan pendengar unduhan di browser.
 */
object SourceRouter {
    /** [link] = alamat yang dioper ke Cek, [key] = kunci per share ([Sources.keyOf]) untuk mengingat spanduk yang sudah ditutup. */
    class Match(val source: LinkSource, val link: String, val key: String)

    fun match(url: String?): Match? {
        val u = url?.trim().orEmpty()
        if (!u.startsWith("http", ignoreCase = true)) return null
        val s = Sources.forUrl(u) ?: return null
        if (s === DirectSource) return null
        // Google Docs/Sheets/Slides asli bukan file yang bisa diunduh lewat Drive; jangan tawarkan
        if (s === DriveSource && DriveLinks.parse(u)?.kind == DriveRef.Kind.NATIVE) return null
        return Match(s, u, Sources.keyOf(u))
    }
}
