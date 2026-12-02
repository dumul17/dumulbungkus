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
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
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
        // tangkap panggilan share/list milik halaman sendiri (sebelum skrip halaman jalan)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(web, HOOK, setOf("*"))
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
        val detail = listOf("resp", "hook", "frames", "state", "synth", "stats", "rootKeys", "sui", "ids", "login", "dl", "stateKeys", "stateList", "calls", "all", "perf", "dirErrors", "title", "text", "msg", "page")
            .filter { o.has(it) && o.optString(it).isNotEmpty() }
            .joinToString("\n") { "$it = ${o.optString(it)}" }
        status.text = head + "\n\n" + detail
        status.textSize = 11f
        status.maxLines = 14
        status.movementMethod = android.text.method.ScrollingMovementMethod()
        // salin otomatis supaya gampang ditempel ke chat (sensor surl/token dulu)
        try {
            (getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                .setPrimaryClip(android.content.ClipData.newPlainText("debug", status.text))
        } catch (_: Exception) {}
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

/** Dipasang sebelum skrip halaman jalan: merekam semua XHR/fetch halaman; yang berisi daftar file disimpan beserta balasannya. */
private const val HOOK = """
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
private const val SCRIPT = """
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
        if (j.errno !== 0) break;
        var it = j.list || [];
        out = out.concat(it);
        last = it.length;
      }
      return out;
    }

    var files = [];
    var dirErrors = [];
    var stats = { items: 0, dirs: 0, nodl: 0, keys: '', fid: '', seen: {}, dup: 0 };
    async function walk(items) {
      for (var k = 0; k < items.length; k++) {
        var n = items[k];
        stats.items++;
        if (!stats.fid && String(n.isdir) !== '1') stats.fid = String(n.fs_id);
        if (String(n.isdir) !== '1') { if (stats.seen[n.fs_id]) stats.dup++; else stats.seen[n.fs_id] = 1; }
        if (!stats.keys) stats.keys = Object.keys(n).slice(0, 25).join(',');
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
        } else {
          files.push({
            path: n.path,
            name: n.server_filename || n.path.split('/').pop(),
            size: parseInt(n.size || '0', 10) || 0,
            dlink: n.dlink
          });
        }
      }
    }
    await walk(await pageAll(rootUrl, rootJson));
    if (files.length === 0) { info.error = 'nofiles'; info.dirErrors = dirErrors.join(' | ');
      info.stats = 'item=' + stats.items + ', folder=' + stats.dirs + ', tanpa dlink=' + stats.nodl + ', duplikat=' + stats.dup + ', field=' + stats.keys;
      try {
        info.rootKeys = Object.keys(rootJson).join(',');
        var stt = window.__INITIAL_STATE__ || {};
        var sj = {};
        try {
          var s2 = new URL(location.href).searchParams.get('surl') || '';
          var iu = new URL('/api/shorturlinfo', location.origin);
          var ip = iu.searchParams;
          ip.set('app_id', '250528'); ip.set('web', '1'); ip.set('channel', 'dubox'); ip.set('clienttype', '0');
          if (tok) ip.set('jsToken', tok);
          ip.set('shorturl', s2); ip.set('root', '1');
          var ir = await fetch(iu.href, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
          sj = await ir.json();
          info.sui = ir.status + ': ' + Object.keys(sj).join(',');
        } catch (e) { info.sui = 'err ' + e; }
        var fk = function (o, names, pth, d) {
          if (!o || typeof o !== 'object' || d > 6) return null;
          var ks = Object.keys(o);
          for (var a = 0; a < ks.length; a++) {
            if (names.indexOf(ks[a]) >= 0 && (typeof o[ks[a]] === 'string' || typeof o[ks[a]] === 'number')) return { p: pth + '.' + ks[a], v: String(o[ks[a]]) };
          }
          for (var b = 0; b < ks.length && b < 40; b++) {
            if (ks[b] === 'list') continue;
            var r = fk(o[ks[b]], names, pth + '.' + ks[b], d + 1);
            if (r) return r;
          }
          return null;
        };
        var pick = function (names) { return fk(rootJson, names, 'r', 0) || fk(sj, names, 'j', 0) || fk(stt, names, 's', 0); };
        var ids = { shareid: pick(['shareid', 'share_id']), uk: pick(['uk', 'share_uk']), sign: pick(['sign']), timestamp: pick(['timestamp']), primaryid: pick(['primaryid']) };
        info.ids = Object.keys(ids).map(function (k) { return k + '=' + (ids[k] ? ids[k].p + '(' + ids[k].v.length + ')' : 'none'); }).join(' ');
        if (!ids.primaryid && ids.shareid) ids.primaryid = { p: 'shareid', v: ids.shareid.v };
        try {
          var lu = new URL('/api/check/login', location.origin);
          var lp = lu.searchParams;
          lp.set('app_id', '250528'); lp.set('web', '1'); lp.set('channel', 'dubox'); lp.set('clienttype', '0');
          if (tok) lp.set('jsToken', tok);
          var lr = await fetch(lu.href, { credentials: 'include' });
          var lt = await lr.text();
          info.login = lr.status + ':' + lt.replace(/"(uname|username|email|phone)":"[^"]*"/g, function (m, k) { return '"' + k + '":"..."'; }).substring(0, 140);
        } catch (e) { info.login = 'err ' + e; }
        if (stats.fid && ids.shareid && ids.uk && ids.sign && ids.timestamp) {
          var dUrl = new URL('/share/download', location.origin);
          var dp = dUrl.searchParams;
          dp.set('app_id', '250528'); dp.set('web', '1'); dp.set('channel', 'dubox'); dp.set('clienttype', '0');
          if (tok) dp.set('jsToken', tok);
          dp.set('product', 'share'); dp.set('nozip', '0');
          dp.set('fid_list', '[' + stats.fid + ']');
          dp.set('shareid', ids.shareid.v); dp.set('uk', ids.uk.v); dp.set('sign', ids.sign.v); dp.set('timestamp', ids.timestamp.v);
          if (ids.primaryid) dp.set('primaryid', ids.primaryid.v);
          var dr = await fetch(dUrl.href, { credentials: 'include', headers: { 'Accept': 'application/json, text/plain, */*' } });
          var dt = await dr.text();
          info.dl = dr.status + ':' + dt.replace(/https?:[/][/]([^/"?]+)[^"]*/g, 'URL($1)').substring(0, 220);
        }
      } catch (e) { info.dl = 'err ' + e; } send(info); return; }
    send({ ok: true, title: rootJson.title || '', files: files });
  } catch (e) {
    send({ error: 'js', msg: String(e) });
  }
})();
"""
