package app.dumulbungkus.browser.sniff

/**
 * v0.36.255: teks dialog Setelan unduhan browser, dipisah dari tampilannya supaya bisa dites. Templatnya dari resource
 * (diterima dari pemanggil yang punya Context): [label] templat %1$d, [note] templat %1$s (frasa koneksi per file,
 * sudah terformat), %2$d file, %3$d koneksi per file, %4$d total koneksi.
 */
internal object DownloadSettingsText {
    fun label(template: String, n: Int): String = String.format(template, n)

    /** [n] file sekaligus, [per] koneksi per file (1 = paralel mati); [perText] frasa koneksi per file yang sudah jadi. */
    fun note(template: String, perText: String, n: Int, per: Int): String =
        String.format(template, perText, n, per, n * per)
}
