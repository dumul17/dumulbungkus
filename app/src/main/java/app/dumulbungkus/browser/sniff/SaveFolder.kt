package app.dumulbungkus.browser.sniff

import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.dumulbungkus.R
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.Prefs
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * v0.36.258 (pecah BrowserActivity, cicilan aman): urusan folder simpan yang hanya butuh [Context], dipindah apa adanya
 * dari [BrowserActivity]. Perilaku tidak berubah.
 */
internal object SaveFolder {
    /** v0.36.742: hanya ukuran terbukti 0 yang boleh ditulis; gagal/null/bukan nol = jangan. */
    internal fun terbuktiKosong(query: () -> Cursor?): Boolean = SafFinal.discardableEmpty(
        runCatching {
            query()?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
        }.getOrNull()
    )

    /** Folder simpan yang izinnya masih berlaku (dipakai bersama mode folder di Beranda: [Prefs.lastFolder]), atau null. */
    fun current(context: Context): Uri? {
        val u = Prefs.lastFolder(context)?.let { Uri.parse(it) } ?: return null
        val ok = context.contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } &&
            // v0.36.91: folder yang dipindah, diganti nama, atau dihapus tetap punya izin lama, tapi tidak bisa ditulisi lagi
            runCatching { DocumentFile.fromTreeUri(context, u)?.let { it.exists() && it.canWrite() } == true }.getOrDefault(false)
        return if (ok) u else null
    }

    fun name(context: Context, uri: Uri): String =
        runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull().orEmpty().ifEmpty { context.getString(R.string.br_savefolder_selected) }

    /**
     * v0.36.630: tulis berkas browser sebagai `<nama>.part`, tutup dan cocokkan ukuran, baru rename ke nama final
     * dan umumkan. Gagal di tengah tidak meninggalkan berkas terpotong bernama final; sisa `.part` dibuang dan
     * penghapusannya diumumkan (kalau gagal dibuang, ukurannya diumumkan apa adanya). Null = gagal.
     * Jangan di utas utama.
     */
    fun writeFinal(app: Context, folder: Uri, name: String, expectedSize: Long, private: Boolean, write: (OutputStream) -> Unit): String? {
        val root = try {
            DocumentFile.fromTreeUri(app, folder)
        } catch (_: Exception) {
            null
        } ?: return null
        // v0.36.742: gagal baca daftar = gagal, bukan folder kosong; query langsung
        // karena listFiles() menelan galatnya sendiri jadi daftar kosong
        val taken = try {
            val kids = DocumentsContract.buildChildDocumentsUriUsingTree(
                folder, DocumentsContract.getDocumentId(root.uri))
            app.contentResolver.query(kids,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null)?.use { c ->
                buildSet<String> { while (c.moveToNext()) c.getString(0)?.let(::add) }
            }
        } catch (_: Exception) {
            null
        } ?: return null
        val finalName = SafFinal.freeFinalName(name, taken)
        val doc = try {
            root.createFile("application/octet-stream", SafFinal.partName(finalName, private)) // v0.36.681: blob/data/halaman penyamaran .ppart
        } catch (_: Exception) {
            null
        } ?: return null
        // v0.36.742: hanya lanjut kalau terbukti 0 byte; gagal baca ukuran = gagal.
        // Harga: penyedia tanpa SIZE selalu gagal simpan dan meninggalkan .part kosong.
        val ukuran = { app.contentResolver.query(doc.uri, arrayOf(OpenableColumns.SIZE), null, null, null) }
        if (!terbuktiKosong(ukuran)) return null
        val partActual = doc.name ?: SafFinal.partName(finalName, private)
        var done: Uri? = null
        try {
            val out = app.contentResolver.openOutputStream(doc.uri) ?: throw IOException("berkas tidak bisa ditulis")
            out.use(write)
            val actualSize = try {
                app.contentResolver.query(doc.uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                    ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
            } catch (_: Exception) {
                null
            }
            if (!SafFinal.writtenSizeOk(expectedSize, actualSize)) throw IOException("ukuran berkas tidak cocok")
            val (doneUri, actual) = SafFinal.publishPart(app, doc.uri, root.uri, finalName, null, partActual) {
                try {
                    DocumentFile.fromSingleUri(app, it)?.name
                } catch (_: Exception) {
                    null
                }
            } ?: throw IOException("ganti nama .part gagal")
            done = doneUri
            return actual
        } catch (_: Exception) {
            if (done == null) {
                val deleted = try {
                    DocumentsContract.deleteDocument(app.contentResolver, doc.uri)
                } catch (_: Exception) {
                    false
                }
                if (deleted) SafFinal.removed(app, doc.uri, root.uri, partActual) else if (!private) SafFinal.publish(app, doc.uri, root.uri, partActual, null, null) // v0.36.681: sisa .ppart gagal hapus tidak diumumkan ke MediaStore
            }
            return null
        }
    }

    /** Salin arsip [tmp] ke [folder] sebagai `base.mhtml` (diberi nomor kalau sudah ada). [tmp] selalu dihapus; null = gagal. Jangan di utas utama. */
    fun writeArchive(app: Context, folder: Uri, tmp: File, base: String, private: Boolean): String? = try {
        writeFinal(app, folder, "$base.mhtml", tmp.length(), private) { o -> tmp.inputStream().use { it.copyTo(o) } }
    } finally {
        tmp.delete()
    }
}
