package app.dumulbungkus.browser.page

import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.webkit.WebView
import androidx.webkit.WebViewFeature
import app.dumulbungkus.script.BridgeEntry
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import org.json.JSONObject

/**
 * v0.36.142: YouTube seluler memulai video halaman tontonan dalam keadaan bisu dan menampilkan tombol "TAP TO UNMUTE" (log
 * Diagnosa: `muted=1` sudah di panggilan statistik pertama, jadi keputusan itu dibuat YouTube sendiri, bukan jaringan/adblock).
 * Mengubah `video.muted` lewat skrip (v0.36.141) tidak mempan: pemutar menganggapnya bukan perintah user dan tombolnya tetap ada.
 *
 * Cara sekarang: skrip awal-dokumen (hanya youtube.com, halaman /watch dan /shorts) mencari tombol itu, memastikan memang
 * terlihat dan tidak tertutup, lalu mengirim koordinatnya ke sini lewat WebMessageListener; di sini ketukan JARI SUNGGUHAN
 * ([MotionEvent] ke WebView) diteruskan di titik itu. Karena ketukan asli, pemutar dan kebijakan autoplay Chromium
 * memperlakukannya persis seperti ketukan user. Hasil tiap langkah dicatat ke Log jaringan sebagai baris "JS UNMUTE".
 */
object AutoUnmute {
    private const val NAME = "dumulUnmute"
    private val ORIGINS = setOf("https://*.youtube.com")

    private const val JS_TEMPLATE = """
(function () {
  if (window.__dumulUnmute) return;
  window.__dumulUnmute = 1;
  var P = window.dumulUnmute;
  if (!P || !P.postMessage) return;
  var sent = 0, lastHref = '', lastAt = 0, hrefAt = Date.now();
  function log(s) { try { console.log('__dumul|UNMUTE|' + s); } catch (e) {} }
  function onWatch() { var p = location.pathname || ''; return p.indexOf('/watch') === 0 || p.indexOf('/shorts') === 0; }
  var EXACT = /^\s*tap to unmute\s*$/i;
  var LOOSE_SRC = '(?:__LOOSE__)';
  // v0.36.169 (audit #1): frasa longgar harus berdiri sendiri; "desativar som" mengandung "ativar som" tapi artinya lawannya
  function isW(c) { return !!c && /[__WORD__]/.test(c); }
  function looseHit(t) {
    var re = new RegExp(LOOSE_SRC, 'ig'), m;
    while ((m = re.exec(t))) {
      if (!isW(t.charAt(m.index - 1)) && !isW(t.charAt(m.index + m[0].length))) return true;
      if (m[0].length === 0) re.lastIndex++;
    }
    return false;
  }
  function big(el) { var r = el.getBoundingClientRect(); return r.width >= 4 && r.height >= 4; }
  // tombol sebenarnya kalau teksnya ada di dalam <button>; selain itu elemen teksnya sendiri
  // v0.36.169 (audit #1): pembungkus ber-role=button yang besar (mis. seluruh kartu) tidak dipakai; ketukan di tengah teksnya sudah cukup
  function pick(el) {
    if (!el) return null;
    var b = el.closest ? el.closest('button,[role="button"]') : null;
    if (b) {
      var r = b.getBoundingClientRect();
      if (r.width <= 420 && r.height <= 140) return b;
    }
    return el;
  }
  // teks bahasa lain hanya dipercaya kalau letaknya di atas video (tombol unmute memang menempel di pemutar)
  function overVideo(el) {
    var v = document.querySelector('video');
    if (!v) return false;
    var vr = v.getBoundingClientRect(), r = el.getBoundingClientRect();
    var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
    return cx >= vr.left && cx <= vr.right && cy >= vr.top && cy <= vr.bottom;
  }
  function findBtn() {
    var root = document.querySelector('#player-container-id') || document.body;
    if (!root) return null;
    // kelas bawaan pemutar: tidak bergantung bahasa tampilan (dipakai kalau ada dan tampak)
    var c = root.querySelector('.ytp-unmute');
    if (c && big(c)) return c;
    var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode())) {
      var t = n.nodeValue || '';
      if (EXACT.test(t)) return pick(n.parentElement);
      if (t.length <= 60 && looseHit(t)) {
        var el = pick(n.parentElement);
        if (el && overVideo(el)) return el;
      }
    }
    return null;
  }
  function step() {
    try {
      if (document.hidden || !onWatch()) return;
      if (location.href !== lastHref) { lastHref = location.href; sent = 0; hrefAt = Date.now(); }
      if (sent >= 3 || Date.now() - lastAt < 1500) return;
      var b = findBtn();
      if (!b) return;
      var r = b.getBoundingClientRect();
      if (r.width < 4 || r.height < 4) return;
      var vv = window.visualViewport;
      if (vv && (Math.abs(vv.scale - 1) > 0.02 || Math.abs(vv.offsetLeft) > 1 || Math.abs(vv.offsetTop) > 1)) { log('halaman sedang di-zoom, dilewati'); return; }
      var cx = r.left + r.width / 2, cy = r.top + r.height / 2;
      var el = document.elementFromPoint(cx, cy);
      if (!el || !(b.contains(el) || el.contains(b))) { log('tombol tertutup oleh ' + (el ? el.tagName : 'null')); lastAt = Date.now(); return; }
      sent++;
      lastAt = Date.now();
      log('ketuk ke-' + sent + ' di ' + Math.round(cx) + ',' + Math.round(cy));
      P.postMessage(JSON.stringify({ x: cx, y: cy, dpr: window.devicePixelRatio || 1 }));
    } catch (e) { log('galat ' + e); }
  }
  // v0.36.168: cepat (800 md) hanya selagi masih mencari di halaman tonton; di luar itu atau sesudah 3 ketukan melambat.
  // v0.36.169 (audit #1): mencari cepat paling lama 20 detik per halaman (video yang sudah bersuara tidak punya tombol untuk dicari),
  // sesudahnya 3 detik sekali; pindah video (alamat berubah) mengulang masa cepatnya
  var stopped = false; // v0.36.182 (1d): __dumulUnmuteStop menghentikan jadwal tick di dokumen yang sudah berjalan
  window.__dumulUnmuteStop = function () { stopped = true; };
  function tick() {
    if (stopped) return;
    step();
    var fast = onWatch() && (location.href !== lastHref || (sent < 3 && Date.now() - hrefAt < 20000));
    setTimeout(tick, fast ? 800 : 3000);
  }
  setTimeout(tick, 800); // seperti dulu: langkah pertama baru sesudah 800 md (skrip ini jalan di awal dokumen)
})();
"""

