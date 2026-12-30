package app.dumulbungkus.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.dumulbungkus.R
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.media.AudioExtract
import app.dumulbungkus.media.RemuxLog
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

    /**
     * v0.36.457: pengubahan ke MP4 yang gagal (dari tab Berkas ATAU dari unduhan folder yang jalan diam-diam di Service); dialog
     * tampil selama tidak null, dengan tombol Kirim log. Diisi lewat [RemuxLog.onFailure], jadi Service tidak perlu tahu layar.
     */
    var failAlert by mutableStateOf<RemuxLog.Failure?>(null)

    init {
        RemuxLog.onFailure = { failAlert = it }
    }
}

internal class RemuxOutcome(
    val ok: Boolean,
    val cancelled: Boolean = false,
    val error: String = "",
    /** v0.36.367: (butuh, sisa) byte kalau ditolak karena ruang kurang; layar menampilkannya sebagai dialog, bukan toast. */
    val space: Pair<Long, Long>? = null,
    /** v0.36.457: sebab gagal tanpa awalan "Gagal mengubah ke MP4:", untuk dialog gagal. Kosong = pakai [error]. */
    val reason: String = "",
)

/**
 * v0.36.457: teks laporan untuk tombol Kirim log: versi app dan perangkat, file dan sebab yang sedang ditampilkan, lalu catatan
 * [RemuxLog] (codec/trek yang terbaca, semua bacaan ukuran hasil, tahap yang gagal). Dipotong ke ekornya supaya muat dikirim.
 */
internal fun remuxLogText(ctx: Context, f: RemuxLog.Failure): String {
    val ver = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    } catch (_: Exception) {
        "?"
    }
    val head = "DumulBungkus $ver | Android ${android.os.Build.VERSION.RELEASE} (SDK ${android.os.Build.VERSION.SDK_INT}) | " +
        "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\nFile: ${f.name}\nSebab: ${f.reason}\n--- log remux ---\n"
    return head + RemuxLog.read(ctx).takeLast(60_000)
}

/** v0.36.457: kirim [remuxLogText] lewat lembar bagikan (teks biasa: tempel ke chat atau salin). */
internal fun sendRemuxLog(ctx: Context, f: RemuxLog.Failure) {
    try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, ctx.getString(R.string.berkas_remux_log_subject))
            putExtra(Intent.EXTRA_TEXT, remuxLogText(ctx, f))
        }
        ctx.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (ex: Exception) {
        GlassToast.makeText(ctx, R.string.berkas_no_app, Toast.LENGTH_SHORT).show()
    }
}

/** Nama `base.mp4` kalau bebas di folder [parent], kalau tidak `base (2).mp4`, `base (3).mp4`, dst. */
private fun freeMp4Name(ctx: Context, parent: Uri, base: String, ext: String = "mp4"): String? {
    val used = SafFinal.namaAnak(ctx, parent)?.mapTo(HashSet()) { it.lowercase() } ?: return null // gagal dibaca, bukan kosong
    return FreeName.bebas(FreeName.kandidatStem(base, ext), maksCek = 998) { PartNames.dipakai(it, used) }
        ?: FreeName.stemNumbered(base, ext, 999)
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
    TsRemux.sourceProblem(ctx, docUri(tree, e))?.let {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, it), reason = it)
    }
    // v0.36.64: tidak mengandalkan penyedia dokumen untuk nama kembar (sebagian menimpa): pilih nama bebas sendiri
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'))
        ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_no_target)), reason = ctx.getString(R.string.berkas_remux_no_target))
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "application/octet-stream", SafFinal.partName(outName))
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(
        false,
        error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_no_target)),
        reason = ctx.getString(R.string.berkas_remux_no_target),
    )
    if (!SafFinal.terbuktiKosongUri(ctx, dst)) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ctx.getString(R.string.berkas_remux_no_target)), reason = ctx.getString(R.string.berkas_remux_no_target))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        TsRemux.remux(ctx, docUri(tree, e), dst, e.size, false, onPct) { job?.isActive == false } // manual dari Berkas: bukan konteks penyamaran
        // v0.36.666 (O1): nama .part aktual ditangkap SEBELUM rename; sesudah rename
        // SafFinal.actualName(dst) membaca nama final, hantu .part tidak pernah dibersihkan
        val partActual = SafFinal.actualName(ctx, dst, SafFinal.partName(outName))
        SafFinal.publishPart(ctx, dst, parent, outName, "video/mp4", partActual) // v0.36.584+583
            ?: throw java.io.IOException("ganti nama .part gagal")
        RemuxOutcome(true)
    } catch (c: TsRemux.Cancelled) {
        dropDst()
        RemuxOutcome(false, cancelled = true)
    } catch (f: TsRemux.Fail) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, f.message.orEmpty()), reason = f.message.orEmpty())
    } catch (ex: Exception) {
        dropDst()
        RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_fail, ex.message.orEmpty()), reason = ex.message.orEmpty())
    }
}

