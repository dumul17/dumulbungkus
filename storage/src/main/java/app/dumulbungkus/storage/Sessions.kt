package app.dumulbungkus.storage

import android.content.Context
import android.net.Uri
import app.dumulbungkus.core.LinkFinder
import app.dumulbungkus.core.Sources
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
    /**
     * Hasil unduhan terakhir catatan ini ([SessionStatus]); kosong = belum diketahui (catatan lama, atau unduhannya
     * baru dimulai). Diisi service saat unduhan berakhir, dipakai label di riwayat unduhan Antrean.
     */
    val status: String = "",
    /** Jumlah file gagal pada unduhan terakhir (hanya bermakna untuk [SessionStatus.PARTIAL]). */
    val failedCount: Int = 0,
    /** v0.36.792: subfolder lane unduhan folder terakhir catatan ini; kosong = root, mode zip, atau catatan lama. */
    val subfolder: String = "",
    /** v0.36.800: path file pertama yang jadi (mode folder, tanpa [subfolder]); kosong = belum diketahui atau catatan lama. */
    val sorot: String = "",
)

/** Nilai [DlSession.status]. */
object SessionStatus {
    const val DONE = "done" // selesai, semua file utuh
    const val PARTIAL = "partial" // selesai, tapi ada file gagal
    const val FAILED = "failed" // gagal total (galat)
    const val CANCELLED = "cancelled" // dibatalkan, progres dibuang
    const val KEPT = "kept" // dibatalkan, progres disimpan (bisa Lanjutkan)
}

/** Zip lama yang dipilih user untuk dilanjutkan, menunggu hasil Cek link-nya. */
class ResumeRequest(val old: Uri, val session: DlSession)

/**
 * Catatan unduhan zip, disimpan di SharedPreferences privat app. Dipakai supaya "Lanjutkan dari zip lama" bisa
 * mengenali zip yang dipilih (lewat alamat atau nama zip) dan tahu daftar file yang dulu diminta, tanpa user
 * Cek dan memilih file lagi. Terbaru di atas, satu catatan per zip, maksimal [MAX].
 */
object Sessions {
    private const val ACTIVE_FILE = "dumulbungkus_active" // v0.36.109: penanda unduhan aktif, berkas kecil sendiri
    private const val KEY = "sessions"
    private const val MAX = 20
    private const val KEY_ACTIVE = "active" // format lama (satu penanda); masih dibaca supaya update di tengah unduhan tetap menawarkan Lanjutkan
    private const val KEY_ACTIVES = "actives" // v0.35.69 (5c-2): larik penanda, satu per unduhan yang sedang berjalan

    /** Pengenal proses ini (baru tiap proses dimulai): penanda unduhan aktif dari proses lain berarti unduhannya terputus. */
    private val PROC = java.util.UUID.randomUUID().toString()

    private fun prefs(ctx: Context) = AppPrefs.sp(ctx) // v0.36.229

    // Hasil parse disimpan per isi mentahnya: dipanggil dari komposisi (main thread), jadi parse JSON tidak diulang
    // kalau datanya tidak berubah. Kunci = string mentah, jadi otomatis basi begitu catatan ditulis ulang.
    @Volatile private var loadCache: Pair<String, List<DlSession>>? = null

