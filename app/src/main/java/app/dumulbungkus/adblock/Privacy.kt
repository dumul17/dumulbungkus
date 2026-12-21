package app.dumulbungkus.adblock

import android.content.Context
import android.os.SystemClock
import android.webkit.WebView
import androidx.webkit.WebViewCompat
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import app.dumulbungkus.script.SyncResult
import app.dumulbungkus.core.LinkClean
import app.dumulbungkus.storage.BrowserPrefs

/**
 * v0.36.82: lapisan privasi browser mini ([BrowserActivity]) di luar adblock. Adblock bekerja di tingkat host/CSS; yang di sini
 * menutup celah yang tidak terjangkau daftar host:
 *
 * - [block3p]: cookie pihak ketiga ditolak (bawaan WebView di app ini sebelumnya menerima semuanya). Situs yang diizinkan lewat
 *   Adblock > "Izinkan iklan di situs ini" ikut dibebaskan, untuk situs yang login/embed-nya rusak ([accept3p]).
 * - [optOut]: `navigator.globalPrivacyControl = true` dan `navigator.doNotTrack = "1"`, plus API iklan Privacy Sandbox
 *   (Topics, Protected Audience) dibuang dari halaman kalau ada. Catatan: header `Sec-GPC` TIDAK ikut terkirim, karena WebView tidak
 *   membolehkan app menambah header ke permintaan yang dipicu halaman; hanya sinyal sisi skrip yang bisa dipasang.
 * - [stripParams]: parameter pelacak (utm_*, fbclid, gclid, ...) dibuang dari tautan yang diketuk sebelum halamannya dimuat
 *   ([LinkClean], daftar yang sama dengan "Salin tautan yang bersih"). Hanya navigasi halaman utama; permintaan sumber daya tidak
 *   bisa ditulis ulang di WebView.
 * - [farble]: kanvas 2D dan audio diberi derau sangat kecil yang tetap sama selama satu dokumen tapi berganti tiap dokumen,
 *   supaya sidik jari kanvas/audio tidak stabil antar kunjungan. Eksperimental dan BAWAANNYA MATI (derau bisa mengganggu
 *   tantangan Cloudflare, pembaca QR, atau editor gambar). Tidak menyentuh WebGL, font, atau ukuran layar.
 * - [noRtc] (v0.36.424): konstruktor WebRTC (`RTCPeerConnection` dan kawan-kawannya) dibuang dari halaman, supaya situs tidak bisa
 *   membocorkan IP asli (lokal/publik) lewat kandidat ICE di balik VPN/proxy, termasuk di tab penyamaran. BAWAANNYA NYALA; situs
 *   panggilan video/suara berbasis browser (Meet, Discord web, dst.) tidak jalan selama nyala. Worker dan WebView ekstraktor di luar lingkup.
 *
 * Skripnya dipasang sebagai skrip awal dokumen di semua frame (sama seperti [AdBlock.installFrames]); tanpa DOCUMENT_START_SCRIPT
 * hanya [block3p] dan [stripParams] yang jalan. Pengaturan di SharedPreferences yang sama dengan browser.
 */
object Privacy {
    const val DEFAULT_BLOCK_3P = true
    const val DEFAULT_OPT_OUT = true
    const val DEFAULT_STRIP_PARAMS = true
    const val DEFAULT_FARBLE = false
    const val DEFAULT_NO_RTC = true

    private const val KEY_3P = "priv_block_3p"
    private const val KEY_OPT = "priv_optout"
    private const val KEY_STRIP = "priv_strip"
    private const val KEY_FARBLE = "priv_farble"
    private const val KEY_NORTC = "priv_nortc"

    @Volatile
    var block3p = DEFAULT_BLOCK_3P
        private set

    @Volatile
    var optOut = DEFAULT_OPT_OUT
        private set

    @Volatile
    var stripParams = DEFAULT_STRIP_PARAMS
        private set

    @Volatile
    var farble = DEFAULT_FARBLE
        private set

