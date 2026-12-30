package app.dumulbungkus.browser.tab

import android.content.Context
import android.os.Bundle
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.PickSidik
import app.dumulbungkus.browser.page.UserAgents
import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.download.Entry
import app.dumulbungkus.storage.BrowserPrefs
import app.dumulbungkus.storage.SniffHeaders
import org.json.JSONArray
import org.json.JSONObject

/**
 * v0.36.5: ingatan browser mini ([BrowserActivity]).
 *
 * - Riwayat halaman yang dibuka (terbaru di depan, tanpa duplikat alamat, paling banyak [MAX]); disimpan di SharedPreferences
 *   privat milik app, tidak ikut Cadangan.
 * - [ParkedWeb.view]: WebView yang masih hidup saat browser diminimalkan, beserta temuan ([hits]); di memori proses saja.
 *   Dipakai sekali oleh browser berikutnya yang dibuka dari Beranda; hilang kalau proses app dimatikan atau browser ditutup
 *   lewat X ([reset]).
 * - v0.36.14: daftar tab (alamat, judul, mode desktop) juga disimpan ke SharedPreferences ([saveTabs]) dan dipulihkan
 *   ([restoreTabs]) kalau memori kosong, jadi tab tidak hilang walau Android mematikan app atau browser ditutup lewat X.
 */
/** [size]: -1 belum diukur, 0 tidak diketahui. [probed]: pengukuran selesai (berhasil atau tidak). [hidden]: terlalu kecil / bukan media. */
class SniffHit(val url: String, val kind: SniffKind, val referer: String, val key: String, val seq: Int, val halaman: String = referer) {
    var size = -1L
    var probed = false
    var hidden = false
    var pageTitle = "" // v0.36.765: judul halaman saat terlihat, untuk nama daftar dan file
    var quality = "" // v0.36.765: "1080p" (anak playlist induk)
    var qualities = "" // v0.36.765: daftar resolusi di playlist induk
    var child = false // v0.36.765: kualitas milik playlist induk yang juga ada di Temuan, tidak ditampilkan
    var listed = false // v0.36.764: alamatnya kena daftar iklan; disembunyikan dari Temuan selama ada temuan lain
    var preparing = false // Unduh sudah diketuk, Cek/pilih kualitas masih jalan (belum masuk antrean)
    var queuedLink: String? = null // link yang diserahkan ke antrean

    /** v0.36.737: tanda "di antrean" dihitung dari isi antrean sekarang, jadi item yang dihapus tidak tertinggal. */
    fun inQueue(links: Set<String>): Boolean = preparing || queuedLink in links
    var title = "" // v0.36.25: nama untuk daftar dan nama file (hanya temuan FBDASH; yang lain memakai ujung alamatnya)
}

/** v0.36.25: satu trek DASH Facebook yang pernah terlihat di halaman ini ([FbDash.track]); [seq] = urutan terlihatnya. */
class FbTrack(val key: String, val url: String, val audio: Boolean, val label: String, val seq: Int)

object BrowserStore {
    /** v0.36.671 (batch refactor 8): pencacah kunci tab stabil; utas utama saja, sekelas daftar tab. */
    private var tabKeySeq = 0L

    internal fun nextTabKey(): Long = ++tabKeySeq

    class Entry(val url: String, val title: String, val time: Long)

    private const val KEY = "history"
    private const val MAX = 300
    private const val KEY_BM = "bookmarks"
    private const val MAX_BM = 200

