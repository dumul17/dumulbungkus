package app.dumulbungkus

import app.dumulbungkus.media.DashMark

/**
 * v0.36.205: jenis media sebuah [RemoteFile], diturunkan dari penanda di alamatnya ([HlsMark] `#hls`, [DashMark] `#dash=`).
 * Penanda di string tetap ada (riwayat dan catatan Lanjutkan menyimpan alamat berpenanda); yang berubah: engine, ledger, dan
 * alur unduh tidak lagi mem-parse string itu sendiri-sendiri, mereka membaca [RemoteFile.kind].
 */
enum class MediaKind {
    PLAIN,
    HLS,
    DASH,
    ;

    /** HLS/DASH: ukurannya perkiraan (diukur dari isi playlist/trek), bukan ukuran file di server. */
    val sizeIsEstimate: Boolean get() = this != PLAIN

    companion object {
        /** DASH diperiksa dulu; kedua penanda saling lepas ([HlsMark] persis `#hls`, [DashMark] berawalan `#dash=`). */
        fun of(dlink: String): MediaKind = when {
            DashMark.isMarked(dlink) -> DASH
            HlsMark.isMarked(dlink) -> HLS
            else -> PLAIN
        }
    }
}
