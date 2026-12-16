package app.dumulbungkus.download

import app.dumulbungkus.ui.PrepareUi

/**
 * v0.36.218 (Fase 3, murnikan ikatan layar [DownloadFlow], P8a: tema "persiapan unduhan"): pintu [DownloadFlow] ke kartu
 * "Menyiapkan unduhan". Dulu alur memanggil `vm.beginPrepare`/`stagePrepare`/`endPrepare` dan membaca `vm.preparing` langsung
 * (17 titik); sekarang lewat antarmuka ini. Produksinya [MainViewModel.prepareSlot] (hanya meneruskan, urutan id dan aturan
 * "hanya kalau kartu masih milik id itu" tetap di ViewModel); tes boleh memakai isi palsu.
 */
interface PrepareSlot {
    /** Persiapan yang sedang berjalan (kartu di Antrean); null = tidak ada. */
    val current: PrepareUi?

    /** Mulai persiapan; hasilnya id untuk [stage] dan [end]. Panggil dari thread utama. */
    fun begin(label: String, stage: Int, job: kotlinx.coroutines.Job?): Long

    /** Ganti tahap kartu, hanya kalau kartunya masih milik [id]. */
    fun stage(id: Long, stage: Int)

    /** Tutup kartu, hanya kalau masih milik [id] (persiapan yang lebih baru tidak ikut tertutup). */
    fun end(id: Long)
}
