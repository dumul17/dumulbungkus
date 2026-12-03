package app.dumultera

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Menulis file hasil unduhan langsung ke folder pilihan user (Storage Access Framework),
 * lengkap dengan subfolder. Satu file dibuka sekali dan terus ditulis, termasuk saat dilanjutkan dari byte terakhir.
 */
class FolderSink(private val ctx: Context, treeUri: Uri) : EntrySink {

    private val root: DocumentFile = DocumentFile.fromTreeUri(ctx, treeUri)
        ?: throw IOException(ctx.getString(R.string.err_cannot_write))
    private val dirs = HashMap<String, DocumentFile>()
    private var out: OutputStream? = null
    private var current: DocumentFile? = null

    /** Folder tujuan untuk [parts] (dibuat kalau belum ada). */
    private fun dirFor(parts: List<String>): DocumentFile {
        var dir = root
        var key = ""
        for (part in parts) {
            key = if (key.isEmpty()) part else "$key/$part"
            val parent = dir
            dir = dirs.getOrPut(key) {
                parent.findFile(part)?.takeIf { it.isDirectory }
                    ?: parent.createDirectory(part)
                    ?: throw IOException(ctx.getString(R.string.err_cannot_write))
            }
        }
        return dir
    }

    /** True kalau file [name] sudah ada di folder dengan ukuran persis [size] (tanpa membuat folder baru). */
    fun has(name: String, size: Long): Boolean {
        if (size <= 0L) return false
        val parts = name.split('/')
        var dir = root
        for (part in parts.dropLast(1)) {
            dir = dir.findFile(part)?.takeIf { it.isDirectory } ?: return false
        }
        val f = dir.findFile(parts.last()) ?: return false
        return f.isFile && f.length() == size
    }

    override fun begin(name: String) {
        val parts = name.split('/').filter { it.isNotEmpty() }
        val dir = dirFor(parts.dropLast(1))
        val fileName = parts.last()
        dir.findFile(fileName)?.delete() // timpa file lama yang ukurannya beda
        val file = dir.createFile("application/octet-stream", fileName)
            ?: throw IOException(ctx.getString(R.string.err_cannot_write))
        val stream = ctx.contentResolver.openOutputStream(file.uri)
            ?: throw IOException(ctx.getString(R.string.err_cannot_write))
        current = file
        out = BufferedOutputStream(stream, 64 * 1024)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        (out ?: throw IOException(ctx.getString(R.string.err_cannot_write))).write(b, off, len)
    }

    override fun end() {
        try {
            out?.close()
        } finally {
            out = null
        }
    }

    override fun discard() {
        try {
            current?.delete()
        } catch (_: Exception) {
        }
        current = null
    }

    /** Dibatalkan / error di tengah file: tutup aliran dan buang file yang belum selesai. */
    fun abort() {
        try {
            out?.close()
        } catch (_: Exception) {
        }
        out = null
        if (current != null) discard()
    }
}
