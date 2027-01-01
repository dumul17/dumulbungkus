package app.dumulbungkus.extract

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebView
import android.webkit.WebViewClient
import app.dumulbungkus.core.UrlHost
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.53: ambil alamat lewat WebView tersembunyi, untuk situs yang menolak (HTTP 403) semua klien di luar WebView.
 *
 * Latar: playlist HLS di tnmr.org dibalas 403 untuk OkHttp, Cronet (mesin Chrome), dan curl, apa pun header-nya, tetapi WebView
 * boleh. Uji v0.36.52 membuktikan `fetch` dari halaman di dalam WebView (origin asal playlist, atau origin player) mendapat master
 * 200, playlist 200, dan segmen 206. Jadi [get] menjalankan `fetch` di halaman WebView yang tidak dipasang di layar dan
 * mengirim isinya balik ke app (potongan base64 lewat [Bridge], bukan JS yang dijalankan dari balasan).
 *
 * v0.36.811 (M11): yang digusur hanya halaman tanpa pekerjaan ([pilihGusur]). Kalau semua sibuk, jumlahnya boleh lewat
 * [MAX_PAGES] sementara dan dipangkas lagi saat ada yang selesai.
 *
 * Satu halaman per origin ([loadDataWithBaseURL] beralamat origin itu, jadi `fetch` ke host yang sama = satu origin), dipakai
 * ulang, dibuang setelah [IDLE_MS] tidak terpakai. Cookie WebView ikut sendiri. Dipanggil dari utas latar (memblokir).
 * Dipakai sebagai jalan cadangan saat permintaan biasa dibalas 403; belum dipakai untuk unduhan (patch berikutnya).
 */
object WebGet {
    private const val TAG = "WebGet" // v0.36.55: isi dibaca bertahap (stream), bukan menunggu semuanya
    private const val IDLE_MS = 90_000L
    private const val MAX_PAGES = 3

    /** [code] = kode HTTP balasan; [body] = paling banyak `max` byte pertama. */
    class Result(val code: Int, val body: ByteArray, val type: String)

    private class Job {
        val latch = CountDownLatch(1)
        val buf = ByteArrayOutputStream()

        @Volatile var code = -1

        @Volatile var type = ""

        @Volatile var err = ""

        @Volatile var origin = "" // v0.36.103: supaya WebView yang mati hanya menggagalkan pekerjaannya sendiri

        @Volatile var headAt = 0L // v0.36.54: kapan kode balasan tiba (untuk log: macet sebelum atau sesudah balasan)

        var page: Page? = null // halaman yang menghitung pekerjaan ini di `active`; hanya utas utama
    }

    private class Page(val web: WebView) {
        var ready = false
        val queue = ArrayList<String>()
        var active = 0
        var lastUse = SystemClock.elapsedRealtime()
    }

    private val jobs = ConcurrentHashMap<Int, Job>()
    private val ids = AtomicInteger()
    private val pages = LinkedHashMap<String, Page>() // hanya diakses dari utas utama
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var app: Context? = null

    @Volatile private var ua: String = ""

    /** Dipanggil dari utas utama (mis. browser) supaya WebView tersembunyi memakai Context dan User-Agent yang sama dengan tab. */
    fun attach(context: Context, userAgent: String) {
        app = context.applicationContext
        if (userAgent.isNotEmpty()) ua = userAgent
    }

