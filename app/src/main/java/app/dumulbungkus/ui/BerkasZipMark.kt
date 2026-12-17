package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipRead
import app.dumulbungkus.storage.DlSession
import java.io.FileInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/*
 * v0.36.329 (bedah BerkasScreen batch 8): penanda zip dipindah verbatim dari BerkasScreen.kt ([Mark], [ZipMark], [ZipMarks],
 * [zipKey], [checkZip], [diagUnfinished], [rememberZipMark], [MetaLine], [ZipMarkText] dan konstanta bacaannya). Satu-satunya
 * ubahan kode: `private` jadi `internal` untuk [rememberZipMark], [MetaLine], [ZipMarkText] ([Mark], [ZipMark], [zipKey],
 * [ZipMarks] sudah `internal` sejak v0.36.328). [checkZip], [diagUnfinished], dan konstanta tetap private.
 */

/** Keadaan satu zip untuk penanda di Berkas. */
internal enum class Mark { OK, INCOMPLETE, TRUNCATED, UNCHECKED, SISA, SISA_PART }

/** [done] dari [total] file dari catatan (keduanya 0 kalau tidak ada catatan atau jumlahnya tidak bisa dihitung). */
internal class ZipMark(val kind: Mark, val done: Int, val total: Int)

private const val BERKAS_MAX_CEN = 4L * 1024 * 1024 // daftar entry zip lebih besar dari ini = tidak bisa dicek (hemat RAM)

/** Zip dianggap baru kalau tanggal ubahnya kurang dari ini; hanya zip baru yang dibaca ulang bertahap (v0.35.38). */
private const val ZIP_BARU_MS = 15L * 60 * 1000

/** Jeda antar bacaan ulang label zip baru: 2, 4, 9 detik (kumulatif 2, 6, 15). */
private val ZIP_BACA_ULANG_MS = longArrayOf(2_000L, 4_000L, 9_000L)

internal fun zipKey(tree: Uri, e: Entry, rec: DlSession?): String =
    docUri(tree, e).toString() + "|" + e.size + "|" + e.modified + "|" + (rec?.paths?.size ?: -1) + "|" + (rec?.time ?: 0L)

/** Cache hasil cek zip (di memori); kunci memuat ukuran, tanggal ubah, dan catatan, jadi zip yang berubah dicek ulang. */
internal object ZipMarks {
    private val cache = LruCache<String, ZipMark>(256)

    /**
     * v0.35.49: naik tiap Berkas ditarik ke bawah. Jadi kunci `produceState` di [rememberZipMark], supaya zip yang
     * bacaan ulang bertahapnya sudah habis (label kosong karena ukuran fd basi, 4.17) dibaca lagi tanpa menunggu atau
     * menutup app.
     */
    val gen = mutableIntStateOf(0)

    /** Kosongkan cache label (hasil Utuh/Belum lengkap) dan minta semua label dibaca ulang. */
    fun clear() {
        cache.evictAll()
        gen.intValue++
    }

    // paling banyak dua zip dibaca bersamaan (daftar entry dimuat ke memori)
    val gate = Semaphore(2)

    fun peek(key: String): ZipMark? = cache.get(key)

    /**
     * [busy] = ada unduhan berjalan saat dibaca. Zip yang sedang ditulis belum punya penutup, jadi hasil Terpotong atau
     * Tidak bisa dicek yang dibaca selagi sibuk hanya foto sesaat: tidak disimpan di cache (v0.35.28), supaya zip yang
     * kemudian selesai dengan utuh tidak terus berlabel Terpotong.
     */
    fun load(ctx: Context, tree: Uri, e: Entry, rec: DlSession?, key: String, busy: Boolean): ZipMark? {
        cache.get(key)?.let { return it }
        val m = checkZip(ctx, tree, e, rec) ?: return null // tidak terbuka: tanpa penanda, dicoba lagi lain kali
        // v0.35.34: Terpotong dan Tidak bisa dicek tidak pernah di-cache (membacanya murah: hanya ujung file), supaya
        // satu bacaan keliru tidak menempel; hasil lain tetap di-cache
        val sementara = m.kind == Mark.TRUNCATED || m.kind == Mark.UNCHECKED
        if (sementara) Log.i("ZipMarks", "baca ${e.name} size=${e.size} kind=${m.kind} busy=$busy rec=${rec != null}")
        if (!sementara) cache.put(key, m)
        return m
    }
}

