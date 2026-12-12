package app.dumulbungkus

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File

/**
 * v0.36.52: UJI sementara: apakah HLS yang kena 403 di sniffer (OkHttp, Cronet, curl: semuanya 403) bisa diambil lewat WebView.
 *
 * Latar: alamat master.m3u8 yang sama ditolak semua klien di luar WebView (Referer, Origin, Sec-Fetch, sec-ch-ua, TLS Chrome,
 * IP, Range, User-Agent sudah dicoba), tetapi dibuka normal di WebView. Uji ini memakai WebView tersembunyi (tidak dipasang di layar):
 *  1. nav: WebView baru membuka alamat master langsung, lalu setelah 9 detik membaca keadaan elemen video (siap/durasi/galat);
 *  2. fetch: halaman buatan (loadDataWithBaseURL) dengan origin asal playlist, lalu origin player/halaman, yang melakukan
 *     fetch master, playlist kualitas pertama, dan 4 KB awal segmen pertama, dan mencatat kode HTTP, ukuran, dan awal isinya.
 * Hasilnya ke logcat tag "WebProbe" dan berkas files/webprobe.txt. Tidak mengubah perilaku lain; jalan otomatis (paling banyak
 * [MAX_RUNS] kali per proses) saat gambar mini HLS di dialog Temuan gagal 403. Kalau hasilnya sudah dapat, patch ini dicabut.
 * Balasan yang dibaca hanya dicatat sebagai teks pendek; tidak pernah dijalankan.
 */
object WebProbe {
    private const val TAG = "WebProbe"
    private const val MAX_RUNS = 3
    private const val STEP_MS = 25_000L
    private const val NAV_WAIT_MS = 9_000L

    /** Skrip untuk WebView halaman: daftar origin iframe (dipisah spasi). Dipanggil lewat evaluateJavascript. */
    const val FRAME_JS =
        "(function(){try{var o=[],f=document.querySelectorAll('iframe');for(var i=0;i<f.length;i++){var s=f[i].src||'';" +
            "if(/^https?:/i.test(s)){o.push(new URL(s).origin);}}return o.join(' ');}catch(e){return '';}})()"

    private const val NAV_JS =
        "(function(){try{var v=document.querySelector('video');if(v){return 'video: siap='+v.readyState+' durasi='+v.duration" +
            "+' lebar='+v.videoWidth+' galat='+(v.error?v.error.code:0);}return 'tanpa video; jenis='+document.contentType" +
            "+'; teks='+(document.body?document.body.innerText.slice(0,40):'');}catch(e){return 'js galat '+e;}})()"

    // fetch master -> playlist pertama -> 4 KB awal segmen pertama; hasilnya satu teks. Tanpa $ supaya aman di string Kotlin.
    private const val PROBE_JS = """
function (MASTER) {
  var out = [];
  function say(s) { out.push(s); }
  function hex(buf, n) { var u = new Uint8Array(buf), s = ''; for (var i = 0; i < u.length && i < n; i++) s += ('0' + u[i].toString(16)).slice(-2); return s; }
  function get(u, range) {
    var o = {};
    if (range) o.headers = {'Range': range};
    return fetch(u, o).then(function (r) {
      return r.arrayBuffer().then(function (b) { return {s: r.status, n: b.byteLength, t: r.headers.get('content-type') || '', b: b}; });
    }).catch(function (e) { return {s: -1, n: 0, t: '', b: new ArrayBuffer(0), err: String(e).slice(0, 80)}; });
  }
  function text(b) { try { return new TextDecoder().decode(b); } catch (e) { return ''; } }
  function firstUri(t, base) {
    var L = t.split(/\r?\n/);
    for (var i = 0; i < L.length; i++) {
      var l = L[i].trim();
      if (l && l.charAt(0) !== '#') { try { return new URL(l, base).href; } catch (e) { return null; } }
    }
    return null;
  }
  function show(name, r) { say(name + ': HTTP ' + r.s + ' ' + r.n + ' B ' + r.t + (r.err ? ' galat=' + r.err : '')); }
  return get(MASTER).then(function (m) {
    show('master', m);
    var mt = text(m.b);
    say('  awal=' + mt.slice(0, 16).replace(/\s+/g, ' '));
    var v = m.s === 200 ? firstUri(mt, MASTER) : null;
    if (!v) return;
    return get(v).then(function (p) {
      show('playlist', p);
      var seg = p.s === 200 ? firstUri(text(p.b), v) : null;
      if (!seg) return;
      say('  segmen=' + seg.split('?')[0].split('/').pop());
      return get(seg, 'bytes=0-4095').then(function (s) {
        show('segmen', s);
        say('  byte awal=' + hex(s.b, 8));
      });
    });
  }).then(function () { return out.join('\n'); });
}
"""

    private val claimed = HashSet<String>()

    /** true = jalan; false = sudah pernah untuk [key] atau jatah proses habis. */
    fun claim(key: String): Boolean = synchronized(claimed) { claimed.size < MAX_RUNS && claimed.add(key) }

