package app.dumulbungkus

import android.net.Uri

/**
 * Dialog yang sedang menunggu keputusan user. Disimpan di [MainViewModel] (bukan di Activity), jadi kalau layar dibuat
 * ulang (ganti tema gelap/terang, bahasa, dll.) dialognya muncul lagi dan tidak ada keputusan yang hilang diam-diam.
 * Dikosongkan begitu user memutuskan (tombol atau batal).
 */
sealed interface PendingDialog {
    /**
     * Zip lama sudah tercakup di zip gabungan: tawarkan menghapusnya. [label]: nama dan ukuran zip lama untuk teks
     * dialog (dihitung sekali saat dialog dibuat); null = UI lama, yang menghitungnya sendiri.
     */
    class OldZip(val old: Uri, val label: String? = null) : PendingDialog

    /** Ruang kosong di lokasi pilihan kurang dari perkiraan kebutuhan. */
    class Space(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val needed: Long,
        val free: Long,
        val toFolder: Boolean = false, // [uri] adalah folder pilihan user, bukan zip kosong buatan pemilih lokasi
    ) : PendingDialog

    /** Opsi "hanya Wi-Fi" aktif tapi sedang di data seluler. */
    class Wifi(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val toFolder: Boolean,
        val items: List<FailedFile>?,
    ) : PendingDialog

    /** Layar Compose: penjelasan Lanjutkan dari zip lama, sebelum pemilih zip dibuka. */
    object ResumeIntro : PendingDialog

    /** Layar Compose: zip yang dipilih tidak punya catatan unduhan dan belum ada file yang dicentang. */
    object UnknownZip : PendingDialog

    /** Layar Compose: zip dikenali lewat catatan dan belum ada centangan; konfirmasi lanjut otomatis. */
    class ResumeKnown(val old: Uri, val session: DlSession) : PendingDialog

    /**
     * Layar Compose: zip dikenali dan sudah ada centangan, jadi user memilih daftar lama, centangannya, atau gabungan.
     * [bothCount] null = gabungan tidak ditawarkan (link catatan beda dengan hasil Cek sekarang).
     */
    class ResumeChoice(val old: Uri, val session: DlSession, val mineCount: Int, val bothCount: Int?) : PendingDialog

    /** Setelan struktur folder sekarang beda dari zip lama. */
    class Structure(val old: Uri, val current: List<FailedFile>, val other: List<FailedFile>, val keep: Boolean) : PendingDialog
}
