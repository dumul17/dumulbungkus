package app.dumulbungkus.download

import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.flow.StateFlow

/**
 * v0.36.221 (Fase 3, murnikan ikatan layar [DownloadFlow], P8d: tema "Cek/link"): pintu [DownloadFlow] ke hasil Cek link di
 * Beranda (info, pohon centangan, link terakhir, kolom link, tawaran clipboard). Dulu alur membaca/menulis `vm.check`/`tree`/
 * `currentLink`/`selectedInfo()`/`unionCount()`/`selectOnly()`/`clipOffer`/`linkText`/`rescan()` langsung (37 titik); sekarang
 * lewat antarmuka ini. Nama anggotanya sengaja sama dengan di [MainViewModel] supaya produksinya ([MainViewModel.checkState])
 * cuma meneruskan: hasil Cek, centangan, dan aturan Cek (tolak kalau masih memuat, kosongkan tree) tetap hidup di ViewModel
 * (selamat dari recreate). Tes boleh memakai isi palsu.
 */
interface CheckState {
    /** Hasil Cek link di Beranda (memuat/gagal/info). */
    val check: StateFlow<CheckUi>

    /** Jumlah file yang dicentang di pohon hasil Cek. */
    val selectedCount: Int

    /** Link dari Cek terakhir. */
    val currentLink: String

    /** Cek terakhir berasal dari Grab tab penyamaran: unduhan segarnya tidak dicatat permanen. */
    val incognito: Boolean

    /** Link dari clipboard yang ditawarkan ke user; null = tidak ada tawaran. */
    var clipOffer: String?

    /** Isi kolom link di Beranda. */
    var linkText: String

    /** Info yang hanya berisi file terpilih; null kalau tidak ada yang dipilih. */
    fun selectedInfo(): ShareInfo?

    /** Jumlah file kalau centangan sekarang digabung dengan [paths] (yang ada di hasil Cek). */
    fun unionCount(paths: Collection<String>): Int

    /** Centang hanya file di [paths] yang ada di hasil Cek ([add]: tambahkan ke centangan sekarang). @return jumlah yang cocok. */
    fun selectOnly(paths: Collection<String>, add: Boolean = false): Int

    /** Mulai Cek link [url] (diabaikan kalau Cek lain masih memuat). */
    fun check(url: String)

    /** Hitung ulang status file di folder tujuan untuk hasil Cek sekarang. */
    fun rescan()
}