    /** Hasil evaluateJavascript([FRAME_JS]) (string JSON atau "null") menjadi daftar origin. */
    fun parseOrigins(raw: String?): List<String> {
        if (raw.isNullOrEmpty() || raw == "null") return emptyList()
        val s = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return emptyList()
        return s.split(' ').filter { it.startsWith("http", ignoreCase = true) }
    }

    /** Jembatan satu arah dari halaman uji (buatan sendiri) ke app: hanya menerima teks hasil. */
    class Bridge(private val cb: (String) -> Unit) {
        @JavascriptInterface
        fun done(s: String) {
            cb(s)
        }
    }

    /** Jalankan uji (di utas utama). [seeds] = alamat/origin calon untuk halaman uji, berurutan dari yang paling mungkin. */
    fun run(act: Activity, masterUrl: String, ua: String, seeds: List<String>) {
        val app = act.applicationContext
        val own = FrameRef.webOrigin(masterUrl) ?: return
        val bases = ArrayList<String>()
        bases.add(own)
        for (s in seeds) {
            val o = FrameRef.webOrigin(s) ?: continue
            if (o !in bases && bases.size < 3) bases.add(o)
        }
        val out = StringBuilder()
        val say: (String) -> Unit = { s ->
            Log.d(TAG, s)
            out.append(s).append('\n')
        }
        say("=== uji WebView ${java.util.Date()} ===")
        say("alamat: ${masterUrl.take(200)}")
        say("UA: $ua")
        say("origin halaman uji: ${bases.joinToString(" ")}")
        toast(app, "Uji WebView jalan (sekitar 1 menit)...")

        val steps = ArrayList<(() -> Unit) -> Unit>()
        steps.add { next -> navStep(act, ua, masterUrl, say, next) }
        for (b in bases) steps.add { next -> fetchStep(act, ua, masterUrl, b, own, say, next) }
        var i = 0
        fun nextStep() {
            if (i < steps.size) {
                val s = steps[i]
                i++
                s { nextStep() }
            } else {
                say("selesai")
                runCatching { File(app.filesDir, "webprobe.txt").appendText(out.toString()) }
                toast(app, "Uji WebView selesai. Hasil: logcat -s WebProbe:D")
            }
        }
        nextStep()
    }

    private fun navStep(act: Activity, ua: String, url: String, say: (String) -> Unit, next: () -> Unit) {
        var note = ""
        runStep(act, ua, "nav: buka langsung di WebView baru", say, next) { w, end ->
            w.webViewClient = object : WebViewClient() {
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
                    if (request.isForMainFrame) note += " | HTTP ${errorResponse.statusCode}"
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) note += " | galat ${error.errorCode} ${error.description}"
                }
            }
            w.loadUrl(url)
            Handler(Looper.getMainLooper()).postDelayed({
                runCatching { w.evaluateJavascript(NAV_JS) { raw -> end((raw ?: "null") + note) } }
            }, NAV_WAIT_MS)
        }
    }

    private fun fetchStep(act: Activity, ua: String, master: String, base: String, own: String, say: (String) -> Unit, next: () -> Unit) {
        val label = if (base == own) "fetch dari halaman beralamat asal playlist ($base)" else "fetch dari halaman beralamat $base"
        runStep(act, ua, label, say, next) { w, end ->
            w.addJavascriptInterface(Bridge { text -> Handler(Looper.getMainLooper()).post { end("\n$text") } }, "dumulProbe")
            var started = false
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (started) return
                    started = true
                    view.evaluateJavascript(script(master), null)
                }
            }
            w.loadDataWithBaseURL("$base/", "<!doctype html><html><body>uji</body></html>", "text/html", "utf-8", null)
        }
    }

    private fun script(master: String): String =
        "($PROBE_JS)(" + JSONObject.quote(master) + ")" +
            ".then(function(t){dumulProbe.done(t);},function(e){dumulProbe.done('JS galat: '+e);});"

    /** Satu langkah uji: WebView baru yang tidak dipasang di layar, dibuang setelah [end] atau [STEP_MS]. Lalu [next]. */
    private fun runStep(
        act: Activity,
        ua: String,
        label: String,
        say: (String) -> Unit,
        next: () -> Unit,
        setup: (WebView, (String) -> Unit) -> Unit,
    ) {
        val main = Handler(Looper.getMainLooper())
        var w: WebView? = null
        var over = false
        val end: (String) -> Unit = { msg ->
            if (!over) {
                over = true
                say("[$label] $msg")
                runCatching {
                    w?.stopLoading()
                    w?.destroy()
                }
                next()
            }
        }
        try {
            val wv = WebView(act)
            wv.settings.javaScriptEnabled = true
            wv.settings.domStorageEnabled = true
            wv.settings.userAgentString = ua
            wv.settings.mediaPlaybackRequiresUserGesture = true
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
            w = wv
            main.postDelayed({ end("waktu habis") }, STEP_MS)
            setup(wv, end)
        } catch (e: Throwable) {
            end("gagal: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun toast(app: android.content.Context, msg: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(app, msg, Toast.LENGTH_LONG).show() }
    }
}
