package app.dumulbungkus.storage

import android.content.Context
import app.dumulbungkus.extract.LinkFinder
import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.extract.Sources
import org.json.JSONArray
import org.json.JSONObject

/** Satu link share yang pernah berhasil di-Cek. */
data class HistoryItem(
    val link: String,
    val title: String,
    val fileCount: Int,
    val totalBytes: Long,
    val time: Long,
    /** [LinkSource.id] sumber link ini; data lama (tanpa penanda) = TeraBox. */
    val source: String = Sources.DEFAULT_ID,
)

/**
 * Riwayat link, disimpan di SharedPreferences privat app (allowBackup mati, jadi tidak ikut backup).
 * Terbaru di atas, link yang sama tidak dobel, maksimal [MAX] item.
 */
object History {
    private const val KEY = "history"
    private const val MAX = 30

    private fun prefs(ctx: Context) = AppPrefs.sp(ctx)

    // Cache per isi mentah (lihat Sessions.load): komposisi tidak mem-parse ulang JSON yang sama
    @Volatile private var loadCache: Pair<String, List<HistoryItem>>? = null

    fun load(ctx: Context): List<HistoryItem> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        loadCache?.let { if (it.first == raw) return it.second }
        return parse(raw).also { loadCache = raw to it }
    }

    private fun parse(raw: String): List<HistoryItem> {
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val link = o.optString("link")
                if (link.isEmpty()) {
                    null
                } else {
                    HistoryItem(
                        link,
                        o.optString("title"),
                        o.optInt("count"),
                        o.optLong("bytes"),
                        o.optLong("time"),
                        o.optString("source").ifEmpty { Sources.DEFAULT_ID },
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** Catat link yang baru berhasil di-Cek; kalau sudah ada, dipindah ke paling atas. */
    @Synchronized
    fun add(ctx: Context, link: String, info: ShareInfo) {
        val clean = (LinkFinder.find(link) ?: link).trim()
        if (clean.isEmpty()) return
        val key = keyOf(clean)
        val item = HistoryItem(
            link = clean,
            title = info.title,
            fileCount = info.files.size,
            totalBytes = info.files.sumOf { it.size },
            time = System.currentTimeMillis(),
            source = Sources.idOf(clean),
        )
        save(ctx, (listOf(item) + load(ctx).filter { keyOf(it.link) != key }).take(MAX))
    }

    @Synchronized
    fun remove(ctx: Context, link: String) {
        val key = keyOf(link)
        save(ctx, load(ctx).filter { keyOf(it.link) != key })
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /** Untuk cadangan: isi riwayat apa adanya (larik JSON). */
    fun exportRaw(ctx: Context): String = prefs(ctx).getString(KEY, null) ?: "[]"

    /** Untuk cadangan: gabungkan riwayat dari berkas dengan yang ada; link sama dipakai yang terbaru, maksimal [MAX]. */
    @Synchronized
    fun mergeRaw(ctx: Context, raw: String) {
        val merged = (parse(raw) + load(ctx)).sortedByDescending { it.time }
        val seen = HashSet<String>()
        save(ctx, merged.filter { seen.add(keyOf(it.link)) }.take(MAX))
    }

    private fun save(ctx: Context, items: List<HistoryItem>) {
        val arr = JSONArray()
        for (h in items) {
            arr.put(
                JSONObject()
                    .put("link", h.link)
                    .put("title", h.title)
                    .put("count", h.fileCount)
                    .put("bytes", h.totalBytes)
                    .put("time", h.time)
                    .put("source", h.source),
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    /** Kunci pembanding: kode share-nya (bentuk link boleh beda, kodenya sama). Aturannya milik tiap sumber. */
    private fun keyOf(link: String): String = Sources.keyOf(link)
}