/**
 * Cek satu zip: hanya membaca ujung file ([ZipDirectory]). Utuh = penutup terbaca, tanpa `_gagal.txt`, dan (kalau ada
 * catatan) jumlah entry tidak kurang dari jumlah file di catatan. Belum lengkap = zip selesai ditulis tapi ada laporan
 * gagal atau entry-nya kurang dari catatan. Tanpa catatan jumlahnya tidak ada pembandingnya: hanya Utuh, atau Belum
 * lengkap (tanpa angka) kalau ada laporan gagal. Jalankan di IO.
 */
private fun checkZip(ctx: Context, tree: Uri, e: Entry, rec: DlSession?): ZipMark? = try {
    ctx.contentResolver.openFileDescriptor(docUri(tree, e), "r")?.use { pfd ->
        val ch = FileInputStream(pfd.fileDescriptor).channel
        // v0.35.40 (4.17): ukuran yang dilihat fd harus sama dengan ukuran di daftar. Kalau beda, salah satunya basi
        // (mis. zip lama bernama sama baru diganti), jadi zip tidak dinilai dulu: tanpa label, bukan label Terpotong yang keliru
        val seen = ch.size()
        if (seen != e.size) {
            Log.i("ZipMarks", "ukuran beda ${e.name} fd=$seen daftar=${e.size}: belum dinilai")
            return@use null
        }
        when (val r = ZipDirectory.read(ch, BERKAS_MAX_CEN)) {
            is ZipRead.Unfinished -> {
                diagUnfinished(ch, e)
                ZipMark(Mark.TRUNCATED, 0, 0)
            }
            is ZipRead.Unreadable, is ZipRead.NotZip -> ZipMark(Mark.UNCHECKED, 0, 0)
            is ZipRead.Listing -> {
                val hasReport = r.entries.containsKey(ZipDirectory.REPORT_NAME)
                val have = r.entries.size - (if (hasReport) 1 else 0)
                if (rec == null) {
                    if (hasReport) ZipMark(Mark.INCOMPLETE, 0, 0) else ZipMark(Mark.OK, 0, 0)
                } else {
                    val total = rec.paths.size
                    if (!hasReport && have >= total) {
                        ZipMark(Mark.OK, total, total)
                    } else {
                        val failed = if (hasReport) ZipDirectory.failedCount(ch, r) else 0
                        val done = when {
                            !hasReport -> have
                            failed > 0 -> total - failed
                            else -> minOf(have, total - 1) // ada laporan tapi jumlah gagalnya tidak terbaca
                        }
                        ZipMark(Mark.INCOMPLETE, done.coerceIn(0, maxOf(total - 1, 0)), total)
                    }
                }
            }
        }
    }
} catch (_: Exception) {
    null
}

/**
 * v0.35.39 (hanya log, 4.17): zip yang ujungnya benar di disk tapi terbaca Terpotong oleh app. Mencatat ukuran dan 22 byte
 * ujung yang dilihat app lewat fd-nya, serta berkas zip yang masih terbuka di proses ini (fd bocor?).
 */
