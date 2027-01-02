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
        /** v0.36.563 (H6): nama tujuan di folder (path relatif); lambda karena baru dihitung kalau foldernya sama. */
        val targets: () -> Set<String> = { emptySet() },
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
     * v0.36.563 (H6): pesanan folder lain di folder yang sama sudah menulis nama tujuan yang sama ([targets]),
     * apa pun link-nya. Dua unduhan beda link ber-nama akhir sama di folder sama dulu jalan di lane berbeda dan
     * menulis `.part` yang sama; yang kedua bahkan menyisihkan `.part` pertama. Nama dibandingkan sebagai path
     * relatif tanpa membedakan huruf besar-kecil, jadi file sama nama di subfolder berbeda tidak ikut tertolak.
     * [targets] kosong tidak pernah bentrok (tidak ada yang bisa dibandingkan).
     */
    fun <T> targetClash(inFlight: List<T>, view: (T) -> Flight, uri: Any, targets: Set<String>): Boolean {
        if (targets.isEmpty()) return false
        // penyimpanan bersama Android tidak membedakan huruf besar-kecil: "Video.mp4" dan "video.mp4" berkas yang sama
        val want = targets.mapTo(HashSet()) { it.lowercase() }
        return inFlight.any { item ->
            val p = view(item)
            p.toFolder && p.uri == uri && p.targets().any { it.lowercase() in want }
        }
    }

    /**
     * v0.36.575 (M13): kunci folder fisik dari alamat tree SAF. Folder yang sama bisa tiba lewat
     * representasi URI berbeda (`.../tree/primary%3ADownload` lawan `.../tree/primary%3ADownload/document/...`),
     * dan membandingkan Uri persis membuat kunci target lolos padahal foldernya satu. Yang dibandingkan
     * otoritas penyedia + id dokumen tree-nya; bukan alamat tree = [fallback] apa adanya.
     */
    fun treeKey(authority: String?, segments: List<String>, fallback: String): String {
        val i = segments.indexOf("tree")
        val doc = if (i >= 0) segments.getOrNull(i + 1) else null
        if (doc.isNullOrEmpty()) return fallback
        // v0.36.586 (M13): alias folder fisik yang sama harus satu kunci. Penyimpanan
        // eksternal tidak membedakan huruf besar-kecil, `home:` adalah Documents di
        // penyimpanan utama, dan `raw:/storage/...` menunjuk folder yang sama dengan
        // bentuk `<volume>:<relatif>`. Tanpa kanonik ini kunci target bisa lolos dan
        // dua unduhan menulis .part yang sama lewat representasi berbeda.
        if (authority == "com.android.externalstorage.documents") {
            val colon = doc.indexOf(':')
            if (colon > 0) {
                val volume = doc.substring(0, colon)
                val rel = doc.substring(colon + 1).trim('/')
                val canonical = when {
                    volume.equals("home", ignoreCase = true) ->
                        "primary:documents" + if (rel.isEmpty()) "" else "/$rel"
                    volume.equals("raw", ignoreCase = true) && rel.startsWith("storage/") -> {
                        val rest = rel.removePrefix("storage/")
                        val vol = rest.substringBefore('/')
                        val tail = rest.substringAfter('/', "")
                        val v = if (vol.equals("emulated", ignoreCase = true)) {
                            // raw:/storage/emulated/0/<rel> == primary:<rel>
                            val afterUser = tail.substringAfter('/', "")
                            return treeKey(authority, listOf("tree", "primary:$afterUser"), fallback)
                        } else vol
                        "$v" + if (tail.isEmpty()) "" else ":$tail"
                    }
                    else -> "$volume:$rel"
                }
                return "$authority/${canonical.lowercase()}"
            }
        }
        return "${authority.orEmpty()}/$doc"
    }

    /**
     * v0.36.818: pesanan zip lain (jalur mana pun) sudah menulis zip ini atau memakainya sebagai zip lama.
     * Dua penulis ke satu zip (`openOutputStream "wt"`) saling merusak. [uri]/[mergeSource] = kunci dari [docKey].
     */
    fun <T> zipClash(inFlight: List<T>, view: (T) -> Flight, uri: Any, mergeSource: Any?): Boolean {
        val mine = setOfNotNull(uri, mergeSource)
        return inFlight.any { item ->
            val p = view(item)
            !p.toFolder && (p.uri in mine || p.mergeSource?.let { it in mine } == true)
        }
    }

    /** v0.36.818: kunci berkas fisik; URI dokumen tunggal dan URI di bawah tree untuk berkas sama jadi satu kunci. */
    fun docKey(authority: String?, segments: List<String>, fallback: String): String {
        val i = segments.lastIndexOf("document")
        val doc = if (i >= 0) segments.getOrNull(i + 1) else null
        if (doc.isNullOrEmpty()) return fallback
        return treeKey(authority, listOf("tree", doc), fallback)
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
