package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dumulbungkus.R
import app.dumulbungkus.media.AudioExtract
import app.dumulbungkus.media.TsRemux
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob

/*
 * v0.36.324 (bedah BerkasScreen batch 4): converter remux `.ts`→`.mp4` dan ekstrak audio dipindah verbatim dari
 * BerkasScreen.kt ([BerkasRemux], [RemuxOutcome], [remuxEntry], [audioEntry], [freeMp4Name]). Satu-satunya ubahan:
 * `private` jadi `internal` untuk yang dipakai layar; [freeMp4Name] tetap private.
 */

/**
 * v0.36.9: pengubahan `.ts` ke `.mp4` yang sedang jalan (satu saja). Hidup di sini, bukan di komposisi: menggeser tab membuang
 * layar Berkas, dan pengubahan yang besar tidak boleh ikut batal.
 */
internal object BerkasRemux {
    var name by mutableStateOf<String?>(null)
    var audio by mutableStateOf(false) // v0.36.132: pekerjaan yang jalan = ekstrak audio (judul dialog beda), bukan ubah ke MP4
    var pct by mutableIntStateOf(0)
    var job: Job? = null
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

internal class RemuxOutcome(val ok: Boolean, val cancelled: Boolean = false, val error: String = "")

/** Nama `base.mp4` kalau bebas di folder [parent], kalau tidak `base (2).mp4`, `base (3).mp4`, dst. */
private fun freeMp4Name(ctx: Context, parent: Uri, base: String, ext: String = "mp4"): String {
    val used = HashSet<String>()
    try {
        val kids = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        ctx.contentResolver.query(kids, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
            while (c.moveToNext()) c.getString(0)?.let { used.add(it.lowercase()) }
        }
    } catch (_: Exception) {
    }
    var n = "$base.$ext"
    var i = 2
    while (n.lowercase() in used && i < 1000) n = "$base ($i).$ext".also { i++ }
    return n
}

/** Ubah [e] (`.ts`) jadi `.mp4` di folder yang sama; `.ts` asli tidak disentuh. Hasil setengah jadi dihapus. Jalankan di IO. */
internal fun remuxEntry(ctx: Context, tree: Uri, e: Entry, job: Job?, onPct: (Int) -> Unit): RemuxOutcome {
    if (e.parentId.isEmpty()) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_no_parent))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, e.parentId)
    // v0.36.64: tidak mengandalkan penyedia dokumen untuk nama kembar (sebagian menimpa): pilih nama bebas sendiri
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'))
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "video/mp4", outName)
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        TsRemux.remux(ctx, docUri(tree, e), dst, e.size, onPct) { job?.isActive == false }
        RemuxOutcome(true)
    } catch (c: TsRemux.Cancelled) {
        dropDst()
        RemuxOutcome(false, cancelled = true)
    } catch (f: TsRemux.Fail) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, f.message.orEmpty()))
    } catch (ex: Exception) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ex.message.orEmpty()))
    }
}

/** v0.36.132: ambil suara [e] jadi `.m4a` di folder yang sama; file asli tidak disentuh. Hasil setengah jadi dihapus. Jalankan di IO. */
internal fun audioEntry(ctx: Context, tree: Uri, e: Entry, job: Job?, onPct: (Int) -> Unit): RemuxOutcome {
    if (e.parentId.isEmpty()) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_no_parent))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, e.parentId)
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'), "m4a")
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "audio/mp4", outName)
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        AudioExtract.extract(ctx, docUri(tree, e), dst, onPct) { job?.isActive == false }
        RemuxOutcome(true)
    } catch (c: AudioExtract.Cancelled) {
        dropDst()
        RemuxOutcome(false, cancelled = true)
    } catch (f: AudioExtract.Fail) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, f.message.orEmpty()))
    } catch (ex: Exception) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ex.message.orEmpty()))
    }
}
