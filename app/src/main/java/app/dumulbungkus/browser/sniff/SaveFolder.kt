package app.dumulbungkus.browser.sniff

import android.content.Context
import android.net.Uri
import app.dumulbungkus.R
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.Prefs
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

/**
 * v0.36.258 (pecah BrowserActivity, cicilan aman): urusan folder simpan yang hanya butuh [Context], dipindah apa adanya
 * dari [BrowserActivity]. Perilaku tidak berubah.
 */
internal object SaveFolder {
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

    /** Salin arsip [tmp] ke [folder] sebagai `base.mhtml` (diberi nomor kalau sudah ada). [tmp] selalu dihapus; null = gagal. Jangan di utas utama. */
    fun writeArchive(app: Context, folder: Uri, tmp: File, base: String): String? = try {
        val root = DocumentFile.fromTreeUri(app, folder) ?: throw IOException("folder tidak bisa dibuka")
        var n = "$base.mhtml"
        var i = 2
        while (root.findFile(n) != null) n = "$base (${i++}).mhtml"
        val doc = root.createFile("application/octet-stream", n) ?: throw IOException("berkas tidak bisa dibuat")
        val out = app.contentResolver.openOutputStream(doc.uri) ?: throw IOException("berkas tidak bisa ditulis")
        out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
        val actual = doc.name ?: n
        SafFinal.announce(app, doc.uri, root.uri, actual) // v0.36.583: arsip browser final diumumkan
        actual
    } catch (_: Exception) {
        null
    } finally {
        tmp.delete()
    }
}
