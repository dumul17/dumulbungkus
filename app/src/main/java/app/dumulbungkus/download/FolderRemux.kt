package app.dumulbungkus.download

import android.content.Context
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.media.DashFile
import java.io.IOException
import app.dumulbungkus.media.RemuxLog
import app.dumulbungkus.media.TsRemux

/**
 * v0.36.209 (remux C langkah 3): keluarga remux jalur folder (`.ts` HLS jadi MP4, `.dash` Facebook digabung) pindah verbatim dari
 * [FolderSink]. Badan fungsi tidak berubah; nama parameter konstruktor sengaja sama dengan nama yang dulu dibaca dari sink.
 * [retargetLedger] dan [failure] lambda: ledger/`store` tetap milik [FolderSink] dan pesan galat tetap satu sumber. Dulu sink
 * memegang kelas ini dan mendelegasikan `afterComplete` (kontrak [FolderTarget]); sejak langkah 4 (di bawah) tidak lagi.
 *
 * v0.36.210 (langkah 4): `DownloadService` yang membuat kelas ini per unduhan folder dan menyerahkan [afterComplete]-nya ke
 * [ZipDownloader.downloadToFolder]; [retargetLedger] diteruskan dari [FolderSink.retargetLedger] (ledger tetap milik sink),
 * [failure] dibuat service dari `R.string.err_cannot_write`. [FolderSink] tidak lagi tahu remux dan tidak punya `convertTs`.
 */
