package app.dumulbungkus.download

import android.net.Uri
import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.storage.ResumeRequest
import app.dumulbungkus.ui.PendingDialog
import app.dumulbungkus.ui.ResumeCtx
import app.dumulbungkus.ui.ResumeUi

/**
 * v0.36.220 (Fase 3, murnikan ikatan layar [DownloadFlow], P8c: tema "Lanjutkan"): pintu [DownloadFlow] ke state dan pekerjaan
 * Lanjutkan dari catatan. Dulu alur membaca/menulis sembilan properti `vm.*` dan memanggil `vm.startResumeJob`/`cancelResumeJob`
 * langsung (36 titik); sekarang lewat antarmuka ini. Nama anggotanya sengaja sama dengan di [MainViewModel] supaya produksinya
 * ([MainViewModel.resumeState]) cuma meneruskan: state tetap hidup di ViewModel (selamat dari recreate), `resumeUi`/`reselect`
 * tetap state Compose, dan `resumeJob` (penampung `Job`) tetap privat di ViewModel. Tes boleh memakai isi palsu.
 */
interface ResumeState {
    /** Bahan Lanjutkan (link, judul, file catatan) dari panel proses; dipakai sekali oleh startZip/startFolder. */
    var resumeCtx: ResumeCtx?

    /** Panel proses Lanjutkan (lepas dari Cek Beranda); null = tidak ada yang sedang diperiksa. */
    var resumeUi: ResumeUi?

    /** Zip lama yang dipilih untuk dilanjutkan dan menunggu hasil Cek link-nya. */
    var pendingResume: ResumeRequest?

    /** Pilih ulang yang menunggu Cek link-nya di Beranda. */
    var pendingReselect: ResumeRequest?

    /** Dialog ringkasan Lanjutkan folder yang muncul lagi kalau pemilih folder ditutup (Back); dipakai sekali. */
    var resumeBack: PendingDialog.ResumeFolder?

    /** Lanjutkan catatan folder lewat "Pilih ulang": user mengubah centangan di Beranda lalu Download memakai folder catatan ini. */
    var reselect: ResumeRequest?

    /** Folder tujuan unduhan yang dilanjutkan dari catatan (mode folder); dipakai sekali oleh pemilih lokasi. */
    var resumeFolder: Uri?

    /** Nama folder untuk spanduk "Pilih ulang". */
    var reselectFolder: String

    /** Satu kali: pemilih lokasi berikutnya langsung pemilih folder. */
    var forcePickFolder: Boolean

    /** Mulai periksa catatan [req]; [known] = hasil Cek yang sudah ada untuk link yang sama (dipakai langsung). */
    fun startResumeJob(req: ResumeRequest, known: ShareInfo?)

    /** Batalkan pemeriksaan Lanjutkan yang berjalan dan kosongkan panelnya. */
    fun cancelResumeJob()
}