    // `fetch` lalu kirim isinya: head(kode, jenis), chunk(base64)..., end(). Tanpa $ supaya aman di string Kotlin.
    private const val FETCH_JS = """
function (id, url, range, max) {
  var P = window.dumulGet;
  function b64(u8) {
    var s = '', k = 0x8000;
    for (var i = 0; i < u8.length; i += k) s += String.fromCharCode.apply(null, u8.subarray(i, Math.min(u8.length, i + k)));
    return btoa(s);
  }
  var o = {}, CH = 196608, got = 0;
  if (range) o.headers = {'Range': range};
  function send(u) {
    var n = Math.min(u.length, max - got);
    for (var i = 0; i < n; i += CH) P.chunk(id, b64(u.subarray(i, Math.min(n, i + CH))));
    if (n > 0) got += n;
  }
  fetch(url, o).then(function (r) {
    P.head(id, r.status, r.headers.get('content-type') || '');
    if (!r.body || !r.body.getReader) {
      return r.arrayBuffer().then(function (ab) { send(new Uint8Array(ab)); P.end(id); });
    }
    var rd = r.body.getReader();
    function pump() {
      return rd.read().then(function (x) {
        if (x.done) { P.end(id); return; }
        send(x.value);
        if (got >= max) { rd.cancel(); P.end(id); return; }
        return pump();
      });
    }
    return pump();
  }).catch(function (e) { P.fail(id, String(e).slice(0, 80)); });
}
"""

    /** Jembatan dari halaman WebView buatan sendiri ke app: hanya menerima kode, jenis, dan potongan isi. */
    class Bridge {
        @JavascriptInterface
        fun head(id: Int, code: Int, type: String) {
            jobs[id]?.let {
                it.code = code
                it.type = type
                it.headAt = SystemClock.elapsedRealtime()
            }
        }

        @JavascriptInterface
        fun chunk(id: Int, b64: String) {
            val j = jobs[id] ?: return
            val bytes = Base64.decode(b64, Base64.DEFAULT)
            synchronized(j.buf) { j.buf.write(bytes) }
        }

        @JavascriptInterface
        fun end(id: Int) {
            jobs[id]?.latch?.countDown()
        }

        @JavascriptInterface
        fun fail(id: Int, msg: String) {
            val j = jobs[id] ?: return
            j.err = msg
            j.latch.countDown()
        }
    }

