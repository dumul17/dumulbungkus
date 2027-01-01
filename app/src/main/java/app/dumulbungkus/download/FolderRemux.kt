package app.dumulbungkus.download

import android.content.Context
import android.provider.OpenableColumns
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.FreeName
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
    private val private: Boolean,
    private val retargetLedger: (String?, String?, Long) -> Unit,
    private val failure: () -> IOException,
) {
    /** v0.36.800: dilapori saat file utuh berganti nama karena diubah atau digabung. */
    var onRenamed: (lama: String, baru: String) -> Unit = { _, _ -> }

    // v0.36.681: nama berkas penyamaran tidak masuk RemuxLog persisten/logcat; label generik saja
    private fun label(name: String): String = if (private) "(penyamaran)" else name

    // v0.36.743: berkas .part baru hanya ditulis kalau terbukti 0 byte
    private fun terbuktiKosong(d: DocumentFile): Boolean = SafFinal.terbuktiKosong {
        ctx.contentResolver.query(d.uri, arrayOf(OpenableColumns.SIZE), null, null, null)
    }
    private fun reason(e: Exception): String =
        if (private) e.javaClass.simpleName else e.message.orEmpty().ifEmpty { e.javaClass.simpleName }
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
            RemuxLog.add(ctx, "otomatis: ${label(name)} tidak ditemukan atau kosong, dilewati")
            return
        }
        // v0.36.762: bukan video = dilewati diam-diam (tanpa .part, tanpa dialog gagal); file dibiarkan
        TsRemux.sourceProblem(ctx, src.uri)?.let {
            RemuxLog.add(ctx, "otomatis: ${label(name)} dilewati, $it")
            return
        }
        // v0.36.64: MP4 bernama sama (video lain yang nama .ts-nya kembar) tidak ditimpa dan tidak melewati pengubahan:
        // hasilnya diberi nama bebas `nama (2).mp4`, dst.
        val outName = freeName(dir, name.dropLast(3), "mp4") ?: run {
            RemuxLog.fail(ctx, label(name), "isi folder tidak terbaca, .ts dibiarkan")
            return
        }
        var made: DocumentFile? = null
        var good = false
        try {
            val d = dir.createFile("application/octet-stream", SafFinal.partName(outName, private)) ?: run {
                RemuxLog.fail(ctx, label(name), ctx.getString(app.dumulbungkus.R.string.berkas_remux_no_target)) // v0.36.457: dulu diam-diam
                return
            }
            if (!terbuktiKosong(d)) {
                RemuxLog.fail(ctx, label(name), ".part baru tidak terbukti kosong")
                return
            }
            made = d
            onPct(0)
            RemuxLog.add(ctx, "otomatis: ${label(name)} -> ${label(outName)}")
            TsRemux.remux(ctx, src.uri, d.uri, src.length(), private, onPct, cancelled)
            val bad = mp4Problem(d)
            if (bad != null) RemuxLog.fail(ctx, label(name), bad) // v0.36.457: pemeriksa menolak hasilnya; user diberi tahu, bukan hanya logcat
            // v0.36.584: nama final baru dipakai sesudah isi lengkap; gagal ganti nama = .ts dibiarkan
            val partName = d.name
            val actualOut = if (bad == null) publish(dir, d, outName) else null
            good = actualOut != null
            if (bad == null && !good) RemuxLog.fail(ctx, label(name), "ganti nama .part ke MP4 gagal")
            if (good && src.delete()) SafFinal.removed(ctx, src.uri, dir.uri, name) // v0.36.582: sumber hilang diumumkan juga
            else if (good) Log.w(TAG, ".ts tidak bisa dihapus sesudah jadi MP4: ${label(name)}")
            if (actualOut != null) retargetLedger(key, actualOut, sizeOf(d)) // v0.36.159
            if (actualOut != null) onRenamed(name, actualOut)
            if (actualOut != null) SafFinal.publish(ctx, d.uri, dir.uri, actualOut, "video/mp4", partName) // v0.36.582
        } catch (e: TsRemux.Cancelled) {
            RemuxLog.add(ctx, "otomatis: ${label(name)} dibatalkan, .ts dibiarkan")
        } catch (e: Exception) {
            Log.w(TAG, "ubah ke MP4 gagal, .ts dibiarkan: ${label(name)} (${reason(e)})")
            RemuxLog.fail(ctx, label(name), reason(e)) // v0.36.457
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

    /**
     * v0.36.584: rename `.part` yang sudah ditutup dan lolos periksa (atau `.dash` satu bagian) ke [finalName]; null = gagal. Ditulis langsung ke
     * nama final, ukuran di filesystem bisa tertahan 0 (terbukti di HP Android 13) sampai berkas diganti nama.
     */
    private fun publish(dir: DocumentFile, d: DocumentFile, finalName: String): String? = SafFinal.renamePart(ctx, dir, d, finalName)

    /** v0.36.457: ukuran [d] yang tidak percaya satu bacaan: `DocumentFile.length()` atau yang terbesar dari [TsRemux.bestSize]. */
    private fun sizeOf(d: DocumentFile): Long = maxOf(d.length(), TsRemux.bestSize(ctx, d.uri))

    /** Nama bebas di [dir]: `base.ext`, atau `base (2).ext` dan seterusnya kalau sudah dipakai. Daftar tidak terbaca = gagal. */
    private fun freeName(dir: DocumentFile, base: String, ext: String): String? {
        // v0.36.736 (M4): isi folder dibaca sekali; sisa .part/.ppart ikut memesan nama
        val used = SafFinal.namaAnak(ctx, dir.uri)?.mapTo(HashSet()) { it.lowercase() } ?: return null
        return FreeName.bebas(FreeName.kandidatStem(base, ext), maksCek = 98) { PartNames.dipakai(it, used) }
            ?: FreeName.stemNumbered(base, ext, 99)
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
                // v0.36.802 (M7): lewat pagar nama final yang sama dengan jalur lain; ditolak = .dash dibiarkan
                val actual = mp4?.let { publish(dir, src, it) }
                if (actual != null) {
                    onPct(100)
                    retargetLedger(key, actual, size) // v0.36.159; nama aktual (M13)
                    onRenamed(name, actual)
                    SafFinal.publish(ctx, src.uri, dir.uri, actual, "video/mp4", name) // v0.36.582+583: nama .dash lama dibersihkan
                } else {
                    RemuxLog.fail(ctx, label(name), "ganti nama .dash ke MP4 gagal") // v0.36.457: dulu diam-diam
                }
                return
            }
            val mp4 = freeName(dir, base, "mp4") ?: throw java.io.IOException("isi folder tidak terbaca")
            val d = dir.createFile("application/octet-stream", SafFinal.partName(mp4, private)) ?: return
            if (!terbuktiKosong(d)) {
                RemuxLog.fail(ctx, label(name), ".part baru tidak terbukti kosong")
                return
            }
            made = d
            onPct(0)
            RemuxLog.add(ctx, "otomatis .dash: ${label(name)} -> ${label(mp4)} (${parts.size} bagian)")
            TsRemux.muxDash(ctx, src.uri, parts, d.uri, size, onPct, cancelled, private)
            val bad = mp4Problem(d)
            if (bad != null) why = bad
            val partName = d.name
            val actualMp4 = if (bad == null) publish(dir, d, mp4) else null // v0.36.584
            good = actualMp4 != null
            if (bad == null && !good) why = "ganti nama .part ke MP4 gagal"
            if (good && src.delete()) SafFinal.removed(ctx, src.uri, dir.uri, name)
            else if (good) Log.w(TAG, ".dash tidak bisa dihapus sesudah jadi MP4: ${label(name)}")
            if (actualMp4 != null) retargetLedger(key, actualMp4, sizeOf(d)) // v0.36.159
            if (actualMp4 != null) onRenamed(name, actualMp4)
            if (actualMp4 != null) SafFinal.publish(ctx, d.uri, dir.uri, actualMp4, "video/mp4", partName) // v0.36.582
        } catch (e: TsRemux.Cancelled) {
            stop = true
        } catch (e: Exception) {
            Log.w(TAG, "gabung video dan suara gagal: ${label(name)} (${reason(e)})")
            why = reason(e)
        } finally {
            if (!good) runCatching { made?.delete() }
        }
        if (!good && !stop) {
            RemuxLog.add(ctx, "gabung .dash gagal ($why), coba pecah jadi video dan suara: ${label(name)}")
            val split = splitDash(dir, src, base, size, cancelled)
            if (!split) RemuxLog.fail(ctx, label(name), "gabung video dan suara gagal ($why), memecahnya juga gagal") // v0.36.457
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
        val finals = ArrayList<String>() // v0.36.584: nama final tiap potongan, dipakai sesudah semuanya lengkap
        try {
            for ((i, p) in parts.withIndex()) {
                val final = (if (i == 0) freeName(dir, "$base video", "mp4") else freeName(dir, "$base suara", "m4a"))
                    ?: throw java.io.IOException("isi folder tidak terbaca")
                finals.add(final)
                val created = dir.createFile("application/octet-stream", SafFinal.partName(final, private))
                val d = created ?: throw failure()
                if (!terbuktiKosong(d)) throw failure()
                made.add(d)
                DashFile.copyRange(ctx, src.uri, p[0], p[1], d.uri, cancelled)
                // v0.36.109: .dash dihapus sesudah ini, jadi tiap potongan harus tiba di tujuan sepanjang aslinya
                TsRemux.sizeProblem(ctx, d.uri, p[1])?.let { throw java.io.IOException(it) } // v0.36.457: beberapa bacaan, bukan satu d.length()
            }
            // v0.36.584 r2: terbitkan semuanya dulu, umumkan sesudahnya; gagal di tengah tidak meninggalkan entri hantu
            val published = made.withIndex().map { (i, d) ->
                val partName = d.name
                val actual = publish(dir, d, finals[i]) ?: throw java.io.IOException("ganti nama .part gagal: ${label(finals[i])}")
                Triple(d, actual, partName)
            }
            for ((d, actual, partName) in published) SafFinal.publish(ctx, d.uri, dir.uri, actual, null, partName) // v0.36.582
            src.name?.let { onRenamed(it, published.first().second) } // v0.36.800: sorot videonya
            if (src.delete()) SafFinal.removed(ctx, src.uri, dir.uri, src.name) else Log.w(TAG, ".dash tidak bisa dihapus sesudah dipecah: ${label(base)}")
            Log.i(TAG, "gabung gagal, dipecah jadi video dan suara: ${label(base)}")
            return true
        } catch (e: Exception) {
            for (d in made) runCatching { d.delete() }
            Log.w(TAG, "memecah .dash gagal, .dash dibiarkan: ${label(base)} (${reason(e)})")
            RemuxLog.add(ctx, "memecah .dash gagal: ${label(base)} (${reason(e)})")
            return false
        }
    }

    private companion object {
        private const val TAG = "PartId" // sama dengan TAG FolderSink: tag logcat tidak berubah
    }
}