    /**
     * v0.36.168 (audit #1): teks tombol "unmute" dalam beberapa bahasa tampilan YouTube (dicocokkan tanpa membedakan huruf besar/kecil,
     * hanya untuk teks pendek di atas video). Dulu hanya "tap to unmute" Inggris. Daftar ini terbaik-usaha: tanpa karakter yang
     * perlu di-escape di JS (garis miring, backslash, kutip, tanda dolar), dan pemutar yang punya kelas `ytp-unmute` dikenali tanpa
     * bergantung pada teks sama sekali.
     */
    internal val LOOSE_PHRASES: List<String> = listOf(
        "unmute",
        "menyalakan suara", "nyalakan suara", "mengaktifkan suara", "aktifkan suara", // Indonesia
        "activar el sonido", "activar sonido", "quitar el silencio", // Spanyol
        "ativar o som", "ativar som", // Portugis
        "activer le son", // Prancis
        "ton aktivieren", "ton einschalten", // Jerman
        "attiva audio", "riattiva audio", // Italia
        "включить звук", // Rusia
        "sesi aç", // Turki
        "bật tiếng", // Vietnam
        "ミュート解除", "ミュートを解除", // Jepang
        "음소거 해제", // Korea
        "取消静音", "取消靜音", // Mandarin
    )

    /**
     * v0.36.169 (audit #1): isi kelas karakter "huruf atau angka" untuk batas kata (Latin, Latin tambahan, Sirilik). Dipakai skrip DAN
     * [looseHit], jadi uji Kotlin menguji aturan yang sama dengan yang berjalan di halaman. Aksara tanpa spasi (Jepang, Mandarin,
     * Korea) tidak termasuk: frasanya cukup khas.
     */
    internal const val WORD_CLASS = "0-9A-Za-z\u00C0-\u024F\u0400-\u04FF\u1E00-\u1EFF"