    /**
     * v0.36.11: satu tab browser. Hanya tab aktif ([cur]) yang punya WebView hidup (lihat [ParkedWeb.view]); tab lain dibekukan:
     * keadaannya (halaman, Kembali/Maju, gulir) disimpan di [state] dan WebView-nya dibuang, supaya RAM tetap kecil.
     * Membuka tab beku memuat ulang halamannya. [state] (Kembali/Maju, gulir) di memori proses saja, hilang bersama [ParkedWeb.view]
     * kalau app dimatikan sistem; alamat, judul, [desktop], dan [fromLink] ikut disimpan ([saveTabs]) dan tab dimuat ulang dari alamatnya.
     */
    class Tab {
        /**
         * v0.36.671 (batch refactor 8): identitas tab stabil selama proses hidup, menggantikan
         * System.identityHashCode(tab) sebagai token parkir pengawasan dan kunci tab tujuan popup.
         * identityHashCode tidak dijamin unik (dua tab bisa bertabrakan) dan tidak terbaca saat
         * ditelusuri; kunci ini naik monoton per tab lahir dan tidak pernah dipakai ulang.
         * Memori proses saja, tidak ikut saveTabs: sesudah proses mati pengawasan memang lahir baru.
         */
        val key: Long = nextTabKey()

        var url = ""
        var title = ""
        var state: Bundle? = null

        /** Dibuka dari link halaman lain (target=_blank, menu tahan-lama): Kembali di halaman pertamanya menutup tab ini. */
        var fromLink = false

        /**
         * v0.36.437 (popup B): [android.os.SystemClock.elapsedRealtime] saat tab ini lahir dari popup ([TabOps.newTab] `popup = true`);
         * 0 = bukan tab popup atau penandanya sudah dicabut ([app.dumulbungkus.browser.tools.PopupBorn]). Memori proses saja,
         * TIDAK ikut [saveTabs]: tab pulihan bukan tab baru lahir.
         */
        var popupBornAt = 0L

        /** Mode desktop (v0.36.12): alamat browser desktop dan halaman lebar. Per tab, tidak ikut tab lain. */
        var desktop = false

        /** Agen pengguna pilihan (v0.36.20): indeks di [UserAgents.presets]; 0 = Bawaan. Per tab, ikut disimpan ([saveTabs]). */
        var ua = 0

        /**
         * Halaman sebelumnya yang riwayat WebView-nya sudah hilang (v0.36.21): tab dipulihkan setelah app dimatikan sistem, atau
         * WebView-nya dibuang karena prosesnya mati. Kembali memakai ini kalau Kembali bawaan WebView sudah habis. Paling lama [MAX_BACK].
         */
        val base = ArrayList<String>()

        /** Gambaran daftar Kembali (base + riwayat WebView) yang ikut disimpan ([saveTabs]); diisi activity sebelum menyimpan. */
        var snap: List<String> = emptyList()

        /**
         * Pengintai media (v0.36.16): nyala bawaan sejak v0.36.763; bisa dimatikan per tab lewat menu.
         * Per tab, di memori saja (tidak ikut [saveTabs]): tab yang dipulihkan mulai dengan pengintai nyala.
         */
        var sniff = true

        /**
         * Tab penyamaran (v0.36.41): tanpa riwayat, tidak ikut disimpan ke disk ([saveTabs]), cookie di profil WebView terpisah
         * ([Incognito]). Hilang kalau browser ditutup lewat X atau proses app dimatikan sistem.
         */
        var incognito = false
    }

    /**
     * Tab yang baru ditutup dari daftar tab (v0.36.42), untuk tombol Urungkan: [index] posisi semula, [wasCur] tab itu yang aktif
     * saat ditutup (dibuka lagi dan jadi aktif). Tab penyamaran tidak pernah masuk sini. Di memori proses saja, paling banyak [MAX_CLOSED].
     */
    class Closed(val index: Int, val tab: Tab, val wasCur: Boolean, val at: Long = android.os.SystemClock.elapsedRealtime())

    val closed = ArrayList<Closed>()
    const val MAX_CLOSED = 5

    /** v0.36.47: berapa lama tombol Urungkan bertahan setelah tab ditutup; lewat dari ini catatannya dibuang (seperti snackbar browser lain). */
    const val UNDO_MS = 10_000L

    /** Tab yang masih boleh diurungkan (terakhir ditutup), atau null. Catatan yang sudah lewat [UNDO_MS] dibuang di sini. Utas utama saja. */
    fun lastClosed(): Closed? {
        val now = android.os.SystemClock.elapsedRealtime()
        closed.removeAll { now - it.at > UNDO_MS }
        return closed.lastOrNull()
    }

    const val MAX_TABS = 6
    const val MAX_BACK = 30

