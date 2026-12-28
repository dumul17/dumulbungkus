package app.dumulbungkus.core

/**
 * v0.36.677 (batch refactor 14): bukti kelengkapan + peta vonis validator/resume ke
 * akibatnya, satu pintu murni tanpa IO. Vonisnya sendiri tetap milik pengklasifikasi
 * lama (ResumeCheck di download, UnitValidator di core); yang dulu tersebar per jalur
 * adalah akibatnya: reset dari nol, buang validator, FATAL, adopsi total, atau
 * diresmikan. Beda rasa antar jalur dipertahankan persis lewat konteks eksplisit:
 * - Probe akhir sesudah EOF (ukuran tak diketahui): tak terbukti pun COMPLETE
 *   (terminator chunked sah), galat sementara PUTUS.
 * - Balasan 416 saat minta lanjut: tak terbukti FATAL, kecuali sisa persis seukuran
 *   rencana yang diresmikan; menyusut/berubah sink tertutup ulang dari nol buang
 *   validator, sink terbuka FATAL (byte tertulis tidak bisa dipotong).
 * - Masalah validator vs rentang: validator sink tertutup membuang validatornya,
 *   rentang hanya mengnolkan byte (validator dipertahankan) dan sink terbuka pun
 *   tetap BURUK, bukan FATAL; 206 segar tak diminta BURUK tanpa reset.
 * - HLS: gerbang akhir done<=cum (bukan ==), DASH total persis hanya bila probe
 *   diketahui; VTT prefix lama tidak pernah dipercaya; batas potongan tanpa CRC
 *   tiga akibat (jatuh loop sesudah potong, ulang nol sink tertutup, FATAL buang
 *   catatan sink terbuka/prefilled).
 * - Zip lama: sisa penuh tanpa validator diresmikan buta, ber-validator wajib probe;
 *   salinan terbukti penuh selesai tanpa transport, rusak tidak disambung.
 * - Gerbang sumber: pemilik validator kuat hilang dari daftar = reset sink tertutup;
 *   validator lemah tidak pernah memblokir paralel/sumber berikutnya.
 *
 * Efek samping (note, begin, saveValidator, mutasi done/expected, discard catatan)
 * dan urutannya tetap milik pemanggil. [BuktiAkhir] cermin ResumeCheck.EndProof
 * (core tidak boleh mengimpor download); pemanggil memetakan lewat penerjemah yang
 * dikunci test.
 */
object CompletionProof {
    /** Cermin ResumeCheck.EndProof: vonis probe akhir/416. */
    enum class BuktiAkhir { LENGKAP, MASIH_ADA, MENYUSUT, BERUBAH, TAK_TERBUKTI, GALAT }

    enum class AksiEof { SELESAI, PUTUS, PROBE_AKHIR }

    /** EOF sekuensial: persis rencana selesai, di bawah rencana putus, tanpa rencana probe. */
    fun eofPlain(expected: Long, done: Long): AksiEof = when {
        expected > 0L && done == expected -> AksiEof.SELESAI
        expected > 0L -> AksiEof.PUTUS
        else -> AksiEof.PROBE_AKHIR
    }

    enum class AksiProbe { SELESAI, PUTUS_ADOPSI_TOTAL, FATAL_MENYUSUT, FATAL_BERUBAH, PUTUS_GALAT }

    /** Sesudah probe akhir EOF: lengkap/tak terbukti selesai (expected=done di pemanggil). */
    fun sesudahProbe(bukti: BuktiAkhir): AksiProbe = when (bukti) {
        BuktiAkhir.LENGKAP, BuktiAkhir.TAK_TERBUKTI -> AksiProbe.SELESAI
        BuktiAkhir.MASIH_ADA -> AksiProbe.PUTUS_ADOPSI_TOTAL
        BuktiAkhir.MENYUSUT -> AksiProbe.FATAL_MENYUSUT
        BuktiAkhir.BERUBAH -> AksiProbe.FATAL_BERUBAH
        BuktiAkhir.GALAT -> AksiProbe.PUTUS_GALAT
    }

    enum class Aksi416 { SELESAI, PUTUS, ULANG_NOL_BUANG_VALIDATOR, FATAL, FATAL_TAK_TERBUKTI }

    /**
     * Balasan 416 saat minta lanjut. Sisa persis seukuran rencana + tak terbukti tetap
     * diresmikan (validator beda sudah jadi BERUBAH di vonisnya); tak terbukti/galat
     * selain itu FATAL, beda dari probe akhir yang longgar.
     */
    fun sesudah416(bukti: BuktiAkhir, open: Boolean, expected: Long, done: Long): Aksi416 = when (bukti) {
        BuktiAkhir.LENGKAP -> Aksi416.SELESAI
        BuktiAkhir.MASIH_ADA -> Aksi416.PUTUS
        BuktiAkhir.MENYUSUT, BuktiAkhir.BERUBAH ->
            if (open) Aksi416.FATAL else Aksi416.ULANG_NOL_BUANG_VALIDATOR
        BuktiAkhir.TAK_TERBUKTI ->
            if (expected > 0L && done == expected) Aksi416.SELESAI else Aksi416.FATAL_TAK_TERBUKTI
        BuktiAkhir.GALAT -> Aksi416.FATAL_TAK_TERBUKTI
    }

    enum class JenisMasalah { VALIDATOR, RENTANG, SEGAR }

    enum class AksiMasalah { ULANG_NOL_BUANG_VALIDATOR, ULANG_NOL_SAJA, FATAL, BURUK_TANPA_RESET }