private fun diagUnfinished(ch: java.nio.channels.FileChannel, e: Entry) {
    try {
        val size = ch.size()
        val n = minOf(22L, size).toInt()
        val b = java.nio.ByteBuffer.allocate(n)
        ch.position(size - n)
        while (b.hasRemaining() && ch.read(b) >= 0) { /* isi buffer */ }
        val hex = b.array().joinToString(" ") { "%02x".format(it) }
        val fds = java.io.File("/proc/self/fd").listFiles()?.mapNotNull { f ->
            try { android.system.Os.readlink(f.path) } catch (_: Exception) { null }
        }?.filter { it.endsWith(".zip") || it.contains("DumulTera") } ?: emptyList()
        Log.i("ZipMarks", "unfinished ${e.name} chSize=$size listSize=${e.size} tail=$hex fdZip=$fds")
    } catch (x: Exception) {
        Log.i("ZipMarks", "unfinished diag gagal: $x")
    }
}

/**
 * Penanda untuk satu zip yang kelihatan di layar (null untuk bukan zip atau belum selesai dicek). Saat ada unduhan
 * berjalan [busy], zip yang sedang ditulis memang belum bertutup, jadi "Terpotong" disembunyikan.
 */
@Composable
internal fun rememberZipMark(tree: Uri, e: Entry, rec: DlSession?, busy: Boolean): ZipMark? {
    val ctx = LocalContext.current
    val key = zipKey(tree, e, rec)
    val gen = ZipMarks.gen.intValue // v0.35.49: tarik-ke-bawah menaikkan ini, zip dibaca ulang
    // `busy` ikut jadi kunci: begitu unduhan selesai (busy jadi false) zip dibaca ulang, bukan memakai foto saat ditulis
    val mark by produceState<ZipMark?>(ZipMarks.peek(key), key, busy, gen) {
        value = ZipMarks.peek(key)
        if (value == null) {
            value = withContext(Dispatchers.IO) { ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, key, busy) } }
            // v0.35.38: zip yang baru selesai kadang masih terbaca tanpa penutup (daftar berkas basi); baca ulang
            // bertahap (2, 6, 15 detik sesudah bacaan pertama) selama hasilnya masih Terpotong/Tidak bisa dicek
            if (!busy && (e.size == 0L || System.currentTimeMillis() - e.modified < ZIP_BARU_MS)) {
                for (jeda in ZIP_BACA_ULANG_MS) {
                    val sekarang = value
                    if (sekarang != null && sekarang.kind != Mark.TRUNCATED && sekarang.kind != Mark.UNCHECKED) break
                    delay(jeda)
                    val baru = withContext(Dispatchers.IO) { ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, key, busy) } }
                    if (baru != null) value = baru
                }
            }
        }
    }
    return mark?.takeUnless { busy && it.kind == Mark.TRUNCATED }
}

/** Baris keterangan kecil di bawah nama; untuk file `.part` diberi ikon "belum utuh" di depannya. */
@Composable
internal fun MetaLine(text: String, part: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (part) {
            Icon(
                painter = painterResource(R.drawable.ic_incomplete_circle),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Satu baris penanda zip di bawah nama: Utuh (hijau), Belum lengkap dan Terpotong (merah), Tidak bisa dicek (redup). */
@Composable
internal fun ZipMarkText(m: ZipMark) {
    val text = when (m.kind) {
        Mark.OK -> stringResource(R.string.berkas_mark_ok)
        Mark.INCOMPLETE ->
            if (m.total > 0) stringResource(R.string.berkas_mark_incomplete, m.done, m.total) else stringResource(R.string.berkas_mark_incomplete_plain)
        Mark.TRUNCATED -> stringResource(R.string.berkas_mark_truncated)
        Mark.UNCHECKED -> stringResource(R.string.berkas_mark_unchecked)
        Mark.SISA -> stringResource(R.string.berkas_mark_sisa)
        Mark.SISA_PART -> stringResource(R.string.berkas_mark_sisa_part)
    }
    val color = when (m.kind) {
        Mark.OK -> MaterialTheme.colorScheme.primary
        Mark.INCOMPLETE, Mark.TRUNCATED -> MaterialTheme.colorScheme.error
        Mark.UNCHECKED -> MaterialTheme.colorScheme.onSurfaceVariant
        Mark.SISA, Mark.SISA_PART -> SISA_COLOR
    }
    Text(text = text, style = MaterialTheme.typography.bodySmall, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