    fun load(ctx: Context): List<DlSession> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        loadCache?.let { if (it.first == raw) return it.second }
        return parseSessions(raw).also { loadCache = raw to it }
    }

    private fun parseSessions(raw: String): List<DlSession> {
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
                        status = o.optString("status"),
                        failedCount = o.optInt("failedCount", 0),
                        subfolder = o.optString("subfolder"),
                        sorot = o.optString("sorot"),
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
    @Synchronized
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
        // v0.36.563 (M10): commit, bukan apply. Penanda aktif ditulis commit() sesudah ini; kalau proses mati
        // sebelum apply() sesi ter-flush, penandanya selamat tapi catatannya hilang dan Lanjutkan tidak ditawarkan.
        save(ctx, (listOf(item) + rest).take(MAX), commit = true)
    }

    private fun same(a: DlSession, b: DlSession): Boolean =
        a.zipUri == b.zipUri && a.folder == b.folder && (!a.folder || sameLink(a.link, b.link))

    /**
     * v0.36.806: kunci baris Riwayat menurut identitas catatan (sama dengan [same]), bukan nomor urut, supaya menu
     * yang terbuka tidak pindah ke catatan lain saat daftar bergeser. Urutan hasil mengikuti [items].
     * Identitas kembar (data lama) diberi nomor karena LazyColumn crash pada kunci dobel.
     */
    fun rowKeys(items: List<DlSession>): List<String> {
        val seen = HashMap<String, Int>()
        return items.map { s ->
            val base = "hs:" + s.folder + ":" + s.zipUri + ":" + if (s.folder) keyOf(s.link) else ""
            val n = seen.getOrDefault(base, 0)
            seen[base] = n + 1
            if (n == 0) base else "$base#$n"
        }
    }

    /** Catatan untuk zip [uri]; kalau alamatnya tidak ada, dicocokkan lewat nama zip ([name]) yang terbaru. Catatan folder tidak ikut. */
    fun find(ctx: Context, uri: String, name: String?): DlSession? {
        val all = load(ctx).filter { !it.folder }
        return all.firstOrNull { it.zipUri == uri }
            ?: name?.takeIf { it.isNotEmpty() }?.let { n -> all.firstOrNull { it.zipName == n } }
    }

    @Synchronized
    fun remove(ctx: Context, uri: String) {
        // zip pengganti dibuang: catatan yang digantikannya bahan Lanjutkan lagi
        save(ctx, load(ctx).filter { it.folder || it.zipUri != uri }.map { if (it.replacedBy == uri) it.copy(replacedBy = "") else it })
    }

    /**
     * v0.35.45: gabungan [newUri] selesai tanpa file gagal, jadi catatan zip lama [oldUri] tidak perlu lagi dilanjutkan:
     * ditandai digantikan (disembunyikan dari menu Lanjutkan di Berkas dan Lainnya). Catatan folder tidak ikut.
     * Mengembalikan true kalau ada catatan yang berubah.
     */
    @Synchronized
    fun markReplaced(ctx: Context, oldUri: String, newUri: String): Boolean {
        if (oldUri.isEmpty() || newUri.isEmpty() || oldUri == newUri) return false
        val all = load(ctx)
        if (all.none { !it.folder && it.zipUri == oldUri && it.replacedBy != newUri }) return false
        save(ctx, all.map { if (!it.folder && it.zipUri == oldUri) it.copy(replacedBy = newUri) else it })
        return true
    }

    /**
     * Catat hasil unduhan ke [uri] ([folder]: tujuan folder, dicocokkan juga lewat [link]) di catatannya. Tidak ada
     * catatan yang cocok (mis. sudah dibuang) = tidak melakukan apa-apa. Mengembalikan true kalau ada yang berubah.
     */
    @Synchronized
    fun setStatus(ctx: Context, uri: String, folder: Boolean, link: String, status: String, failed: Int = 0, subfolder: String = "", sorot: String = ""): Boolean {
        val all = load(ctx)
        fun hit(s: DlSession) = s.zipUri == uri && s.folder == folder && (!folder || sameLink(s.link, link))
        if (all.none { hit(it) }) return false
        save(ctx, all.map { if (hit(it)) it.copy(status = status, failedCount = failed, subfolder = subfolder, sorot = sorot) else it })
        return true
    }

    /** Buang satu catatan (zip atau folder) dari daftar di kartu Data. */
    @Synchronized
    fun removeSession(ctx: Context, s: DlSession) {
        save(ctx, load(ctx).filter { !same(it, s) })
    }

    /** Buang semua catatan unduhan (tombol Bersihkan di tab Lainnya). File zip dan sisa .part tidak disentuh. */
    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /** Penanda satu unduhan yang berjalan: tujuannya ([uri], [folder], [link]) dan proses yang menjalankannya ([proc]). */
    private data class ActiveMark(val uri: String, val folder: Boolean, val link: String, val proc: String)

    /**
     * v0.36.563 (M10): penanda ini milik unduhan ([uri], [folder], [link])? Mode folder wajib link sama:
     * dua unduhan folder paralel ke tree yang sama dengan link berbeda adalah dua unduhan berbeda dan
     * penandanya tidak boleh saling menghapus. Mode zip kuncinya alamat zip saja (satu catatan per zip).
     */
    fun ownsMark(markUri: String, markFolder: Boolean, markLink: String, uri: String, folder: Boolean, link: String): Boolean =
        markUri == uri && markFolder == folder && (!folder || sameLink(markLink, link))

    private fun markOwns(m: ActiveMark, uri: String, folder: Boolean, link: String): Boolean =
        ownsMark(m.uri, m.folder, m.link, uri, folder, link)

    /**
     * v0.36.109: penanda punya berkas prefs kecil sendiri. commit() menulis seluruh berkas prefs, dan berkas catatan ([AppPrefs.FILE])
     * bisa besar (daftar path ribuan file); penanda ditulis tiap unduhan mulai dan selesai, di utas utama service.
     */
    private fun activePrefs(ctx: Context) = ctx.getSharedPreferences(ACTIVE_FILE, Context.MODE_PRIVATE)

    private fun readActives(ctx: Context): List<ActiveMark> {
        val out = ArrayList<ActiveMark>()
        // berkas baru, lalu sisa versi lama di berkas catatan (update di tengah unduhan tetap menawarkan Lanjutkan)
        readActivesFrom(activePrefs(ctx), out)
        readActivesFrom(prefs(ctx), out)
        // v0.36.163: proses mati di antara dua commit() migrasi meninggalkan penanda yang sama di kedua berkas; tanpa distinct()
        // ia terbaca dobel dan ikut tertulis permanen lewat writeActives
        return out.distinct()
    }

    private fun readActivesFrom(p: android.content.SharedPreferences, out: MutableList<ActiveMark>) {
        fun parse(o: JSONObject) = ActiveMark(o.optString("uri"), o.optBoolean("folder", false), o.optString("link"), o.optString("proc"))
        try {
            p.getString(KEY_ACTIVES, null)?.let { raw ->
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(parse(it)) }
            }
        } catch (e: Exception) {
            // larik rusak: dianggap kosong
        }
        try {
            p.getString(KEY_ACTIVE, null)?.let { out.add(parse(JSONObject(it))) }
        } catch (e: Exception) {
            // penanda format lama rusak: diabaikan
        }
    }

    /** Tulis [list] sebagai satu-satunya penanda; format lama selalu dibuang (sudah terbaca masuk [list]). */
    private fun writeActives(ctx: Context, list: List<ActiveMark>) {
        val e = activePrefs(ctx).edit()
        if (list.isEmpty()) {
            e.remove(KEY_ACTIVES)
        } else {
            val arr = JSONArray()
            for (m in list) arr.put(JSONObject().put("uri", m.uri).put("folder", m.folder).put("link", m.link).put("proc", m.proc))
            e.putString(KEY_ACTIVES, arr.toString())
        }
        // v0.36.108: commit(), bukan apply(): penanda ini gunanya selamat dari kematian proses, jadi harus sudah di disk saat fungsi kembali
        e.commit()
        // sisa versi lama di berkas catatan dibuang sekali (sudah terbaca masuk [list]); sesudahnya tidak ada lagi yang ditulis ke sana
        val legacy = prefs(ctx)
        if (legacy.contains(KEY_ACTIVE) || legacy.contains(KEY_ACTIVES)) legacy.edit().remove(KEY_ACTIVE).remove(KEY_ACTIVES).commit()
    }

    /**
     * Catat bahwa unduhan ke [uri] (zip, atau folder kalau [folder]) mulai berjalan di proses ini. [clearActive] melepasnya
     * saat unduhan berakhir normal; kalau proses mati lebih dulu (app diperbarui, ditutup paksa, dimatikan sistem),
     * penandanya tinggal dan [interrupted] mengenalinya di proses berikutnya.
     * v0.35.69: penanda per tujuan, jadi beberapa unduhan bisa berjalan bersamaan tanpa saling menghapus.
     * v0.35.74 (5c-5b): penanda sisa dari proses lain tidak lagi dibuang saat unduhan lain dimulai (dua jalur yang mati
     * bersamaan tetap menawarkan Lanjutkan untuk keduanya). Yang dibuang hanya penanda tujuan yang sama (diambil alih
     * proses ini) dan penanda yatim, yaitu yang catatannya sudah tidak ada.
     */
    @Synchronized
    fun markActive(ctx: Context, uri: String, folder: Boolean, link: String) {
        val sessions = load(ctx)
        val keep = readActives(ctx).filter { m ->
            !markOwns(m, uri, folder, link) &&
                (m.proc == PROC || sessions.any { it.zipUri == m.uri && it.folder == m.folder && (!m.folder || sameLink(it.link, m.link)) })
        }
        writeActives(ctx, keep + ActiveMark(uri, folder, link, PROC))
    }

    /**
     * Lepas penanda unduhan ke [uri] ([folder]: tujuan folder) yang berakhir normal; penanda lain, termasuk sisa proses
     * lama (v0.35.74), tidak disentuh. Tanpa [uri] (bawaan, perilaku lama): lepas semua penanda.
     */
    @Synchronized
    fun clearActive(ctx: Context, uri: String? = null, folder: Boolean = false, link: String = "") {
        if (uri == null) {
            writeActives(ctx, emptyList())
        } else {
            // v0.36.563 (M10): hanya penanda milik unduhan ini yang dilepas; unduhan folder lain ke tree yang
            // sama (link beda) penandanya tetap, jadi kalau proses mati ia tetap ditawarkan Lanjutkan.
            writeActives(ctx, readActives(ctx).filter { !markOwns(it, uri, folder, link) })
        }
    }

    /** v0.35.74: Abaikan satu kartu "terputus": hanya penanda sisa milik [s] yang dilepas, kartu lain tetap. */
    @Synchronized
    fun ignoreInterrupted(ctx: Context, s: DlSession) {
        writeActives(
            ctx,
            readActives(ctx).filterNot {
                it.proc != PROC && it.uri == s.zipUri && it.folder == s.folder && (!s.folder || sameLink(it.link, s.link))
            },
        )
    }

    /** Catatan unduhan yang terputus karena proses lamanya mati (semuanya; kosong = tidak ada, masih berjalan di proses ini, atau catatannya sudah dihapus). */
    fun interruptedAll(ctx: Context): List<DlSession> {
        val marks = readActives(ctx).filter { it.proc != PROC }
        if (marks.isEmpty()) return emptyList()
        val sessions = load(ctx)
        return marks.mapNotNull { m ->
            sessions.firstOrNull { it.zipUri == m.uri && it.folder == m.folder && (!m.folder || sameLink(it.link, m.link)) }
        }.distinct()
    }

    /** Dua link menunjuk share yang sama (kode share-nya sama, bentuk link boleh beda). */
    fun sameLink(a: String, b: String): Boolean = a.isNotBlank() && b.isNotBlank() && keyOf(a) == keyOf(b)

    private fun keyOf(link: String): String = Sources.keyOf(link)

    private fun save(ctx: Context, items: List<DlSession>, commit: Boolean = false) {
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
                    .apply { if (s.replacedBy.isNotEmpty()) put("replacedBy", s.replacedBy) }
                    .apply { if (s.status.isNotEmpty()) put("status", s.status) }
                    .apply { if (s.failedCount > 0) put("failedCount", s.failedCount) }
                    .apply { if (s.subfolder.isNotEmpty()) put("subfolder", s.subfolder) }
                    .apply { if (s.sorot.isNotEmpty()) put("sorot", s.sorot) },
            )
        }
        val e = prefs(ctx).edit().putString(KEY, arr.toString())
        if (commit) e.commit() else e.apply()
    }
}
