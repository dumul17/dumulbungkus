package app.dumulbungkus

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import okhttp3.OkHttpClient
import okhttp3.Request
import org.chromium.net.CronetEngine
import org.chromium.net.CronetException
import org.chromium.net.UrlRequest
import org.chromium.net.UrlResponseInfo
import org.json.JSONTokener
import java.io.File
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * v0.36.51: UJI sementara untuk HTTP 403 pada playlist HLS (gambar mini Temuan gagal "HTTP 403").
 *
 * Yang sudah terbukti: Referer halaman utama + OkHttp = 403, Referer/Origin player lewat curl = 403, mesin Chrome (Cronet 141) dengan
 * Referer halaman utama = 403. Yang belum pernah dites: mesin Chrome + Referer/Origin yang benar (atau kosong), dan bentuk
 * header lain. Uji ini menembakkan satu alamat playlist yang kena 403 lewat Cronet dengan beberapa kombinasi Referer / Origin /
 * Sec-Fetch, lalu mencatat kode HTTP tiap kombinasi (plus server, cf-ray, dan awal isi balasan) ke logcat tag "HdrMatrix" dan
 * ke berkas files/hdrmatrix.txt. Kombinasi yang lolos (2xx) dicoba juga lewat OkHttp dengan header yang sama, untuk tahu
 * apakah Cronet memang diperlukan.
 *
 * Jalan otomatis, paling banyak [MAX_RUNS] kali per proses, saat dialog Temuan membuka gambar mini HLS yang gagal 403.
 * Tidak mengubah perilaku lain. Kalau hasilnya sudah dapat, patch ini dicabut lagi.
 */
object HeaderMatrix {
    private const val TAG = "HdrMatrix"
    private const val MAX_RUNS = 3
    private const val ONE_MS = 8_000L
    private const val MAX_ORIGINS = 5

    /** Skrip untuk WebView halaman: daftar origin iframe (dipisah spasi). Dipanggil lewat evaluateJavascript. */
    const val FRAME_JS =
        "(function(){try{var o=[],f=document.querySelectorAll('iframe');for(var i=0;i<f.length;i++){var s=f[i].src||'';" +
            "if(/^https?:/i.test(s)){o.push(new URL(s).origin);}}return o.join(' ');}catch(e){return '';}})()"

    private val claimed = HashSet<String>()

    /** true = jalan; false = sudah pernah untuk [key] atau jatah proses habis. */
    fun claim(key: String): Boolean = synchronized(claimed) { claimed.size < MAX_RUNS && claimed.add(key) }

    /** Hasil evaluateJavascript([FRAME_JS]) (string JSON atau "null") menjadi daftar origin. */
    fun parseOrigins(raw: String?): List<String> {
        if (raw.isNullOrEmpty() || raw == "null") return emptyList()
        val s = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return emptyList()
        return s.split(' ').filter { it.startsWith("http", ignoreCase = true) }
    }

    private class Combo(val label: String, val h: Map<String, String>)

    private class Res(val code: Int, val note: String, val body: String)

    /**
     * Jalankan uji di utas sendiri. [base] = header yang dipakai pengintai untuk [url] (User-Agent dan Cookie dibawa, Referer dan
     * Origin diganti per kombinasi). [seeds] = alamat/origin calon, berurutan dari yang paling mungkin (frame peminta, iframe halaman,
     * halaman utama, Referer temuan lain).
     */
    fun run(ctx: Context, client: OkHttpClient, url: String, base: Map<String, String>, seeds: List<String>) {
        val app = ctx.applicationContext
        Thread({
            try {
                runNow(app, client, url, base, seeds)
            } catch (e: Throwable) {
                Log.d(TAG, "uji gagal: ${e.javaClass.simpleName}: ${e.message}")
            }
        }, "hdr-matrix").start()
    }

    private fun runNow(app: Context, client: OkHttpClient, url: String, base: Map<String, String>, seeds: List<String>) {
        val out = StringBuilder()
        fun say(s: String) {
            Log.d(TAG, s)
            out.append(s).append('\n')
        }
        toast(app, "Uji header HLS jalan (sekitar 1 menit)...")
        val engine = try {
            CronetEngine.Builder(app).enableHttp2(true).enableBrotli(true).build()
        } catch (e: Throwable) {
            say("Cronet tidak jadi dibuat: ${e.javaClass.simpleName}: ${e.message}")
            toast(app, "Uji header batal: Cronet tidak jalan (lihat logcat HdrMatrix)")
            return
        }
        val exec = Executors.newSingleThreadExecutor()
        try {
            val origins = pickOrigins(url, seeds)
            val combos = buildCombos(url, base, origins)
            say("=== uji header ${java.util.Date()} ===")
            say("mesin: ${engine.versionString}")
            say("alamat: ${url.take(200)}")
            say("origin calon: ${origins.joinToString(" ")}")
            val tally = LinkedHashMap<Int, Int>()
            val good = ArrayList<String>()
            var okHttpChecks = 0
            for ((i, c) in combos.withIndex()) {
                val r = viaCronet(engine, exec, url, c.h)
                tally[r.code] = (tally[r.code] ?: 0) + 1
                val snippet = r.body.replace(Regex("\\s+"), " ").trim().take(if (r.code in 200..299) 24 else 140)
                say("[${i + 1}/${combos.size}] ${r.code} | ${c.label} |${r.note} | isi='$snippet'")
                if (r.code in 200..299) {
                    good.add(c.label)
                    if (okHttpChecks < 3) {
                        okHttpChecks++
                        say("    OkHttp dengan header sama: ${viaOkHttp(client, url, c.h)}")
                    }
                }
            }
            val summary = "RINGKAS: ${tally.entries.joinToString(", ") { "${it.key}=x${it.value}" }}" +
                (if (good.isEmpty()) " | tidak ada yang lolos" else " | lolos: ${good.joinToString(" ; ")}")
            say(summary)
            toast(app, "Uji header selesai: ${good.size} dari ${combos.size} lolos. Hasil: logcat -s HdrMatrix:D")
        } finally {
            runCatching { exec.shutdown() }
            runCatching { engine.shutdown() }
            runCatching { File(app.filesDir, "hdrmatrix.txt").appendText(out.toString()) }
        }
    }

