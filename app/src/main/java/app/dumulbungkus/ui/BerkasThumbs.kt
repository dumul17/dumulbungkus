package app.dumulbungkus.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Point
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * v0.36.326 (bedah BerkasScreen batch 6): gambar mini dipindah verbatim dari BerkasScreen.kt ([Thumbs], [rememberThumb]).
 * Satu-satunya ubahan: `private` jadi `internal` untuk keduanya. [iconFor] tetap di layar (pasangan [TileContent], batch 9).
 */

/** Gambar mini dari penyedia dokumen (SAF), tanpa dependensi tambahan; cache memori kecil, gagal sekali tidak dicoba lagi. */
internal object Thumbs {
    private val cache = object : LruCache<String, Bitmap>(24 * 1024) { // satuan KB
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failed = HashSet<String>()

    // v0.35.107: membuka video itu berat; paling banyak dua frame diambil bersamaan, sisanya antre
    private val videoGate = java.util.concurrent.Semaphore(2)

    fun peek(key: String): Bitmap? = cache.get(key)

    fun load(ctx: Context, uri: Uri, key: String, video: Boolean = false): Bitmap? {
        cache.get(key)?.let { return it }
        synchronized(failed) { if (key in failed) return null }
        var bmp: Bitmap? = try {
            DocumentsContract.getDocumentThumbnail(ctx.contentResolver, uri, Point(320, 320), null)
        } catch (e: Exception) {
            null
        }
        // video: kebanyakan penyedia (termasuk penyimpanan internal) tidak memberi gambar mini, jadi ambil satu frame sendiri
        if (bmp == null && video) bmp = videoFrame(ctx, uri)
        if (bmp != null) cache.put(key, bmp) else synchronized(failed) { failed.add(key) }
        return bmp
    }

    /** Satu frame dari video (sekitar 10% dari durasi, paling jauh detik ke-3: menghindari frame hitam di awal), dikecilkan ke 320 px. */
    private fun videoFrame(ctx: Context, uri: Uri): Bitmap? {
        videoGate.acquireUninterruptibly()
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(ctx, uri)
            val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val atUs = if (ms > 0L) minOf(ms * 100L, 3_000_000L) else 0L
            val f = mmr.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC) ?: mmr.getFrameAtTime()
            f?.let { shrink(it, 320) }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
            videoGate.release()
        }
    }

    private fun shrink(b: Bitmap, max: Int): Bitmap {
        val m = maxOf(b.width, b.height)
        if (m <= max) return b
        val k = max.toFloat() / m
        val out = Bitmap.createScaledBitmap(b, (b.width * k).toInt().coerceAtLeast(1), (b.height * k).toInt().coerceAtLeast(1), true)
        if (out !== b) b.recycle()
        return out
    }
}

/** Gambar mini (kalau ada) dari penyedia dokumen untuk satu entri; null selama belum dimuat atau tidak tersedia. */
@Composable
internal fun rememberThumb(tree: Uri, e: Entry): ImageBitmap? {
    val ctx = LocalContext.current
    // v0.36.65: kunci memuat ukuran dan tanggal ubah: file baru yang bernama/berjalur sama tidak lagi memakai gambar mini file lama
    val key = docUri(tree, e).toString() + "|" + e.size + "|" + e.modified
    val thumb by produceState<ImageBitmap?>(Thumbs.peek(key)?.asImageBitmap(), key) {
        if (value == null && (e.canThumb || e.isVideo)) {
            value = withContext(Dispatchers.IO) { Thumbs.load(ctx, docUri(tree, e), key, e.isVideo)?.asImageBitmap() }
        }
    }
    return thumb
}