    /**
     * GET [url] lewat WebView (dengan header Range [range] kalau tidak null), paling banyak [max] byte pertama, menunggu paling
     * lama [timeoutMs]. Memblokir: jangan di utas utama. Kode HTTP bukan 2xx tetap dikembalikan (bukan pengecualian).
     */
    fun get(url: String, range: String?, max: Long, timeoutMs: Long): Result {
        if (Looper.myLooper() == Looper.getMainLooper()) throw IOException("WebGet tidak boleh di utas utama")
        val ctx = app ?: throw IOException("WebView belum siap")
        val origin = UrlHost.webOrigin(url) ?: throw IOException("alamat tidak valid")
        val id = ids.incrementAndGet()
        val job = Job()
        job.origin = origin
        jobs[id] = job
        val t0 = SystemClock.elapsedRealtime()
        val name = url.substringBefore('?').substringAfterLast('/').take(40)
        var note = "?"
        try {
            main.post { start(ctx, origin, id, url, range, max) }
            if (!job.latch.await(timeoutMs, TimeUnit.MILLISECONDS)) {
                val got = synchronized(job.buf) { job.buf.size() }
                if (range != null && job.code in 200..299 && got > 0) {
                    // v0.36.55: potongan segmen menetes pelan: awal yang sudah sampai dipakai saja (cukup untuk satu frame kalau ada keyframe)
                    note = "waktu habis, dipakai sebagian kode=${job.code} byte=$got"
                    return Result(job.code, synchronized(job.buf) { job.buf.toByteArray() }, job.type)
                }
                note = "waktu habis kode=${job.code} byte=$got"
                throw IOException("waktu habis (WebView k=${job.code} b=$got)")
            }
            if (job.err.isNotEmpty()) {
                note = "galat ${job.err}"
                throw IOException("WebView: ${job.err}")
            }
            val body = synchronized(job.buf) { job.buf.toByteArray() }
            note = "kode=${job.code} byte=${body.size} balasan=${if (job.headAt > 0L) job.headAt - t0 else -1L}ms"
            return Result(job.code, body, job.type)
        } finally {
            Log.d(TAG, "$name ${range ?: ""} $note total=${SystemClock.elapsedRealtime() - t0}ms")
            jobs.remove(id)
            main.post { release(job) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun start(ctx: Context, origin: String, id: Int, url: String, range: String?, max: Long) {
        val job = jobs[id] ?: return
        try {
            var p = pages[origin]
            if (p == null) {
                gusur(MAX_PAGES - 1) // sisakan satu tempat untuk halaman baru
                val w = WebView(ctx)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                w.settings.saveFormData = false // v0.36.397
                if (ua.isNotEmpty()) w.settings.userAgentString = ua
                w.addJavascriptInterface(Bridge(), "dumulGet")
                w.webViewClient = object : WebViewClient() {
                    // v0.36.103: tanpa ini proses render yang mati (memori sempit) mematikan seluruh app, termasuk layanan unduhan
                    override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                        if (pages[origin]?.web === view) pages.remove(origin)
                        runCatching { view?.destroy() }
                        for (j in jobs.values) {
                            if (j.origin == origin) {
                                j.err = "proses render berhenti"
                                j.latch.countDown()
                            }
                        }
                        return true
                    }

                    override fun onPageFinished(view: WebView, url: String) {
                        val pg = pages[origin] ?: return
                        if (pg.ready) return
                        pg.ready = true
                        for (s in pg.queue) view.evaluateJavascript(s, null)
                        pg.queue.clear()
                    }
                }
                w.loadDataWithBaseURL("$origin/", "<!doctype html><html><body></body></html>", "text/html", "utf-8", null)
                p = Page(w)
                pages[origin] = p
            }
            p.active++
            job.page = p
            p.lastUse = SystemClock.elapsedRealtime()
            val script = "($FETCH_JS)($id," + JSONObject.quote(url) + "," +
                (if (range == null) "null" else JSONObject.quote(range)) + ",$max);"
            if (p.ready) p.web.evaluateJavascript(script, null) else p.queue.add(script)
        } catch (e: Throwable) {
            job.err = "${e.javaClass.simpleName}: ${e.message}".take(80)
            job.latch.countDown()
        }
    }

    private fun gusur(sisakan: Int) {
        for (k in pilihGusur(pages.map { Triple(it.key, it.value.active, it.value.lastUse) }, sisakan)) {
            pages.remove(k)?.let { runCatching { it.web.destroy() } }
        }
    }

    /**
     * Lepas pekerjaan dari halaman yang benar-benar menghitungnya. Dulu dicari lewat origin, jadi pekerjaan yang batal
     * sebelum [start] (atau halamannya sudah diganti) mengurangi `active` milik pekerjaan lain.
     */
    private fun release(job: Job) {
        job.page?.let {
            if (it.active > 0) it.active--
            it.lastUse = SystemClock.elapsedRealtime()
        }
        job.page = null
        gusur(MAX_PAGES)
        main.postDelayed({ reap() }, IDLE_MS + 1_000L)
    }

    private fun reap() {
        val now = SystemClock.elapsedRealtime()
        val iter = pages.entries.iterator()
        while (iter.hasNext()) {
            val p = iter.next().value
            if (p.active == 0 && now - p.lastUse > IDLE_MS) {
                runCatching { p.web.destroy() }
                iter.remove()
            }
        }
    }
}

/**
 * v0.36.811 (M11): kunci halaman yang digusur supaya tinggal [sisakan], dari [halaman] (kunci, pekerjaan aktif, terakhir
 * dipakai). Hanya yang menganggur, paling lama tidak dipakai dulu; yang sibuk tidak pernah ikut.
 */
internal fun <K> pilihGusur(halaman: List<Triple<K, Int, Long>>, sisakan: Int): List<K> =
    halaman.filter { it.second == 0 }.sortedBy { it.third }.take((halaman.size - sisakan).coerceAtLeast(0)).map { it.first }