    /** Daftar tab (tidak pernah kosong selagi browser dibuka) dan indeks tab aktif. Utas utama saja. */
    val tabs = ArrayList<Tab>()
    var cur = 0

    /** Temuan pengintai halaman sekarang (sengaja di sini supaya ikut hidup saat diminimalkan). Utas utama saja. */
    val hits = LinkedHashMap<String, SniffHit>()

    /** v0.36.25: trek DASH Facebook yang terlihat di halaman ini; video dipasangkan dengan suara terdekat saat diunduh. Utas utama saja. */
    val fbTracks = ArrayList<FbTrack>()

    /** v0.36.10: kunci share ([SourceRouter.Match.key]) yang spanduk "Ambil file"-nya sudah ditutup user. Utas utama saja. */
    val grabDismissed = HashSet<String>()

    private const val KEY_TABS = "tabs"

    // ---------- zoom halaman per situs (v0.36.39) ----------

    private const val ZOOM_PREFIX = "zoom_"

    /** Persen ukuran teks halaman untuk [host] (100 = bawaan). */
    fun zoomFor(ctx: Context, host: String): Int = if (host.isEmpty()) 100 else prefs(ctx).getInt(ZOOM_PREFIX + host, 100)

    /** Simpan zoom [host]; 100 menghapus catatannya supaya simpanan tidak menumpuk. */
    fun setZoom(ctx: Context, host: String, pct: Int) {
        if (host.isEmpty()) return
        val e = prefs(ctx).edit()
        if (pct == 100) e.remove(ZOOM_PREFIX + host) else e.putInt(ZOOM_PREFIX + host, pct)
        e.apply()
    }

    // ---------- pintasan halaman tab baru (v0.36.15): daftar sendiri, terpisah dari bookmark ----------

    private const val KEY_SC = "shortcuts"
    const val MAX_SC = 12

    private val DEFAULT_SC = listOf(
        "DuckDuckGo" to "https://duckduckgo.com/",
        "Google" to "https://www.google.com/",
        "TeraBox" to "https://www.terabox.com/",
        "Google Drive" to "https://drive.google.com/",
        "Internet Archive" to "https://archive.org/",
    )

    /**
     * v0.36.115: hasil parse riwayat, bookmark, dan pintasan disimpan di memori. Dulu tiap pemanggilan (saran alamat di SETIAP ketukan
     * huruf, [isBookmarked] di tiap pembaruan tombol, [record] di tiap halaman selesai) mem-parse ulang JSON (riwayat sampai
     * [MAX] entri) di utas utama. Hanya [BrowserStore] yang menulis ketiga kunci ini (satu proses), jadi cache cukup diganti di
     * setiap penulisan; null = belum dibaca. Isinya tidak pernah diubah di tempat (Entry tak berubah, daftar diganti utuh).
     */
    private var histCache: List<Entry>? = null
    private var bmCache: List<Entry>? = null
    private var scCache: List<Entry>? = null

