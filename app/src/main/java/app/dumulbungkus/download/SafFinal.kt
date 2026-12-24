package app.dumulbungkus.download

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.util.Log

/**
 * v0.36.582: umumkan berkas SAF yang baru final (sesudah stream ditutup dan rename selesai).
 *
 * Dokumen SAF lahir 0 byte lalu diisi; tanpa pemberitahuan ini penyedia/MediaStore bisa
 * memegang catatan ukuran 0 beberapa menit, jadi app lain menampilkan berkas utuh sebagai
 * 0 B/rusak sampai pemindaian berkala. Gagal mengumumkan tidak menggagalkan unduhan yang
 * sudah sukses, tapi dicatat di log supaya tidak hilang diam-diam.
 */
internal object SafFinal {

    private const val TAG = "SafFinal"
    private const val EXTERNAL = "com.android.externalstorage.documents"

    /** Rencana pengumuman murni: path scan (null = tidak aman/tidak bisa diturunkan) dan mime final. */
    internal data class Plan(val scanPath: String?, val mime: String?)

    internal fun plan(authority: String?, documentId: String?, displayName: String?, mime: String?, primaryRoot: String): Plan =
        Plan(scanPath(authority, documentId, primaryRoot), mime?.takeIf { it.isNotBlank() } ?: mimeOf(displayName))

    /**
     * Path hanya diturunkan dari document id penyimpanan eksternal yang bentuknya dikenal:
     * `primary:<relatif>` atau `<volume>:<relatif>`. Segmen `..`/kosong ditolak, volume
     * selain primary harus pola id volume (huruf/angka/`-`/`_`), jadi URI penyedia lain
     * tidak pernah ditebak jadi path.
     */
    internal fun scanPath(authority: String?, documentId: String?, primaryRoot: String): String? {
        if (authority != EXTERNAL || documentId.isNullOrBlank()) return null
        val colon = documentId.indexOf(':')
        if (colon <= 0) return null
        val volume = documentId.substring(0, colon)
        val relative = documentId.substring(colon + 1)
        if (relative.isBlank() || relative.startsWith('/')) return null
        val parts = relative.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        val root = when {
            volume.equals("primary", ignoreCase = true) -> primaryRoot.trimEnd('/').ifEmpty { return null }
            volume.matches(Regex("[A-Za-z0-9_-]+")) -> "/storage/$volume"
            else -> return null
        }
        return root + "/" + parts.joinToString("/")
    }

    internal fun mimeOf(displayName: String?): String? =
        when (displayName?.substringAfterLast('.', "")?.lowercase()) {
            "zip" -> "application/zip"
            "mp4" -> "video/mp4"
            "ts" -> "video/mp2t"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "mkv" -> "video/x-matroska"
            "webm" -> "video/webm"
            else -> null
        }

    /**
     * Umumkan [uri] final: notifyChange dokumennya dan daftar anak folder induknya (bila
     * [parentUri] dikenal), lalu scan MediaStore bila path-nya bisa diturunkan aman.
     * Panggil hanya sesudah close + rename final, tidak untuk `.part`/gagal.
     */
    fun announce(ctx: Context, uri: Uri, parentUri: Uri? = null, displayName: String? = null, mime: String? = null) {
        try {
            val resolver = ctx.contentResolver
            resolver.notifyChange(uri, null)
            if (parentUri != null && DocumentsContract.isDocumentUri(ctx, parentUri)) {
                val children = DocumentsContract.buildChildDocumentsUri(
                    parentUri.authority,
                    DocumentsContract.getDocumentId(parentUri),
                )
                resolver.notifyChange(children, null)
            }
            val documentId = if (DocumentsContract.isDocumentUri(ctx, uri)) {
                DocumentsContract.getDocumentId(uri)
            } else {
                null
            }
            val plan = plan(
                uri.authority,
                documentId,
                displayName,
                mime ?: resolver.getType(uri),
                Environment.getExternalStorageDirectory().absolutePath,
            )
            val path = plan.scanPath ?: return
            MediaScannerConnection.scanFile(ctx, arrayOf(path), arrayOf(plan.mime)) { scanned, scannedUri ->
                if (scannedUri == null) Log.w(TAG, "scan MediaStore tidak mengindeks: $scanned")
            }
        } catch (e: Exception) {
            Log.w(TAG, "gagal mengumumkan berkas final $displayName: ${e.message}")
        }
    }
}
