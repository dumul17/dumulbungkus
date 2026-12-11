package app.dumulbungkus

import android.content.Context
import android.os.Bundle
import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.36.5: ingatan browser mini ([BrowserActivity]).
 *
 * - Riwayat halaman yang dibuka (terbaru di depan, tanpa duplikat alamat, paling banyak [MAX]); disimpan di SharedPreferences
 *   privat milik app, tidak ikut Cadangan.
 * - [parked]: WebView yang masih hidup saat browser diminimalkan, beserta temuan ([hits], [dismissed]); di memori proses saja.
 *   Dipakai sekali oleh browser berikutnya yang dibuka dari Beranda; hilang kalau proses app dimatikan (lalu browser kembali
 *   ke halaman terakhir lewat [SniffHeaders.lastPage]) atau browser ditutup lewat X ([reset]).
 */
/** [size]: -1 belum diukur, 0 tidak diketahui. [probed]: pengukuran selesai (berhasil atau tidak). [hidden]: terlalu kecil / bukan media. */
class SniffHit(val url: String, val kind: SniffKind, val referer: String, val key: String, val seq: Int) {
    var size = -1L
    var probed = false
    var hidden = false
    var queued = false // sudah dimasukkan ke antrean unduhan dari browser ini
}

object BrowserStore {
    class Entry(val url: String, val title: String, val time: Long)

    private const val PREF = "dumulbungkus_browser"
    private const val KEY = "history"
    private const val MAX = 300
    private const val KEY_BM = "bookmarks"
    private const val MAX_BM = 200

    /**
     * v0.36.11: satu tab browser. Hanya tab aktif ([cur]) yang punya WebView hidup (lihat [parked]); tab lain dibekukan:
     * keadaannya (halaman, Kembali/Maju, gulir) disimpan di [state] dan WebView-nya dibuang, supaya RAM tetap kecil.
     * Membuka tab beku memuat ulang halamannya. Di memori proses saja, hilang bersama [parked] kalau app dimatikan sistem.
     */
    class Tab {
        var url = ""
        var title = ""
        var state: Bundle? = null

        /** Dibuka dari link halaman lain (target=_blank, menu tahan-lama): Kembali di halaman pertamanya menutup tab ini. */
        var fromLink = false

        /** Mode desktop (v0.36.12): alamat browser desktop dan halaman lebar. Per tab, tidak ikut tab lain. */
        var desktop = false
    }

    const val MAX_TABS = 6

    /** Daftar tab (tidak pernah kosong selagi browser dibuka) dan indeks tab aktif. Utas utama saja. */
    val tabs = ArrayList<Tab>()
    var cur = 0

    /** WebView yang dititipkan; hanya disentuh dari utas utama. */
    var parked: WebView? = null

    /** Temuan pengintai halaman sekarang (sengaja di sini supaya ikut hidup saat diminimalkan). Utas utama saja. */
    val hits = LinkedHashMap<String, SniffHit>()

    /** Temuan yang spanduknya sudah ditutup user (per halaman). */
    val dismissed = HashSet<String>()

    /** v0.36.10: kunci share ([SourceRouter.Match.key]) yang spanduk "Ambil file"-nya sudah ditutup user. Utas utama saja. */
    val grabDismissed = HashSet<String>()

    /** Buang keadaan browser yang dititipkan (ditutup lewat X). */
    fun reset() {
        parked = null
        hits.clear()
        dismissed.clear()
        grabDismissed.clear()
        tabs.clear()
        cur = 0
    }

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

    // ---------- bookmark (v0.36.13): satu daftar di SharedPreferences privat yang sama dengan riwayat, terbaru di depan ----------

    private fun norm(u: String) = u.trim().trimEnd('/')

    /** Bookmark, terbaru dulu. [Entry.time] = kapan ditambahkan. */
    @Synchronized
    fun bookmarks(ctx: Context): List<Entry> {
        val a = try {
            JSONArray(prefs(ctx).getString(KEY_BM, null) ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u")
            if (u.isEmpty()) null else Entry(u, o.optString("t"), o.optLong("s"))
        }
    }

    @Synchronized
    fun isBookmarked(ctx: Context, url: String): Boolean = bookmarks(ctx).any { norm(it.url) == norm(url) }

    /** Tambah [url] kalau belum ada, buang kalau sudah. Mengembalikan true kalau sekarang tertandai. */
    @Synchronized
    fun toggleBookmark(ctx: Context, url: String, title: String?): Boolean {
        val old = bookmarks(ctx)
        if (old.any { norm(it.url) == norm(url) }) {
            writeBookmarks(ctx, old.filter { norm(it.url) != norm(url) })
            return false
        }
        val out = ArrayList<Entry>(old.size + 1)
        out.add(Entry(url, title?.trim().orEmpty().let { if (it == url) "" else it }, System.currentTimeMillis()))
        out.addAll(old)
        writeBookmarks(ctx, out.take(MAX_BM))
        return true
    }

    @Synchronized
    fun removeBookmark(ctx: Context, url: String) {
        writeBookmarks(ctx, bookmarks(ctx).filter { norm(it.url) != norm(url) })
    }

    private fun writeBookmarks(ctx: Context, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("u", e.url).put("t", e.title).put("s", e.time))
        prefs(ctx).edit().putString(KEY_BM, a.toString()).apply()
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
