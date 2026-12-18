package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** v0.36.367: (butuh, sisa) byte kalau pengubahan ditolak karena ruang kurang; dialog peringatan tampil selama tidak null. */
    var spaceAlert by mutableStateOf<Pair<Long, Long>?>(null)
    var job: Job? = null
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
}

internal class RemuxOutcome(
    val ok: Boolean,
    val cancelled: Boolean = false,
    val error: String = "",
    /** v0.36.367: (butuh, sisa) byte kalau ditolak karena ruang kurang; layar menampilkannya sebagai dialog, bukan toast. */
    val space: Pair<Long, Long>? = null,
)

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
    // v0.36.367: ruang dicek dulu, sebelum nama dan dokumen tujuan dibuat; kurang = peringatan, tidak ada yang disentuh
    TsRemux.spaceShortage(ctx, docUri(tree, e), e.size)?.let {
        return RemuxOutcome(
            false,
            error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_space_short)),
            space = Pair(it.needed, it.free),
        )
    }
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

/**
 * v0.36.9: .ts -> .mp4 (satu per satu; jalan di [BerkasRemux].scope supaya tidak ikut batal saat pindah tab).
 * v0.36.336 (bedah BerkasScreen batch 13): dipindah dari layar; [onFinished] dipanggil di thread utama sesudah pekerjaan
 * selesai (layar memakainya untuk membaca ulang daftar, tadinya `rev++` di tempat yang sama).
 */
internal fun launchRemux(ctx: Context, t: Uri, m: Entry, onFinished: () -> Unit) {
    if (BerkasRemux.name != null) {
        Toast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
        return
    }
    val app = ctx.applicationContext
    val tr: Uri = t
    BerkasRemux.name = m.name
    BerkasRemux.pct = 0
    BerkasRemux.audio = false
    val job = BerkasRemux.scope.launch {
        val res = try {
            remuxEntry(app, tr, m, kotlin.coroutines.coroutineContext[Job]) { BerkasRemux.pct = it }
        } catch (ex: Exception) {
            RemuxOutcome(false, error = app.getString(R.string.berkas_remux_fail, ex.message.orEmpty()))
        }
        withContext(Dispatchers.Main) {
            BerkasRemux.name = null
            BerkasRemux.job = null
            onFinished()
            val short = res.space
            if (short != null) {
                BerkasRemux.spaceAlert = short // v0.36.367: peringatan ruang berupa dialog
                return@withContext
            }
            val msg = when {
                res.ok -> app.getString(R.string.berkas_remux_done)
                res.cancelled -> app.getString(R.string.berkas_remux_cancelled)
                else -> res.error
            }
            Toast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        }
    }
    BerkasRemux.job = job
}

/** v0.36.132: ambil suara jadi .m4a; memakai tempat dan dialog progres yang sama dengan pengubahan ke MP4 (satu pekerjaan saja). Lihat [launchRemux] untuk [onFinished]. */
internal fun launchAudio(ctx: Context, t: Uri, m: Entry, onFinished: () -> Unit) {
    if (BerkasRemux.name != null) {
        Toast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
        return
    }
    val app = ctx.applicationContext
    val tr: Uri = t
    BerkasRemux.name = m.name
    BerkasRemux.pct = 0
    BerkasRemux.audio = true
    val job = BerkasRemux.scope.launch {
        val res = try {
            audioEntry(app, tr, m, kotlin.coroutines.coroutineContext[Job]) { BerkasRemux.pct = it }
        } catch (ex: Exception) {
            RemuxOutcome(false, error = app.getString(R.string.berkas_audio_fail, ex.message.orEmpty()))
        }
        withContext(Dispatchers.Main) {
            BerkasRemux.name = null
            BerkasRemux.job = null
            onFinished()
            val msg = when {
                res.ok -> app.getString(R.string.berkas_audio_done)
                res.cancelled -> app.getString(R.string.berkas_remux_cancelled)
                else -> res.error
            }
            Toast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        }
    }
    BerkasRemux.job = job
}
