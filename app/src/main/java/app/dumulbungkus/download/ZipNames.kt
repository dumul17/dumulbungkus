package app.dumulbungkus.download

import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.Sources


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
    fun unique(name: String, used: MutableSet<String>, key: (String) -> String = { it }): String =
        FreeName.bebas(FreeName.kandidat(name, konteks = FreeName.Konteks.PATH_ZIP)) { !used.add(key(it)) }!!

    /**
     * v0.36.184 (Fase 2a): pindah dari `ui.DownloadFlow` supaya [MainViewModel] tidak perlu mengimpor layar.
     * Nama share untuk nama zip. Kadang "title" dari TeraBox ternyata nama salah satu file (mis. "002.mp4" untuk
     * share berisi 184 file); kalau begitu pakai nama folder teratas, bukan nama file itu.
     */
    fun shareName(info: ShareInfo): String {
        // v0.36.601: judul share dari server bisa ".." / "..\..": itu bukan nama, jangan dipakai
        // sebagai root entry atau nama zip (zip-slip). Segmen titik/spasi saja dibuang.
        val t = info.title.replace('\\', '/').trim('/').substringAfterLast('/')
            .takeUnless { dotOnly(it) }.orEmpty()
        val titleIsAFile = t.isNotEmpty() && info.files.size > 1 && info.files.any { it.name == t }
        if (t.isNotEmpty() && !titleIsAFile) return t
        val tops = info.files
            .map { it.path.replace('\\', '/').trim('/') }
            .filter { it.contains('/') }
            .map { it.substringBefore('/') }
            .filter { !dotOnly(it) }
            .toSet()
        val allInFolders = info.files.all { it.path.replace('\\', '/').trim('/').contains('/') }
        return if (tops.size == 1 && allInFolders) tops.first() else ""
    }

    /**
     * v0.36.563 (H6): nama tujuan tiap file terpilih (path relatif, nama kembar dibedakan), murni tanpa Android.
     * Dulu badan [ZipDownloader.plan]; dipindah ke sini supaya kunci target folder+nama di pintu antrean bisa
     * menghitungnya tanpa membuat klien HTTP. Nama dihitung atas seluruh share ([ShareInfo.all]), bukan hanya
     * file terpilih, jadi nama sebuah file tidak bergantung pada centangan (v0.35.18).
     */
    fun planNames(info: ShareInfo, keepFolders: Boolean, reserveReport: Boolean): List<String> {
        val used = newUsed(reserveReport)
        // v0.36.601: prefix/root dinormalkan ke "/" dulu; root ".." (atau segmen titik/spasi saja)
        // tidak pernah jadi awalan entry, root drive "C:" jadi "C_".
        val prefix = info.title.replace('\\', '/').trimEnd('/')
        val root = prefix.substringAfterLast('/').takeUnless { dotOnly(it) }
            ?.let { if (it.matches(DRIVE)) it.replace(':', '_') else it }.orEmpty()
        fun nameOf(f: RemoteFile): String {
            val raw = if (keepFolders) entryName(f, prefix, root) else flatName(f)
            // v0.36.662: tujuan folder (reserveReport=false) daun final yang
            // berbentuk sisa unduhan (x.ppart/x.part) disaring satu pintu di
            // sini, supaya tidak tertukar part privat/normal x. Entri di
            // dalam zip tidak berubah (nama di dalam arsip bukan berkas SAF).
            if (reserveReport) return raw
            val slash = raw.lastIndexOf('/')
            return if (slash >= 0) raw.substring(0, slash + 1) + PartNames.safeFinalLeaf(raw.substring(slash + 1))
            else PartNames.safeFinalLeaf(raw)
        }
        val stable = HashMap<String, String>()
        // v0.36.575 r2 (M13): tujuan folder (tanpa cadangan laporan) membedakan nama menurut bentuk yang mendarat di
        // penyedia: `a:b.mp4` dan `a?b.mp4` sama-sama `a_b.mp4`, jadi yang kedua harus dapat `(2)`, kalau tidak ia
        // dilewati atau menimpa yang pertama. Nama entri zip tidak berubah (zip lama tetap bisa dilanjutkan).
        // v0.36.738: folder juga tidak membedakan huruf: "A.mp4" dan "a.mp4" dalam satu share butuh dua nama
        val key: (String) -> String = if (reserveReport) { n -> n } else { n -> safPath(n).lowercase() }
        info.all?.forEach { f -> if (f.path !in stable) stable[f.path] = unique(nameOf(f), used, key) }
        return info.files.distinctBy { it.path }.map { f -> stable[f.path] ?: unique(nameOf(f), used, key) }
    }

    /** Segmen yang isinya titik/spasi saja (".", "..", ".. ", ". ."): di pengekstrak Windows bisa jadi "..". */
    private fun dotOnly(seg: String): Boolean = seg.isNotEmpty() && seg.all { it == '.' || it == ' ' }

    private val DRIVE = Regex("[A-Za-z]:")

    /**
     * v0.36.601: path entry yang aman ditulis ke zip/folder tujuan. Backslash jadi "/", segmen
     * kosong dan segmen titik/spasi saja dibuang (termasuk ".." dan ".. "), segmen drive pertama
     * "C:" jadi "C_". Nama sah tidak disentuh ("a:b.mp4", ".hidden", "folder." tetap). Hasil
     * kosong jadi "file", jadi tidak pernah ada entry "../nama", "/nama", atau "C:/nama".
     */
    fun safeEntryPath(name: String): String {
        val parts = name.replace('\\', '/').split('/')
            .filter { it.isNotEmpty() && !dotOnly(it) }
            .mapIndexed { i, seg -> if (i == 0 && seg.matches(DRIVE)) seg.replace(':', '_') else seg }
        return parts.joinToString("/").ifEmpty { "file" }
    }

    /** Path di dalam zip/folder: dimulai dari nama folder share, tanpa "/" depan dan tanpa "..". */
    private fun entryName(f: RemoteFile, prefix: String, root: String): String {
        val raw = f.path.replace('\\', '/')
        val inRoot = prefix.isNotEmpty() && raw.startsWith("$prefix/")
        val rel = if (inRoot) raw.removePrefix("$prefix/") else raw
        // v0.36.601: rel dan fallback nama file sama-sama lewat safeEntryPath; dulu fallback
        // f.name mentah ("../evil.txt") dan root ".." lolos jadi entry zip-slip.
        val joined = safeEntryPath(rel).takeIf { rel.split('/').any { s -> s.isNotEmpty() && !dotOnly(s) } }
            ?: safeEntryPath(f.name)
        return if (inRoot && root.isNotEmpty()) "$root/$joined" else joined
    }

    /** Tanpa struktur folder: hanya nama file-nya (nama kembar dibedakan oleh [unique]). */
    private fun flatName(f: RemoteFile): String {
        val last = f.path.replace('\\', '/').substringAfterLast('/')
        // v0.36.601: fallback f.name juga hanya daun amannya, bukan path mentah.
        return if (last.isEmpty() || dotOnly(last)) safeEntryPath(f.name).substringAfterLast('/')
        else if (last.matches(DRIVE)) last.replace(':', '_') else last
    }

    fun namaTampil(raw: String, convertMp4: Boolean, autoMp4: Boolean): String {
        val n = safPath(raw)
        val slash = n.lastIndexOf('/')
        val dir = if (slash >= 0) n.substring(0, slash + 1) else ""
        val leaf = if (slash >= 0) n.substring(slash + 1) else n
        return when {
            leaf.endsWith(".dash", ignoreCase = true) -> dir + leaf.dropLast(5) + ".mp4"
            convertMp4 && autoMp4 && leaf.endsWith(".ts", ignoreCase = true) -> dir + leaf.dropLast(3) + ".mp4"
            else -> n
        }
    }

    fun susunTampil(names: List<String>, lane: String?): Pair<String, Int>? = names.firstOrNull()?.let { (if (lane == null) it else "$lane/$it") to names.size - 1 }

    private fun kepala(s: String, n: Int) = s.take(n).let { if (it.lastOrNull()?.isHighSurrogate() == true) it.dropLast(1) else it }
    private fun ekor(s: String, n: Int) = s.takeLast(n).let { if (it.firstOrNull()?.isLowSurrogate() == true) it.drop(1) else it }

    fun ringkasPath(full: String): String {
        val parts = full.split('/')
        val leaf = parts.last()
        val dot = leaf.lastIndexOf('.')
        val ext = if (dot > 0 && leaf.length - dot <= 6) leaf.substring(dot) else ""
        val stem = leaf.dropLast(ext.length)
        val nama = if (leaf.length > 20) kepala(stem, 8) + "…" + ekor(stem, 7) + ext else leaf
        val awal = parts.first().let { if (it.length > 12) kepala(it, 11) + "…" else it }
        return when (parts.size) { 1 -> nama; 2 -> "$awal/$nama"; else -> "$awal/…/$nama" }
    }

    /**
     * v0.36.575 (M13): satu segmen nama seperti yang benar-benar dibuat penyedia SAF. Penyedia
     * (ExternalStorageProvider dan kawan-kawan) mengganti karakter terlarang `\\ / : * ? " < > |`
     * dan kontrol jadi `_` diam-diam di `createFile`/`createDirectory`/`renameTo`, jadi nama rencana
     * `a:b.mp4` mendarat sebagai `a_b.mp4`. Nama yang diminta ke penyedia dan kunci bentrok target
     * memakai bentuk ini, supaya yang dicari, dicatat, dan dikunci sama dengan yang ada di folder.
     */
    fun safSegment(seg: String): String =
        // v0.36.601: segmen "."/".." (dan bentuk titik/spasi lain) tidak pernah diminta ke
        // penyedia SAF sebagai nama folder/file; bentuk mendaratnya "_".
        if (dotOnly(seg)) "_"
        else seg.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]"), "_").ifEmpty { "_" }

    /**
     * v0.36.591: nama berkas yang menghalangi pembuatan subfolder [seg], atau null. Hanya dipanggil
     * sesudah [NamaPenyimpanan.cariFolder] gagal, jadi folder beda huruf yang sah tetap dipakai dan tidak dilaporkan
     * terhalang oleh berkas bernama sama. Satu berkas: nama aktualnya yang disebut. Beberapa berkas
     * beda huruf: nama rencana [seg], jangan menebak berkas mana yang dilihat penyedia.
     */
    fun <V> blockingFile(kids: Map<String, V>, seg: String, isFile: (V) -> Boolean): String? {
        val files = kids.entries.filter { it.key.equals(seg, ignoreCase = true) && isFile(it.value) }
        return when (files.size) {
            0 -> null
            1 -> files[0].key
            else -> seg
        }
    }

    /** [safSegment] per segmen path relatif; struktur foldernya tetap. */
    fun safPath(path: String): String = path.split('/').filter { it.isNotEmpty() }.joinToString("/") { safSegment(it) }

    /**
     * v0.36.575 r2 (M13): nama akhir dari nama `.part` yang benar-benar dibuat penyedia. Nama kembar versi penyedia
     * menaruh angka sebelum `.part` (`a.mp4 (1).part`), jadi angkanya dipindah ke depan ekstensi (`a (1).mp4`).
     * Nama aktual yang tidak berakhiran `.part` (mis. terpotong) tidak dipercaya: pakai [planned].
     */
    fun finalLeaf(planned: String, actualPart: String?): String {
        val stem = actualPart?.takeIf { PartNames.isPart(it) }?.let { PartNames.baseName(it) }
        if (stem.isNullOrEmpty()) return planned
        val n = stem.removePrefix("$planned (").takeIf { it != stem && it.endsWith(")") }?.dropLast(1)?.toIntOrNull()
        return if (n == null) stem else NameClash.numbered(planned, n)
    }

    /**
     * v0.36.575 (NB-L7): nama tujuan folder yang benar-benar akan ditulis, selaras gerbang remux
     * [FolderRemux]: `.dash` selalu jadi `.mp4` (atau pecahan `nama video.mp4`/`nama suara.m4a`
     * kalau gabung gagal), `.ts` jadi `.mp4` hanya kalau [convertMp4] dan saklar [autoMp4] dua-duanya
     * nyala (gerbang yang sama di DownloadService). Semua nama lewat [safPath], jadi `a:b.mp4` dan
     * `a?b.mp4` yang sama-sama mendarat `a_b.mp4` tertangkap bentrok.
     */
    fun folderTargets(names: List<String>, convertMp4: Boolean, autoMp4: Boolean): Set<String> {
        val out = HashSet<String>()
        for (raw in names) {
            val n = safPath(raw)
            out.add(n)
            // v0.36.662: kunci target ikut memesan nama sisanya, jadi unduhan
            // privat `x` dan unduhan lain bernama final `x.ppart` (atau part
            // normal `x` lawan final `x.part`) tidak jalan bersamaan menulis
            // berkas fisik yang sama.
            for (r in PartNames.reservedNames(n)) out.add(r)
            val slash = n.lastIndexOf('/')
            val dir = if (slash >= 0) n.substring(0, slash + 1) else ""
            val leaf = if (slash >= 0) n.substring(slash + 1) else n
            when {
                leaf.endsWith(".dash", ignoreCase = true) -> {
                    val base = dir + leaf.dropLast(5)
                    out.add("$base.mp4")
                    out.add("$base video.mp4")
                    out.add("$base suara.m4a")
                }
                convertMp4 && autoMp4 && leaf.endsWith(".ts", ignoreCase = true) ->
                    out.add(dir + leaf.dropLast(3) + ".mp4")
            }
        }
        return out
    }

    /** Nama usulan file zip di pemilih lokasi; [info] hasil Cek penuh (bukan hanya yang dicentang). */
    fun fileName(info: ShareInfo): String {
        val base = shareName(info)
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim()
            // share satu file "x.zip": nama zip luar tetap "x.zip", bukan "x.zip.zip"
            .let { if (it.endsWith(".zip", ignoreCase = true)) it.dropLast(4).trim() else it }
            .ifEmpty { info.files.firstOrNull()?.source ?: Sources.DEFAULT_ID }
        return "$base.zip"
    }
}
