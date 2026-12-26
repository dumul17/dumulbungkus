package app.dumulbungkus.download

// v0.36.197 (Fase 3b-2): seam engine unduhan. [Entry] (status satu file), [Ctx] (konteks bersama) dan [Pump] (hasil satu
// percobaan) dulu `private` di dalam ZipDownloader; dinaikkan jadi `internal` top-level, isi verbatim, supaya transport
// yang nanti dipisah bisa memakainya tanpa ikut membawa seluruh ZipDownloader. Tidak ada perubahan isi atau perilaku.
// Catatan nama: `Entry` datar di package ini berdampingan dengan nested Entry milik FolderLedger/AdRules/BrowserStore/dll
// (nested menang di dalam objeknya, jadi aman); ganti nama jadi langkah terpisah kalau mau.

/** Status satu file yang sedang ditulis ke zip. */
internal class Entry(val name: String, size: Long) {
    var open = false

    /** v0.36.580 r3: [done] byte pertama disalin dari zip lama sebelum sesi ini (bukan ditulis sesi ini), jadi belum terverifikasi sesi ini. */
    var prefilled = false
    /** v0.36.640: identitas playlist HLS/DASH yang byte-nya sudah tertulis di sesi terbuka ini. */
    var hlsIdentity: String? = null
    /** v0.36.640 r2: identitas longgar token-path dari playlist yang sama; retry CDN bertoken boleh memindahkan catatan. */
    var hlsTokenIdentity: String? = null

    /**
     * CRC ekor potongan HLS yang sudah tertulis di sink terbuka sesi ini (klaster 1 sweep v646).
     * Prefix CRC persisten sengaja tidak maju sebelum EOF saat deklarasi tidak membuktikan versi
     * yang sama (645), jadi retry/jeda dalam sesi yang sama dulu hanya memverifikasi sampai
     * catatan lama dan ekor tertulis sesudahnya bisa tersambung ke versi lain yang menyusut/
     * beda isi lalu COMPLETE bergeser. Catatan ini hanya di memori [Entry]: tidak pernah
     * dipersistenkan, jadi sesi berikutnya tetap memotong ekor tak terverifikasi lewat
     * verifiedDone dan bisa pulih ke versi lama, bukan teracuni CRC ekor versi lain.
     */
    var hlsTail: HlsTail? = null
    var done = 0L
    var expected = size
    var complete = false
    var lastError = "" // alasan gagal percobaan terakhir, untuk diagnosa
    /** v0.36.587 (M11): validator kuat/tanggal versi byte yang sudah tertulis, dan tag sumbernya. */
    var validator: String? = null
    var validatorSource: String? = null
    var sawExpiry = false // v0.36.125: percobaan terakhir dijawab 403/410 (alamat unduh mungkin kedaluwarsa)
    var refetchBlocked = false // v0.36.150: pembacaan ulang share tidak terjadi hanya karena jeda belum lewat atau bacanya gagal (bukan "tidak ada alamat baru")
    var emitAt = 0L // v0.36.7: kapan progres terakhir dikirim (HLS membatasi 5x per detik)

    /** v0.36.24: hanya untuk tampilan. Byte yang sudah sampai dari jaringan tapi belum tertulis berurutan (unduhan paralel). [done] tidak pernah memuatnya. */
    @Volatile
    var ahead = 0L
}

/** CRC32 [len] byte pertama potongan HLS ke-[index] yang sudah tertulis di sink terbuka sesi ini; lihat [Entry.hlsTail]. */
internal class HlsTail(val index: Int, val len: Long, val crc: Long)

/** Konteks bersama selama satu file diunduh (supaya parameter fungsi tidak kepanjangan). */
internal class Ctx(
    val sink: EntrySink,
    val buf: ByteArray,
    val index: Int,
    val total: Int,
    val completedBefore: Long,
    val overallTotal: Long,
    val onProgress: (ZipProgress) -> Unit,
    val allowed: () -> Boolean,
    /** v0.36.208: meresmikan file utuh sambil melapor file finalnya; hanya jalur folder mengisinya ([FolderTarget.completeFile]), zip dan gabung menjalankan [EntrySink.complete] tanpa laporan. */
    val complete: () -> CompletedFile? = { sink.complete(); null },
    /** v0.36.207: pekerjaan sesudah file utuh; hanya [ZipDownloader.downloadToFolder] mengisinya (parameter `afterComplete`, v0.36.210), zip dan gabung tidak berbuat apa-apa. Sebelum [check] supaya trailing lambda konstruksi lama tetap mengikat [check]. */
    val afterComplete: (CompletedFile?, (Int) -> Unit, () -> Boolean) -> Unit = { _, _, _ -> },
    val check: () -> Unit,
)

/** FATAL (v0.36.7, HLS): gagal dan tidak ada gunanya diulang (DRM, siaran langsung, sisa .part tidak cocok). */
internal enum class Pump { COMPLETE, BAD, INTERRUPTED, PAUSED, FATAL }
