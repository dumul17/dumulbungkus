package app.dumulbungkus.ui

import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.extract.ShareInfo

const val CHECK_NONE = 0
const val CHECK_ALL = 1
const val CHECK_SOME = 2

/**
 * Satu baris di daftar: folder atau file.
 * [key] dipakai untuk aksi (path file / path folder), [id] unik untuk DiffUtil.
 */
data class Row(
    val id: String,
    val key: String,
    val depth: Int,
    val name: String,
    val isFolder: Boolean,
    val expanded: Boolean,
    val check: Int,
    val sizeBytes: Long,
    val fileCount: Int,
    val thumb: String = "",
    /** Jumlah file di baris ini yang ukurannya belum diketahui (file: 0 atau 1; folder: total di bawahnya). */
    val unknownFiles: Int = 0,
    /** Folder induk; dipakai di hasil cari supaya file bernama sama bisa dibedakan. */
    val sub: String = "",
    /** Baris ini bagian dari hasil cari (daftar datar): folder tidak bisa dimasuki, ketuk = centang. */
    val inSearch: Boolean = false,
)

/** Urutan daftar file Beranda (v0.35.10): [ASLI] = urutan dari sumber (bawaan, seperti sebelum ada pilihan urutan). */
enum class HomeSort { ASLI, NAMA, UKURAN }

/**
 * Urutkan baris daftar. Folder selalu di atas file; di tiap kelompok, [HomeSort.NAMA] memperlakukan angka sebagai angka
 * (episode 2 sebelum episode 10) dan [HomeSort.UKURAN] memakai ukuran (ukuran sama: urut nama). [desc] membalik urutan
 * kelompok itu. [HomeSort.ASLI] tanpa [desc] tidak mengubah apa pun.
 */
fun sortRows(rows: List<Row>, sort: HomeSort, desc: Boolean): List<Row> {
    if (sort == HomeSort.ASLI && !desc) return rows
    return orderGroup(rows.filter { it.isFolder }, sort, desc) + orderGroup(rows.filter { !it.isFolder }, sort, desc)
}

private fun orderGroup(list: List<Row>, sort: HomeSort, desc: Boolean): List<Row> {
    if (sort == HomeSort.ASLI) return list.reversed() // hanya sampai sini kalau desc
    return list.sortedWith { a, b ->
        var c = if (sort == HomeSort.NAMA) naturalCompare(a.name, b.name) else a.sizeBytes.compareTo(b.sizeBytes)
        if (desc) c = -c
        if (c != 0) c else naturalCompare(a.name, b.name)
    }
}