/** v0.36.132: ambil suara [e] jadi `.m4a` di folder yang sama; file asli tidak disentuh. Hasil setengah jadi dihapus. Jalankan di IO. */
internal fun audioEntry(ctx: Context, tree: Uri, e: Entry, job: Job?, onPct: (Int) -> Unit): RemuxOutcome {
    if (e.parentId.isEmpty()) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_remux_no_parent))
    val parent = DocumentsContract.buildDocumentUriUsingTree(tree, e.parentId)
    val outName = freeMp4Name(ctx, parent, e.name.substringBeforeLast('.'), "m4a")
        ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dst = try {
        DocumentsContract.createDocument(ctx.contentResolver, parent, "application/octet-stream", SafFinal.partName(outName))
    } catch (ex: SecurityException) {
        return RemuxOutcome(false, error = ctx.getString(R.string.berkas_no_write))
    } catch (ex: Exception) {
        null
    } ?: return RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ctx.getString(R.string.berkas_remux_no_target)))
    if (!SafFinal.terbuktiKosongUri(ctx, dst)) return RemuxOutcome(false, error = ctx.getString(R.string.berkas_audio_fail, ctx.getString(R.string.berkas_remux_no_target)))
    val dropDst = {
        try {
            DocumentsContract.deleteDocument(ctx.contentResolver, dst)
        } catch (_: Exception) {
        }
    }
    return try {
        AudioExtract.extract(ctx, docUri(tree, e), dst, onPct) { job?.isActive == false }
        val partActual = SafFinal.actualName(ctx, dst, SafFinal.partName(outName)) // v0.36.666 (O1): sebelum rename
        SafFinal.publishPart(ctx, dst, parent, outName, "audio/mp4", partActual) // v0.36.584+583
            ?: throw java.io.IOException("ganti nama .part gagal")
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
        GlassToast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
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
            GlassToast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
            if (!res.ok && !res.cancelled) {
                // v0.36.457: toast hilang dalam beberapa detik dan tidak bisa dikirim; dialog + Kirim log untuk kegagalan nyata
                val why = res.reason.ifEmpty { res.error }
                RemuxLog.add(app, "manual: ${m.name} gagal: $why")
                BerkasRemux.failAlert = RemuxLog.Failure(m.name, why)
            }
        }
    }
    BerkasRemux.job = job
}

/** v0.36.132: ambil suara jadi .m4a; memakai tempat dan dialog progres yang sama dengan pengubahan ke MP4 (satu pekerjaan saja). Lihat [launchRemux] untuk [onFinished]. */
internal fun launchAudio(ctx: Context, t: Uri, m: Entry, onFinished: () -> Unit) {
    if (BerkasRemux.name != null) {
        GlassToast.makeText(ctx, R.string.berkas_remux_busy, Toast.LENGTH_SHORT).show()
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
            GlassToast.makeText(app, msg, if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
        }
    }
    BerkasRemux.job = job
}
