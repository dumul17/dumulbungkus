package app.dumulbungkus.adblock

/**
 * v0.36.553: skrip JS pemburu Facebook (ajakan aplikasi [FB_APPBAR_JS] + kotak kosong [FB_BOX_JS]) dipindah verbatim dari
 * `AdScripts` (diet AdScripts batch 2). Isi string identik byte-per-byte; nol perubahan perilaku/urutan suntik.
 */
internal object AdFbScripts {
    /**
     * v0.36.345: bar "Bergabung grup" yang menumpuk di atas spanduk ikut disembunyikan sekalian (permintaan Dumul sesudah v342
     * terbukti menggesernya ke dasar layar di HP), bukan digeser lagi. Yang disembunyikan hanya bar yang lolos gerbang geometri
     * settle() DAN teks/aria-label-nya persis ajakan gabung grup; kandidat geometri lain tetap digeser turun seperti v342,
     * jadi bar sah lain (composer/komentar) tidak ikut hilang dan varian bahasa yang meleset tetap nempel dasar, bukan melayang.
     * v0.36.95: tombol pembungkus teks ikut hilang (dulu naik berhenti di tombol itu sendiri, jadi sisa kotak biru).
     * v0.36.94: pembungkus ikut hilang (naik sampai 10 tingkat, selama teks dan tombolnya sama), teks terbelah di beberapa span dan aria-label ikut dikenali.
     * v0.36.93: sembunyikan ajakan "Buka aplikasi" / "Open app" milik Facebook web (facebook.com, m.facebook.com, dst.): tombol biru di
     * pojok kanan atas layar Reels dan spanduk bawah di feed. Kelas CSS Facebook acak, jadi dicari lewat TEKS tombolnya (persis salah satu
     * dari "Buka aplikasi", "Open app", dst.), lalu naik ke pembungkus yang isinya HANYA teks itu (paling banyak 4 tingkat, tinggi < 25% layar,
     * bukan header/nav/main), dan disembunyikan (display:none). Baris header (tombol kembali, judul, ikon cari) ikut aman karena punya teks/isi
     * lain. Tidak menyentuh jaringan. Hanya frame teratas; ikut saklar CSS dan izin per situs. Diurungkan: `window.__dumulFbApp.undo()`.
     */
    internal const val FB_APPBAR_JS = """
(function () {
  if (window.top !== window || window.__dumulFbApp) return;
  var host = (location.hostname || '').toLowerCase();
  if (!/(^|\.)facebook\.com${'$'}/.test(host)) return;
  var allow = window.__dumulAdAllow || [];
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulFbApp = { n: 0, saved: [], log: [], banner: null, moved: [], barHidden: [] };
  var LABEL = /^(buka( di)?( aplikasi| app)( facebook)?|gunakan aplikasi( facebook)?|pakai aplikasi( facebook)?|open( in)?( the)?( facebook)? app|use( the)? app|get( the)?( facebook)? app)${'$'}/i;
  // v0.36.345: ajakan gabung grup persis (Indonesia + Inggris saja; bahasa lain jatuh ke geseran v342, bukan hilang)
  var JOIN = /^((bergabung|gabung)( ke)? grup|join( this)? group)${'$'}/i;
  var NOCLIMB = /^(header|nav|main|body|html|footer|form|ul|ol|li|article|section)${'$'}/i;
  function txt(e) { return (e.textContent || '').replace(/\s+/g, ' ').trim(); }
  function isJoin(el) {
    try {
      if (JOIN.test(txt(el))) return true;
      if (JOIN.test((el.getAttribute('aria-label') || '').trim())) return true;
      var al = el.querySelectorAll('[aria-label]');
      for (var i = 0; i < al.length; i++) if (JOIN.test((al[i].getAttribute('aria-label') || '').trim())) return true;
    } catch (e) {}
    return false;
  }
  // v0.36.638: elemen yang dipulihkan user (flag 2 skrip mana pun, termasuk leluhur/anak)
  // atau pengecualian kept tidak disembunyikan/digeser lagi oleh spanduk FB.
  function pulih(el) { return !!el && (el.__dumulCss === 2 || el.__dumulSw === 2 || el.__dumulCol === 2 || el.__dumulFb === 2 || el.__dumulHid === 2); }
  function pulihSekitar(el) {
    for (var n = el; n; n = n.parentElement) if (pulih(n)) return true;
    try { var all = el.querySelectorAll('*'), lim = Math.min(all.length, 60); for (var i = 0; i < lim; i++) if (pulih(all[i])) return true; } catch (e) {}
    return false;
  }
  function aman(el) { return pulihSekitar(el) || (window.__dumulKept && window.__dumulKept(el)); }
  function hide(el, bar) {
    if (!el || el.__dumulFbApp || aman(el) || el === document.body || el === document.documentElement) return;
    el.__dumulFbApp = 1;
    // bar gabung jangan dicatat sebagai spanduk: ukurannya lolos noteBanner dan akan menimpa tinggi spanduk aslinya
    if (bar) S.barHidden.push(el); else noteBanner(el); // ukur sebelum disembunyikan
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    el.style.setProperty('display', 'none', 'important');
    S.n++;
    if (S.log.length < 20) S.log.push(bar ? 'bar-gabung' : el.tagName.toLowerCase());
  }
  function isFixed(e) {
    try { var p = getComputedStyle(e).position; return p === 'fixed' || p === 'sticky'; } catch (x) { return false; }
  }
  // spanduk yang menempel di dasar layar: ingat tingginya, bar lain yang ditumpuk di atasnya harus ikut turun
  function noteBanner(el) {
    try {
      var r = el.getBoundingClientRect(), vh = window.innerHeight, p = el, f = false;
      if (r.width < window.innerWidth * 0.9 || r.height < 30 || r.height > vh * 0.25 || r.top < vh * 0.6) return;
      while (p && p !== document.body && !(f = isFixed(p))) p = p.parentElement;
      if (f) S.banner = { el: el, h: r.height };
    } catch (e) {}
  }
  function unmove(m) {
    m.el.style.removeProperty('transform');
    if (m.val) m.el.style.setProperty('transform', m.val, m.pri);
  }
  // v0.36.339: Facebook menaruh bar "Bergabung grup" tepat di atas spanduk; spanduknya hilang, bar itu jadi melayang.
  // v0.36.345: bar gabungnya disembunyikan sekalian; bar lain yang menumpuk di tempat yang sama tetap digeser turun.
  function settle() {
    try {
      var vw = window.innerWidth, vh = window.innerHeight, b = S.banner, i, m, r;
      if (b && aman(b.el)) { // spanduk dipulihkan user: tampil lagi, bar lain tidak digeser karenanya
        for (i = S.saved.length - 1; i >= 0; i--) {
          if (S.saved[i][0] !== b.el) continue;
          b.el.style.removeProperty('display');
          if (S.saved[i][1]) b.el.style.setProperty('display', S.saved[i][1], S.saved[i][2]);
          S.saved.splice(i, 1);
          if (S.n > 0) S.n--;
          break;
        }
        b.el.__dumulFbApp = 0; S.banner = null; b = null;
      }
      var h = b && b.el.isConnected ? b.h : 0;
      S.dbg = 'h=' + h;
      // wadah bar yang dipakai ulang Facebook buat isi lain (teksnya bukan ajakan gabung lagi) dikembalikan tampil;
      // teks kosong sesaat saat render ulang tidak cukup bukti, jadi bar tetap tersembunyi sampai ada teks lain
      for (i = S.barHidden.length - 1; i >= 0; i--) {
        var bh = S.barHidden[i];
        if (!bh.isConnected) { S.barHidden.splice(i, 1); continue; }
        if (!aman(bh) && (isJoin(bh) || !txt(bh))) continue; // pulih/kept: jatuh ke pemulihan di bawah
        for (var j = S.saved.length - 1; j >= 0; j--) {
          if (S.saved[j][0] !== bh) continue;
          bh.style.removeProperty('display');
          if (S.saved[j][1]) bh.style.setProperty('display', S.saved[j][1], S.saved[j][2]);
          S.saved.splice(j, 1);
          break;
        }
        bh.__dumulFbApp = 0;
        S.barHidden.splice(i, 1);
        if (S.n > 0) S.n--;
        S.dbg += ' bar-dipakai-ulang';
      }
      // kembalikan geseran yang sudah tidak cocok (Facebook memindah barnya sendiri, layar diputar, spanduk dibuang);
      // bar yang teksnya berubah jadi ajakan gabung juga dilepas geserannya supaya di bawah disembunyikan
      for (i = S.moved.length - 1; i >= 0; i--) {
        m = S.moved[i];
        r = m.el.getBoundingClientRect();
        if (h && m.el.isConnected && !aman(m.el) && !isJoin(m.el) && Math.abs(r.bottom - m.dy - (vh - h)) <= 10) continue;
        unmove(m);
        S.moved.splice(i, 1);
      }
      if (!h) return;
      // v0.36.342: jangan cuma mengandalkan hit-test (meleset untuk pointer-events:none dan celah di dalam bar):
      // wadah fixed Facebook juga diperiksa langsung
      var stack = Array.prototype.slice.call(document.querySelectorAll('.fixed-container'))
        .concat(document.elementsFromPoint(vw / 2, vh - h - 8));
      S.dbg += ' kandidat=' + stack.length;
      for (i = 0; i < stack.length; i++) {
        var el = stack[i];
        while (el && el !== document.body && el !== document.documentElement && !isFixed(el)) el = el.parentElement;
        if (!el || el === document.body || el === document.documentElement) continue;
        if (el.__dumulFbApp || aman(el)) continue; // sudah disembunyikan / pulih / kept: jangan disembunyikan atau digeser
        if (S.moved.some(function (x) { return x.el === el; })) continue;
        r = el.getBoundingClientRect();
        if (r.width < vw * 0.9 || r.height < 24 || r.height > vh * 0.25 || Math.abs(r.bottom - (vh - h)) > 10) continue;
        if (getComputedStyle(el).transform !== 'none') { S.dbg += ' sedang-transform'; continue; }
        if (isJoin(el)) {
          hide(el, true);
          S.dbg += ' sembunyi-gabung';
          break;
        }
        var dy = vh - r.bottom;
        S.moved.push({ el: el, dy: dy, val: el.style.getPropertyValue('transform'), pri: el.style.getPropertyPriority('transform') });
        el.style.setProperty('transform', 'translateY(' + dy + 'px)', 'important');
        S.dbg += ' geser-bukan-gabung "' + txt(el).slice(0, 30) + '"';
        break;
      }
    } catch (e) {}
  }
  var INTER = 'a,button,[role="button"],[tabindex],input,select,textarea';
  function ninter(e) { try { return e.querySelectorAll(INTER).length + (e.matches(INTER) ? 1 : 0); } catch (x) { return 99; } }
  // dari elemen yang teksnya persis label, naik ke pembungkus yang isinya cuma tombol itu (teks sama, tombol/tautan sama, tidak tinggi)
  function climb(el) {
    var top = el, k = 0, p, r;
    while (k < 10 && (p = top.parentElement) && !NOCLIMB.test(p.tagName) && p !== document.body) {
      if (txt(p) !== txt(el)) break;
      if (ninter(p) > ninter(top) + (p.matches(INTER) ? 1 : 0)) break; // pembungkus boleh tombolnya sendiri, bukan tombol lain
      try {
        r = p.getBoundingClientRect();
        if (r.height > window.innerHeight * 0.25) break;
        if (p.querySelector('video,audio,canvas,img[src]:not([src^="data:"])')) break;
      } catch (e) { break; }
      top = p; k++;
    }
    return top;
  }
  // dari simpul teks: cari elemen terkecil di atasnya (maks 4 tingkat) yang teks seluruhnya = label (teks bisa terbelah di beberapa span)
  function target(node) {
    var el = node.parentElement, k = 0;
    while (el && k < 4 && !NOCLIMB.test(el.tagName)) {
      if (LABEL.test(txt(el))) return climb(el);
      el = el.parentElement; k++;
    }
    return null;
  }
  function scan() {
    try {
      // v0.36.638: yang sudah disembunyikan lalu dipulihkan user/kept tampil lagi, bukan hanya
      // spanduk/bar gabung di settle() (tombol atas juga tercatat di saved).
      for (var q = S.saved.length - 1; q >= 0; q--) {
        var sv = S.saved[q][0];
        if (!aman(sv)) continue;
        sv.style.removeProperty('display');
        if (S.saved[q][1]) sv.style.setProperty('display', S.saved[q][1], S.saved[q][2]);
        sv.__dumulFbApp = 0;
        S.saved.splice(q, 1);
        if (S.n > 0) S.n--;
        if (S.banner && S.banner.el === sv) S.banner = null;
        S.barHidden = S.barHidden.filter(function (x) { return x !== sv; });
      }
      var root = document.body || document.documentElement;
      var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
      var n, list = [], t;
      while ((n = w.nextNode())) {
        t = (n.nodeValue || '').trim();
        if (t.length > 1 && t.length < 30 && /(aplikasi|app)${'$'}/i.test(t)) list.push(n);
        else if (t.length > 1 && t.length < 12 && /^(buka|open|use|get|gunakan|pakai)${'$'}/i.test(t)) list.push(n);
        if (list.length > 10) break;
      }
      for (var i = 0; i < list.length; i++) {
        var pe = list[i].parentElement;
        if (!pe || pe.__dumulFbApp) continue;
        hide(target(list[i]));
      }
      // tombol tanpa simpul teks sendiri (label di aria-label)
      var al = root.querySelectorAll('[aria-label]'), c = 0;
      for (var j = 0; j < al.length && c < 6; j++) {
        if (al[j].__dumulFbApp) continue;
        if (LABEL.test((al[j].getAttribute('aria-label') || '').trim())) { c++; hide(climb(al[j])); }
      }
      settle();
    } catch (e) {}
  }
  // v0.36.342: bar bisa digeser Facebook lewat style/class saja (tanpa elemen baru), yang tidak memicu scan
  var still = 0;
  function settleLater() { if (still || !S.banner) return; still = setTimeout(function () { still = 0; settle(); }, 300); }
  var timer = 0;
  function later() { if (timer) return; timer = setTimeout(function () { timer = 0; scan(); }, 400); }
  S.undo = function () {
    try { if (S.mo) S.mo.disconnect(); } catch (e) {}
    try { if (S.ma) S.ma.disconnect(); } catch (e) {}
    clearTimeout(still); still = 0;
    clearTimeout(timer); timer = 0; // pindai tertunda jangan menyembunyikan lagi sesudah diurungkan
    document.removeEventListener('transitionend', settleLater, true);
    document.removeEventListener('animationend', settleLater, true);
    for (var i = 0; i < S.saved.length; i++) {
      var a = S.saved[i];
      try { a[0].style.removeProperty('display'); if (a[1]) a[0].style.setProperty('display', a[1], a[2]); a[0].__dumulFbApp = 0; } catch (e) {}
    }
    for (var k = 0; k < S.moved.length; k++) { try { unmove(S.moved[k]); } catch (e) {} }
    S.saved = []; S.n = 0; S.moved = []; S.barHidden = []; S.banner = null;
    window.removeEventListener('resize', later);
  };
  try {
    S.mo = new MutationObserver(later);
    S.ma = new MutationObserver(settleLater);
    var start = function () {
      S.mo.observe(document.documentElement, { childList: true, subtree: true });
      S.ma.observe(document.documentElement, { attributes: true, attributeFilter: ['style', 'class'], subtree: true });
      scan();
    };
    document.addEventListener('transitionend', settleLater, true);
    document.addEventListener('animationend', settleLater, true);
    if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
    window.addEventListener('resize', later);
  } catch (e) {}
})();
"""