/** Urutan nama yang memperlakukan angka sebagai angka (sama dengan urutan Nama di tab Berkas). */
private fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var ei = i
            while (ei < a.length && a[ei].isDigit()) ei++
            var ej = j
            while (ej < b.length && b[ej].isDigit()) ej++
            val na = a.substring(i, ei).trimStart('0')
            val nb = b.substring(j, ej).trimStart('0')
            if (na.length != nb.length) return na.length - nb.length
            val c = na.compareTo(nb)
            if (c != 0) return c
            i = ei
            j = ej
        } else {
            val c = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (c != 0) return c
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

class FileNode(val file: RemoteFile, val name: String, val depth: Int)

class FolderNode(val name: String, val path: String, val depth: Int) {
    val folders = LinkedHashMap<String, FolderNode>()
    val files = mutableListOf<FileNode>()

    /** Semua file di bawah folder ini (termasuk sub-folder). */
    val allFiles = mutableListOf<RemoteFile>()
    var totalSize = 0L
    var unknownCount = 0
}

/** Pohon folder dari daftar file datar. Struktur sama dengan yang nanti ada di dalam zip. */
class FileTree private constructor(
    val root: FolderNode,
    val folderByPath: Map<String, FolderNode>,
) {

    /** Folder di [path] ("" = akar); path yang tidak dikenal jatuh ke akar. */
    fun folder(path: String): FolderNode = if (path.isEmpty()) root else folderByPath[path] ?: root

    /**
     * Isi satu folder (v0.35.9): sub-folder di atas, lalu file; hanya anak langsung, tidak menjorok. Folder dibuka
     * dengan masuk ke dalamnya ([MainViewModel.enterFolder]), bukan dengan pohon bertingkat.
     */
    fun children(path: String, selected: Set<String>): List<Row> {
        val node = folder(path)
        val out = ArrayList<Row>(node.folders.size + node.files.size)
        for (fo in node.folders.values) {
            val sel = fo.allFiles.count { it.path in selected }
            val check = when {
                sel == 0 -> CHECK_NONE
                sel == fo.allFiles.size -> CHECK_ALL
                else -> CHECK_SOME
            }
            out += Row("d:${fo.path}", fo.path, 0, fo.name, true, false, check, fo.totalSize, fo.allFiles.size, "", fo.unknownCount)
        }
        for (fn in node.files) {
            val check = if (fn.file.path in selected) CHECK_ALL else CHECK_NONE
            out += Row("f:${fn.file.path}", fn.file.path, 0, fn.name, false, false, check, fn.file.size, 1, fn.file.thumb, if (fn.file.sizeUnknown) 1 else 0)
        }
        return out
    }

    /** File yang nama atau folder induknya memuat [query] (tanpa pedulikan huruf besar/kecil). */
    fun matching(query: String): List<Pair<FileNode, String>> {
        val q = query.trim()
        val out = ArrayList<Pair<FileNode, String>>()
        if (q.isNotEmpty()) collectMatches(root, q, out)
        return out
    }

    private fun collectMatches(node: FolderNode, q: String, out: MutableList<Pair<FileNode, String>>) {
        for (fo in node.folders.values) collectMatches(fo, q, out)
        val folder = node.path.trimStart('/')
        for (fn in node.files) {
            if (folder.contains(q, ignoreCase = true) || fn.name.contains(q, ignoreCase = true)) {
                out += fn to folder
            }
        }
    }

    /** Folder yang namanya (bukan seluruh path-nya) memuat [query], urutannya seperti di pohon. */
    fun matchingFolders(query: String): List<FolderNode> {
        val q = query.trim()
        val out = ArrayList<FolderNode>()
        if (q.isNotEmpty()) collectFolders(root, q, out)
        return out
    }

    private fun collectFolders(node: FolderNode, q: String, out: MutableList<FolderNode>) {
        for (fo in node.folders.values) {
            if (fo.name.contains(q, ignoreCase = true)) out += fo
            collectFolders(fo, q, out)
        }
    }

    /**
     * Hasil cari sebagai daftar datar: folder yang cocok dulu (bisa dicentang sekaligus),
     * lalu file yang cocok, urutannya seperti di pohon.
     */
    fun search(query: String, selected: Set<String>): List<Row> {
        val out = ArrayList<Row>()
        for (fo in matchingFolders(query)) {
            val sel = fo.allFiles.count { it.path in selected }
            val check = when {
                sel == 0 -> CHECK_NONE
                sel == fo.allFiles.size -> CHECK_ALL
                else -> CHECK_SOME
            }
            val parent = fo.path.trimStart('/').substringBeforeLast('/', "")
            out += Row("d:${fo.path}", fo.path, 0, fo.name, true, false, check, fo.totalSize, fo.allFiles.size, "", fo.unknownCount, parent, true)
        }
        for ((fn, folder) in matching(query)) {
            val check = if (fn.file.path in selected) CHECK_ALL else CHECK_NONE
            out += Row("f:${fn.file.path}", fn.file.path, 0, fn.name, false, false, check, fn.file.size, 1, fn.file.thumb, if (fn.file.sizeUnknown) 1 else 0, folder, true)
        }
        return out
    }

    companion object {
        fun build(info: ShareInfo): FileTree {
            val root = FolderNode("", "", -1)
            val index = HashMap<String, FolderNode>()
            val prefix = info.title.trimEnd('/')

            for (f in info.files) {
                val raw = f.path.replace('\\', '/')
                val rel = if (prefix.isNotEmpty() && raw.startsWith("$prefix/")) raw.removePrefix("$prefix/") else raw
                val parts = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
                val fileName = parts.lastOrNull() ?: f.name.ifEmpty { "file" }

                root.allFiles += f
                root.totalSize += f.size
                if (f.sizeUnknown) root.unknownCount++

                var cur = root
                for (i in 0 until parts.size - 1) {
                    val parent = cur
                    val seg = parts[i]
                    cur = parent.folders.getOrPut(seg) {
                        FolderNode(seg, parent.path + "/" + seg, parent.depth + 1).also { index[it.path] = it }
                    }
                    cur.allFiles += f
                    cur.totalSize += f.size
                    if (f.sizeUnknown) cur.unknownCount++
                }
                cur.files += FileNode(f, fileName, cur.depth + 1)
            }
            return FileTree(root, index)
        }
    }
}
