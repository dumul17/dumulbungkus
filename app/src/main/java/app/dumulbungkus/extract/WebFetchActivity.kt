package app.dumulbungkus.extract

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.os.PersistableBundle
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.R
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.util.UUID

/**
 * v0.36.xx: halaman yang boleh dibaca skrip pengambil file: http(s) di host TeraBox (persis atau subdomain). Skrip membawa nonce
 * dan memanggil jembatan `Android`; kalau WebView sempat pindah ke situs lain, skrip tidak boleh dijalankan di sana.
 */
internal fun isFetchHost(url: String?): Boolean {
    val u = url?.toHttpUrlOrNull() ?: return false
    return TeraBoxExtractor.isTeraBoxHost(u.host)
}

/** Titipan hasil dari layar web ke layar utama (satu proses, jadi tidak lewat Intent yang terbatas ukurannya). */
object WebFetchHub {
    @Volatile
    var info: ShareInfo? = null

    fun take(): ShareInfo? {
        val i = info
        info = null
        return i
    }
}

/**
 * Cadangan kalau TeraBox minta verifikasi ("need verify") untuk request dari app:
 * buka link di WebView, lalu daftar file diambil oleh JavaScript di dalam halaman itu sendiri,
 * jadi request-nya sama seperti dari browser (cookie, UA, dan sidik jari ikut).
 *
 * v0.36.27: tampilan diseragamkan dengan browser. Status dan tombol "Ambil file" kini ada di spanduk melayang [WebBanner]
 * (sama dengan spanduk "Ambil file" di browser); galat panjang (diagnosis) dibuka lewat ikon info di spanduk, bukan
 * memenuhi layar, dan tetap disalin otomatis ke clipboard.
 */
class WebFetchActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var banner: WebBanner
    private lateinit var infoBtn: ImageButton
    private lateinit var loadBar: ProgressBar
    private var detail = "" // teks lengkap galat terakhir (kosong = tidak ada); dibuka lewat [showDetail]
    private val nonce = UUID.randomUUID().toString()
    private var busy = false
    private var autoTried = false
    private var destroyed = false
    private var watchdog: Runnable? = null

    internal companion object {
        /** Skrip yang tidak membalas selama ini dianggap macet: tombol Ambil file hidup lagi (balasan yang telat tetap diterima). */
        const val WATCHDOG_MS = 60_000L
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/138.0.0.0 Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val dp = resources.displayMetrics.density
        loadBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.saveFormData = false // v0.36.397: kredensial hanya boleh disimpan vault, bukan WebView
            settings.userAgentString = DESKTOP_UA
            settings.allowFileAccess = false // halaman tidak punya urusan dengan file:// atau content://, apalagi dengan jembatan Android
            settings.allowContentAccess = false
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            addJavascriptInterface(Bridge(), "Android")
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadBar.progress = newProgress
                    loadBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    // pindah halaman utama ke luar TeraBox (redirect, tautan, skema aneh): dibatalkan
                    if (request?.isForMainFrame == true && !isFetchHost(request.url.toString())) {
                        banner.setText(getString(R.string.err_fetch_escape, request.url.host.orEmpty()))
                        return true
                    }
                    return false
                }

                override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                    if (request?.isForMainFrame != true || destroyed) return
                    busy = false
                    banner.action.isEnabled = true
                    banner.setText(getString(R.string.err_fetch_load_fail, error?.description ?: getString(R.string.err_fetch_network)))
                }

                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    // tanpa ini sistem mematikan proses app saat proses render WebView mati (memori sempit)
                    busy = false
                    if (!destroyed) {
                        banner.setText(getString(R.string.err_login_web_gone))
                        banner.action.isEnabled = false
                    }
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    // tunggu sebentar supaya redirect dan skrip halaman selesai, sekali saja
                    if (!autoTried && isFetchHost(url)) {
                        autoTried = true
                        view?.postDelayed({ fetchList() }, 1500)
                    }
                }
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        banner = WebBanner(this, "Ambil file") { fetchList() }
        banner.setText(getString(R.string.err_fetch_opening))
        banner.message.setOnClickListener { if (detail.isNotEmpty()) showDetail() }
        infoBtn = banner.addIcon(R.drawable.ic_info, "Detail galat") { showDetail() }.apply { visibility = View.GONE }
        banner.addIcon(R.drawable.ic_close, "Tutup") { finish() }

        val content = FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(banner.view, banner.params())
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(loadBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))
            addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        val url = intent.getStringExtra("url")?.takeIf { it.startsWith("http") }
        if (url == null) {
            banner.setText(getString(R.string.err_fetch_invalid))
            banner.action.visibility = View.GONE
            return
        }
        CookieStore.restoreToWebView(this) // cookie sesi hilang setelah app dimatikan: kembalikan dulu
        // tangkap panggilan share/list milik halaman sendiri (sebelum skrip halaman jalan)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, HOOK, setOf("*"))
        }
        web.loadUrl(url)
    }

    private fun fetchList() {
        if (busy || isFinishing || destroyed) return
        if (!isFetchHost(web.url)) {
            banner.setText(getString(R.string.err_fetch_not_terabox))
            return
        }
        busy = true
        banner.action.isEnabled = false
        detail = ""
        infoBtn.visibility = View.GONE
        banner.setText(getString(R.string.err_fetch_listing))
        web.evaluateJavascript(SCRIPT.replace("__NONCE__", nonce), null)
        // skrip yang tidak pernah membalas (halaman macet, proses render mati) jangan mengunci tombol selamanya
        watchdog?.let { web.removeCallbacks(it) }
        val wd = Runnable {
            if (busy && !destroyed) {
                busy = false
                banner.action.isEnabled = true
                banner.setText(getString(R.string.err_fetch_no_reply))
            }
        }
        watchdog = wd
        web.postDelayed(wd, WATCHDOG_MS)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(token: String, json: String) {
            if (token != nonce) return
            runOnUiThread { if (!destroyed && !isFinishing) handle(json) } // balasan telat setelah layar ditutup: dibuang
        }
    }

    private fun handle(json: String) {
        watchdog?.let { web.removeCallbacks(it) }
        busy = false
        banner.action.isEnabled = true
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            banner.setText(getString(R.string.err_fetch_unreadable, e.message.orEmpty()))
            return
        }

        if (o.optBoolean("ok")) {
            val files = parseWebFiles(o)
            if (files.isEmpty()) {
                banner.setText(getString(R.string.err_fetch_no_files))
                return
            }
            WebFetchHub.info = ShareInfo(
                title = o.optString("title"),
                files = files,
                debug = "[via halaman web, file=${files.size}]",
                warnings = parseWebWarnings(o),
            )
            saveCookies()
            setResult(RESULT_OK)
            finish()
            return
        }

        val resp = o.optString("resp")
        val head = when {
            resp.contains("verify", ignoreCase = true) ->
                "TeraBox menolak permintaan daftar file (need verify). Tidak ada captcha yang bisa diselesaikan di sini."
            o.optString("error") == "token" ->
                "Token halaman tidak ketemu."
            o.optString("error") == "nofiles" && noDlinkCount(o.optString("stats")) > 0 ->
                "Daftar file terbaca, tapi TeraBox tidak memberi link unduhan.\n\n" +
                    "Biasanya sesi login dibuat di jaringan yang berbeda (pindah Wi-Fi/data seluler, " +
                    "atau VPN dinyalakan/dimatikan). Coba samakan koneksi seperti saat login, " +
                    "atau tutup layar ini, buka Login TeraBox, pilih Hapus sesi di menu titik tiga, lalu login ulang."
            else -> "Gagal: ${o.optString("error")}"
        }
        val detailLines = listOf("resp", "hook", "frames", "state", "synth", "stats", "itemKeys", "rootKeys", "stateKeys", "stateList", "calls", "all", "perf", "dirErrors", "title", "text", "msg", "page")
            .filter { o.has(it) && o.optString(it).isNotEmpty() }
            .joinToString("\n") { "$it = ${o.optString(it)}" }
        val full = head + "\n\n" + cookieDiag() + "\n" + detailLines
        // spanduk hanya memuat paragraf pertama; sisanya (saran + diagnosis) lewat ikon info atau ketuk teks spanduk
        detail = full
        banner.setText(head.substringBefore("\n\n"))
        infoBtn.visibility = View.VISIBLE
        // salin otomatis supaya gampang ditempel ke chat (sensor surl/token dulu)
        try {
            copyDebugSensitive(full)
        } catch (_: Exception) {}
    }

    /**
     * v0.36.624: salinan debug ditandai sensitif (pratinjau clipboard disembunyikan
     * Android 13+), sama seperti VaultClip/diagnosa; isinya bisa memuat sisa token/sesi.
     * Kunci extra string supaya aman di Android lama.
     */
    private fun copyDebugSensitive(text: String) {
        val clip = android.content.ClipData.newPlainText("debug", text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .setPrimaryClip(clip)
    }

    /** Dialog berisi teks galat lengkap (bisa digulir dan dipilih), dengan tombol Salin. */
    private fun showDetail() {
        if (detail.isEmpty() || isFinishing) return
        val dp = resources.displayMetrics.density
        val pad = (20 * dp).toInt()
        val body = TextView(this).apply {
            text = detail
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(pad, pad / 2, pad, 0)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.err_detail_title)
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Salin") { _, _ ->
                try {
                    copyDebugSensitive(detail)
                } catch (_: Exception) {}
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    /** Jumlah file tanpa link unduhan dari ringkasan JS ("... tanpa dlink=184"), 0 kalau tidak ada. */
    private fun noDlinkCount(stats: String): Int =
        Regex("tanpa dlink=(\\d+)").find(stats)?.groupValues?.get(1)?.toIntOrNull() ?: 0

    /** Simpan cookie terbaru dari WebView supaya unduhan (OkHttp) ikut memakainya. */
    private fun saveCookies() = saveWebCookies(this, web.url)

    /** Nama cookie saja (tanpa nilainya, aman di-screenshot): ada apa di WebView dan di penyimpanan app. */
    private fun cookieDiag(): String {
        fun names(raw: String?) = raw.orEmpty().split(";").map { it.trim().substringBefore('=') }.filter { it.isNotEmpty() }
        val inWeb = names(CookieManager.getInstance().getCookie(web.url.orEmpty()))
        val inStore = names(CookieStore.load(this))
        return "cookieWebView(${inWeb.size}) = ${inWeb.joinToString(",")}\n" +
            "cookieTersimpan(${inStore.size}) = ${inStore.joinToString(",")}\n" +
            "ndus: webview=${"ndus" in inWeb} tersimpan=${"ndus" in inStore}"
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        destroyed = true
        watchdog?.let { runCatching { web.removeCallbacks(it) } }
        runCatching { web.removeJavascriptInterface("Android") }
        runCatching { web.stopLoading() }
        runCatching { (web.parent as? ViewGroup)?.removeView(web) }
        runCatching { web.destroy() } // dulu tidak pernah dibuang: WebView dan prosesnya menggantung sampai app mati
        super.onDestroy()
    }
}

/** Peringatan daftar sebagian dari balasan SCRIPT; dipakai layar web dan [HeadlessFetch] supaya jalurnya tidak beda. */
internal fun parseWebWarnings(o: JSONObject): List<ShareInfo.Warning> = ShareInfo.warningsOf(
    if (o.optInt("warnPage", 0) > 0) ShareInfo.Warning(ShareInfo.Warning.Kind.TRUNCATED) else null,
    ShareInfo.Warning(ShareInfo.Warning.Kind.FOLDER_FAILED, o.optInt("warnDir", 0).coerceAtLeast(0)),
    ShareInfo.Warning(ShareInfo.Warning.Kind.NO_LINK, o.optInt("warnNoLink", 0).coerceAtLeast(0)),
)

/** Daftar file dari balasan SCRIPT (`files`); dipakai layar web dan [HeadlessFetch]. */
internal fun parseWebFiles(o: JSONObject): List<RemoteFile> {
    val arr = o.optJSONArray("files") ?: return emptyList()
    val files = mutableListOf<RemoteFile>()
    for (i in 0 until arr.length()) {
        val f = arr.optJSONObject(i) ?: continue
        files += RemoteFile(
            path = f.optString("path"),
            name = f.optString("name"),
            size = f.optLong("size", 0L),
            dlink = f.optString("dlink"),
            thumb = f.optString("thumb"),
            fsid = f.optString("fsid"),
        )
    }
    return files
}

/** Simpan cookie WebView (gabung dengan yang sudah tersimpan) ke [CookieStore] supaya unduhan (OkHttp) memakainya. [pageUrl]: alamat halaman terakhir. */
internal fun saveWebCookies(ctx: Context, pageUrl: String?) {
    val cm = CookieManager.getInstance()
    cm.flush()
    val urls = TeraBoxCookies.OFFICIAL_PRIORITY.reversed() + listOfNotNull(pageUrl)
    // resmi menang, halaman terakhir hanya keluarga TeraBox dan hanya mengisi nama baru, simpanan lama paling belakang
    val merged = TeraBoxCookies.merge(
        (TeraBoxCookies.OFFICIAL_PRIORITY + listOfNotNull(pageUrl)).map { if (TeraBoxCookies.isFamilyUrl(it)) cm.getCookie(it) else null } + CookieStore.load(ctx),
    )
    if (merged.isNotEmpty()) {
        CookieStore.save(ctx, merged)
    }
    CookieStore.saveSnapshot(ctx, urls)
}

/** Dipasang sebelum skrip halaman jalan: merekam semua XHR/fetch halaman; yang berisi daftar file disimpan beserta balasannya. */
internal const val HOOK = """
(function () {
  if (window.__tbHook) return;
  window.__tbHook = true;
  window.__tbCalls = [];
  window.__tbAll = [];
  function mk(u) {
    try { return new URL(u, location.href).href; } catch (e) { return String(u); }
  }
  function recAll(m, u, st) {
    try {
      var q = new URL(u, location.href);
      if (q.host.indexOf('tera') < 0) return;
      if (window.__tbAll.length < 150) window.__tbAll.push(String(m) + ' ' + q.pathname + ' [' + st + ']');
    } catch (e) {}
  }
  function rec(u, b) {
    window.__tbCalls.push({ url: mk(u), body: String(b) });
  }
  function hit(u, b) {
    return u.indexOf('/share/list') >= 0 || b.indexOf('server_filename') >= 0 || b.indexOf('"fs_id"') >= 0 || b.indexOf('"isdir"') >= 0;
  }
  var oOpen = XMLHttpRequest.prototype.open, oSend = XMLHttpRequest.prototype.send;
  XMLHttpRequest.prototype.open = function (m, u) {
    this.__u = String(u);
    this.__m = String(m);
    return oOpen.apply(this, arguments);
  };
  XMLHttpRequest.prototype.send = function () {
    var x = this;
    x.addEventListener('loadend', function () {
      var u = x.__u || '';
      recAll(x.__m, u, x.status);
      var b = '';
      try { b = (x.responseType === '' || x.responseType === 'text') ? x.responseText : ''; } catch (e) {}
      if (hit(u, b)) rec(u, b);
    });
    return oSend.apply(this, arguments);
  };
  var oFetch = window.fetch;
  window.fetch = function (input, init) {
    var u = (typeof input === 'string') ? input : ((input && input.url) || '');
    var m = (init && init.method) || (input && input.method) || 'GET';
    var p = oFetch.apply(this, arguments);
    p.then(function (r) {
      recAll(m, u, r.status);
      var ct = '';
      try { ct = r.headers.get('content-type') || ''; } catch (e) {}
      if (ct.indexOf('json') < 0 && ct.indexOf('text') < 0) return;
      r.clone().text().then(function (t) { if (hit(u, t)) rec(u, t); }, function () {});
    }, function () { recAll(m, u, 'err'); });
    return p;
  };
})();
"""

/** Memakai balasan dan URL panggilan halaman sendiri (parameter lengkap), lalu menelusuri folder dengan URL yang sama. */
internal const val SCRIPT = """
(async function () {
  function send(o) { Android.onResult("__NONCE__", JSON.stringify(o)); }
  function mask(u) { return u.replace(/(jsToken=)[^&]+/, function (m, a) { return a + '<tok>'; }); }
  try {
    var calls = window.__tbCalls || [];
    var waited = 0;
    while (waited < 10000 && calls.length === 0) {
      await new Promise(function (r) { setTimeout(r, 200); });
      waited += 200;
      calls = window.__tbCalls || [];
    }
    var info = {
      page: location.href, title: document.title, hook: String(!!window.__tbHook),
      text: (document.body ? document.body.innerText : '').substring(0, 100),
      calls: calls.map(function (c) { return mask(c.url) + ' => ' + c.body.substring(0, 80); }).join('\n'),
      frames: String(document.querySelectorAll('iframe').length)
    };
    if (calls.length === 0) {
      info.all = (window.__tbAll || []).join(' | ');
      info.state = ['locals', 'yunData', '__NUXT__', '__INITIAL_STATE__', '__NEXT_DATA__'].filter(function (k) { return window[k]; }).join(',');
      try {
        info.perf = performance.getEntriesByType('resource')
          .filter(function (e) { return e.initiatorType === 'xmlhttprequest' || e.initiatorType === 'fetch'; })
          .filter(function (e) { return e.name.indexOf('tera') >= 0; })
          .map(function (e) { return e.name.split('?')[0].replace(/^https?:[/][/][^/]+/, ''); }).join(' | ');
      } catch (e) {}
    }

    // halaman ini tidak memanggil share/list (daftar ditanam di __INITIAL_STATE__): panggil sendiri dari dalam halaman
    if (calls.length === 0) {
      try {
        var tok = '';
        var ents = performance.getEntriesByType('resource');
        for (var q = 0; q < ents.length && !tok; q++) {
          var m1 = /[?&]jsToken=([^&]+)/.exec(ents[q].name);
          if (m1 && ents[q].name.indexOf('tera') >= 0) tok = m1[1];
        }
        var surl = new URL(location.href).searchParams.get('surl') || '';
        info.synth = 'tok=' + (tok ? 'ok' : 'none') + ' surl=' + surl.length;
        var cands = [surl.substring(1), surl];
        for (var c = 0; c < cands.length && calls.length === 0; c++) {
          if (!cands[c]) continue;
          var su = new URL('/share/list', location.origin);
          var sp = su.searchParams;
          sp.set('app_id', '250528'); sp.set('web', '1'); sp.set('channel', 'dubox'); sp.set('clienttype', '0');
          if (tok) sp.set('jsToken', tok);
          sp.set('page', '1'); sp.set('num', '20'); sp.set('by', 'name'); sp.set('order', 'asc');
          sp.set('shorturl', cands[c]); sp.set('root', '1');
          var rr = await fetch(su.href, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
          var tt = await rr.text();
          info.synth += ' | ' + c + ':' + rr.status + ':' + tt.substring(0, 80);
          if (/"errno"\s*:\s*0/.test(tt)) calls = [{ url: su.href, body: tt }];
        }
      } catch (e) { info.synth = (info.synth || '') + ' err ' + e; }
    }

    var rootCall = null;
    for (var i = 0; i < calls.length; i++) {
      var cu = new URL(calls[i].url);
      if (!cu.searchParams.has('dir') || cu.searchParams.get('root') === '1') { rootCall = calls[i]; break; }
    }
    if (!rootCall) {
      try {
        var st = window.__INITIAL_STATE__;
        info.stateKeys = Object.keys(st).slice(0, 25).join(',');
        var found = null;
        (function dig(o, pth, d) {
          if (found || !o || typeof o !== 'object' || d > 6) return;
          if (Array.isArray(o)) {
            if (o.length && o[0] && typeof o[0] === 'object' && (o[0].fs_id || o[0].server_filename || o[0].filename)) {
              found = { p: pth, n: o.length, k: Object.keys(o[0]).slice(0, 20).join(','), dl: String(!!o[0].dlink) };
              return;
            }
            for (var z = 0; z < Math.min(o.length, 3); z++) dig(o[z], pth + '[' + z + ']', d + 1);
            return;
          }
          var ks = Object.keys(o);
          for (var y = 0; y < ks.length && !found; y++) dig(o[ks[y]], pth + '.' + ks[y], d + 1);
        })(st, 'st', 0);
        if (found) info.stateList = found.p + ' n=' + found.n + ' dlink=' + found.dl + ' keys=' + found.k;
      } catch (e) {}
      info.error = 'nocall'; send(info); return;
    }

    var rootJson;
    try { rootJson = JSON.parse(rootCall.body); } catch (e) { info.error = 'badjson'; info.resp = rootCall.body.substring(0, 200); send(info); return; }
    if (rootJson.errno !== 0) { info.error = 'api'; info.resp = rootCall.body.substring(0, 250); send(info); return; }
    var rootUrl = new URL(rootCall.url);

    async function getJson(u) {
      var r = await fetch(u.href, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
      return await r.json();
    }
    async function pageAll(u, first) {
      var out = first.list || [];
      var num = parseInt(u.searchParams.get('num') || '0', 10);
      if (!u.searchParams.has('page') || !num) return out;
      var page = parseInt(u.searchParams.get('page') || '1', 10);
      var last = out.length;
      while (last >= num && page < 200) {
        page++;
        var v = new URL(u.href); v.searchParams.set('page', String(page));
        var j = await getJson(v);
        if (j.errno !== 0) { stats.pageBad++; break; }
        var it = j.list || [];
        out = out.concat(it);
        last = it.length;
      }
      if (last >= num && page >= 200) stats.pageBad++;
      return out;
    }

    var files = [];
    var dirErrors = [];
    var stats = { items: 0, dirs: 0, nodl: 0, keys: '', pageBad: 0 };
    async function walk(items) {
      for (var k = 0; k < items.length; k++) {
        var n = items[k];
        stats.items++;
        if (String(n.isdir) === '1') {
          stats.dirs++;
          var u = new URL(rootUrl.href);
          u.searchParams.set('dir', n.path);
          u.searchParams.set('root', '0');
          if (u.searchParams.has('page')) u.searchParams.set('page', '1');
          var first = await getJson(u);
          if (first.errno !== 0) { dirErrors.push(n.path + ':' + JSON.stringify(first).substring(0, 80)); continue; }
          await walk(await pageAll(u, first));
        } else if (!n.dlink) {
          stats.nodl++;
          if (!stats.keys) stats.keys = Object.keys(n).join(',');
        } else {
          files.push({
            path: n.path,
            name: n.server_filename || n.path.split('/').pop(),
            size: parseInt(n.size || '0', 10) || 0,
            dlink: n.dlink,
            fsid: String(n.fs_id || ''),
            thumb: (n.thumbs && (n.thumbs.url2 || n.thumbs.url3 || n.thumbs.url1)) || ''
          });
        }
      }
    }
    await walk(await pageAll(rootUrl, rootJson));
    if (files.length === 0) { info.error = 'nofiles'; info.dirErrors = dirErrors.join(' | ');
      info.itemKeys = stats.keys; info.rootKeys = Object.keys(rootJson).join(',');
      info.stats = 'item=' + stats.items + ', folder=' + stats.dirs + ', tanpa dlink=' + stats.nodl;
      send(info); return; }
    send({ ok: true, title: rootJson.title || '', files: files,
      warnDir: dirErrors.length, warnNoLink: stats.nodl, warnPage: stats.pageBad });
  } catch (e) {
    send({ error: 'js', msg: String(e) });
  }
})();
"""