    /**
     * v0.36.72: rapikan kotak kosong sisa iklan di Facebook (facebook.com, m.facebook.com, dst.). [SWEEP_JS] sengaja melewati
     * Facebook, dan CSS biasa tidak bisa menembak kelas acaknya, jadi di sini dicari BENTUKNYA: (1) kotak melayang (fixed/sticky) selebar
     * layar tanpa teks, gambar, tombol, tautan, atau gambar latar; (2) kotak selebar layar di dalam feed, tinggi >= 60 px, berlatar
     * berwarna, tanpa teks/media sama sekali. Kotak baru disembunyikan (display:none) kalau terlihat kosong di dua pindai berjarak
     * >= 2,4 dtk, dan dikembalikan sendiri kalau kemudian terisi. Tidak menyentuh jaringan; bisa diurungkan: `window.__dumulFbBoxUndo()`.
     * Catatan temuan di `window.__dumulFbBox.log`. Hanya frame teratas; ikut saklar CSS dan izin per situs.
     *
     * v0.36.75 (feed m.facebook.com ikut hilang): pemburu ini terlalu berani waktu feed masih memuat. Sekarang: tunggu halaman
     * selesai dimuat (readyState complete), kotak harus kosong >= 6 dtk (bukan 2,4), tidak menyentuh kotak yang beranimasi
     * (kerangka pemuat) atau aria-busy, tidak menyentuh kotak yang memuat feed/artikel, naik paling banyak 2 tingkat,
     * kotak tidak boleh lebih tinggi dari 60% layar, paling banyak 4 kotak sekaligus, dan jaring pengaman: kalau setelah
     * menyembunyikan sesuatu titik tengah layar jadi kosong (hanya body), semuanya dikembalikan dan pemburu dimatikan.
     *
     * v0.36.76 (kotak kosong bekas elemen yang disembunyikan CSS tidak hilang): pemindai lama hanya memeriksa div tanpa anak,
     * dan [filled] ikut menghitung isi yang sudah `display:none`, jadi pembungkus yang semua anaknya sudah disembunyikan
     * dianggap "terisi" dan lolos. Sekarang ada lintasan "bekas sembunyi": pembungkus yang anak-anaknya semua tidak punya kotak
     * (display:none) dan tidak punya isi TERLIHAT (`vis`, mengabaikan subpohon yang tersembunyi) disembunyikan juga bersama
     * pembungkus kosong di atasnya (paling banyak 3 tingkat), asal berlatar warna atau berbingkai, selebar >= 85% layar,
     * tinggi 16 px sampai 60% layar. Cukup kosong dua pindai berjarak >= 1,5 dtk; dikembalikan sendiri kalau kemudian muncul isi terlihat.
     */
    internal const val FB_BOX_JS = """
(function () {
  if (window.top !== window || window.__dumulFbBox) return;
  var host = (location.hostname || '').toLowerCase();
  if (!/(^|\.)facebook\.com${'$'}/.test(host)) return;
  var allow = window.__dumulAdAllow || [];
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulFbBox = { n: 0, nl: 0, log: [], off: false, saved: [], runs: 0, cap: 300, seen: new WeakMap() }; // v0.36.578 (M5)
  var DWELL = 6000, MAXN = 4, CLIMB = 2, DWELL_LO = 1500, MAXL = 40;
  var FEEDROOT = '[role="feed"],[data-pagelet*="eed"],[data-type="vscroller"]';
  var NOVIS = /^(script|style|template|noscript|link|meta|head|title)$/i;
  var FEEDSEL = '[role="feed"],[role="article"],article,[data-pagelet*="eed"],[data-type="vscroller"]';
  function busy(el) {
    try {
      var n = el, k = 0, cs;
      for (; n && n !== document.body && k < 8; n = n.parentElement, k++) {
        cs = getComputedStyle(n);
        if (cs.animationName && cs.animationName !== 'none') return true;
        if (n.getAttribute && n.getAttribute('aria-busy') === 'true') return true;
      }
      if (el.querySelector('[aria-busy="true"],[role="progressbar"]')) return true;
      var d = el.querySelectorAll('*'), lim = Math.min(d.length, 40);
      for (var i = 0; i < lim; i++) {
        cs = getComputedStyle(d[i]);
        if (cs.animationName && cs.animationName !== 'none') return true;
      }
    } catch (e) { return true; }
    return false;
  }
  var MEDIA = 'img,video,audio,canvas,svg,iframe,input,select,textarea,button,a[href],[role="button"],[role="img"]';
  function bg(el) {
    try { var b = getComputedStyle(el).backgroundImage; return !!b && b !== 'none'; } catch (e) { return true; }
  }
  function painted(el) {
    try {
      var c = getComputedStyle(el).backgroundColor;
      return !!c && c !== 'transparent' && !/^rgba\(.*,\s*0\)${'$'}/.test(c);
    } catch (e) { return false; }
  }
  function filled(el) {
    try {
      if ((el.textContent || '').trim().length > 0) return true;
      if (el.matches(MEDIA) || el.querySelector(MEDIA)) return true;
      if (bg(el)) return true;
      var d = el.querySelectorAll('*');
      if (d.length > 40) return true;
      for (var i = 0; i < d.length; i++) { if (bg(d[i])) return true; }
    } catch (e) { return true; }
    return false;
  }
  // isi TERLIHAT: teks, media, atau gambar latar di bagian yang tidak display:none / visibility:hidden (subpohon tersembunyi dilewati)
  function vis(el) {
    try {
      var st = [el], n = 0, e, cs, c;
      while (st.length) {
        e = st.pop();
        if (++n > 250) return true;
        if (e !== el) {
          cs = getComputedStyle(e);
          if (cs.display === 'none' || cs.visibility === 'hidden') continue;
          if (e.matches(MEDIA) || bg(e)) return true;
        }
        for (c = e.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) { if ((c.nodeValue || '').trim()) return true; }
          else if (c.nodeType === 1 && !NOVIS.test(c.tagName)) st.push(c);
        }
      }
    } catch (x) { return true; }
    return false;
  }
  function framed(el) {
    try {
      if (painted(el)) return true;
      var cs = getComputedStyle(el);
      return (parseFloat(cs.borderTopWidth) > 0 && cs.borderTopStyle !== 'none') || (parseFloat(cs.borderBottomWidth) > 0 && cs.borderBottomStyle !== 'none');
    } catch (e) { return false; }
  }
  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  // v0.36.635: elemen yang dipulihkan user (flag 2 skrip mana pun) tidak disembunyikan lagi
  // oleh skrip saudara, termasuk lewat leluhurnya.
  function pulih(el) { return !!el && (el.__dumulCss === 2 || el.__dumulSw === 2 || el.__dumulCol === 2 || el.__dumulFb === 2 || el.__dumulHid === 2); }
  function pulihDalam(el) {
    if (pulih(el)) return true;
    try { var all = el.querySelectorAll('*'), lim = Math.min(all.length, 60); for (var i = 0; i < lim; i++) if (pulih(all[i])) return true; } catch (e) {}
    return false;
  }
  function hide(el, why, lo) {
    if (!el || el.__dumulFb || pulihDalam(el) || el === document.body || el === document.documentElement || (window.__dumulKept && window.__dumulKept(el))) return;
    el.__dumulFb = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display'), lo ? 1 : 0]);
    el.style.setProperty('display', 'none', 'important');
    if (lo) S.nl++; else S.n++;
    if (S.log.length < 60) S.log.push(why + ': ' + describe(el));
  }
  function restore(i) {
    var a = S.saved[i];
    try {
      a[0].style.removeProperty('display');
      if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
      a[0].__dumulFb = 0;
      S.seen.delete(a[0]);
    } catch (e) {}
  }
  var again = false;
  function candidate(el, why, lo) {
    if (!el || el.__dumulFb || (lo ? S.nl >= MAXL : S.n >= MAXN)) return;
    try {
      var rr = el.getBoundingClientRect();
      if (rr.height > (window.innerHeight || 1) * 0.6) return;
      if (lo) { if (el.matches(FEEDROOT)) return; }
      else if (el.matches(FEEDSEL) || el.querySelector(FEEDSEL)) return;
    } catch (e) { return; }
    if (busy(el)) { S.seen.delete(el); again = true; return; }
    var now = Date.now(), t = S.seen.get(el);
    if (!t || now - t > 20000) { S.seen.set(el, now); again = true; return; }
    if (now - t >= (lo ? DWELL_LO : DWELL)) hide(el, why, lo); else again = true;
  }
  function scan() {
    if (S.off || !document.body) return;
    var vw = window.innerWidth || 1, vh = window.innerHeight || 1, i, el, r;
    again = false;
    if (document.readyState !== 'complete') { again = true; return; }
    // kotak yang sudah disembunyikan tapi kemudian terisi: kembalikan
    for (i = S.saved.length - 1; i >= 0; i--) {
      try {
        var en = S.saved[i];
        if (en[3] ? vis(en[0]) : filled(en[0])) { restore(i); S.saved.splice(i, 1); if (en[3]) S.nl--; else S.n--; }
      } catch (e) {}
    }
    // jaring pengaman: sudah ada yang disembunyikan tapi tengah layar kosong (hanya body/html) -> kembalikan semua, matikan pemburu
    try {
      if (S.n + S.nl > 0) {
        var mid = document.elementsFromPoint(vw * 0.5, vh * 0.5)[0];
        if (!mid || mid === document.body || mid === document.documentElement) {
          var nn = window.__dumulFbBoxUndo();
          S.log.push('jaring pengaman: tengah layar kosong, ' + nn + ' kotak dikembalikan, pemburu mati');
          return;
        }
      }
    } catch (e) {}
    try {
      var pts = [[0.5, 0.98], [0.5, 0.92], [0.5, 0.5], [0.5, 0.08], [0.5, 0.02]];
      for (var pi = 0; pi < pts.length; pi++) {
        var stack = document.elementsFromPoint(pts[pi][0] * vw, pts[pi][1] * vh);
        for (var si = 0; si < stack.length && si < 4; si++) {
          var cur = stack[si], hops = 0;
          while (cur && hops < 5 && cur !== document.body && cur !== document.documentElement) {
            hops++;
            if (cur.__dumulFb) break;
            var cs = getComputedStyle(cur);
            if (cs.position === 'fixed' || cs.position === 'sticky') {
              var cr = cur.getBoundingClientRect();
              if (cr.width >= vw * 0.9 && cr.height >= 30 && cr.height <= 320 && !filled(cur)) candidate(cur, 'melayang kosong');
              break;
            }
            cur = cur.parentElement;
          }
        }
      }
    } catch (e) {}
    try {
      var q = document.querySelectorAll('div'), lim = Math.min(q.length, 3000);
      for (i = 0; i < lim; i++) {
        el = q[i];
        if (el.firstElementChild || el.__dumulFb) continue;
        r = el.getBoundingClientRect();
        if (r.width < vw * 0.9 || r.height < 60 || r.height > vh * 0.9) continue;
        if (filled(el)) continue;
        var box = el, up = el.parentElement, k = 0, paint = painted(el);
        while (up && k < CLIMB && up !== document.body && up !== document.documentElement && !filled(up)) {
          if (up.getBoundingClientRect().height > vh * 0.9) break;
          if (painted(up)) paint = true;
          box = up; up = up.parentElement; k++;
        }
        if (paint) candidate(box, 'kotak kosong');
      }
    } catch (e) {}
    // bekas sembunyi: pembungkus yang semua anaknya sudah tidak punya kotak (display:none, mis. kena aturan CSS) dan tanpa isi terlihat
    try {
      var q2 = document.querySelectorAll('div,section,li,article'), lim2 = Math.min(q2.length, 4000);
      for (i = 0; i < lim2; i++) {
        el = q2[i];
        var fc = el.firstElementChild;
        if (!fc || el.__dumulFb || fc.getClientRects().length) continue;
        r = el.getBoundingClientRect();
        if (r.width < vw * 0.85 || r.height < 16 || r.height > vh * 0.6) continue;
        if (vis(el)) continue;
        var top = el, up2 = el.parentElement, k2 = 0, fr = framed(el);
        while (up2 && k2 < 3 && up2 !== document.body && up2 !== document.documentElement && !up2.__dumulFb) {
          if (up2.getBoundingClientRect().height > vh * 0.6 || vis(up2)) break;
          if (framed(up2)) fr = true;
          top = up2; up2 = up2.parentElement; k2++;
        }
        if (fr) candidate(top, 'bekas sembunyi', true);
      }
    } catch (e) {}
  }
  var timer = 0, last = 0;
  function sched(ms) {
    if (S.off || S.runs >= S.cap || timer) return;
    var wait = Math.max(ms || 0, 1000 - (Date.now() - last), 300);
    timer = setTimeout(function () {
      timer = 0; last = Date.now(); S.runs++; scan();
      if (again) sched(2600);
    }, wait);
  }
  (window.__dumulCapReset = window.__dumulCapReset || []).push(function () { // v0.36.578 (M5)
    if (S.off) return;
    S.cap = S.runs + 300;
    sched(0);
  });
  window.__dumulFbBoxUndo = function () {
    S.off = true;
    var n = S.saved.length;
    for (var i = 0; i < S.saved.length; i++) restore(i);
    S.saved = []; S.log = []; S.n = 0; S.nl = 0;
    return n;
  };
  [1500, 4000, 9000].forEach(function (ms) { setTimeout(function () { sched(0); }, ms); });
  function watch() {
    try { new MutationObserver(function () { sched(0); }).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
    try { window.addEventListener('scroll', function () { sched(0); }, { passive: true }); } catch (e) {}
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { watch(); sched(0); });
  else { watch(); sched(0); }
})();
"""
}
