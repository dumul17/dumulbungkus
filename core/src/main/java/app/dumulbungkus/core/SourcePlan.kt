package app.dumulbungkus.core

/**
 * v0.36.672 (batch refactor 9): kebijakan attempt sumber satu pintu — urutan langkah dan
 * aksi sesudah tiap hasil, tanpa IO. Dulu keputusannya tersebar di ekor ZipDownloader.copyOne,
 * probeZipValidator, dan PlayProxy.openUpstream dengan perbedaan nyata yang dipertahankan:
 * - Unduh: HLS/DASH menang mutlak atas sumber plain (plain tidak pernah dicoba), paralel hanya
 *   sumber pertama dan gagalnya jatuh ke sekuensial dalam attempt yang sama (gratis), pindah
 *   sumber sekuensial hanya pada BURUK atau FATAL tanpa byte tertulis, refresh alamat hanya
 *   sesudah BURUK yang melihat kedaluwarsa (403/410) dan tidak makan jatah attempt.
 * - Probe validator zip lama: mesin refresh yang sama, tapi mode sekali-coba (streak error
 *   massal) mematikan refresh sekaligus.
 * - Putar (PlayProxy): lebih longgar — semua sumber gagal apa pun sebabnya boleh refresh
 *   sekali per request, tanpa cek kode kedaluwarsa dan tanpa jatah attempt.
 *
 * [Hasil] cermin Pump milik download (core tidak boleh mengimpor download); pemanggil memetakan.
 * Efek samping (resolve, pump, refresh share, tidur, promosi pemenang) tetap milik pemanggil,
 * termasuk urutannya. Retry internal transport (unit HLS, potongan paralel) tidak disentuh.
 */
object SourcePlan {
    enum class Hasil { SELESAI, BURUK, PUTUS, JEDA, FATAL }

    enum class Langkah { HLS, PARALEL_LALU_SEKUENSIAL, SEKUENSIAL }

    enum class Aksi { SELESAI, ULANG_GRATIS, BERHENTI, COBA_LAGI, JATUH_SEKUENSIAL, REFRESH }

    /**
     * Langkah attempt ini: ada sumber HLS/DASH = HLS saja (dinilai sebelum koneksi paralel
     * dihitung, jadi [koneksiParalel] boleh null di penilaian pertama); paralel hanya bila
     * koneksi > 1.
     */
    fun langkah(adaHls: Boolean, koneksiParalel: Int?): Langkah = when {
        adaHls -> Langkah.HLS
        (koneksiParalel ?: 1) > 1 -> Langkah.PARALEL_LALU_SEKUENSIAL
        else -> Langkah.SEKUENSIAL
    }

    /** Sesudah pump HLS/DASH: FATAL berhenti total, BURUK/PUTUS makan satu attempt. */
    fun sesudahHls(hasil: Hasil): Aksi = when (hasil) {
        Hasil.SELESAI -> Aksi.SELESAI
        Hasil.JEDA -> Aksi.ULANG_GRATIS
        Hasil.FATAL -> Aksi.BERHENTI
        Hasil.BURUK, Hasil.PUTUS -> Aksi.COBA_LAGI
    }

    /** Sesudah pump paralel: gagal apa pun jatuh ke sekuensial attempt yang sama, bukan attempt baru. */
    fun sesudahParalel(hasil: Hasil): Aksi = when (hasil) {
        Hasil.SELESAI -> Aksi.SELESAI
        Hasil.JEDA -> Aksi.ULANG_GRATIS
        else -> Aksi.JATUH_SEKUENSIAL
    }

    /**
     * Boleh pindah ke sumber sekuensial berikutnya? BURUK selalu; FATAL hanya kalau sumber ini
     * belum menulis byte (byte versi salah tidak boleh disambung sumber lain); PUTUS/JEDA/SELESAI
     * menghentikan iterasi sumber.
     */
    fun lanjutSumberBerikutnya(hasil: Hasil, byteTertulis: Boolean): Boolean =
        hasil == Hasil.BURUK || (hasil == Hasil.FATAL && !byteTertulis)

    /**
     * Sesudah semua sumber sekuensial: refresh alamat hanya pada BURUK yang melihat kedaluwarsa
     * dan masih boleh refresh; FATAL berhenti tanpa retry; selain itu makan satu attempt.
     */
    fun sesudahSekuensial(hasil: Hasil, sawExpiry: Boolean, bolehRefresh: Boolean): Aksi = when {
        hasil == Hasil.SELESAI -> Aksi.SELESAI
        hasil == Hasil.JEDA -> Aksi.ULANG_GRATIS
        hasil == Hasil.FATAL -> Aksi.BERHENTI
        hasil == Hasil.BURUK && sawExpiry && bolehRefresh -> Aksi.REFRESH
        else -> Aksi.COBA_LAGI
    }

    /** Probe validator boleh refresh? Mode sekali-coba mematikan refresh walau kedaluwarsa. */
    fun probeBolehRefresh(sekaliCoba: Boolean, code: Int, bolehRefresh: Boolean): Boolean =
        !sekaliCoba && bolehRefresh && FailureKind.ofHttp(code, FailureKind.Konteks.UNDUH) == FailureKind.Jenis.KEDALUWARSA

    /** Putar: ronde pertama semua sumber gagal boleh refresh sekali; ronde kedua menyerah (502). */
    fun putarBolehRefresh(ronde: Int): Boolean = ronde == 0
}
