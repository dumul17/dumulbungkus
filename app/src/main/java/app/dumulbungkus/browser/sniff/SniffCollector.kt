package app.dumulbungkus.browser.sniff
import app.dumulbungkus.core.RequestSpec
import app.dumulbungkus.core.MediaName

import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.page.FrameGuard
import app.dumulbungkus.browser.page.PageScripts
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tools.FbTrackBook
import app.dumulbungkus.browser.tools.FrameMediaKind
import app.dumulbungkus.browser.tools.HitBook
import app.dumulbungkus.browser.tools.PageQuota
import app.dumulbungkus.extract.DisguisedHls
import app.dumulbungkus.media.FbDash
import app.dumulbungkus.media.HlsParser
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONTokener
import java.util.concurrent.ExecutorService

/**
 * v0.36.272: temuan pengintai: dicatat, dipindai dari halaman, diperiksa (video iklan, HLS samaran), dan diukur.
 * Dipindah apa adanya dari [BrowserActivity]; interceptor WebView dan tampilan tombol/spanduk tetap di Activity.
 */
internal class SniffCollector(
    private val activity: AppCompatActivity,
    private val probePool: ExecutorService,
    private val probeClient: OkHttpClient,
    private val page: Page,
) {
    interface Page {
        val web: WebView
        val pageUrl: String
        val sniffOn: Boolean
        fun headersFor(url: String, referer: String, halaman: String = referer): Map<String, String>

        /** v0.36.810 (#5): catat [url] sebagai playlist di mode tab aktif, sebelum [headersFor] dipanggil. */
        fun tandaiPlaylist(url: String)
        fun refresh()
        fun stopPickAd()

        /** v0.36.766: [url] kena adblock di halaman ini. */
        fun iklan(url: String): Boolean
    }

    private val hits = BrowserStore.hits
    private val fbTracks = BrowserStore.fbTracks
    private var hitSeq = 0 // dilanjutkan dari temuan yang sudah ada saat browser dibuka lagi

    /** v0.36.102: jatah pengukuran ([probe]) dan unduhan tanpa dialog ([HitDownloads.link]) per halaman; diisi ulang tiap halaman dimulai. */
    private val quota = PageQuota(MAX_PROBES, MAX_AUTO_STARTS)

    fun nextSeq(): Int = ++hitSeq

    fun takeAutoStart(): Boolean = quota.takeAutoStart()

    /** Sambung lagi sesudah dibuka dari keadaan diminimalkan. */
    fun resume() {
        hitSeq = hits.values.maxOfOrNull { it.seq } ?: 0
        // pengukuran yang terputus saat diminimalkan diulang
        for (h in hits.values) if (h.kind.direct && !h.probed) probe(h, page.headersFor(h.url, h.referer, h.halaman))
    }

    /**
     * v0.36.25: satu trek DASH Facebook terlihat. Trek video jadi satu temuan ([SniffKind.FBDASH]) dengan alamat seluruh trek;
     * trek suara hanya dicatat dan dipasangkan saat diunduh ([HitNames.audioFor]), karena suaranya bisa baru terlihat sesudah videonya.
     */
    fun addFbTrack(t: FbDash.Found, referer: String) {
        if (!page.sniffOn) return
        val key = MediaSniffer.keyOf(t.url)
        FbTrackBook.offer(fbTracks, t.url, key, t.audio, t.label, MAX_FB_TRACKS) ?: return
        if (t.audio) return
        addHit(t.url, SniffKind.FBDASH, referer)
        hits[key]?.let { if (it.title.isEmpty()) it.title = HitNames.fbTitle(page.web.title.orEmpty(), t.label) }
    }

    // v0.36.56: playlist HLS yang disamarkan ([DisguisedHls]); hanya dari utas utama
    @Volatile
    var disguiseDone = false // v0.36.113: dibaca juga dari utas intercept WebView (lewati pencatatan calon kalau halaman ini sudah diperiksa)
        private set
    @Volatile
    var disguiseGen = 0 // v0.36.111: dibaca juga dari utas intercept WebView; hanya utas utama yang menaikkan
        private set

    /** v0.36.113: alamat media yang sudah diterima [addHit] di halaman ini (dibaca utas intercept, ditulis utas utama); lihat `Client.shouldInterceptRequest` di [BrowserActivity]. */
    val postedHits: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** v0.36.115: penjadwal pemindaian video iklan di [addHit]; utas utama saja. */
    private val adScanGate = ScanGate(1000L)

    /** v0.36.113: sudah ada satu [checkDisguised] yang menunggu di antrean utas utama. */
    val disguisePending = java.util.concurrent.atomic.AtomicBoolean(false)

    fun resetDisguised() {
        quota.reset()
        disguiseDone = false
        disguiseGen++
        postedHits.clear() // selalu dipanggil bersama hits.clear(): halaman/tab/pengintai berganti, semua alamat boleh masuk lagi
        DisguisedHls.reset()
        adVideoKeys.clear()
        childQuality.clear()
        page.stopPickAd() // v0.36.63
    }

    // v0.36.57: video iklan (spanduk video berulang tanpa suara): dikenali dari elemennya, lalu disembunyikan dari Temuan dan spanduk
    private val adVideoKeys = HashSet<String>()

    /** v0.36.765: kunci playlist kualitas -> resolusinya, dari playlist induk halaman ini. Utas utama saja. */
    private val childQuality = HashMap<String, String>()

    /**
     * Pindai elemen `<video>` di halaman utama dan iframe satu-situs (iklan sering di iframe about:blank buatan skrip) mencari yang
     * berciri iklan ([PageScripts.AD_JS]); alamatnya dicatat dan temuan yang cocok disembunyikan. [then] dipanggil setelah selesai.
     */
    fun markAdVideos(then: (() -> Unit)? = null) {
        val gen = disguiseGen
        page.web.evaluateJavascript(PageScripts.AD_JS) { raw ->
            try {
                val text = JSONTokener(raw ?: "null").nextValue() as? String
                if (text != null && gen == disguiseGen) {
                    val arr = JSONArray(text)
                    var changed = false
                    for (i in 0 until arr.length()) {
                        val key = MediaSniffer.keyOf(arr.getString(i))
                        adVideoKeys.add(key)
                        val h = hits[key]
                        if (h != null && !h.hidden) {
                            h.hidden = true
                            changed = true
                        }
                    }
                    if (changed) page.refresh()
                }
            } catch (_: Exception) {
                // hasil skrip tidak terbaca: daftar tetap seperti semula
            }
            then?.invoke()
        }
    }

    /** Terlihat potongan/kunci HLS: kalau halaman belum punya temuan HLS, periksa calon playlist samaran (sekali per halaman). */
    fun checkDisguised() {
        if (disguiseDone || !page.sniffOn) return
        disguiseDone = true
        if (hits.values.any { it.kind == SniffKind.HLS && !it.listed }) return
        val groups = DisguisedHls.snapshot()
        if (groups.first.isEmpty() && groups.second.isEmpty()) return
        val gen = disguiseGen
        // header (cookie) diambil di sini, utas utama
        val hd = HashMap<String, Map<String, String>>()
        for (c in groups.first + groups.second) {
            page.tandaiPlaylist(c.url) // pemutar memintanya lewat fetch/XHR, jadi periksa dengan Origin
            hd[c.url] = page.headersFor(c.url, c.referer)
        }
        try {
            probePool.execute {
                DisguisedHls.checkAll(
                    probeClient, groups,
                    { hd[it.url].orEmpty() },
                    { gen == disguiseGen && !activity.isFinishing && !activity.isDestroyed },
                ) { c ->
                    activity.runOnUiThread {
                        if (gen == disguiseGen && !activity.isFinishing && !activity.isDestroyed) addHit(c.url, SniffKind.HLS, c.referer)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    /** v0.36.58: temuan dari laporan frame ([FrameRef.onMedia]): elemen `<video>`/`<audio>` yang diputar atau playlist berjenis mpegurl. */
    val mediaFromFrame: (WebView, String, Char, String, Boolean) -> Unit = { view, url, k, origin, isMain ->
        // v0.36.118: laporan frame utama dari halaman yang sudah ditinggalkan (tiba setelah halaman baru mulai) dibuang
        if (page.sniffOn && view === page.web && (!isMain || FrameGuard.mainFrameReportCurrent(origin, view.url))) {
            val kind = FrameMediaKind.of(MediaSniffer.classify(url), k)
            addHit(url, kind, "$origin/")
        }
    }

    fun addHit(url: String, kind: SniffKind, referer: String) {
        if (!page.sniffOn) return
        if (kind == SniffKind.HLS || kind == SniffKind.DASH) page.tandaiPlaylist(url)
        val key = MediaSniffer.keyOf(url)
        if (key in hits) return
        // v0.36.766: dinilai di sini, satu pintu untuk semua sumber temuan (jaringan, laporan frame, pindaian DOM, HLS samaran)
        val listed = page.iklan(url)
        val h = SniffHit(url, kind, referer, key, nextSeq(), halaman = page.pageUrl)
        if (key in adVideoKeys) h.hidden = true // v0.36.57: sudah dikenali sebagai video iklan
        h.listed = listed
        h.pageTitle = MediaName.title(page.web.title.orEmpty())
        childQuality[key]?.let {
            h.child = true
            h.quality = it
        }
        hits[key] = h
        // v0.36.116: temuan yang terbuang juga dikeluarkan dari postedHits, kalau tidak alamat itu tak bisa masuk lagi di halaman ini
        HitBook.trim(hits, postedHits, MAX_HITS, MAX_POSTED) // batas per halaman; terburuknya alamat diposting ulang sekali
        if (kind == SniffKind.VIDEO && !h.hidden) {
            // elemennya baru dipasang skrip iklan: cek sebentar lagi, dan sekali lagi kalau pemuatannya lambat
            // v0.36.115: temuan yang datang berdekatan berbagi satu pasang pemindaian (tiap pemindaian membaca seluruh DOM halaman),
            // dulu tiap temuan menjadwalkan dua sendiri-sendiri
            val gen = disguiseGen
            if (adScanGate.allow(android.os.SystemClock.uptimeMillis(), gen)) {
                for (d in longArrayOf(800L, 3500L)) {
                    page.web.postDelayed({ if (gen == disguiseGen && !activity.isFinishing && !activity.isDestroyed) markAdVideos() }, d)
                }
            }
        }
        if (kind.direct && kind != SniffKind.HLS && !listed) { // iklan tidak diukur
            // header diambil di sini (utas utama), pengukurannya di latar
            probe(h, page.headersFor(url, referer, h.halaman))
        } else {
            h.probed = true // stream (HLS/DASH): tidak diukur, playlist-nya cuma beberapa KB (jangan sampai disembunyikan sebagai "terlalu kecil")
        }
        if (kind == SniffKind.HLS && !listed) readMaster(h, page.headersFor(url, referer, h.halaman))
        page.refresh()
    }

    /** v0.36.765: baca playlist [h]; kalau induk, catat resolusinya dan lipat playlist kualitasnya ke induk. */
    private fun readMaster(h: SniffHit, headers: Map<String, String>) {
        if (!quota.takeProbe()) return
        val gen = disguiseGen
        try {
            probePool.execute {
                if (gen != disguiseGen || activity.isFinishing || activity.isDestroyed) return@execute
                val variants = try {
                    val req = RequestSpec(h.url, owned = headers, identity = RequestSpec.Identity.AFTER_OWNED, browserDownload = true).build()
                    probeClient.newCall(req).execute().use { r ->
                        val text = if (r.isSuccessful) r.peekBody(MAX_MASTER).string() else ""
                        if (HlsParser.isPlaylist(text)) HlsParser.parseMaster(text, r.request.url.toString()) else null
                    }
                } catch (_: Exception) {
                    null // gagal dibaca: temuan tampil apa adanya
                } ?: return@execute
                activity.runOnUiThread {
                    if (gen != disguiseGen || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    h.qualities = variants.filter { it.height > 0 }.map { it.height }.distinct().sortedDescending().joinToString("/") { "${it}p" }
                    for (v in variants) {
                        val key = MediaSniffer.keyOf(v.url)
                        if (key == h.key) continue
                        val q = if (v.height > 0) "${v.height}p" else ""
                        childQuality[key] = q
                        hits[key]?.let {
                            it.child = true
                            it.quality = q
                        }
                    }
                    page.refresh()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // activity sedang ditutup
        }
    }

    /** Ukur [h] dengan satu permintaan `Range: bytes=0-0`. Balasan halaman web atau file sangat kecil (iklan, pelacak) disembunyikan. */
    private fun probe(h: SniffHit, headers: Map<String, String>) {
        if (!quota.takeProbe()) {
            h.probed = true // jatah halaman ini habis: tampil dengan ukuran tak diketahui, tanpa permintaan
            return
        }
        val gen = disguiseGen // v0.36.115: utas utama; antrean probe 2 utas bisa tertinggal di belakang halaman yang sudah berganti
        try {
            probePool.execute {
                // temuan halaman lama sudah dibuang bersama daftarnya (resetDisguised selalu berpasangan dengan hits.clear()):
                // tidak perlu permintaan jaringan (membawa cookie) untuk hasil yang tidak akan dilihat siapa pun
                if (gen != disguiseGen || activity.isFinishing || activity.isDestroyed) return@execute
                var size = 0L
                var bad = false
                try {
                    val req = RequestSpec(h.url, owned = headers, identity = RequestSpec.Identity.AFTER_OWNED, browserDownload = true, range = "bytes=0-0").build()
                    probeClient.newCall(req).execute().use { r ->
                        val rd = HitProbe.read(r.code, r.header("Content-Type"), r.header("Content-Range"), r.body?.contentLength())
                        bad = rd.bad
                        size = rd.size
                    }
                } catch (_: Exception) {
                    // gagal mengukur: temuan tetap tampil dengan ukuran tak diketahui
                }
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    h.size = size
                    h.probed = true
                    if (HitProbe.shouldHide(HitProbe.Reading(size, bad), h.kind)) h.hidden = true
                    page.refresh()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // activity sedang ditutup
        }
    }

    /**
     * Elemen `<video>`/`<audio>` di halaman: ada situs yang alamatnya tidak berekstensi, atau sumbernya dipasang lewat skrip.
     * Yang `blob:` dilewati (potongan di memori, tidak punya alamat yang bisa diunduh). [then] dipanggil setelah selesai.
     */
    fun scanDom(then: (() -> Unit)?) {
        // v0.36.118: hasil pemindaian halaman/tab lama (halaman berganti selagi skrip jalan) tidak boleh masuk daftar yang sekarang
        val gen = disguiseGen
        val scanned = page.web
        scanned.evaluateJavascript(PageScripts.SCAN_JS) { raw ->
            try {
                val text = JSONTokener(raw ?: "null").nextValue() as? String
                if (text != null && gen == disguiseGen && scanned === page.web) {
                    val arr = JSONArray(text)
                    for (i in 0 until arr.length()) {
                        val pair = arr.getJSONArray(i)
                        val u = pair.getString(0)
                        val kind = MediaSniffer.classify(u)
                            ?: if (pair.getString(1) == "a") SniffKind.AUDIO else SniffKind.VIDEO
                        addHit(u, kind, page.pageUrl)
                    }
                }
            } catch (_: Exception) {
                // hasil skrip tidak terbaca: daftar dari pengintai request tetap dipakai
            }
            then?.invoke()
        }
    }

    private companion object {
        const val MAX_HITS = 100
        const val MAX_MASTER = 256L * 1024
        const val MAX_POSTED = 600 // v0.36.116: batas postedHits per halaman

        /** v0.36.102: pengukuran Range paling banyak per halaman (sisanya tampil tanpa ukuran). */
        const val MAX_PROBES = 30

        /** v0.36.102: unduhan dari halaman yang boleh jalan tanpa dialog per halaman (media dan situs tepercaya). */
        const val MAX_AUTO_STARTS = 10
        const val MAX_FB_TRACKS = 60
    }
}
