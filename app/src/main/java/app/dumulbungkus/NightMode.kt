package app.dumulbungkus

/**
 * v0.36.47: mode malam halaman di browser mini. Dibuat dengan membalik warna halaman lewat CSS (`filter: invert + hue-rotate`),
 * gambar/video/kanvas dibalik sekali lagi supaya tampil normal. Cara ini jalan di semua versi WebView (tidak bergantung pada
 * tema app atau dukungan darkening WebView) dan tidak menyentuh halaman awal ([StartPage]) maupun tampilan app, hanya isi situs.
 * Saklarnya satu untuk semua tab ([BrowserStore.nightMode]); skrip dijalankan lewat `evaluateJavascript` tiap halaman dimuat.
 */
object NightMode {
    /**
     * Skrip yang memasang ([on] = true) atau melepas CSS mode malam di dokumen sekarang. Aman dipanggil berulang.
     * Situs yang sudah gelap sendiri (latar body/html gelap, dicek saat halaman selesai dimuat) dibiarkan: kalau dibalik justru terang.
     */
    fun js(on: Boolean): String = if (on) ON_JS else OFF_JS

    private const val OFF_JS = """
(function () {
  window.__dumulNightSkip = false;
  var s = document.getElementById('__dumulNight');
  if (s) s.remove();
})();
"""

    private const val ON_JS = """
(function () {
  if (window.__dumulNightSkip) return;
  var id = '__dumulNight', d = document;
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
  function put() {
    var old = d.getElementById(id);
    if (d.readyState === 'complete' && dark()) { // situs sudah gelap: jangan dibalik lagi
      window.__dumulNightSkip = true;
      if (old) old.remove();
      return;
    }
    if (old) return;
    var r = d.head || d.documentElement;
    if (!r) return;
    var s = d.createElement('style');
    s.id = id;
    s.textContent =
      'html{background:#fff;filter:invert(1) hue-rotate(180deg)!important}' +
      'img,video,canvas,embed,object{filter:invert(1) hue-rotate(180deg)!important}';
    r.appendChild(s);
  }
  put();
  if (!d.getElementById(id) && !window.__dumulNightSkip) d.addEventListener('DOMContentLoaded', put, { once: true });
})();
"""
}