    /** Akibat masalah lanjutan; sink terbuka tidak bisa dipotong, tapi rentang tetap BURUK. */
    fun masalahResume(jenis: JenisMasalah, open: Boolean): AksiMasalah = when (jenis) {
        JenisMasalah.VALIDATOR -> if (open) AksiMasalah.FATAL else AksiMasalah.ULANG_NOL_BUANG_VALIDATOR
        JenisMasalah.RENTANG -> if (open) AksiMasalah.BURUK_TANPA_RESET else AksiMasalah.ULANG_NOL_SAJA
        JenisMasalah.SEGAR -> AksiMasalah.BURUK_TANPA_RESET
    }

    /** Paralel plain semua potongan tertulis: lengkap hanya bila byte berurutan mencapai ukuran. */
    fun paralelSelesai(done: Long, size: Long): Boolean = done >= size

    enum class AkhirHls { SAH, KOSONG, KELEBIHAN, DASH_TAK_COCOK }

    /** Gerbang akhir HLS/DASH, urutan persis lama: kosong, sisa melebihi playlist, total DASH. */
    fun akhirHls(cum: Long, done: Long, dashPlanned: Long): AkhirHls = when {
        cum == 0L || done == 0L -> AkhirHls.KOSONG
        done > cum -> AkhirHls.KELEBIHAN
        dashPlanned > 0L && cum != dashPlanned -> AkhirHls.DASH_TAK_COCOK
        else -> AkhirHls.SAH
    }

    enum class AkhirVtt { SAH, KOSONG, FATAL_PREFILLED, FATAL_TERBUKA }

    /** VTT gabungan di memori: prefix lama tidak pernah dipercaya, sink terbuka FATAL. */
    fun akhirVtt(mergedKosong: Boolean, prefilled: Boolean, done: Long, open: Boolean): AkhirVtt = when {
        mergedKosong -> AkhirVtt.KOSONG
        prefilled && done > 0L -> AkhirVtt.FATAL_PREFILLED
        done > 0L && open -> AkhirVtt.FATAL_TERBUKA
        else -> AkhirVtt.SAH
    }

    enum class BatasHls { VERIFIKASI, JATUH_LOOP, ULANG_NOL, FATAL_BUANG_CATATAN }

    /**
     * Resume persis di batas potongan (bukan potongan terakhir): ada CRC persis di batas
     * = verifikasi ulang potongan itu; tanpa CRC, baru saja dipotong ke batas ini jatuh
     * ke loop biasa (restart membuang bukti menyusut), sink tertutup ulang dari nol,
     * sink terbuka/prefilled FATAL + buang catatan supaya tidak nyangkut permanen.
     */
    fun batasHls(adaCrc: Boolean, open: Boolean, prefilled: Boolean, baruDipotong: Boolean): BatasHls = when {
        adaCrc -> BatasHls.VERIFIKASI
        !open && !prefilled && baruDipotong -> BatasHls.JATUH_LOOP
        !open && !prefilled -> BatasHls.ULANG_NOL
        else -> BatasHls.FATAL_BUANG_CATATAN
    }

    enum class SalinanZip { SAH, RUSAK, LANJUT }

    /** Salinan entry zip lama: terbukti penuh selesai tanpa transport, rusak tidak disambung. */
    fun salinanZip(broken: Boolean, streamDead: Boolean, open: Boolean, done: Long, size: Long): SalinanZip = when {
        !broken && !streamDead && open && done == size -> SalinanZip.SAH
        broken || (streamDead && done == size) -> SalinanZip.RUSAK
        else -> SalinanZip.LANJUT
    }

    /** Sisa lebih panjang dari rencana non-estimate: gagal terang, sisa dibiarkan. */
    fun sisaKepanjangan(open: Boolean, size: Long, done: Long, estimate: Boolean): Boolean =
        !open && size > 0L && done > size && !estimate

    /** Sisa persis penuh diresmikan buta hanya tanpa validator; ber-validator wajib probe. */
    fun sisaPenuhDiresmikan(open: Boolean, size: Long, done: Long, estimate: Boolean, adaValidator: Boolean): Boolean =
        !open && size > 0L && done == size && !estimate && !adaValidator

    /** Entry zip lama layak diprobe validator sebelum zip baru dibuka. */
    fun probeZipLayak(estimate: Boolean, broken: Boolean, done: Long, size: Long, truncated: Boolean): Boolean =
        !(estimate || broken || done <= 0L || size <= 0L || done > size || (truncated && done == size))

    /** Byte zip lama tanpa bukti validator satu versi: sisihkan, unduh ulang penuh. */
    fun salinZipTanpaBukti(done: Long, size: Long, terbukti: Boolean): Boolean =
        done > 0L && (size <= 0L || done > size || !terbukti)

    class GerbangSumber(val resetPemilikHilang: Boolean, val paralelBoleh: Boolean)

    /**
     * Gerbang validator sumber per attempt. Pemilik validator kuat hilang dari daftar
     * sumber + sink tertutup = reset dari nol (sesudah reset paralel boleh lagi);
     * paralel hanya sumber pertama, validator lemah tidak pernah memblokirnya.
     */
    fun gerbangSumber(
        done: Long, adaValidator: Boolean, lemah: Boolean, adaPemilik: Boolean,
        open: Boolean, adaSumber: Boolean, pemilikDiDaftar: Boolean, pertamaCocok: Boolean,
    ): GerbangSumber {
        val reset = !open && done > 0L && adaValidator && !lemah && adaPemilik && adaSumber && !pemilikDiDaftar
        val paralel = reset || done == 0L || !adaValidator || lemah || pertamaCocok
        return GerbangSumber(reset, paralel)
    }

    /** Sumber sekuensial boleh menyambung byte lama? Validator kuat milik sumber lain = lewati. */
    fun bolehSumber(done: Long, adaValidator: Boolean, lemah: Boolean, cocok: Boolean): Boolean =
        !(done > 0L && adaValidator && !lemah && !cocok)
}
