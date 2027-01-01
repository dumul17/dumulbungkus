package app.dumulbungkus.download

import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Sessions

/**
 * Satu-satunya tempat yang memutuskan zip lama mana di folder zip tersimpan yang dipakai ulang untuk sebuah Download
 * (v0.35.25). Dipakai [DownloadFlow] (menyiapkan zip) dan [ShareScan] (chip Utuh / Belum lengkap),
 * jadi chip selalu menilai zip yang sama dengan yang nanti dipakai Download.
 *
 * Aturan: kandidat = zip bernama [name] atau "x (n).zip" (hasil zip terpisah sebelumnya), diurutkan nama asli dulu lalu
 * nomor naik. Catatan unduhannya harus link yang sama dan berkas benar-benar zip. Dipakai ulang hanya kalau struktur
 * foldernya juga sama dengan setelan sekarang; struktur beda berarti nama entry beda, jadi dipisah (v0.35.20).
 */
object ZipTargets {

    /**
     * [candidates]: semua zip bernama sesuai; [linked]: yang catatannya link sama dan [isZip]; [usable]: yang pertama
     * dari [linked] dengan struktur folder sama; null kalau tidak ada.
     */
    class Match(val candidates: List<DocumentFile>, val linked: List<DocumentFile>, val usable: DocumentFile?) {
        /** Ada zip lama untuk link ini, tapi semuanya berstruktur beda dari setelan sekarang. */
        val structureDiffers: Boolean get() = usable == null && linked.isNotEmpty()
    }

    /** v0.36.790: subfolder [lane] di folder zip [root] kalau sudah ada (tidak membuat); lane null = [root]. */
    fun laneDir(root: DocumentFile, lane: String?): DocumentFile? {
        if (lane == null) return root
        // v0.36.803 (M2): aturan beda huruf milik NamaPenyimpanan, sama dengan penulis folder
        return root.findFile(lane)?.takeIf { it.isDirectory }
            ?: NamaPenyimpanan(root.uri.authority).cariFolder(root.listFiles().associateBy { it.name.orEmpty() }, lane) { it.isDirectory }
    }

    /** Seperti [laneDir] tapi dibuat kalau belum ada. Null = tidak bisa dibuat (mis. ada berkas bernama sama). */
    fun ensureLaneDir(ctx: android.content.Context, root: DocumentFile, lane: String?): DocumentFile? {
        laneDir(root, lane)?.let { return it }
        val made = root.createDirectory(lane ?: return root) ?: return null
        if (made.name.equals(lane, ignoreCase = true)) {
            SafFinal.publish(ctx, made.uri, root.uri, made.name, null, null)
            return made
        }
        if (SafFinal.namaAnak(ctx, made.uri)?.isEmpty() == true && runCatching { made.delete() }.getOrDefault(false)) {
            SafFinal.removed(ctx, made.uri, root.uri, made.name)
        }
        return null
    }

    /** [usable] ada di folder [home]; keduanya null kalau tidak ada zip lama yang boleh dipakai ulang. */
    class LaneMatch(val usable: DocumentFile?, val home: DocumentFile?, val structureDiffers: Boolean)

    /** [match] di subfolder [lane] dulu, lalu di [root] (zip versi lama, tidak digeser). */
    fun matchLane(
        root: DocumentFile,
        lane: String?,
        name: String,
        sessions: List<DlSession>,
        link: String,
        keep: Boolean,
        isZip: (DocumentFile) -> Boolean,
    ): LaneMatch {
        val tempat = if (lane == null) listOf(root) else listOfNotNull(laneDir(root, lane), root)
        var beda = false
        for (d in tempat) {
            val m = match(d, name, sessions, link, keep, isZip)
            if (m.usable != null) return LaneMatch(m.usable, d, false)
            beda = beda || m.structureDiffers
        }
        return LaneMatch(null, null, beda)
    }

    fun candidates(dir: DocumentFile, name: String): List<DocumentFile> =
        urutKandidat(dir.listFiles().filter { it.isFile }, name) { it.name }

    /**
     * v0.36.739: "x.zip" dan "x (n).zip" dikenali tanpa membedakan huruf. Urutan: nomor naik (nama asli = 0), pada nomor
     * yang sama yang hurufnya persis dulu. Longgar di semua penyedia aman di sini: kandidat baru dipakai ulang kalau
     * catatan unduhan menunjuk uri-nya dengan link yang sama ([match]); selain itu hanya membuat nama baru dinomori.
     */
    internal fun <T> urutKandidat(items: List<T>, name: String, namaDari: (T) -> String?): List<T> {
        val stem = name.removeSuffix(".zip")
        val numbered = Regex("^" + Regex.escape(stem) + " \\((\\d+)\\)\\.zip$", RegexOption.IGNORE_CASE)
        fun nomor(n: String): Int? =
            if (n.equals(name, ignoreCase = true)) 0
            else numbered.find(n)?.let { it.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE }
        return items.mapNotNull { item ->
            val n = namaDari(item).orEmpty()
            nomor(n)?.let { Triple(item, it, if (n.startsWith(stem)) 0 else 1) }
        }.sortedWith(compareBy({ it.second }, { it.third })).map { it.first }
    }

    /** [sessions]: catatan zip (bukan folder). [isZip]: berkas itu zip yang terbaca (urusan pemanggil, beda cara bacanya). */
    fun match(
        dir: DocumentFile,
        name: String,
        sessions: List<DlSession>,
        link: String,
        keep: Boolean,
        isZip: (DocumentFile) -> Boolean,
    ): Match {
        val all = candidates(dir, name)
        fun recOf(f: DocumentFile) = sessions.firstOrNull { it.zipUri == f.uri.toString() }
        val linked = all.filter { f ->
            val r = recOf(f)
            r != null && Sessions.sameLink(r.link, link) && isZip(f)
        }
        return Match(all, linked, linked.firstOrNull { recOf(it)?.keepFolders == keep })
    }
}
