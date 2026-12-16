package app.dumulbungkus.download

import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.extract.Sources


/**
 * v0.36.106: penamaan entry di zip hasil unduhan. Murni (tanpa Android), jadi gampang diuji.
 *
 * `_gagal.txt` ([ZipDirectory.REPORT_NAME]) ditulis pengunduh di akhir zip sebagai laporan file gagal. File asli bernama sama
 * di akar zip akan bentrok (entry kembar), jadi nama itu dicadangkan sejak awal dan file aslinya diberi `_gagal (2).txt`.
 */
object ZipNames {
    /**
     * Himpunan nama terpakai. [reserveReport] = sudah memuat nama laporan (jalur zip). Mode folder tidak menulis laporan, jadi
     * file asli bernama `_gagal.txt` di akar share di sana tidak perlu digeser jadi `_gagal (2).txt` (v0.36.109).
     */
    fun newUsed(reserveReport: Boolean = true): MutableSet<String> =
        if (reserveReport) hashSetOf(ZipDirectory.REPORT_NAME) else hashSetOf<String>()

    /** [name] kalau belum terpakai, kalau sudah: `base (2).ext`, `base (3).ext`, dst. Nama yang dikembalikan ikut dicatat di [used]. */
    fun unique(name: String, used: MutableSet<String>): String {
        if (used.add(name)) return name
        val dot = name.lastIndexOf('.')
        val slash = name.lastIndexOf('/')
        val base = if (dot > slash) name.substring(0, dot) else name
        val ext = if (dot > slash) name.substring(dot) else ""
        var i = 2
        while (true) {
            val candidate = "$base ($i)$ext"
            if (used.add(candidate)) return candidate
            i++
        }
    }

    /**
     * v0.36.184 (Fase 2a): pindah dari `ui.DownloadFlow` supaya [MainViewModel] tidak perlu mengimpor layar.
     * Nama share untuk nama zip. Kadang "title" dari TeraBox ternyata nama salah satu file (mis. "002.mp4" untuk
     * share berisi 184 file); kalau begitu pakai nama folder teratas, bukan nama file itu.
     */
    fun shareName(info: ShareInfo): String {
        val t = info.title.trim('/').substringAfterLast('/')
        val titleIsAFile = t.isNotEmpty() && info.files.size > 1 && info.files.any { it.name == t }
        if (t.isNotEmpty() && !titleIsAFile) return t
        val tops = info.files
            .map { it.path.replace('\\', '/').trim('/') }
            .filter { it.contains('/') }
            .map { it.substringBefore('/') }
            .toSet()
        val allInFolders = info.files.all { it.path.replace('\\', '/').trim('/').contains('/') }
        return if (tops.size == 1 && allInFolders) tops.first() else ""
    }

    /** Nama usulan file zip di pemilih lokasi; [info] hasil Cek penuh (bukan hanya yang dicentang). */
    fun fileName(info: ShareInfo): String {
        val base = shareName(info)
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim()
            .ifEmpty { info.files.firstOrNull()?.source ?: Sources.DEFAULT_ID }
        return "$base.zip"
    }
}
