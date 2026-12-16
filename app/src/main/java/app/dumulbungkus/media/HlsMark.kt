package app.dumulbungkus.media

import app.dumulbungkus.extract.RemoteFile

/**
 * Penanda "ini playlist HLS" pada alamat file: fragment `#hls` (tidak pernah sampai ke server, dibuang [HlsLoader.load] dan
 * [SniffHeaders.keyOf], jadi kunci link dan header titipan tidak berubah). Dipasang [DirectExtractor] di [RemoteFile.dlink], dibaca
 * [DirectExtractor.resolveDownload] untuk memilih [DownloadSource.hls]. Link yang disimpan di riwayat boleh memuatnya.
 */
object HlsMark {
    private const val TAG = "hls"

    fun mark(url: String): String = url.substringBefore('#') + "#" + TAG

    fun isMarked(url: String): Boolean = url.substringAfter('#', "") == TAG

    fun plain(url: String): String = url.substringBefore('#')

    /**
     * Pilihan awal di Beranda kalau hasil Cek berupa beberapa kualitas dari satu video (semua berpenanda): hanya yang pertama
     * (terbaik, daftarnya terurut dari yang terbaik). Null = bukan kasus itu, pakai aturan biasa (semua tercentang).
     */
    fun preselect(files: List<RemoteFile>): Set<String>? =
        if (files.size > 1 && files.all { it.kind == MediaKind.HLS }) setOf(files.first().path) else null
}
