package app.dumulbungkus.browser.page

import app.dumulbungkus.script.ScriptEntry

/**
 * v0.36.47: mode malam halaman di browser mini. Dibuat dengan membalik warna halaman lewat CSS (`filter: invert + hue-rotate`),
 * gambar/video/kanvas dibalik sekali lagi supaya tampil normal. Cara ini jalan di semua versi WebView (tidak bergantung pada
 * tema app atau dukungan darkening WebView) dan tidak menyentuh halaman awal ([StartPage]) maupun tampilan app, hanya isi situs.
 * Saklarnya satu untuk semua tab ([BrowserStore.nightMode]).
 *
 * Supaya tidak "berkedip" terang dulu: skrip dipasang sebagai skrip awal dokumen (`addDocumentStartJavaScript`, lihat
 * [BrowserActivity.applyNight]) sehingga jalan sebelum halaman pertama kali digambar; halaman disembunyikan sebentar
 * (latar hitam) sampai diputuskan perlu dibalik atau tidak. Situs yang memang sudah gelap dibiarkan, tidak dibalik.
 * Warna situs tidak lagi ikut tema sistem: WebView dipaksa melaporkan tema terang ([BrowserActivity.newWebView]), jadi hasilnya
 * selalu sama; gelap-terangnya hanya ditentukan saklar ini.
 */
object NightMode {
    /**
     * Skrip yang memasang ([on] = true) atau melepas CSS mode malam di dokumen sekarang. Aman dipanggil berulang (sekali per dokumen).
     */
    fun js(on: Boolean): String = if (on) ON_JS else OFF_JS

    /** Skrip awal dokumen mode malam sebagai entri registry (`ScriptRegistry`), v0.36.173. Dipasang hanya selagi saklarnya nyala. */
    val ENTRY = ScriptEntry("night-mode", ON_JS, setOf("*"))

    private const val OFF_JS = """
(function () {
  window.__dumulNightRun = false;
  ['__dumulNight', '__dumulNightHide'].forEach(function (i) {
    var s = document.getElementById(i);
    if (s) s.remove();
  });
})();
"""

    private const val ON_JS = """
(function () {
  if (window.top !== window || window.__dumulNightRun) return; // hanya dokumen utama, sekali per dokumen
  // v0.36.137: filter CSS di leluhur <video> memaksa Chromium keluar dari jalur overlay perangkat keras; di GPU lemah permukaan
  // video MSE YouTube bisa gagal terlukis (hitam, suara jalan). Situs-situs ini dibiarkan tanpa pembalikan.
  var skip = ['youtube.com', 'youtu.be', 'youtube-nocookie.com'], host = location.hostname.toLowerCase();
  for (var k = 0; k < skip.length; k++) {
    if (host === skip[k] || host.endsWith('.' + skip[k])) return;
  }
  window.__dumulNightRun = true;
  var d = document, id = '__dumulNight', hid = '__dumulNightHide', decided = false;
  function put(i, css) {
    var s = d.createElement('style');
    s.id = i;
    s.textContent = css;
    (d.head || d.documentElement).appendChild(s);
  }
  function dark() {
    try {
      var els = [d.body, d.documentElement];
      for (var i = 0; i < els.length; i++) {
        if (!els[i]) continue;
        var m = getComputedStyle(els[i]).backgroundColor.match(/[\d.]+/g);
        if (!m || m.length < 3) continue;
        if (m.length > 3 && parseFloat(m[3]) < 0.5) continue; // transparan: lihat elemen di atasnya
        return (0.299 * m[0] + 0.587 * m[1] + 0.114 * m[2]) < 100;
      }
    } catch (e) {}
    return false;
  }
  function decide() {
    if (decided) return;
    decided = true;
    if (!dark() && !d.getElementById(id)) {
      put(id, 'html{background:#fff;filter:invert(1) hue-rotate(180deg)!important}' +
        'img,video,canvas,embed,object{filter:invert(1) hue-rotate(180deg)!important}');
    }
    var h = d.getElementById(hid);
    if (h) h.remove();
  }
  function start() {
    put(hid, 'html{visibility:hidden!important;background:#000!important}'); // tidak ada kilatan terang selagi memutuskan
    if (d.readyState !== 'loading') { decide(); return; }
    d.addEventListener('DOMContentLoaded', decide, { once: true });
    setTimeout(decide, 1500); // jaga-jaga: halaman lambat tidak dibiarkan kosong
  }
  // situs yang gelapnya baru terpasang lewat skrip: kalau setelah dimuat ternyata gelap, pembalikannya dilepas
  window.addEventListener('load', function () {
    var s = d.getElementById(id);
    if (s && dark()) s.remove();
  }, { once: true });
  if (d.documentElement) start();
  else {
    var mo = new MutationObserver(function () {
      if (d.documentElement) { mo.disconnect(); start(); }
    });
    mo.observe(d, { childList: true });
  }
})();
"""
}
