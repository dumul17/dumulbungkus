package app.dumulbungkus


/**
 * v0.36.105: pemeriksa ukuran untuk pengubahan `.ts` ke `.mp4` ([TsMp4], [TsRemux]). Murni (tanpa Android), jadi gampang diuji.
 *
 * Sesudah MP4 jadi, `.ts` sumber dihapus. Karena itu "MP4 ada" tidak cukup: panjang tiap tahap harus cocok dengan yang
 * direncanakan, kalau tidak MP4-nya terpotong dan file asli hilang bersamanya. Null = sah; selain itu alasan penolakan.
 */
object RemuxCheck {
    /** Berkas sementara isi sampel ([actual] byte) harus sepanjang [expected] byte yang dihitung penulis. */
    fun tmpProblem(actual: Long, expected: Long): String? =
        if (actual == expected) null else "berkas sementara $actual byte, seharusnya $expected"

    /** Isi sampel yang disalin ke MP4 ([copied] byte) harus seluruhnya, [expected] byte. */
    fun copyProblem(copied: Long, expected: Long): String? =
        if (copied == expected) null else "isi sementara terbaca $copied dari $expected byte"

    /** MP4 di tujuan harus [expected] byte. [actual] < 0 = penyedia tidak melaporkan ukuran: tidak bisa diperiksa, dilewati. */
    fun outputProblem(actual: Long, expected: Long): String? =
        if (actual < 0L || expected < 0L || actual == expected) null else "MP4 hasil $actual byte, seharusnya $expected"
}
