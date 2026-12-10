package app.dumulbungkus

import android.content.Context
import android.os.Bundle
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.36.5: ingatan browser mini ([BrowserActivity]).
 *
 * - Riwayat halaman yang dibuka (terbaru di depan, tanpa duplikat alamat, paling banyak [MAX]); disimpan di SharedPreferences
 *   privat milik app, tidak ikut Cadangan.
 * - [minimized]: keadaan WebView (daftar Kembali/Maju, posisi gulir) yang dititipkan saat browser diminimalkan, di memori
 *   proses saja. Dipakai sekali oleh browser berikutnya yang dibuka dari Beranda; hilang kalau proses app dimatikan
 *   (lalu browser kembali ke halaman terakhir lewat [SniffHeaders.lastPage]).
 */
object BrowserStore {
    class Entry(val url: String, val title: String, val time: Long)

    private const val PREF = "dumulbungkus_browser"
    private const val KEY = "history"
    private const val MAX = 300

    @Volatile
    var minimized: Bundle? = null

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** Riwayat, terbaru dulu. */
    @Synchronized
    fun history(ctx: Context): List<Entry> {
        val a = read(ctx)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u")
            if (u.isEmpty()) null else Entry(u, o.optString("t"), o.optLong("s"))
        }
    }

    /** Catat halaman [url]; alamat yang sama naik ke paling depan dan judulnya diperbarui (judul kosong tidak menimpa). */
    @Synchronized
    fun record(ctx: Context, url: String, title: String?) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return
        val cleanTitle = title?.trim().orEmpty().let { if (it == url) "" else it }
        val old = history(ctx)
        val prevTitle = old.firstOrNull { it.url == url }?.title.orEmpty()
        val out = ArrayList<Entry>(old.size + 1)
        out.add(Entry(url, cleanTitle.ifEmpty { prevTitle }, System.currentTimeMillis()))
        old.filterTo(out) { it.url != url }
        write(ctx, out.take(MAX))
    }

    @Synchronized
    fun remove(ctx: Context, url: String) {
        write(ctx, history(ctx).filter { it.url != url })
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    private fun write(ctx: Context, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("u", e.url).put("t", e.title).put("s", e.time))
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
    }

    private fun read(ctx: Context): JSONArray =
        try {
            JSONArray(prefs(ctx).getString(KEY, null) ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
}
