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

    fun candidates(dir: DocumentFile, name: String): List<DocumentFile> {
        val numbered = Regex("^" + Regex.escape(name.removeSuffix(".zip")) + " \\((\\d+)\\)\\.zip$")
        return dir.listFiles()
            .filter { it.isFile && (it.name == name || numbered.matches(it.name.orEmpty())) }
            .sortedBy {
                if (it.name == name) 0 else numbered.find(it.name.orEmpty())?.groupValues?.get(1)?.toIntOrNull() ?: Int.MAX_VALUE
            }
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
