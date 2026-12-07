package app.dumulbungkus

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Menulis file hasil unduhan langsung ke folder pilihan user (Storage Access Framework),
 * lengkap dengan subfolder. File yang sedang diunduh bernama `nama.part`; baru setelah utuh namanya
 * diganti jadi `nama`. Jadi file dengan nama asli selalu utuh, dan sisa unduhan yang terputus
 * (`.part`) bisa diteruskan dari byte terakhir di unduhan berikutnya.
 */
class FolderSink(private val ctx: Context, treeUri: Uri) : EntrySink {

    private val root: DocumentFile = DocumentFile.fromTreeUri(ctx, treeUri)
        ?: throw IOException(ctx.getString(R.string.err_cannot_write))
    private val dirs = HashMap<String, DocumentFile>()
    private var out: OutputStream? = null
    private var part: DocumentFile? = null // file .part yang sedang/terakhir ditulis
    private var partDir: DocumentFile? = null
    private var finalName = ""

    private fun failure() = IOException(ctx.getString(R.string.err_cannot_write))

    /** Folder tujuan untuk [parts] (dibuat kalau belum ada). */
    private fun dirFor(parts: List<String>): DocumentFile {
        var dir = root
        var key = ""
        for (seg in parts) {
            key = if (key.isEmpty()) seg else "$key/$seg"
            val parent = dir
            dir = dirs.getOrPut(key) {
                parent.findFile(seg)?.takeIf { it.isDirectory }
                    ?: parent.createDirectory(seg)
                    ?: throw failure()
            }
        }
        return dir
    }

    /** Folder yang sudah ada untuk [parts] (tidak membuat baru), atau null. */
    private fun existingDir(parts: List<String>): DocumentFile? {
        var dir = root
        for (seg in parts) {
            dir = dir.findFile(seg)?.takeIf { it.isDirectory } ?: return null
        }
        return dir
    }

    private fun split(name: String): List<String> = name.split('/').filter { it.isNotEmpty() }

    /** True kalau file [name] sudah ada di folder dengan ukuran persis [size] (tanpa membuat folder baru). */
    fun has(name: String, size: Long): Boolean {
        if (size <= 0L) return false
        val parts = split(name)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last()) ?: return false
        return f.isFile && f.length() == size
    }

    /** Besar sisa unduhan ([name].part) yang bisa diteruskan; 0 kalau tidak ada atau tidak masuk akal. */
    override fun partialSize(name: String, size: Long): Long {
        if (size <= 0L) return 0L
        val parts = split(name)
        if (parts.isEmpty()) return 0L
        val dir = existingDir(parts.dropLast(1)) ?: return 0L
        val f = dir.findFile(parts.last() + PART)?.takeIf { it.isFile } ?: return 0L
        val len = f.length()
        if (len in 1L..size) return len
        try {
            f.delete() // kosong atau lebih besar dari file aslinya: tidak bisa diteruskan
        } catch (_: Exception) {
        }
        return 0L
    }

    override fun begin(name: String, resumeAt: Long) {
        val parts = split(name)
        if (parts.isEmpty()) throw failure()
        val dir = dirFor(parts.dropLast(1))
        val partName = parts.last() + PART

        val existing = dir.findFile(partName)?.takeIf { it.isFile }
        val file: DocumentFile = if (existing != null && resumeAt > 0L) {
            existing // teruskan sisa yang ada
        } else {
            existing?.delete() // mulai dari awal: buang sisa lama
            dir.createFile("application/octet-stream", partName) ?: throw failure()
        }

        val pfd = ctx.contentResolver.openFileDescriptor(file.uri, "rw") ?: throw failure()
        val stream = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
        try {
            stream.channel.position(maxOf(resumeAt, 0L)) // "rw" tidak memotong isi, jadi lanjut dari byte terakhir
        } catch (ex: IOException) {
            stream.close()
            throw ex
        }
        part = file
        partDir = dir
        finalName = parts.last()
        out = BufferedOutputStream(stream, 64 * 1024)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        (out ?: throw failure()).write(b, off, len)
    }

    /** Tutup file; yang terpotong tetap tersimpan sebagai .part. */
    override fun end() {
        try {
            out?.close()
        } finally {
            out = null
        }
    }

    /** File utuh: ganti nama dari .part ke nama aslinya (file lama bernama sama, kalau ada, ditimpa). */
    override fun complete() {
        val f = part ?: return
        val dir = partDir ?: return
        part = null
        dir.findFile(finalName)?.delete()
        if (!f.renameTo(finalName)) throw failure()
    }

    /** Hapus sisa unduhan (.part) untuk [names] (path relatif seperti di rencana unduhan); file utuh tidak disentuh. Hasil: jumlah yang terhapus. */
    fun deletePartials(names: List<String>): Int {
        var n = 0
        for (name in names) {
            val parts = split(name)
            if (parts.isEmpty()) continue
            val dir = existingDir(parts.dropLast(1)) ?: continue
            val f = dir.findFile(parts.last() + PART)?.takeIf { it.isFile } ?: continue
            try {
                if (f.delete()) n++
            } catch (_: Exception) {
                // sisa yang tidak bisa dihapus dibiarkan
            }
        }
        return n
    }

    /** Dibatalkan / error di tengah file: tutup aliran saja. Sisanya (.part) dibiarkan supaya bisa dilanjutkan. */
    fun abort() {
        try {
            out?.close()
        } catch (_: Exception) {
        }
        out = null
    }

    private companion object {
        const val PART = ".part"
    }
}
