package app.dumultera

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.util.UUID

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
 */
class WebFetchActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var button: Button
    private val nonce = UUID.randomUUID().toString()
    private var busy = false
    private var autoTried = false

    private companion object {
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/138.0.0.0 Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        status = TextView(this).apply {
            text = "Membuka halaman link…"
            setPadding(24, 16, 24, 16)
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = DESKTOP_UA
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            addJavascriptInterface(Bridge(), "Android")
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // tunggu sebentar supaya redirect dan skrip halaman selesai, sekali saja
                    if (!autoTried) {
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
        button = Button(this).apply {
            text = "Ambil daftar file"
            setOnClickListener { fetchList() }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(status)
            addView(web, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(button)
        }
        setContentView(root)

        val url = intent.getStringExtra("url")?.takeIf { it.startsWith("http") }
        if (url == null) {
            status.text = "Link tidak valid"
            button.visibility = View.GONE
            return
        }
        web.loadUrl(url)
    }

    private fun fetchList() {
        if (busy || isFinishing) return
        busy = true
        button.isEnabled = false
        status.text = "Mengambil daftar file…"
        web.evaluateJavascript(SCRIPT.replace("__NONCE__", nonce), null)
    }

    private inner class Bridge {
        @JavascriptInterface
        fun onResult(token: String, json: String) {
            if (token != nonce) return
            runOnUiThread { handle(json) }
        }
    }

    private fun handle(json: String) {
        busy = false
        button.isEnabled = true
        val o = try {
            JSONObject(json)
        } catch (e: Exception) {
            status.text = "Balasan tidak terbaca: ${e.message}"
            return
        }

        if (o.optBoolean("ok")) {
            val arr = o.optJSONArray("files")
            val files = mutableListOf<RemoteFile>()
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val f = arr.optJSONObject(i) ?: continue
                    files += RemoteFile(
                        path = f.optString("path"),
                        name = f.optString("name"),
                        size = f.optLong("size", 0L),
                        dlink = f.optString("dlink"),
                    )
                }
            }
            if (files.isEmpty()) {
                status.text = "Tidak ada file yang bisa diunduh di link ini."
                return
            }
            WebFetchHub.info = ShareInfo(
                title = o.optString("title"),
                files = files,
                debug = "[via halaman web, file=${files.size}]",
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
            else -> "Gagal: ${o.optString("error")}"
        }
        val detail = listOf("resp", "url", "surl", "title", "text", "htmlLen", "hasToken", "msg", "page")
            .filter { o.has(it) && o.optString(it).isNotEmpty() }
            .joinToString("\n") { "$it = ${o.optString(it)}" }
        status.text = head + "\n\n" + detail
        status.textSize = 11f
    }

    /** Simpan cookie terbaru dari WebView supaya unduhan (OkHttp) ikut memakainya. */
    private fun saveCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()
        val merged = linkedMapOf<String, String>()
        fun add(raw: String?) {
            raw ?: return
            for (pair in raw.split(";")) {
                val p = pair.trim()
                val i = p.indexOf('=')
                if (i > 0) merged[p.substring(0, i)] = p.substring(i + 1)
            }
        }
        add(CookieStore.load(this))
        val urls = listOfNotNull(
            "https://www.terabox.com",
            "https://terabox.com",
            "https://www.1024terabox.com",
            "https://1024terabox.com",
            "https://www.1024tera.com",
            "https://dm.1024tera.com",
            web.url,
        )
        for (u in urls) add(cm.getCookie(u))
        if (merged.isNotEmpty()) {
            CookieStore.save(this, merged.entries.joinToString("; ") { "${it.key}=${it.value}" })
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        web.removeJavascriptInterface("Android")
        super.onDestroy()
    }
}

/** Logika yang sama dengan TeraBoxExtractor.fetchData, tapi jalan di dalam halaman (origin yang sama). */
private const val SCRIPT = """
(async function () {
  function send(o) { Android.onResult("__NONCE__", JSON.stringify(o)); }
  try {
    var href = location.href;
    var html = await (await fetch(href, { credentials: 'include' })).text();
    function between(d, a, b) {
      var s = d.indexOf(a); if (s < 0) return null;
      var st = s + a.length; var e = d.indexOf(b, st);
      return e < 0 ? null : d.substring(st, e);
    }
    var logid = between(html, 'dp-logid=', '&') || '';
    var jsToken = between(html, 'fn%28%22', '%22%29');
    var surl = null;
    var m = href.match(/[?&]surl=([A-Za-z0-9_-]+)/);
    if (m) { surl = m[1]; }
    else { m = href.match(/\/s\/([A-Za-z0-9_-]+)/); if (m) { surl = m[1].replace(/^1/, ''); } }
    function pageInfo() {
      return { page: href, title: document.title,
               text: (document.body ? document.body.innerText : '').substring(0, 150),
               htmlLen: html.length, hasToken: !!jsToken, surl: surl };
    }
    if (!surl || !jsToken) { var t = pageInfo(); t.error = 'token'; send(t); return; }

    var base = location.origin + '/share/list?app_id=250528&web=1&channel=dubox&clienttype=0&jsToken=' +
      jsToken + '&dp-logid=' + logid + '&by=name&order=asc&shorturl=' + surl;
    async function list(u) {
      var r = await fetch(u, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
      return await r.json();
    }
    var root = await list(base + '&site_referer=&root=1');
    if (root.errno !== 0) {
      var a = pageInfo(); a.error = 'api';
      a.resp = JSON.stringify(root).substring(0, 250);
      a.url = base.replace(jsToken, '<tok>');
      send(a);
      return;
    }
    var files = [];
    async function walk(items) {
      items = items || [];
      for (var i = 0; i < items.length; i++) {
        var n = items[i];
        if (String(n.isdir) === '1') {
          var j = await list(base + '&site_referer=https%3A%2F%2Fwww.1024tera.com%2F&dir=' +
            encodeURIComponent(n.path) + '&root=0');
          if (j.errno === 0) { await walk(j.list); }
        } else if (n.dlink) {
          files.push({
            path: n.path,
            name: n.server_filename || n.path.split('/').pop(),
            size: parseInt(n.size || '0', 10) || 0,
            dlink: n.dlink
          });
        }
      }
    }
    await walk(root.list);
    send({ ok: true, title: root.title || '', files: files });
  } catch (e) {
    send({ error: 'js', msg: String(e) });
  }
})();
"""
