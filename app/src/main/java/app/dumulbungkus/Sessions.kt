package app.dumulbungkus

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Catatan satu unduhan: zip-nya (atau folder tujuannya, lihat [DlSession.folder]), link asalnya, dan daftar file yang
 * diminta (path di share).
 */
data class DlSession(
    val zipUri: String,
    val zipName: String,
    val link: String,
    val title: String,
    val paths: List<String>,
    val keepFolders: Boolean,
    val time: Long,
    /** [LinkSource.id] sumber link ini; catatan lama (tanpa penanda) = TeraBox. */
    val source: String = Sources.DEFAULT_ID,
    /** True = unduhan mode folder: [zipUri] adalah Uri folder tujuan (tree) dan [zipName] nama foldernya. */
    val folder: Boolean = false,
)

/** Zip lama yang dipilih user untuk dilanjutkan, menunggu hasil Cek link-nya. */
class ResumeRequest(val old: Uri, val session: DlSession)

/**
 * Catatan unduhan zip, disimpan di SharedPreferences privat app. Dipakai supaya "Lanjutkan dari zip lama" bisa
 * mengenali zip yang dipilih (lewat alamat atau nama zip) dan tahu daftar file yang dulu diminta, tanpa user
 * Cek dan memilih file lagi. Terbaru di atas, satu catatan per zip, maksimal [MAX].
 */
object Sessions {
    private const val FILE = "dumulbungkus_prefs"
    private const val KEY = "sessions"
    private const val MAX = 20

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun load(ctx: Context): List<DlSession> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val pa = o.optJSONArray("paths") ?: return@mapNotNull null
                val paths = (0 until pa.length()).map { pa.optString(it) }.filter { it.isNotEmpty() }
                val link = o.optString("link")
                if (link.isEmpty() || paths.isEmpty()) {
                    null
                } else {
                    DlSession(
                        zipUri = o.optString("uri"),
                        zipName = o.optString("name"),
                        link = link,
                        title = o.optString("title"),
                        paths = paths,
                        keepFolders = o.optBoolean("keep", true),
                        time = o.optLong("time"),
                        source = o.optString("source").ifEmpty { Sources.DEFAULT_ID },
                        folder = o.optBoolean("folder", false),
                    )
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Catat (atau perbarui) unduhan [s]. Zip yang sama tidak dobel (satu catatan per zip). Catatan folder satu per
     * pasangan folder + link, karena satu folder tujuan bisa menampung beberapa share.
     */
    fun add(ctx: Context, s: DlSession) {
        val link = (LinkFinder.find(s.link) ?: s.link).trim()
        if (link.isEmpty() || s.paths.isEmpty()) return
        val item = s.copy(link = link, source = Sources.idOf(link))
        val rest = load(ctx).filter { !same(it, item) }
        save(ctx, (listOf(item) + rest).take(MAX))
    }

    private fun same(a: DlSession, b: DlSession): Boolean =
        a.zipUri == b.zipUri && a.folder == b.folder && (!a.folder || sameLink(a.link, b.link))

    /** Catatan untuk zip [uri]; kalau alamatnya tidak ada, dicocokkan lewat nama zip ([name]) yang terbaru. Catatan folder tidak ikut. */
    fun find(ctx: Context, uri: String, name: String?): DlSession? {
        val all = load(ctx).filter { !it.folder }
        return all.firstOrNull { it.zipUri == uri }
            ?: name?.takeIf { it.isNotEmpty() }?.let { n -> all.firstOrNull { it.zipName == n } }
    }

    fun remove(ctx: Context, uri: String) {
        save(ctx, load(ctx).filter { it.folder || it.zipUri != uri })
    }

    /** Buang satu catatan (zip atau folder) dari daftar di kartu Data. */
    fun removeSession(ctx: Context, s: DlSession) {
        save(ctx, load(ctx).filter { !same(it, s) })
    }

    /** Buang semua catatan unduhan (tombol Bersihkan di tab Lainnya). File zip dan sisa .part tidak disentuh. */
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /** Dua link menunjuk share yang sama (kode share-nya sama, bentuk link boleh beda). */
    fun sameLink(a: String, b: String): Boolean = a.isNotBlank() && b.isNotBlank() && keyOf(a) == keyOf(b)

    private fun keyOf(link: String): String = Sources.keyOf(link)

    private fun save(ctx: Context, items: List<DlSession>) {
        val arr = JSONArray()
        for (s in items) {
            arr.put(
                JSONObject()
                    .put("uri", s.zipUri)
                    .put("name", s.zipName)
                    .put("link", s.link)
                    .put("title", s.title)
                    .put("paths", JSONArray(s.paths))
                    .put("keep", s.keepFolders)
                    .put("time", s.time)
                    .put("source", s.source)
                    .put("folder", s.folder),
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
