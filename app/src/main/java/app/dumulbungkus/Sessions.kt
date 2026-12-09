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
    /**
     * v0.35.45: Uri zip gabungan yang sudah menggantikan zip catatan ini (Lanjutkan menggabung zip ini, selesai tanpa
     * file gagal). Kosong = catatan masih bahan Lanjutkan. Catatan tetap disimpan (label dan Hapus catatan masih
     * memakainya), hanya disembunyikan dari menu Lanjutkan.
     */
    val replacedBy: String = "",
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
    private const val KEY_ACTIVE = "active"

    /** Pengenal proses ini (baru tiap proses dimulai): penanda unduhan aktif dari proses lain berarti unduhannya terputus. */
    private val PROC = java.util.UUID.randomUUID().toString()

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
                        replacedBy = o.optString("replacedBy"),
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
     * v0.35.53: unduhan folder baru ke folder dan link yang sama dengan catatan lama (pilihan struktur folder juga sama)
     * tidak lagi mengganti daftar file catatan lama: daftarnya digabung (yang lama dulu, lalu yang baru), supaya catatan
     * 20 file tidak hilang tertimpa unduhan 2 file. Pilihan struktur beda = catatan diganti seperti dulu.
     */
    fun add(ctx: Context, s: DlSession) {
        val link = (LinkFinder.find(s.link) ?: s.link).trim()
        if (link.isEmpty() || s.paths.isEmpty()) return
        var item = s.copy(link = link, source = Sources.idOf(link))
        val all = load(ctx)
        if (item.folder) {
            val old = all.firstOrNull { same(it, item) && it.keepFolders == item.keepFolders }
            if (old != null) item = item.copy(paths = (old.paths + item.paths).distinct())
        }
        val rest = all.filter { !same(it, item) }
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
        // zip pengganti dibuang: catatan yang digantikannya bahan Lanjutkan lagi
        save(ctx, load(ctx).filter { it.folder || it.zipUri != uri }.map { if (it.replacedBy == uri) it.copy(replacedBy = "") else it })
    }

    /**
     * v0.35.45: gabungan [newUri] selesai tanpa file gagal, jadi catatan zip lama [oldUri] tidak perlu lagi dilanjutkan:
     * ditandai digantikan (disembunyikan dari menu Lanjutkan di Berkas dan Lainnya). Catatan folder tidak ikut.
     * Mengembalikan true kalau ada catatan yang berubah.
     */
    fun markReplaced(ctx: Context, oldUri: String, newUri: String): Boolean {
        if (oldUri.isEmpty() || newUri.isEmpty() || oldUri == newUri) return false
        val all = load(ctx)
        if (all.none { !it.folder && it.zipUri == oldUri && it.replacedBy != newUri }) return false
        save(ctx, all.map { if (!it.folder && it.zipUri == oldUri) it.copy(replacedBy = newUri) else it })
        return true
    }

    /** Buang satu catatan (zip atau folder) dari daftar di kartu Data. */
    fun removeSession(ctx: Context, s: DlSession) {
        save(ctx, load(ctx).filter { !same(it, s) })
    }

    /** Buang semua catatan unduhan (tombol Bersihkan di tab Lainnya). File zip dan sisa .part tidak disentuh. */
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /**
     * Catat bahwa unduhan ke [uri] (zip, atau folder kalau [folder]) mulai berjalan di proses ini. [clearActive] melepasnya
     * saat unduhan berakhir normal; kalau proses mati lebih dulu (app diperbarui, ditutup paksa, dimatikan sistem),
     * penandanya tinggal dan [interrupted] mengenalinya di proses berikutnya.
     */
    fun markActive(ctx: Context, uri: String, folder: Boolean, link: String) {
        val o = JSONObject().put("uri", uri).put("folder", folder).put("link", link).put("proc", PROC)
        prefs(ctx).edit().putString(KEY_ACTIVE, o.toString()).apply()
    }

    fun clearActive(ctx: Context) {
        prefs(ctx).edit().remove(KEY_ACTIVE).apply()
    }

    /** Catatan unduhan yang terputus karena proses lamanya mati, atau null (tidak ada, masih berjalan di proses ini, atau catatannya sudah dihapus). */
    fun interrupted(ctx: Context): DlSession? {
        val raw = prefs(ctx).getString(KEY_ACTIVE, null) ?: return null
        try {
            val o = JSONObject(raw)
            if (o.optString("proc") == PROC) return null
            val uri = o.optString("uri")
            val folder = o.optBoolean("folder", false)
            val link = o.optString("link")
            return load(ctx).firstOrNull { it.zipUri == uri && it.folder == folder && (!folder || sameLink(it.link, link)) }
        } catch (e: Exception) {
            return null
        }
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
                    .put("folder", s.folder)
                    .apply { if (s.replacedBy.isNotEmpty()) put("replacedBy", s.replacedBy) },
            )
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }
}