    /** Pintasan sesuai urutan ditambahkan. Selama belum pernah diubah user, isinya situs bawaan ([DEFAULT_SC]). */
    @Synchronized
    fun shortcuts(ctx: Context): List<Entry> {
        scCache?.let { return it }
        val raw = prefs(ctx).getString(KEY_SC, null)
        val list = if (raw == null) {
            DEFAULT_SC.map { Entry(it.second, it.first, 0L) }
        } else {
            val a = try {
                JSONArray(raw)
            } catch (_: Exception) {
                JSONArray()
            }
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val u = o.optString("u")
                if (u.isEmpty()) null else Entry(u, o.optString("t"), o.optLong("s"))
            }
        }
        scCache = list
        return list
    }

    /** Tambah di ujung. false = alamat sudah ada atau daftar penuh ([MAX_SC]). */
    @Synchronized
    fun addShortcut(ctx: Context, url: String, title: String?): Boolean {
        val old = shortcuts(ctx)
        if (old.size >= MAX_SC || old.any { norm(it.url) == norm(url) }) return false
        val clean = title?.trim().orEmpty().let { if (it == url) "" else it }
        writeShortcuts(ctx, old + Entry(url, clean, System.currentTimeMillis()))
        return true
    }

    @Synchronized
    fun removeShortcut(ctx: Context, url: String) {
        writeShortcuts(ctx, shortcuts(ctx).filter { norm(it.url) != norm(url) })
    }

    private fun writeShortcuts(ctx: Context, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("u", e.url).put("t", e.title).put("s", e.time))
        prefs(ctx).edit().putString(KEY_SC, a.toString()).apply()
        scCache = list.toList() // v0.36.115
    }

    /**
     * v0.36.14: simpan daftar tab dan indeks tab aktif. Murah (paling banyak [MAX_TABS] tab, `apply()` di latar), jadi boleh
     * dipanggil tiap halaman selesai dimuat dan tiap tab berubah. Alamat selain http(s) disimpan kosong (tab baru).
     */
    fun saveTabs(ctx: Context) {
        if (tabs.isEmpty()) return
        // tab penyamaran tidak pernah ditulis ke disk; kalau semua tab penyamaran, simpanan terakhir dibiarkan
        val keep = tabs.filter { !it.incognito }
        if (keep.isEmpty()) {
            // v0.36.108: semua tab biasa sudah ditutup (tinggal tab penyamaran): simpanan lama dibuang, kalau tidak tab yang
            // sudah ditutup hidup lagi saat app dimulai ulang
            prefs(ctx).edit().remove(KEY_TABS).apply()
            return
        }
        val a = JSONArray()
        for (t in keep) {
            a.put(
                JSONObject()
                    .put("u", t.url.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: "")
                    .put("t", t.title)
                    .put("d", t.desktop)
                    .put("a", t.ua)
                    .put("b", JSONArray(t.snap))
                    .put("l", t.fromLink),
            )
        }
        // indeks tab aktif dihitung di antara tab biasa; kalau yang aktif tab penyamaran, tab biasa terdekat sebelumnya
        val saveCur = (tabs.take(cur + 1).count { !it.incognito } - 1).coerceIn(0, keep.lastIndex)
        prefs(ctx).edit().putString(KEY_TABS, JSONObject().put("cur", saveCur).put("tabs", a).toString()).apply()
    }

    /** Isi [tabs] dan [cur] dari simpanan kalau daftar di memori kosong. true = ada tab yang dipulihkan. Utas utama saja. */
    fun restoreTabs(ctx: Context): Boolean {
        if (tabs.isNotEmpty()) return false
        try {
            val o = JSONObject(prefs(ctx).getString(KEY_TABS, null) ?: return false)
            val a = o.optJSONArray("tabs") ?: return false
            for (i in 0 until minOf(a.length(), MAX_TABS)) {
                val e = a.optJSONObject(i) ?: continue
                tabs.add(
                    Tab().also {
                        it.url = e.optString("u")
                        it.title = e.optString("t")
                        it.desktop = e.optBoolean("d")
                        it.ua = e.optInt("a").takeIf { i -> i in UserAgents.presets.indices } ?: 0
                        val b = e.optJSONArray("b")
                        if (b != null) {
                            for (k in 0 until minOf(b.length(), MAX_BACK)) b.optString(k).takeIf { u -> u.startsWith("http") }?.let { u -> it.base.add(u) }
                        }
                        it.snap = it.base.toList()
                        it.fromLink = e.optBoolean("l")
                    },
                )
            }
            cur = o.optInt("cur").coerceIn(0, (tabs.size - 1).coerceAtLeast(0))
        } catch (_: Exception) {
            tabs.clear() // simpanan rusak: mulai dari satu tab baru
            cur = 0
        }
        return tabs.isNotEmpty()
    }

    /** Buang keadaan browser yang dititipkan (ditutup lewat X). Tab yang tersimpan di disk tetap ada ([restoreTabs]). */
    fun reset() {
        NetLog.clear()
        hits.clear()
        fbTracks.clear()
        grabDismissed.clear()
        tabs.clear()
        closed.clear()
        cur = 0
    }

    private fun prefs(ctx: Context) = BrowserPrefs.sp(ctx) // v0.36.228

    /** Riwayat, terbaru dulu. */
    @Synchronized
    fun history(ctx: Context): List<Entry> {
        histCache?.let { return it } // v0.36.115
        val a = read(ctx)
        val list = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u")
            if (u.isEmpty()) null else Entry(u, o.optString("t"), o.optLong("s"))
        }
        histCache = list
        return list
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

    // ---------- susunan menu browser (v0.36.32) ----------

    private const val KEY_MENU_USED = "menu_used"
    private const val KEY_MENU_HIDDEN = "menu_hidden"

    /**
     * Susunan menu browser: (item yang tampil berurutan, item yang disembunyikan). [known] = semua id item yang dikenal versi ini
     * (urutan bawaan); id simpanan yang sudah tidak dikenal dibuang, id baru (dari versi app yang lebih baru) ditambahkan di ujung
     * daftar tampil, kecuali termasuk [defaultHidden]. Belum pernah diatur = bawaan.
     */
    fun menuLayout(ctx: Context, known: List<String>, defaultHidden: List<String>): Pair<List<String>, List<String>> =
        layoutOf(ctx, KEY_MENU_USED, KEY_MENU_HIDDEN, known, defaultHidden)

    private fun layoutOf(
        ctx: Context,
        keyUsed: String,
        keyHidden: String,
        known: List<String>,
        defaultHidden: List<String>,
    ): Pair<List<String>, List<String>> {
        val sp = prefs(ctx)
        val usedRaw = sp.getString(keyUsed, null)
        if (usedRaw == null) {
            val hidden = known.filter { it in defaultHidden }
            return known.filter { it !in hidden } to hidden
        }
        val used = usedRaw.split(',').filter { it.isNotEmpty() && it in known }.distinct()
        val hidden = sp.getString(keyHidden, "").orEmpty().split(',').filter { it in known && it !in used }.distinct()
        val fresh = known.filter { it !in used && it !in hidden }
        return (used + fresh.filter { it !in defaultHidden }) to (hidden + fresh.filter { it in defaultHidden })
    }

    // ---------- susunan bar bawah browser (v0.36.99) ----------

    private const val KEY_BAR_USED = "bar_used"
    private const val KEY_BAR_HIDDEN = "bar_hidden"

    /** Susunan tombol bar bawah (di kiri kolom alamat), sama bentuknya dengan [menuLayout]: (tampil berurutan, tidak dipakai). */
    fun barLayout(ctx: Context, known: List<String>, defaultHidden: List<String>): Pair<List<String>, List<String>> =
        layoutOf(ctx, KEY_BAR_USED, KEY_BAR_HIDDEN, known, defaultHidden)

    fun saveBarLayout(ctx: Context, used: List<String>, hidden: List<String>) {
        prefs(ctx).edit().putString(KEY_BAR_USED, used.joinToString(",")).putString(KEY_BAR_HIDDEN, hidden.joinToString(",")).apply()
    }

    fun resetBarLayout(ctx: Context) {
        prefs(ctx).edit().remove(KEY_BAR_USED).remove(KEY_BAR_HIDDEN).apply()
    }

    fun saveMenuLayout(ctx: Context, used: List<String>, hidden: List<String>) {
        prefs(ctx).edit().putString(KEY_MENU_USED, used.joinToString(",")).putString(KEY_MENU_HIDDEN, hidden.joinToString(",")).apply()
    }

    fun resetMenuLayout(ctx: Context) {
        prefs(ctx).edit().remove(KEY_MENU_USED).remove(KEY_MENU_HIDDEN).apply()
    }

    // ---------- mesin pencari dan mode malam (v0.36.47) ----------

    /** Satu mesin pencari kolom alamat. [url] memuat `%s` = tempat kata kunci (sudah di-URL-encode). */
    class SearchEngine(val name: String, val url: String)

    /** Daftar mesin pencari yang bisa dipilih; yang pertama = bawaan. Nama dipakai sebagai kunci simpanan, jangan diubah. */
    val searchEngines = listOf(
        SearchEngine("DuckDuckGo", "https://duckduckgo.com/?q=%s"),
        SearchEngine("Google", "https://www.google.com/search?q=%s"),
        SearchEngine("Bing", "https://www.bing.com/search?q=%s"),
        SearchEngine("Brave", "https://search.brave.com/search?q=%s"),
        SearchEngine("Yahoo", "https://search.yahoo.com/search?p=%s"),
        SearchEngine("Ecosia", "https://www.ecosia.org/search?q=%s"),
        SearchEngine("Startpage", "https://www.startpage.com/do/search?q=%s"),
    )

    private const val KEY_ENGINE = "search_engine"
    private const val KEY_NIGHT = "night_mode"

    /** Mesin pencari pilihan user; nama yang sudah tidak dikenal (atau belum pernah dipilih) = bawaan. */
    fun searchEngine(ctx: Context): SearchEngine {
        val n = prefs(ctx).getString(KEY_ENGINE, null)
        return searchEngines.firstOrNull { it.name == n } ?: searchEngines[0]
    }

    fun setSearchEngine(ctx: Context, e: SearchEngine) {
        prefs(ctx).edit().putString(KEY_ENGINE, e.name).apply()
    }

    /** Alamat hasil pencarian [query] di mesin pencari pilihan. */
    fun searchUrl(ctx: Context, query: String): String =
        searchEngine(ctx).url.replace("%s", java.net.URLEncoder.encode(query, "UTF-8"))

    /** Mode malam halaman ([NightMode]); satu saklar untuk semua tab, diingat antar sesi. */
    fun nightMode(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_NIGHT, false)

    fun setNightMode(ctx: Context, on: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_NIGHT, on).apply()
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
        histCache = emptyList() // v0.36.115
        HostWatch.clear() // v0.36.425: memori host pihak ketiga (Diagnosa) ikut riwayat
        PickSidik.clearSeen() // v0.36.517
        AdBlock.clearWod(ctx) // v0.36.447: tanda situs spam popup (WOD adaptif) ikut riwayat
        SniffHeaders.clearLastPage(ctx) // v0.36.612: halaman terakhir ikut riwayat; header titipan TIDAK, itu jalur hapus cookie
        CatatanDebug.hapus() // v0.36.726 (M4 sweep v720): log debug ikut riwayat
    }

    /**
     * v0.36.612: hapus cookie dari dialog Hapus data ikut membuang salinan cookie di header titipan.
     * Mengikuti profil tab aktif: penyamaran hanya header memorinya, tab biasa yang persisten. Halaman terakhir
     * urusan riwayat ([clear]), tidak ikut di sini.
     */
    fun clearTitipan(ctx: Context, penyamaran: Boolean) {
        if (penyamaran) SniffHeaders.clearMemory() else SniffHeaders.clearHeaders(ctx)
    }

    // ---------- bookmark (v0.36.13): satu daftar di SharedPreferences privat yang sama dengan riwayat, terbaru di depan ----------

    private fun norm(u: String) = u.trim().trimEnd('/')

    /** Bookmark, terbaru dulu. [Entry.time] = kapan ditambahkan. */
    @Synchronized
    fun bookmarks(ctx: Context): List<Entry> {
        bmCache?.let { return it } // v0.36.115
        val a = try {
            JSONArray(prefs(ctx).getString(KEY_BM, null) ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
        val list = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val u = o.optString("u")
            if (u.isEmpty()) null else Entry(u, o.optString("t"), o.optLong("s"))
        }
        bmCache = list
        return list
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
        bmCache = list.toList() // v0.36.115
    }

    private fun write(ctx: Context, list: List<Entry>) {
        val a = JSONArray()
        for (e in list) a.put(JSONObject().put("u", e.url).put("t", e.title).put("s", e.time))
        prefs(ctx).edit().putString(KEY, a.toString()).apply()
        histCache = list.toList() // v0.36.115
    }

    private fun read(ctx: Context): JSONArray =
        try {
            JSONArray(prefs(ctx).getString(KEY, null) ?: "[]")
        } catch (_: Exception) {
            JSONArray()
        }
}
