package app.dumulbungkus

/**
 * v0.36.125: aturan murni untuk "perbarui alamat unduh di tengah unduhan". Alamat unduh bertanda tangan (TeraBox dlink)
 * kedaluwarsa kalau unduhan memakan waktu lama: server menjawab 403 atau 410 pada permintaan berikutnya. Pengunduh lalu
 * membaca ulang daftar file dari link share ([Extractor.refreshFiles]) dan lanjut dari byte terakhir dengan alamat baru,
 * tanpa menghabiskan jatah percobaan file itu.
 */
object LinkRefresh {
    /** Paling banyak berapa kali satu file memperbarui alamatnya. Lewat dari ini = gagal seperti biasa (bukan kedaluwarsa, tapi ditolak). */
    const val MAX_PER_FILE = 2

    /** Jarak minimal antar dua pembacaan ulang daftar share (daftar seluruh share bisa ratusan file: jangan dibaca tiap file). */
    const val MIN_GAP_MS = 15_000L

    /** Alamat hasil pembacaan ulang dipakai file-file berikutnya selama ini; sesudahnya dianggap basi juga. */
    const val CACHE_TTL_MS = 20L * 60_000L

    /** Balasan yang berarti "alamat ini sudah tidak berlaku" (bukan 401/429/5xx: itu urusan percobaan ulang biasa). */
    fun isExpiry(code: Int): Boolean = code == 403 || code == 410

    /** Boleh membaca ulang daftar share sekarang? [lastAt] = kapan terakhir dibaca (0 = belum pernah). */
    fun mayRefetch(now: Long, lastAt: Long): Boolean = lastAt == 0L || now - lastAt >= MIN_GAP_MS

    /** Boleh memperbarui lagi untuk file yang sudah [done] kali memperbarui? */
    fun mayRefresh(done: Int): Boolean = done < MAX_PER_FILE

    /** File yang sama di [fresh]: lewat fsid kalau dua-duanya punya, kalau tidak lewat path. Null = tidak ketemu. */
    fun find(fresh: List<RemoteFile>, old: RemoteFile): RemoteFile? {
        if (old.fsid.isNotEmpty()) fresh.firstOrNull { it.fsid == old.fsid }?.let { return it }
        return fresh.firstOrNull { it.path == old.path }
    }

    /** Hanya alamat yang benar-benar berbeda yang berguna: alamat sama = server menolak, bukan kedaluwarsa. */
    fun usable(old: RemoteFile, candidate: RemoteFile?): RemoteFile? =
        candidate?.takeIf { it.dlink.isNotEmpty() && it.dlink != old.dlink }
}