    @Volatile
    var noRtc = DEFAULT_NO_RTC
        private set

    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = BrowserPrefs.sp(ctx)
        block3p = p.getBoolean(KEY_3P, DEFAULT_BLOCK_3P)
        optOut = p.getBoolean(KEY_OPT, DEFAULT_OPT_OUT)
        stripParams = p.getBoolean(KEY_STRIP, DEFAULT_STRIP_PARAMS)
        farble = p.getBoolean(KEY_FARBLE, DEFAULT_FARBLE)
        noRtc = p.getBoolean(KEY_NORTC, DEFAULT_NO_RTC)
    }

    private fun put(ctx: Context, key: String, on: Boolean) {
        BrowserPrefs.sp(ctx).edit().putBoolean(key, on).apply()
    }

    fun setBlock3p(ctx: Context, on: Boolean) { block3p = on; put(ctx, KEY_3P, on) }
    fun setOptOut(ctx: Context, on: Boolean) { optOut = on; put(ctx, KEY_OPT, on) }
    fun setStripParams(ctx: Context, on: Boolean) { stripParams = on; put(ctx, KEY_STRIP, on) }
    fun setFarble(ctx: Context, on: Boolean) { farble = on; put(ctx, KEY_FARBLE, on) }
    fun setNoRtc(ctx: Context, on: Boolean) { noRtc = on; put(ctx, KEY_NORTC, on) }

    /** true kalau halaman berhost [pageHost] boleh menyimpan cookie pihak ketiga. */
    fun accept3p(pageHost: String): Boolean =
        !block3p || (pageHost.isNotEmpty() && (AdBlock.isAllowed(pageHost) || cookieException(pageHost)))

    /**
     * v0.36.141: pengecualian bawaan: pemutar YouTube butuh cookie lintas situs (googlevideo.com, Google); dengan [block3p] nyala layar
     * pemutarnya hitam. Hanya cookie yang dibebaskan, adblock YouTube tetap bekerja seperti biasa.
     */
    private val COOKIE_EXCEPT = listOf("youtube.com", "youtu.be", "youtube-nocookie.com")

    private fun cookieException(host: String): Boolean = COOKIE_EXCEPT.any { host == it || host.endsWith(".$it") }

    private var lastTo = ""
    private var lastAt = 0L

    /**
     * Alamat [url] tanpa parameter pelacak, atau null kalau tidak ada yang perlu dibuang (atau fitur mati). Kalau situs sendiri
     * mengembalikan parameternya lewat redirect, hasil yang sama tidak dikerjakan dua kali dalam 4 detik, supaya tidak berputar.
     * Utas utama saja.
     */
    fun strip(url: String): String? {
        if (!stripParams) return null
        val c = LinkClean.clean(url)
        if (c == url) return null
        val now = SystemClock.elapsedRealtime()
        if (c == lastTo && now - lastAt < 4000) return null
        lastTo = c
        lastAt = now
        return c
    }

    /** v0.36.175 (Fase 1b): nama entri di [ScriptRegistry]. */
    const val SCRIPT_NAME = "privacy"

    /** Skrip untuk setelan [opt]/[frb]/[rtc] (rtc = buang WebRTC, v0.36.424), atau null kalau semuanya mati (tidak ada yang dipasang). Murni, supaya bisa diuji unit. */
    internal fun jsFor(opt: Boolean, frb: Boolean, rtc: Boolean = false): String? {
        if (!opt && !frb && !rtc) return null
        val sb = StringBuilder("(function(){try{if(window.__dumulPriv)return;window.__dumulPriv=1;}catch(e){}\n")
        sb.append("var OPT=").append(opt).append(",FARBLE=").append(frb).append(";\n")
        sb.append("var RTC=").append(rtc).append(";\n")
        sb.append(BODY_JS)
        sb.append("})();")
        return sb.toString()
    }

    /** Entri registry untuk setelan [opt]/[frb]/[rtc], atau null kalau semuanya mati. Isinya bergantung setelan, jadi dipasang lewat `sync`. */
    internal fun entryFor(opt: Boolean, frb: Boolean, rtc: Boolean = false): ScriptEntry? =
        jsFor(opt, frb, rtc)?.let { ScriptEntry(SCRIPT_NAME, it, setOf("*")) }

    /**
     * v0.36.176: penentu kapan kegagalan pasang dicatat. Satu catatan per setelan yang gagal; kegagalan yang sama berikutnya
     * diam sampai setelan berubah (kunci beda) atau ada pemasangan yang berhasil (lalu gagal lagi dicatat lagi). Murni dan diuji
     * unit. Utas utama saja.
     */
    internal class FailNote {
        private var last: String? = null

        /** [failed] = hasil sync-nya FAILED, [key] = sidik setelan saat itu. true = catat sekarang. */
        fun shouldLog(failed: Boolean, key: String): Boolean {
            if (!failed) {
                last = null
                return false
            }
            if (last == key) return false
            last = key
            return true
        }
    }

    private val failNote = FailNote()

    /**
     * Pasang (atau perbarui) skrip awal dokumen di semua frame [w]. Aman dipanggil berulang; tidak berbuat apa-apa kalau sama.
     * v0.36.175: lewat [ScriptRegistry.sync] (beda setelan = diganti, keduanya mati = dilepas). Beda dengan sebelumnya: yang baru
     * dipasang dulu baru yang lama dilepas. Kalau penggantian gagal, skrip LAMA (setelan basi) tetap jalan; itu dicoba lagi pada
     * panggilan berikutnya (tiap halaman baru) dan dicatat di Diagnosa ("PRIVASI-GAGAL"). v0.36.176: dicatat SEKALI per setelan
     * yang gagal ([FailNote]), bukan tiap halaman.
     */
    fun install(w: WebView) {
        if (!ScriptRegistry.supported()) return
        try {
            val r = ScriptRegistry.sync(w, SCRIPT_NAME, entryFor(optOut, farble, noRtc))
            if (failNote.shouldLog(r == SyncResult.FAILED, "$optOut/$farble/$noRtc")) {
                AdBlock.noteNav("(skrip privasi tidak terpasang)", false, false, false, "PRIVASI-GAGAL")
            }
        } catch (_: Exception) {
        }
    }

    /** Versi WebView sistem (mis. "101.0.4951.61"), atau null kalau tidak terbaca. */
    fun webViewVersion(ctx: Context): String? =
        try { WebViewCompat.getCurrentWebViewPackage(ctx)?.versionName } catch (_: Exception) { null }

    private const val BODY_JS = """
function def(o, k, v) {
  try { Object.defineProperty(o, k, { get: function () { return v; }, configurable: true, enumerable: true }); } catch (e) {}
}
function del(o, k) { try { if (o && k in o) delete o[k]; } catch (e) {} }
if (OPT) {
  def(Navigator.prototype, 'globalPrivacyControl', true);
  def(Navigator.prototype, 'doNotTrack', '1');
  // v0.36.84: daftar API iklan Privacy Sandbox dilengkapi; dibuang dari objek DAN prototipenya (letaknya beda antar versi WebView)
  function delAll(k, objs) { objs.forEach(function (o) { del(o, k); }); }
  var W = [window, window.Window && Window.prototype];
  var D = [window.Document && Document.prototype, document];
  var N = [window.Navigator && Navigator.prototype, navigator];
  ['browsingTopics', 'interestCohort', 'hasPrivateToken', 'hasRedemptionRecord', 'hasTrustToken'].forEach(function (k) { delAll(k, D); });
  ['joinAdInterestGroup', 'leaveAdInterestGroup', 'runAdAuction', 'updateAdInterestGroups',
   'clearOriginJoinedAdInterestGroups', 'createAuctionNonce', 'canLoadAdAuctionFencedFrame',
   'getInterestGroupAdAuctionData', 'cookieDeprecationLabel', 'deprecatedReplaceInURN', 'deprecatedURNToURL',
   'deprecatedRunAdAuctionEnforcesKAnonymity', 'adAuctionComponents', 'protectedAudience'].forEach(function (k) { delAll(k, N); });
  ['sharedStorage', 'fence', 'privateAggregation', 'FencedFrameConfig', 'HTMLFencedFrameElement', 'SharedStorage',
   'SharedStorageWorklet', 'PrivateAggregation'].forEach(function (k) { delAll(k, W); });
  ['HTMLAnchorElement', 'HTMLImageElement', 'HTMLScriptElement', 'HTMLIFrameElement', 'HTMLLinkElement'].forEach(function (c) {
    var P = window[c] && window[c].prototype;
    ['attributionSrc', 'adAuctionHeaders', 'privateToken'].forEach(function (k) { del(P, k); });
  });
  del(window.XMLHttpRequest && XMLHttpRequest.prototype, 'deprecatedBrowsingTopics');
  try {
    var oFetch = window.fetch;
    if (oFetch) {
      window.fetch = function (input, init) {
        try {
          if (init && typeof init === 'object') {
            ['browsingTopics', 'attributionReporting', 'privateToken', 'adAuctionHeaders'].forEach(function (k) {
              if (k in init) { init = Object.assign({}, init); delete init[k]; }
            });
          }
        } catch (e) {}
        return oFetch.call(this, input, init);
      };
    }
  } catch (e) {}
}
if (RTC) {
  // v0.36.424: tanpa konstruktor WebRTC tidak ada kandidat ICE, jadi IP asli tidak bocor lewat STUN. Situs yang cek keberadaannya menganggap tidak didukung.
  ['RTCPeerConnection', 'webkitRTCPeerConnection', 'mozRTCPeerConnection', 'RTCSessionDescription', 'RTCIceCandidate'].forEach(function (k) {
    del(window, k);
    del(window.Window && Window.prototype, k);
  });
}
if (FARBLE) {
  var seed = (Math.random() * 4294967296) >>> 0;
  function h(i) { return Math.imul((i ^ seed) >>> 0, 2654435761) >>> 0; }
  function noisify(im) {
    var d = im.data, n = d.length;
    if (n > 4194304) return; // lebih dari ~1 juta piksel: bukan sidik jari, jangan bebani game/editor
    for (var i = 0; i < n; i += 4) {
      var x = h(i);
      if ((x >>> 27) === 0 && d[i + 3] !== 0) d[i + ((x >>> 8) % 3)] ^= 1; // bit tinggi hasil kali: bit rendah tidak tercampur
    }
  }
  try {
    var kind = new WeakMap();
    var oGC = HTMLCanvasElement.prototype.getContext;
    HTMLCanvasElement.prototype.getContext = function (t) {
      var r = oGC.apply(this, arguments);
      try { if (r && !kind.has(this)) kind.set(this, String(t)); } catch (e) {}
      return r;
    };
    var oGI = CanvasRenderingContext2D.prototype.getImageData;
    CanvasRenderingContext2D.prototype.getImageData = function () {
      var im = oGI.apply(this, arguments);
      try { noisify(im); } catch (e) {}
      return im;
    };
    var oTD = HTMLCanvasElement.prototype.toDataURL;
    var oTB = HTMLCanvasElement.prototype.toBlob;
    function noisyCopy(c) {
      if (kind.get(c) !== '2d' || !c.width || !c.height || c.width * c.height > 1048576) return null;
      var t = document.createElement('canvas');
      t.width = c.width;
      t.height = c.height;
      var x = oGC.call(t, '2d');
      x.drawImage(c, 0, 0);
      var im = oGI.call(x, 0, 0, t.width, t.height);
      noisify(im);
      x.putImageData(im, 0, 0);
      return t;
    }
    HTMLCanvasElement.prototype.toDataURL = function () {
      var t = null;
      try { t = noisyCopy(this); } catch (e) {}
      return oTD.apply(t || this, arguments);
    };
    HTMLCanvasElement.prototype.toBlob = function () {
      var t = null;
      try { t = noisyCopy(this); } catch (e) {}
      return oTB.apply(t || this, arguments);
    };
  } catch (e) {}
  try {
    var seen = new WeakSet();
    var oCD = AudioBuffer.prototype.getChannelData;
    AudioBuffer.prototype.getChannelData = function () {
      var a = oCD.apply(this, arguments);
      try {
        if (!seen.has(a)) {
          seen.add(a);
          for (var i = 0; i < a.length; i += 100) a[i] += (((h(i) >>> 24) - 128) * 2e-8);
        }
      } catch (e) {}
      return a;
    };
    var oFF = AnalyserNode.prototype.getFloatFrequencyData;
    AnalyserNode.prototype.getFloatFrequencyData = function (arr) {
      oFF.apply(this, arguments);
      try { for (var i = 0; i < arr.length; i += 8) arr[i] += (((h(i) >>> 24) - 128) * 1e-5); } catch (e) {}
    };
  } catch (e) {}
}
"""
}
