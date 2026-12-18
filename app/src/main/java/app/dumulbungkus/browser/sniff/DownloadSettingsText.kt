package app.dumulbungkus.browser.sniff

/** v0.36.255: teks dialog Setelan unduhan browser, dipisah dari tampilannya supaya bisa dites. */
internal object DownloadSettingsText {
    fun label(n: Int): String = "File diunduh bersamaan: $n"

    /** [n] file sekaligus, [per] koneksi per file (1 = paralel mati). */
    fun note(n: Int, per: Int): String =
        "Berapa file link langsung (mp4, zip, HLS/.m3u8) yang jalan sekaligus. Berlaku juga untuk Lanjutkan, " +
            "coba ulang, dan Cek link: jalurnya dipilih saat file masuk antrean. Google Drive dan TeraBox tidak ikut; " +
            "keduanya tetap satu file per sumber.\n\n" +
            "Koneksi per file diatur terpisah di Lainnya > Mode unduh. Sekarang: " +
            (if (per > 1) "paralel, $per koneksi per file" else "satu koneksi per file") + ". " +
            "Total koneksi = $n file x $per koneksi = ${n * per}. " +
            "Angka besar bisa membuat server menolak (error 403 atau 429) atau menurunkan kecepatan.\n\n" +
            "Berlaku mulai file berikutnya."
}
