package app.dumulbungkus.download

/**
 * v0.36.213 (Fase 3, murnikan ikatan Android [DownloadFlow], P3): keputusan "unduhan ini sudah jalan atau antre" milik
 * `DownloadFlow.inQueue` / `covers` / `zipDuplicateOf`, dipisah dari Android. Badan dan urutan evaluasinya pindah verbatim;
 * tidak ada aturan yang berubah. Toast dan pembacaan antrean ([DownloadHub.inFlight]) tetap di [DownloadFlow].
 *
 * Pesanan antrean masuk lewat [Flight] (tampilan ringkas satu [PendingDownload]) supaya tes tidak butuh `Uri` Android;
 * [uri]/[mergeSource] sengaja `Any` dan dibandingkan dengan `==` persis seperti `Uri` aslinya. Kemiripan link diputuskan
 * [sameLink] yang disuntik ([Sessions.sameLink] di produksi).
 */
internal object QueueDedup {
    /**
     * Tampilan satu pesanan aktif/menunggu. [paths] lambda (bukan himpunan) karena aslinya baru dihitung kalau link dan
     * struktur folder sudah cocok; himpunannya mahal untuk share besar.
     */
    class Flight(
        val toFolder: Boolean,
        val uri: Any,
        val mergeSource: Any?,
        val link: String,
        val keepFolders: Boolean,
        val paths: () -> Set<String>,
    )

    /**
     * Pesanan [p] sudah mencakup unduhan baru: link sama, struktur folder sama (kalau [keep] diberikan; struktur beda =
     * nama file beda, bukan duplikat, v0.35.23) dan semua file baru ([paths], kalau diberikan) ada di pesanan itu.
     */
    fun covers(p: Flight, sameLink: (String, String) -> Boolean, link: String, keep: Boolean?, paths: Set<String>?): Boolean =
        sameLink(p.link, link) &&
            (keep == null || p.keepFolders == keep) &&
            (paths == null || p.paths().containsAll(paths))

    /**
     * Apakah unduhan yang sama sudah berjalan atau menunggu di antrean (v0.35.15)? Mode folder: folder yang sama, link
     * yang sama, dan (kalau [paths] diberikan) semua file baru sudah tercakup di sana. Mode zip: zip itu sendiri sedang
     * ditulis, atau dipakai sebagai zip lama yang digabung, oleh item aktif atau yang menunggu ([link]/[paths]/[keep] tidak dipakai).
     */
    fun <T> inQueue(
        inFlight: List<T>,
        view: (T) -> Flight,
        sameLink: (String, String) -> Boolean,
        uri: Any,
        link: String,
        folder: Boolean,
        paths: Set<String>? = null,
        keep: Boolean? = null,
    ): Boolean =
        inFlight.any { item ->
            val p = view(item)
            if (folder) {
                p.toFolder && p.uri == uri && covers(p, sameLink, link, keep, paths)
            } else {
                !p.toFolder && (p.uri == uri || p.mergeSource == uri)
            }
        }

    /**
     * Item zip yang aktif atau menunggu dan sudah mencakup unduhan ini (v0.35.35): link sama, struktur folder sama
     * (kalau [keep] diberikan) dan semua [paths] ada di item itu. Kuncinya link + himpunan file, BUKAN alamat zip:
     * dua catatan untuk unduhan yang sama punya zip beda alamat tapi tetap satu unduhan. File beda dengan link sama
     * bukan duplikat. [paths] kosong tidak pernah dianggap duplikat (tidak ada yang bisa dibandingkan).
     * Yang dikembalikan item pertama yang cocok menurut urutan [inFlight] (yang berjalan dulu, lalu yang menunggu).
     */
    fun <T> zipDuplicateOf(
        inFlight: List<T>,
        view: (T) -> Flight,
        sameLink: (String, String) -> Boolean,
        link: String,
        paths: Set<String>,
        keep: Boolean?,
    ): T? {
        if (paths.isEmpty()) return null
        return inFlight.firstOrNull { item ->
            val p = view(item)
            !p.toFolder && covers(p, sameLink, link, keep, paths)
        }
    }
}