    private val WORD = Regex("[$WORD_CLASS]")
    private val LOOSE_RE = Regex("(?:" + LOOSE_PHRASES.joinToString("|") { Regex.escape(it) } + ")", RegexOption.IGNORE_CASE)

    /** Cermin Kotlin dari `looseHit` di skrip: frasa longgar cocok hanya kalau tidak menempel pada huruf/angka di kiri atau kanannya. */
    internal fun looseHit(t: String): Boolean = LOOSE_RE.findAll(t).any { m ->
        val before = t.getOrNull(m.range.first - 1)
        val after = t.getOrNull(m.range.last + 1)
        (before == null || !WORD.matches(before.toString())) && (after == null || !WORD.matches(after.toString()))
    }

    private val JS: String = JS_TEMPLATE
        .replace("__LOOSE__", LOOSE_PHRASES.joinToString("|"))
        .replace("__WORD__", WORD_CLASS)

    /** v0.36.181 (Fase 1d): skrip awal dokumen ini sebagai entri [ScriptRegistry] (pegangannya tersimpan, jadi bisa dilepas). Hanya youtube.com. */
    /** v0.36.183 (Fase 1e): jembatan ketuk; hanya youtube.com ([ORIGINS]). */
    internal val BRIDGE = BridgeEntry(NAME, ORIGINS)

    internal val ENTRY = ScriptEntry("auto-unmute", JS, ORIGINS, "window.__dumulUnmuteStop&&window.__dumulUnmuteStop();")

    /** Skrip yang dipasang ke halaman (untuk uji: tidak boleh tersisa penanda yang belum diganti). */
    internal fun script(): String = JS

    /** Pesan lebih panjang dari ini bukan kiriman skrip kita (isinya cuma tiga angka). */
    private const val MAX_MESSAGE = 200

    /**
     * v0.36.144: izin ketuk dipegang di sini, bukan ditangkap per WebView, karena WebView hidup lebih lama dari activity yang
     * membuatnya (lihat [TapPermit]). Activity yang tampil memasang izinnya; tanpa izin tidak ada ketukan.
     */
    val permit = TapPermit()

    /**
     * v0.36.143 (audit #1): [permit] dicek sebelum tiap ketukan dan hanya true kalau activity sedang tampil dan halaman Beranda tidak
     * menutupi WebView. Selain itu pesan ditolak kalau koordinatnya di luar view atau jatah 3 ketukan/10 detik habis.
     */
    fun install(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        ) return
        val gate = TapGate()
        try {
            ScriptRegistry.installBridge(w, BRIDGE) { view, message, _, isMainFrame, _ ->
                if (!isMainFrame || !view.isShown || !permit.allowed()) return@installBridge
                val data = message.data.orEmpty()
                if (data.length > MAX_MESSAGE) return@installBridge
                val o = try { JSONObject(data) } catch (_: Exception) { null } ?: return@installBridge
                val dpr = TapGate.sanePixelRatio(o.optDouble("dpr", 1.0)) ?: return@installBridge
                val x = (o.optDouble("x") * dpr).toFloat()
                val y = (o.optDouble("y") * dpr).toFloat()
                if (!TapGate.inBounds(x, y, view.width, view.height)) return@installBridge
                if (!gate.allow(SystemClock.uptimeMillis())) return@installBridge
                tap(view, x, y)
            }
            if (!ScriptRegistry.hasBridge(w, NAME)) return // gagal pasang jembatan: jangan pasang skripnya tanpa jembatan
            ScriptRegistry.install(w, ENTRY)
        } catch (_: Exception) {
        }
    }

    /** Ketukan jari sungguhan (turun lalu naik 70 md kemudian) di titik [x],[y] (piksel tampilan WebView). */
    private fun tap(v: WebView, x: Float, y: Float) {
        val t = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(t, t, MotionEvent.ACTION_DOWN, x, y, 0)
        down.source = InputDevice.SOURCE_TOUCHSCREEN
        v.dispatchTouchEvent(down)
        down.recycle()
        v.postDelayed({
            val t2 = SystemClock.uptimeMillis()
            val up = MotionEvent.obtain(t, t2, MotionEvent.ACTION_UP, x, y, 0)
            up.source = InputDevice.SOURCE_TOUCHSCREEN
            v.dispatchTouchEvent(up)
            up.recycle()
        }, 70)
    }
}