internal class FolderRemux(
    private val ctx: Context,
    private val convertTs: Boolean,
    private val retargetLedger: (String?, String?, Long) -> Unit,
    private val failure: () -> IOException,
) {
    /**
     * v0.36.23: file HLS `.ts` yang baru utuh diubah ke `.mp4` di folder yang sama ([TsRemux], tanpa sandi ulang); `.ts` dihapus
     * hanya kalau MP4-nya jadi dan tidak kosong. Nama MP4 sudah dipakai = tidak menimpa, hasilnya `nama (2).mp4` (v0.36.64). Gagal atau dibatalkan =
     * MP4 setengah jadi dibuang, `.ts` tetap utuh (bisa diubah manual dari tab Berkas). Tidak pernah melempar.
     */
    fun afterComplete(done: CompletedFile?, onPct: (Int) -> Unit, cancelled: () -> Boolean) {
        val dir = done?.dir ?: return
        val name = done.name
        val key = done.key
        if (name.endsWith(".${DashMark.EXT}", ignoreCase = true)) {
            afterDash(dir, name, key, onPct, cancelled) // v0.36.25: video + suara Facebook; tidak ikut saklar convertTs (file .dash tidak bisa diputar)
            return
        }
        if (!convertTs || !name.endsWith(".ts", ignoreCase = true)) return
        val src = dir.findFile(name)?.takeIf { it.isFile && it.length() > 0L } ?: run {
            RemuxLog.add(ctx, "otomatis: $name tidak ditemukan atau kosong, dilewati")
            return
        }
        // v0.36.64: MP4 bernama sama (video lain yang nama .ts-nya kembar) tidak ditimpa dan tidak melewati pengubahan:
        // hasilnya diberi nama bebas `nama (2).mp4`, dst.
        val outName = freeName(dir, name.dropLast(3), "mp4")
        var made: DocumentFile? = null
        var good = false
        try {
            val d = dir.createFile("video/mp4", outName) ?: run {
                RemuxLog.fail(ctx, name, ctx.getString(app.dumulbungkus.R.string.berkas_remux_no_target)) // v0.36.457: dulu diam-diam
                return
            }
            made = d
            onPct(0)
            // v0.36.575 (M13): nama aktual dari penyedia, bukan yang diminta
            val actualOut = d.name?.takeIf { it.isNotEmpty() } ?: outName
            RemuxLog.add(ctx, "otomatis: $name -> $actualOut")
            TsRemux.remux(ctx, src.uri, d.uri, src.length(), onPct, cancelled)
            val bad = mp4Problem(d)
            good = bad == null
            if (bad != null) RemuxLog.fail(ctx, name, bad) // v0.36.457: pemeriksa menolak hasilnya; user diberi tahu, bukan hanya logcat
            if (good && src.delete()) SafFinal.announce(ctx, src.uri, dir.uri, name, removed = true) // v0.36.582: sumber hilang diumumkan juga
            else if (good) Log.w(TAG, ".ts tidak bisa dihapus sesudah jadi MP4: $name")
            if (good) retargetLedger(key, actualOut, sizeOf(d)) // v0.36.159
            if (good) SafFinal.announce(ctx, d.uri, dir.uri, actualOut, "video/mp4") // v0.36.582
        } catch (e: TsRemux.Cancelled) {
            RemuxLog.add(ctx, "otomatis: $name dibatalkan, .ts dibiarkan")
        } catch (e: Exception) {
            Log.w(TAG, "ubah ke MP4 gagal, .ts dibiarkan: $name (${e.message})")
            RemuxLog.fail(ctx, name, e.message.orEmpty().ifEmpty { e.javaClass.simpleName }) // v0.36.457
        } finally {
            if (!good) runCatching { made?.delete() }
        }
    }

    /**
     * v0.36.111: gerbang terakhir sebelum sumber (`.ts`/`.dash`) dihapus: MP4 tidak kosong DAN kerangka kotaknya utuh
     * ([TsRemux.structureGateProblem]). Dulu cukup "> 0 byte", jadi MP4 terpotong yang lolos dari pemeriksa di [TsRemux]
     * tetap menghapus sumbernya. v0.36.562 (M12): MP4 yang tidak bisa diperiksa juga menolak — belum terbukti utuh
     * bukan alasan menghapus satu-satunya salinan sumber.
     */
    private fun mp4Problem(d: DocumentFile): String? {
        // v0.36.457: `d.length()` (kolom SIZE penyedia) bisa basi 0 sesudah ditulis; yang dipakai ukuran terbesar dari beberapa sumber
        if (sizeOf(d) <= 0L && TsRemux.readableBytes(ctx, d.uri) <= 0L) return "MP4 hasil kosong (metadata 0 dan isinya tidak terbaca)"
        val problem = TsRemux.structureGateProblem(ctx, d.uri) ?: return null
        Log.w(TAG, "MP4 hasil ditolak, sumber dibiarkan: $problem")
        return problem
    }

    /** v0.36.457: ukuran [d] yang tidak percaya satu bacaan: `DocumentFile.length()` atau yang terbesar dari [TsRemux.bestSize]. */
    private fun sizeOf(d: DocumentFile): Long = maxOf(d.length(), TsRemux.bestSize(ctx, d.uri))

    /** Nama bebas di [dir]: `base.ext`, atau `base (2).ext` dan seterusnya kalau sudah dipakai. */
    private fun freeName(dir: DocumentFile, base: String, ext: String): String {
        var n = "$base.$ext"
        var i = 2
        while (dir.findFile(n) != null && i < 100) {
            n = "$base ($i).$ext"
            i++
        }
        return n
    }

    /**
     * v0.36.25: file `.dash` (MP4 video lalu MP4 suara dari Facebook, berurutan) digabung jadi `nama.mp4` ([TsRemux.muxDash]); `.dash`
     * dihapus hanya kalau MP4-nya jadi dan tidak kosong. Isinya cuma satu MP4 (video tanpa suara) = cukup diganti namanya. Gabung
     * gagal (mis. codec VP9 tidak diterima MP4 bawaan Android) = dipecah jadi `nama video.mp4` dan `nama suara.m4a` yang bisa
     * diputar sendiri-sendiri, supaya unduhan tidak sia-sia. Dibatalkan = `.dash` dibiarkan. Tidak pernah melempar.
     */
    private fun afterDash(dir: DocumentFile, name: String, key: String?, onPct: (Int) -> Unit, cancelled: () -> Boolean) {
        val src = dir.findFile(name)?.takeIf { it.isFile && it.length() > 0L } ?: return
        val base = name.dropLast(DashMark.EXT.length + 1)
        val size = src.length()
        var made: DocumentFile? = null
        var good = false
        var stop = false
        var why = "" // v0.36.457: sebab gabung gagal, untuk laporan kalau memecah pun gagal
        try {
            val parts = DashFile.parts(ctx, src.uri, size)
            if (parts.size < 2) {
                val mp4 = freeName(dir, base, "mp4")
                if (src.renameTo(mp4)) {
                    onPct(100)
                    val actual = src.name?.takeIf { it.isNotEmpty() } ?: mp4
                    retargetLedger(key, actual, size) // v0.36.159; nama aktual (M13)
                    SafFinal.announce(ctx, src.uri, dir.uri, actual, "video/mp4", oldDisplayName = name) // v0.36.582+583: nama .dash lama dibersihkan
                } else {
                    RemuxLog.fail(ctx, name, "ganti nama .dash ke MP4 gagal") // v0.36.457: dulu diam-diam
                }
                return
            }
            val mp4 = freeName(dir, base, "mp4")
            val d = dir.createFile("video/mp4", mp4) ?: return
            made = d
            onPct(0)
            val actualMp4 = d.name?.takeIf { it.isNotEmpty() } ?: mp4 // v0.36.575 (M13): nama aktual
            RemuxLog.add(ctx, "otomatis .dash: $name -> $actualMp4 (${parts.size} bagian)")
            TsRemux.muxDash(ctx, src.uri, parts, d.uri, size, onPct, cancelled)
            val bad = mp4Problem(d)
            good = bad == null
            if (bad != null) why = bad
            if (good && src.delete()) SafFinal.announce(ctx, src.uri, dir.uri, name, removed = true)
            else if (good) Log.w(TAG, ".dash tidak bisa dihapus sesudah jadi MP4: $name")
            if (good) retargetLedger(key, actualMp4, sizeOf(d)) // v0.36.159
            if (good) SafFinal.announce(ctx, d.uri, dir.uri, actualMp4, "video/mp4") // v0.36.582
        } catch (e: TsRemux.Cancelled) {
            stop = true
        } catch (e: Exception) {
            Log.w(TAG, "gabung video dan suara gagal: $name (${e.message})")
            why = e.message.orEmpty().ifEmpty { e.javaClass.simpleName }
        } finally {
            if (!good) runCatching { made?.delete() }
        }
        if (!good && !stop) {
            RemuxLog.add(ctx, "gabung .dash gagal ($why), coba pecah jadi video dan suara: $name")
            val split = splitDash(dir, src, base, size, cancelled)
            if (!split) RemuxLog.fail(ctx, name, "gabung video dan suara gagal ($why), memecahnya juga gagal") // v0.36.457
            if (!dir.findFile(name).let { it != null && it.isFile }) retargetLedger(key, null, 0L) // v0.36.159: .dash dipecah jadi dua berkas: tidak bisa dilacak satu nama
        }
    }

    /** Cadangan [afterDash]: tiap MP4 di dalam `.dash` disalin jadi file sendiri; `.dash` dihapus hanya kalau semuanya berhasil. */
    private fun splitDash(dir: DocumentFile, src: DocumentFile, base: String, size: Long, cancelled: () -> Boolean): Boolean {
        val parts = try {
            DashFile.parts(ctx, src.uri, size)
        } catch (_: Exception) {
            return false
        }
        if (parts.size < 2) return false
        val made = ArrayList<DocumentFile>()
        try {
            for ((i, p) in parts.withIndex()) {
                val created = if (i == 0) {
                    dir.createFile("video/mp4", freeName(dir, "$base video", "mp4"))
                } else {
                    dir.createFile("application/octet-stream", freeName(dir, "$base suara", "m4a"))
                }
                val d = created ?: throw failure()
                made.add(d)
                DashFile.copyRange(ctx, src.uri, p[0], p[1], d.uri, cancelled)
                // v0.36.109: .dash dihapus sesudah ini, jadi tiap potongan harus tiba di tujuan sepanjang aslinya
                TsRemux.sizeProblem(ctx, d.uri, p[1])?.let { throw java.io.IOException(it) } // v0.36.457: beberapa bacaan, bukan satu d.length()
            }
            for (d in made) SafFinal.announce(ctx, d.uri, dir.uri, d.name) // v0.36.582: potongan final diumumkan
            if (src.delete()) SafFinal.announce(ctx, src.uri, dir.uri, src.name, removed = true) else Log.w(TAG, ".dash tidak bisa dihapus sesudah dipecah: $base")
            Log.i(TAG, "gabung gagal, dipecah jadi video dan suara: $base")
            return true
        } catch (e: Exception) {
            for (d in made) runCatching { d.delete() }
            Log.w(TAG, "memecah .dash gagal, .dash dibiarkan: $base (${e.message})")
            RemuxLog.add(ctx, "memecah .dash gagal: $base (${e.message})")
            return false
        }
    }

    private companion object {
        private const val TAG = "PartId" // sama dengan TAG FolderSink: tag logcat tidak berubah
    }
}