    private fun pickOrigins(url: String, seeds: List<String>): List<String> {
        val set = LinkedHashSet<String>()
        for (s in seeds) FrameRef.webOrigin(s)?.let { set.add(it) }
        val list = ArrayList<String>(set.take(MAX_ORIGINS - 1))
        FrameRef.webOrigin(url)?.let { if (it !in list) list.add(it) }
        return list
    }

    private fun buildCombos(url: String, base: Map<String, String>, origins: List<String>): List<Combo> {
        val fixed = LinkedHashMap<String, String>()
        for ((k, v) in base) if (k.equals("User-Agent", true) || k.equals("Cookie", true)) fixed[k] = v
        fixed["Accept"] = "*/*"
        fixed["Accept-Language"] = "en-US,en;q=0.9"
        val out = ArrayList<Combo>()
        out.add(Combo("tanpa Referer dan Origin", fixed))
        val oldRef = base.entries.firstOrNull { it.key.equals("Referer", true) }?.value
        if (!oldRef.isNullOrEmpty()) out.add(Combo("Referer=$oldRef (cara lama)", fixed + ("Referer" to oldRef)))
        val own = FrameRef.webOrigin(url)
        for (o in origins) {
            val site = if (o == own) "same-origin" else "cross-site"
            out.add(Combo("Referer=$o/ saja", fixed + ("Referer" to "$o/")))
            out.add(Combo("Referer=$o/ + Origin=$o", fixed + mapOf("Referer" to "$o/", "Origin" to o)))
            out.add(
                Combo(
                    "Referer+Origin=$o + Sec-Fetch($site)",
                    fixed + mapOf("Referer" to "$o/", "Origin" to o, "Sec-Fetch-Site" to site, "Sec-Fetch-Mode" to "cors", "Sec-Fetch-Dest" to "empty"),
                ),
            )
        }
        return out
    }

    private fun headerOf(info: UrlResponseInfo, name: String): String? =
        info.allHeaders.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()

    private fun pick(info: UrlResponseInfo): String =
        listOf("server", "cf-ray", "cf-mitigated", "content-type", "content-length")
            .mapNotNull { n -> headerOf(info, n)?.let { "$n=$it" } }
            .joinToString(" ")

    /** Satu GET lewat Cronet: kode HTTP, beberapa header balasan, dan sekitar 2 KB awal isi; sisanya dibatalkan. */
    private fun viaCronet(engine: CronetEngine, exec: java.util.concurrent.Executor, url: String, headers: Map<String, String>): Res {
        val done = CountDownLatch(1)
        var code = -1
        var note = ""
        val body = StringBuilder()
        var redirects = 0
        val cb = object : UrlRequest.Callback() {
            override fun onRedirectReceived(request: UrlRequest, info: UrlResponseInfo, newLocationUrl: String) {
                redirects++
                note += " ->${newLocationUrl.take(80)}"
                if (redirects > 5) request.cancel() else request.followRedirect()
            }

            override fun onResponseStarted(request: UrlRequest, info: UrlResponseInfo) {
                code = info.httpStatusCode
                note += " " + pick(info)
                request.read(ByteBuffer.allocateDirect(2048))
            }

            override fun onReadCompleted(request: UrlRequest, info: UrlResponseInfo, byteBuffer: ByteBuffer) {
                byteBuffer.flip()
                val arr = ByteArray(byteBuffer.remaining())
                byteBuffer.get(arr)
                body.append(String(arr, Charsets.UTF_8))
                request.cancel()
            }

            override fun onSucceeded(request: UrlRequest, info: UrlResponseInfo) {
                done.countDown()
            }

            override fun onFailed(request: UrlRequest, info: UrlResponseInfo?, error: CronetException) {
                if (code < 0) note += " gagal: " + (error.message ?: error.javaClass.simpleName).take(80)
                done.countDown()
            }

            override fun onCanceled(request: UrlRequest, info: UrlResponseInfo?) {
                done.countDown()
            }
        }
        val b = engine.newUrlRequestBuilder(url, cb, exec)
        b.setHttpMethod("GET")
        for ((k, v) in headers) {
            try {
                b.addHeader(k, v)
            } catch (_: Exception) {
                // header yang ditolak Cronet: dilewati
            }
        }
        val req = b.build()
        req.start()
        if (!done.await(ONE_MS, TimeUnit.MILLISECONDS)) {
            req.cancel()
            done.await(2, TimeUnit.SECONDS)
            note += " (waktu habis)"
        }
        return Res(code, note.trimEnd(), body.toString())
    }

    private fun viaOkHttp(client: OkHttpClient, url: String, headers: Map<String, String>): String =
        try {
            val rb = Request.Builder().url(url)
            for ((k, v) in headers) rb.header(k, v)
            rb.header("Accept-Encoding", "identity")
            client.newCall(rb.build()).execute().use { r -> "HTTP ${r.code}" }
        } catch (e: Exception) {
            "gagal: ${e.message}".take(80)
        }

    private fun toast(app: Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
    }
}
