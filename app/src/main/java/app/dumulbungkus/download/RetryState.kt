package app.dumulbungkus.download

import android.net.Uri

/**
 * v0.36.219 (Fase 3, murnikan ikatan layar [DownloadFlow], P8b: tema "coba ulang dan gabung zip"): pintu [DownloadFlow] ke lima
 * state serah-terima coba ulang/gabung zip. Dulu alur membaca dan menulis `vm.retryInfo`/`autoMerge`/`redoSource`/`redoName`/
 * `pendingName` langsung (27 titik); sekarang lewat antarmuka ini. Produksinya [MainViewModel.retryState] (menerusi ke properti
 * ViewModel yang sama, jadi selamat dari recreate Activity seperti dulu dan host tetap membaca `vm.retryInfo`/`vm.pendingName`
 * apa adanya); tes boleh memakai isi palsu.
 */
interface RetryState {
    /** Rencana coba ulang yang menunggu lokasi zip baru dipilih. */
    var retryInfo: RetryPlan?

    /** Nama usulan file zip di pemilih lokasi simpan (diisi sebelum pemilih dibuka). */
    var pendingName: String

    /** Unduh penuh ulang (zip sumber gabungan hilang): nama zip lama dari catatan; null = bukan alur ini. */
    var redoName: String?

    /** Zip lama yang hilang untuk alur itu; [redoName] hanya berlaku kalau rencana yang datang memang untuk zip ini. */
    var redoSource: Uri?

    /** v0.36.344: kartu gagal Unduh penuh ulang itu sendiri; dibuang saat unduhan penggantinya masuk antrean. */
    var redoPlan: RetryPlan?

    /** Zip gabungan di folder zip tersimpan: (Uri zip baru, nama akhir). Hanya berlaku untuk zip dengan Uri itu. */
    var autoMerge: Pair<Uri, String>?
}
