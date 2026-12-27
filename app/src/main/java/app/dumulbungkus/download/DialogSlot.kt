package app.dumulbungkus.download


/**
 * v0.36.217 (Fase 3, murnikan ikatan layar [DownloadFlow], P7): satu-satunya pintu [DownloadFlow] ke dialog keputusan. Dulu alur
 * membaca dan menulis `vm.pendingDialog` / `vm.offerDialog` langsung (38 titik); sekarang lewat antarmuka ini, jadi alur tidak
 * perlu tahu bahwa isinya state Compose di [MainViewModel]. Produksinya [MainViewModel.dialogSlot] (menerusi `pendingDialog` dan
 * `offerDialog`, perilaku tak berubah); tes boleh memakai isi palsu.
 */
interface DialogSlot {
    /** Dialog yang sedang menunggu keputusan (null = tidak ada). Hanya dikosongkan jawaban dialog itu sendiri. */
    var current: PendingDialog?

    /**
     * Tampilkan [d] tanpa menimpa dialog yang sedang terbuka (ikut antre urut datang), persis `offerDialog` dulu.
     * v0.36.661: satu-satunya pintu dialog keputusan baru, sinkron maupun async.
     */
    fun offer(d: PendingDialog)
}
