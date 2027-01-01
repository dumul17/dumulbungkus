package app.dumulbungkus.download

import android.net.Uri
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.DlSession

/**
 * Dialog yang sedang menunggu keputusan user. Disimpan di `MainViewModel` (bukan di Activity), jadi kalau layar dibuat
 * ulang (ganti tema gelap/terang, bahasa, dll.) dialognya muncul lagi dan tidak ada keputusan yang hilang diam-diam.
 * Dikosongkan begitu user memutuskan (tombol atau batal).
 */
sealed interface PendingDialog {
    /**
     * Zip lama sudah tercakup di zip gabungan: tawarkan menghapusnya. [label]: nama dan ukuran zip lama untuk teks
     * dialog (dihitung sekali saat dialog dibuat); null = UI lama, yang menghitungnya sendiri.
     */
    class OldZip(val old: Uri, val label: String? = null, val complete: Boolean = true) : PendingDialog

    /** Ruang kosong di lokasi pilihan kurang dari perkiraan kebutuhan. */
    class Space(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val needed: Long,
        val free: Long,
        val toFolder: Boolean = false, // [uri] adalah folder pilihan user, bukan zip kosong buatan pemilih lokasi
        val ctx: ResumeCtx? = null, // v0.35.50: bahan Lanjutkan (link catatan), dibawa sampai unduhan masuk antrean
        val retryDone: RetryPlan? = null, // v0.36.344: kartu Unduh penuh ulang yang dibuang saat masuk antrean
        val incognito: Boolean = false, // v0.36.653: Grab penyamaran, ditangkap sebelum dialog
    ) : PendingDialog

    /** Opsi "hanya Wi-Fi" aktif tapi sedang di data seluler. */
    class Wifi(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val toFolder: Boolean,
        val items: List<FailedFile>?,
        val ctx: ResumeCtx? = null,
        val convertMp4: Boolean = true,
        val clash: NameClash? = null, // v0.36.126: jawaban dialog Clash, dibawa sampai unduhan masuk antrean
        val retryDone: RetryPlan? = null, // v0.36.344: kartu Unduh penuh ulang yang dibuang saat masuk antrean
        val incognito: Boolean = false,
    ) : PendingDialog

    /**
     * v0.36.126: setelan "kalau nama file sudah ada" = Tanya, dan [count] file di folder tujuan bernama sama dengan yang akan
     * diunduh tapi ukurannya beda. [sample]: beberapa nama untuk ditunjukkan.
     */
    class Clash(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val items: List<FailedFile>?,
        val ctx: ResumeCtx? = null,
        val convertMp4: Boolean = true,
        val count: Int,
        val sample: List<String>,
        val incognito: Boolean = false,
    ) : PendingDialog

    /**
     * v0.36.807 (M3): [clashes] belum ada di subfolder [lane], tapi namanya dipakai file beda ukuran di folder utama.
     * Muncul untuk setelan Tanya dan Lewati.
     */
    class RootClash(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val items: List<FailedFile>?,
        val ctx: ResumeCtx?,
        val convertMp4: Boolean,
        val lane: String,
        val clashes: List<FailedFile>,
        val incognito: Boolean,
    ) : PendingDialog

    /** v0.36.24: unduhan ini memuat video HLS (.ts) yang akan diubah ke MP4 otomatis; beri tahu akibatnya sebelum jalan. */
    class Mp4(
        val uri: Uri,
        val info: ShareInfo,
        val retry: RetryPlan?,
        val toFolder: Boolean,
        val items: List<FailedFile>?,
        val ctx: ResumeCtx? = null,
        val incognito: Boolean = false,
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
    class ResumeChoice(
        val old: Uri,
        val session: DlSession,
        val mineCount: Int,
        val bothCount: Int?,
        /** v0.36.655: centangan saat dialog dibuat (link+info+penyamaran beku), bukan Cek Beranda saat dialog dijawab. */
        val ctx: ResumeCtx? = null,
    ) : PendingDialog

    /** Layar Compose: Lanjutkan dari catatan zip, tapi zip-nya tidak ditemukan atau izinnya hilang. */
    class ResumeGone(val session: DlSession) : PendingDialog

    /**
     * Layar Compose: ringkasan sebelum Lanjutkan dari catatan folder. [folderName] null = folder tidak bisa dipakai
     * (dihapus, dipindah, izin hilang). [done] dari [total] file sudah utuh di folder; [remaining] byte yang akan diunduh.
     */
    class ResumeFolder(
        val old: Uri,
        val session: DlSession,
        val folderName: String?,
        val total: Int,
        val done: Int,
        val remaining: Long,
        val ctx: ResumeCtx? = null, // v0.35.50: null = dari alur lama lewat centangan Beranda
    ) : PendingDialog

    /**
     * Konfirmasi Batal unduhan yang sedang berjalan (v0.35.26): simpan progres, hapus, atau kembali. [itemId]: item yang
     * dimaksud, supaya Batal tidak mengenai item lain kalau item itu keburu selesai selagi dialog terbuka.
     */
    class CancelActive(val itemId: Long, val toFolder: Boolean, val label: String) : PendingDialog

    /** Setelan struktur folder sekarang beda dari zip lama. */
    class Structure(
        val old: Uri,
        val current: List<FailedFile>,
        val other: List<FailedFile>,
        val keep: Boolean,
        val ctx: ResumeCtx? = null,
    ) : PendingDialog
}
