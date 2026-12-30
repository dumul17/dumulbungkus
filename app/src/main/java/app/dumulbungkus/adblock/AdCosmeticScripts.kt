package app.dumulbungkus.adblock

/**
 * v0.36.554: skrip JS kosmetik ([COSMETIC_JS]), sapuan melayang ([SWEEP_JS]), kunci/fungsi kept
 * ([KEEP_KEY_JS]/[KEEP_FN_JS], satu berkas supaya kuncinya tidak berpisah), dan daftar tersembunyi/Undo
 * ([HIDDEN_LIST_JS]/[HIDDEN_UNDO_ALL_JS]) dipindah verbatim dari `AdScripts` (diet AdScripts batch 3).
 * Isi string identik byte-per-byte; nol perubahan perilaku/urutan suntik.
 */
internal object AdCosmeticScripts {
    // Lembar gaya konstruktif dulu (tidak kena CSP style-src halaman), elemen <style> sebagai cadangan.
    /**
     * v0.36.434 (UI Aturan iklan saya, patch C): selain memasang lembar gaya, skrip ini mencatat elemen yang cocok selektor
     * (`__SEL__`, daftar yang sama dengan CSS-nya) dan benar-benar `display:none`, ke `window.__dumulCssHidden.saved`, supaya
     * daftar "Disembunyikan di halaman ini" ([HIDDEN_LIST_JS]) bisa mengembalikannya. Mengembalikan = `display:revert !important`
     * inline (menimpa lembar gaya; tampilan aslinya kembali, termasuk flex/grid dari aturan situs). Elemen yang dikecualikan
     * permanen ([KEEP_FN_JS], patch B) langsung dikembalikan begitu dan tidak dicatat, jadi pengecualian berlaku juga buat
     * aturan CSS sesudah dimuat ulang. Catatan jujur: elemen yang memang disembunyikan situs sendiri tapi cocok selektor ikut
     * tercatat; mengembalikannya memang pilihan eksplisit pengguna dari daftar.
     */
    internal const val COSMETIC_JS = """
(function () {
  if (window.__dumulAdCss) return;
  var css = __CSS__;
  var SEL = __SEL__;
  var S = window.__dumulCssHidden = { n: 0, saved: [], off: false, runs: 0, cap: 30 }; // v0.36.578 (M5): cap = plafon pindai, dinaikkan per rute SPA
  var q = '';
  (function () {
    var ok = [], frag = null;
    try { frag = document.createDocumentFragment(); } catch (e) {}
    for (var i = 0; i < SEL.length; i++) {
      try { if (frag) { frag.querySelector(SEL[i]); ok.push(SEL[i]); } } catch (e) {}
    }
    q = ok.join(',');
  })();
  // v0.36.635: elemen yang dipulihkan user (flag 2 skrip mana pun) tidak disembunyikan lagi
  // oleh skrip saudara, termasuk lewat leluhurnya.
  function pulih(el) { return !!el && (el.__dumulCss === 2 || el.__dumulSw === 2 || el.__dumulCol === 2 || el.__dumulFb === 2 || el.__dumulHid === 2); }
  function pulihDalam(el) {
    if (pulih(el)) return true;
    try { var all = el.querySelectorAll('*'), lim = Math.min(all.length, 60); for (var i = 0; i < lim; i++) if (pulih(all[i])) return true; } catch (e) {}
    return false;
  }
  function scan() {
    if (S.off || !q || !document.body) return;
    var list;
    try { list = document.querySelectorAll(q); } catch (e) { return; }
    var lim = Math.min(list.length, 300);
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (!el || el === document.body || el === document.documentElement) continue;
      if (el.__dumulCss === 1) continue;
      try {
        if (pulihDalam(el) || (window.__dumulKept && window.__dumulKept(el))) {
          // v0.36.635 r4: revert hanya kalau masih disembunyikan lembar gaya; inline none = situs sendiri yang menutup
          if (el.style.getPropertyValue('display') !== 'none' && getComputedStyle(el).display === 'none') el.style.setProperty('display', 'revert', 'important');
          el.__dumulCss = 2;
          continue;
        }
        if (getComputedStyle(el).display !== 'none') continue;
      } catch (e) { continue; }
      el.__dumulCss = 1;
      S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
      S.n++;
    }
  }
  window.__dumulCssUndo = function () {
    S.off = true;
    var n = 0;
    for (var i = S.saved.length - 1; i >= 0; i--) {
      var a = S.saved[i];
      try {
        if (a[2] === 'important' && a[1]) a[0].style.setProperty('display', a[1], 'important');
        else a[0].style.setProperty('display', 'revert', 'important');
        a[0].__dumulCss = 2;
        n++;
      } catch (e) {}
    }
    S.saved = []; S.n = 0;
    return n;
  };
  var timer = 0, last = 0;
  function sched() {
    if (S.off || S.runs >= S.cap || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
  // v0.36.578 (M5): rute SPA baru dapat jatah pindai baru. Plafon dinaikkan, runs tidak dinolkan:
  // penanda dua-pindai di collapse menyimpan nomor runs, menolkannya membuat kandidat macet.
  // Undo (S.off) tidak dihidupkan lagi.
  (window.__dumulCapReset = window.__dumulCapReset || []).push(function () {
    if (S.off) return;
    S.cap = S.runs + 30;
    sched();
  });
  try {
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(css);
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sheet]);
    window.__dumulAdCss = true;
  } catch (e) {
    var id = '__dumulAdCss';
    var put = function () {
      try {
        var d = document, r = d.head || d.documentElement;
        if (!r || d.getElementById(id)) return;
        var st = d.createElement('style');
        st.id = id;
        st.textContent = css;
        r.appendChild(st);
      } catch (e2) {}
    };
    put();
    try {
      if (document.documentElement) {
        window.__dumulAdCss = true;
        new MutationObserver(put).observe(document.documentElement, { childList: true });
      }
    } catch (e3) {}
  }
  scan();
  [800, 2500, 6000, 12000].forEach(function (ms) { setTimeout(sched, ms); });
  try {
    if (document.documentElement) new MutationObserver(sched).observe(document.documentElement, { childList: true, subtree: true });
  } catch (e) {}
})();
"""

    /**
     * v0.36.67: sapu iklan otomatis (saklar [sweep], bawaan mati). Hanya di frame teratas, murni `display:none` (bisa diurungkan:
     * `window.__dumulSweepUndo()`), dan tidak pernah menyentuh elemen yang memuat video/audio/formulir/pemutar. Yang dikenali:
     * (1) penanda iklan baku (ins.adsbygoogle, id google_ads_/div-gpt-ad, atribut data-ad-*), (2) iframe pihak ketiga berukuran
     * baku iklan (300x250, 728x90, 320x50, dst.; iframe tanpa alamat hanya kalau id/kelasnya berbau iklan), (3) label "Ad" /
     * "Sponsored" / "Iklan" berdiri sendiri di dalam kotak kecil yang memuat tautan, gambar, atau iframe, (4) lapisan melayang
     * layar penuh tanpa teks (penangkap ketukan) dan spanduk melayang berisi iframe/gambar saja. Pemindaian dibatasi: jeda minimal
     * 1,5 dtk antar pindai, paling banyak 40 kali per halaman. Catatan temuan di `window.__dumulSweep.log`.
     * v0.36.438: lapisan layar penuh (4) baru disembunyikan kalau terlihat kosong di dua pindai berjarak >= 3,9 dtk (kerangka loading pemutar bisa lebih dari satu detik), dan tidak pernah kalau
     * berperan dialog/modal atau berisi kontrol (svg, tombol, picture); sebelumnya pemutar shorts xHamster (`div.momentsOverlay`, fixed z1600)
     * yang masih berupa kerangka loading ikut tersapu dan videonya tidak bisa diputar (bukti HP 2026-12-20: sapuan `lapisan: div.momentsOverlay`).
     */
    internal const val SWEEP_JS = """
(function () {
  if (window.top !== window || window.__dumulSweep) return;
  var host = (location.hostname || '').toLowerCase().replace(/^www\./, '');
  var allow = window.__dumulAdAllow || [];
  var SKIP = /(^|\.)(terabox\.com|1024tera\.com|1024terabox\.com|teraboxapp\.com|drive\.google\.com|docs\.google\.com|youtube\.com|whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|reddit\.com|twitch\.tv|github\.com)$/;
  if (!host || SKIP.test(host)) return;
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulSweep = { n: 0, log: [], off: false, saved: [], runs: 0, cap: 40 }; // v0.36.578 (M5)
  var SIZES = [[300,250],[336,280],[728,90],[970,90],[970,250],[320,50],[320,100],[300,600],[160,600],[120,600],[468,60],[300,50],[250,250],[300,100],[980,120]];
  var KEEP = /(youtube|youtu\.be|vimeo|dailymotion|twitch|player|embed|stream|video|tiktok|facebook|instagram|disqus|recaptcha|hcaptcha|turnstile|challenges|maps|spotify|soundcloud|paypal|stripe|login|oauth|accounts\.|captcha|chat|widget)/i;
  var ADWORD = /(^|[^a-z])(ad|ads|adv|advert|banner|sponsor|promo)(?![a-z])/i;
  var LABEL = /^(ad|ads|advertisement|advertisements|sponsored|sponsor|promoted|iklan|promosi|adchoices|ad choices)${'$'}/i;
  function isAdSize(w, h) {
    for (var i = 0; i < SIZES.length; i++) {
      if (Math.abs(w - SIZES[i][0]) <= 2 && Math.abs(h - SIZES[i][1]) <= 2) return true;
    }
    return false;
  }
  var SLD = ['ac','co','com','edu','go','gov','ne','net','or','org','sch'];
  var SLD_ID = ['biz','desa','mil','my','ponpes','web'];
  var PLAT = ['github.io','gitlab.io','blogspot.com','wordpress.com','pages.dev','workers.dev','vercel.app','netlify.app','herokuapp.com','web.app','firebaseapp.com','appspot.com','azurewebsites.net','cloudfront.net','s3.amazonaws.com','fly.dev','onrender.com','glitch.me','repl.co','weebly.com','wixsite.com','tumblr.com']; // v0.36.627: cermin Site.PLATFORMS
  function base(h) { h = (h || '').toLowerCase().replace(/\.$/, ''); for (var i = 0; i < PLAT.length; i++) { if (h === PLAT[i]) return h; if (h.length > PLAT[i].length + 1 && h.slice(-PLAT[i].length - 1) === '.' + PLAT[i]) { var l = h.slice(0, h.length - PLAT[i].length - 1); return l.slice(l.lastIndexOf('.') + 1) + '.' + PLAT[i]; } } var p = h.split('.'), n = p.length; return n > 2 ? p.slice(p[n - 1].length === 2 && (SLD.indexOf(p[n - 2]) >= 0 || (p[n - 1] === 'id' && SLD_ID.indexOf(p[n - 2]) >= 0)) ? -3 : -2).join('.') : h; }
  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  function keepInside(el, strict) {
    try {
      if (el.querySelector('video,audio,object,embed,input,select,textarea,form,canvas' + (strict ? ',button' : ''))) return true;
      var fr = el.querySelectorAll('iframe');
      for (var i = 0; i < fr.length; i++) { if (KEEP.test(fr[i].getAttribute('src') || '')) return true; }
    } catch (e) {}
    return false;
  }
  // v0.36.635: elemen yang dipulihkan user (flag 2 skrip mana pun) tidak disembunyikan lagi
  // oleh skrip saudara, termasuk lewat leluhurnya.
  function pulih(el) { return !!el && (el.__dumulCss === 2 || el.__dumulSw === 2 || el.__dumulCol === 2 || el.__dumulFb === 2 || el.__dumulHid === 2); }
  function pulihDalam(el) {
    if (pulih(el)) return true;
    try { var all = el.querySelectorAll('*'), lim = Math.min(all.length, 60); for (var i = 0; i < lim; i++) if (pulih(all[i])) return true; } catch (e) {}
    return false;
  }
  function hide(el, why) {
    if (!el || el.__dumulSw || pulihDalam(el) || sudahDisapu(el) || el === document.body || el === document.documentElement || (window.__dumulKept && window.__dumulKept(el))) return;
    el.__dumulSw = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    el.style.setProperty('display', 'none', 'important');
    S.n++;
    if (S.log.length < 60) S.log.push(why + ': ' + describe(el));
  }
  function climb(el, vw, vh) {
    var p = el.parentElement, n = 0;
    while (p && n < 2 && p !== document.body && p !== document.documentElement && p.children.length === 1 && (p.textContent || '').trim().length < 20) {
      var r = p.getBoundingClientRect();
      if (r.width > vw * 0.98 && r.height > vh * 0.6) break;
      el = p; p = p.parentElement; n++;
    }
    return el;
  }
  // v0.36.438: lapisan layar penuh yang sekadar kosong sesaat (kerangka loading pemutar) tidak boleh langsung disapu
  var timer = 0, last = 0;
  function sched() {
    if (S.off || S.runs >= S.cap || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
  (window.__dumulCapReset = window.__dumulCapReset || []).push(function () { // v0.36.578 (M5)
    if (S.off) return;
    S.cap = S.runs + 40;
    sched();
  });
  function layerSettled(el) {
    try {
      if (el.getAttribute('role') === 'dialog' || el.getAttribute('aria-modal') === 'true') return false;
      if (el.querySelector('svg,button,[role=button],picture')) return false;
    } catch (e) { return false; }
    var now = Date.now();
    if (!el.__dumulLy) { el.__dumulLy = now; setTimeout(sched, 4100); return false; }
    return now - el.__dumulLy >= 3900;
  }
  // v0.36.620: label yang induknya sudah disapu tidak dinilai
  // lagi; tanpa ini pindaian berikutnya memanjat ke section induk yang kini kecil dan
  // menyembunyikan konten sah di sekitar iklan (merembet).
  // v0.36.631: kotak yang sudah disembunyikan skrip lain (collapse/CSS/PUSH/FB) bukan alasan
  // memanjat ke induknya; label di dalamnya sudah selesai dinilai skrip pemiliknya.
  function flagLain(n) {
    return n.__dumulCol === 1 || n.__dumulCss === 1 || n.__dumulHid === 1 || n.__dumulFb === 1;
  }
  function sudahDisapu(el) {
    for (var n = el; n; n = n.parentElement) if (n.__dumulSw === 1 || flagLain(n) || pulih(n)) return true;
    return false;
  }
  function memuatSembunyiLain(up) {
    var srcs = [window.__dumulCssHidden, window.__dumulCollapse, window.__dumulPushHidden, window.__dumulFbBox];
    for (var s = 0; s < srcs.length; s++) {
      var o = srcs[s];
      if (!o || !o.saved) continue;
      for (var i = 0; i < o.saved.length; i++) if (o.saved[i][0] && up.contains(o.saved[i][0])) return true;
    }
    return false;
  }
  // v0.36.620: pengecualian label disamakan dengan pemburu label (badgeWhy di PUSH_JS):
  // header/nav/dialog/toolbar sah tidak disapu hanya karena ada badge Ads/Sponsored.
  function tautanSeSitus(n) {
    var same = 0, all = n.querySelectorAll('a[href]');
    for (var i = 0; i < all.length; i++) {
      var href = (all[i].getAttribute('href') || '').trim();
      if (!href || href.charAt(0) === '#') continue;
      try {
        var x = new URL(href, location.href);
        if ((x.protocol === 'http:' || x.protocol === 'https:') && base(x.hostname) === base(location.hostname)) same++;
      } catch (err) {}
    }
    return same;
  }
  function modalSah(n) {
    if (n.querySelector('iframe')) return false;
    var text = (n.innerText || '').replace(/\s+/g, ' ').trim().length;
    var fields = n.querySelectorAll('input:not([type="hidden" i]):not([disabled]),select:not([disabled]),textarea:not([disabled])').length;
    var ctl = n.querySelectorAll('button:not([disabled]),[role="button"],input:not([type="hidden" i]):not([disabled])').length;
    if (fields >= 1 && text >= 20) return true;
    if (text >= 50 && (tautanSeSitus(n) >= 1 || ctl >= 2)) return true;
    return text >= 40 && ctl >= 1 && !!n.querySelector('h1,h2,h3,h4,h5,h6,[role="heading"]');
  }
  function bannerSah(n) {
    if (n.querySelector('iframe')) return false;
    var same = tautanSeSitus(n);
    if (same >= 2) return true;
    if (same >= 1 && n.querySelector('h1,h2,h3,h4,h5,h6,[role="heading"],input[type="search" i]')) return true;
    return false;
  }
  function labelSah(box, labelEl) {
    for (var n = labelEl; n && n !== document.body && n !== document.documentElement; n = n.parentElement) {
      if (n.tagName === 'HEADER' || n.tagName === 'NAV' || n.tagName === 'DIALOG') return true;
      var role = ' ' + (n.getAttribute('role') || '').toLowerCase().replace(/\s+/g, ' ').trim() + ' ';
      if (role.indexOf(' toolbar ') >= 0 || role.indexOf(' navigation ') >= 0) return true;
      if ((role.indexOf(' dialog ') >= 0 || role.indexOf(' alertdialog ') >= 0 || (n.getAttribute('aria-modal') || '').toLowerCase() === 'true') && modalSah(n)) return true;
      if (role.indexOf(' banner ') >= 0 && bannerSah(n)) return true;
    }
    var ctl = box.querySelectorAll('button:not([disabled]),[role="button"],input:not([type="hidden" i]):not([disabled])').length;
    return ctl >= 3 && tautanSeSitus(box) >= 2;
  }
  function scan() {
    if (S.off || !document.body) return;
    var vw = window.innerWidth || 1, vh = window.innerHeight || 1, i, el, r, q;
    try {
      q = __PENANDA__ ? document.querySelectorAll('ins.adsbygoogle,[id^="google_ads_"],[id^="div-gpt-ad"],[id^="aswift_"],[data-ad-slot],[data-ad-client],[data-ad-unit],[data-google-query-id]') : [];
      for (i = 0; i < q.length; i++) hide(q[i], 'penanda');
    } catch (e) {}
    try {
      q = document.getElementsByTagName('iframe');
      for (i = 0; i < q.length; i++) {
        el = q[i];
        if (el.__dumulSw) continue;
        r = el.getBoundingClientRect();
        var w = Math.round(r.width), h = Math.round(r.height);
        if (!isAdSize(w, h)) continue;
        var src = el.getAttribute('src') || '', sh = '';
        try { sh = new URL(src, location.href).hostname.toLowerCase().replace(/^www\./, ''); } catch (e) {}
        if (sh) {
          if (base(sh) === base(host) || KEEP.test(src)) continue;
        } else if (!ADWORD.test((el.id || '') + ' ' + (el.name || '') + ' ' + (typeof el.className === 'string' ? el.className : ''))) {
          continue;
        }
        hide(climb(el, vw, vh), 'iframe ' + w + 'x' + h);
      }
    } catch (e) {}
    try {
      q = document.querySelectorAll('span,small,label,p,div,a,b,i');
      var lim = Math.min(q.length, 4000);
      for (i = 0; i < lim; i++) {
        el = q[i];
        if (el.children.length !== 0 || sudahDisapu(el)) continue;
        var t = (el.textContent || '').trim();
        if (t.length === 0 || t.length > 16 || !LABEL.test(t)) continue;
        var box = el, up = el.parentElement, k = 0;
        while (up && k < 3 && up !== document.body && up !== document.documentElement) {
          var ur = up.getBoundingClientRect();
          if (ur.width * ur.height > vw * vh * 0.3 || keepInside(up, false) || (up.textContent || '').trim().length > 300) break;
          // v0.36.620 susulan: kalau sudah ada kotak, jangan naik ke induk yang memuat hasil sapuan lain
          // (dua iklan satu section) atau berjudul h1/h2 (section konten, mis. di layar lebar).
          if (box !== el && (up.querySelector(':scope > h1,:scope > h2') || S.saved.some(function (x) { return up.contains(x[0]); }) || memuatSembunyiLain(up))) break;
          box = up; up = up.parentElement; k++;
        }
        if (box === el) continue;
        // v0.36.627: cangkang iframe kosong bukan bukti label iklan (kembaran isiIklan PUSH_JS).
        var isiSapu = !!box.querySelector('a[href],img');
        if (!isiSapu) {
          var frs = box.querySelectorAll('iframe');
          for (var fi = 0; fi < frs.length && fi < 20; fi++) {
            var fsrc = (frs[fi].getAttribute('src') || '').trim();
            if ((fsrc && !/^about:blank(?:[?#].*)?$/i.test(fsrc)) || (frs[fi].getAttribute('srcdoc') || '').trim().length > 20) { isiSapu = true; break; }
          }
        }
        if (!isiSapu) continue;
        if (labelSah(box, el)) {
          var msg = 'lewati label sah: ' + describe(box);
          if (S.log.length < 60 && S.log.indexOf(msg) < 0) S.log.push(msg);
          continue;
        }
        hide(box, 'label');
      }
    } catch (e) {}
    try {
      var pts = [[0.5,0.5],[0.1,0.1],[0.9,0.1],[0.1,0.9],[0.9,0.9],[0.5,0.97],[0.5,0.03]];
      for (var pi = 0; pi < pts.length; pi++) {
        var stack = document.elementsFromPoint(pts[pi][0] * vw, pts[pi][1] * vh);
        for (var si = 0; si < stack.length && si < 3; si++) {
          var cur = stack[si], hops = 0;
          while (cur && hops < 4 && cur !== document.body && cur !== document.documentElement) {
            hops++;
            if (cur.__dumulSw) break;
            var cs = getComputedStyle(cur);
            var z = parseInt(cs.zIndex, 10);
            if ((cs.position === 'fixed' || cs.position === 'absolute') && z >= 1000) {
              var cr = cur.getBoundingClientRect();
              var txt = (cur.textContent || '').trim().length;
              var big = cr.width >= vw * 0.8 && cr.height >= vh * 0.7;
              if (big && txt < 20 && !keepInside(cur, false)) {
                if (layerSettled(cur)) hide(cur, 'lapisan');
                break;
              }
              if (big) cur.__dumulLy = 0; // sudah berisi: hitung dua pindai dari awal kalau nanti kosong lagi
              if (cs.position === 'fixed' && cr.width >= vw * 0.9 && cr.height >= 40 && cr.height <= 250 && txt < 80 && !keepInside(cur, true) && cur.querySelector('iframe,img')) {
                hide(cur, 'spanduk melayang');
                break;
              }
            }
            cur = cur.parentElement;
          }
        }
      }
    } catch (e) {}
  }
  window.__dumulSweepUndo = function () {
    S.off = true;
    var n = 0;
    for (var i = 0; i < S.saved.length; i++) {
      var a = S.saved[i];
      try {
        a[0].style.removeProperty('display');
        if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
        a[0].__dumulSw = 0;
        n++;
      } catch (e) {}
    }
    S.saved = []; S.log = []; S.n = 0;
    return n;
  };
  [1000, 3000, 7000, 12000].forEach(function (ms) { setTimeout(sched, ms); });
  function watch() {
    try { new MutationObserver(sched).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { watch(); sched(); });
  else { watch(); sched(); }
})();
"""

    /**
     * v0.36.433 (UI Aturan iklan saya, patch B): ciri elemen untuk pengecualian situs permanen: tag, id, sampai tiga kelas pertama, lalu ciri
     * induknya (`div.slot-atas.kotak<div#utama`). Dipakai SAMA PERSIS oleh daftar ([HIDDEN_LIST_JS]) dan penjaga ([KEEP_FN_JS]); jangan diubah
     * sepihak, kunci yang sudah tersimpan di HP ikut tak cocok lagi.
     */
    internal const val KEEP_KEY_JS = """
  function sig(e) {
    if (!e || e.nodeType !== 1) return '';
    var s = e.tagName.toLowerCase();
    if (e.id) s += '#' + String(e.id).slice(0, 40);
    var c = (typeof e.className === 'string' ? e.className : '').trim().split(/\s+/), j;
    for (j = 0; j < c.length && j < 3; j++) if (c[j]) s += '.' + c[j].slice(0, 40);
    return s;
  }
  function keyOf(el) { return sig(el) + '<' + sig(el.parentElement); }
"""

    /**
     * v0.36.433: penjaga pengecualian situs. Hanya dipasang (di awalan skrip awal-dokumen, [AdFrames.buildFrameEntries]) kalau ada pengecualian
     * tersimpan; `window.__dumulKeep` = {host: [kunci]}. `window.__dumulKept(el)` benar bila kunci elemen ada di host halaman ini atau induk
     * domainnya (aturan induk sama dengan daftar izin). Dipanggil di awal hide() penyapu, runtuh slot, dan kotak FB.
     */
    internal const val KEEP_FN_JS = "(function () {\n  if (window.__dumulKept) return;\n" + KEEP_KEY_JS + """
  window.__dumulKept = function (el) {
    try {
      var m = window.__dumulKeep;
      if (!m || !el || el.nodeType !== 1) return false;
      var k = keyOf(el), d = (location.hostname || '').toLowerCase().replace(/^www\./, ''), a, j, i;
      while (d) {
        if (Object.prototype.hasOwnProperty.call(m, d)) {
          a = m[d];
          for (j = 0; j < a.length; j++) if (a[j] === k) return true;
        }
        i = d.indexOf('.');
        if (i < 0) break;
        d = d.slice(i + 1);
        if (d.indexOf('.') < 0) break;
      }
    } catch (e) {}
    return false;
  };
})();
"""

    /**
     * v0.36.432 (UI Aturan iklan saya, patch A): daftar elemen yang disembunyikan di halaman ini (aturan CSS, penyapu, runtuh slot, kotak FB),
     * dibaca dari `saved` tiap skrip tanpa mengubah satu pun skrip itu; hasilnya JSON `[{s: sumber, d: deskripsi, t: cuplikan}]`.
     * Mendefinisikan `window.__dumulHiddenRestore(i)`: mengembalikan elemen ke-i beserta leluhurnya yang ikut disembunyikan (kalau
     * tidak, elemennya tetap tak terlihat) dan menandainya (flag = 2) supaya skrip pemiliknya tidak menyembunyikannya lagi di halaman
     * ini. Belum permanen: sesudah dimuat ulang disembunyikan lagi (pengecualian situs menyusul). Spanduk FB (`__dumulFbApp`) sengaja
     * tidak masuk: pemulihannya satu paket dengan gesernya.
     */
    internal const val HIDDEN_LIST_JS = """
(function () {
  var SRC = [['CSS', '__dumulCssHidden', '__dumulCss'], ['sweep', '__dumulSweep', '__dumulSw'], ['collapse', '__dumulCollapse', '__dumulCol'], ['fbbox', '__dumulFbBox', '__dumulFb'], ['push', '__dumulPushHidden', '__dumulHid']]; // v0.36.631: pemburu label ikut daftar // v0.36.485: kode sumber, labelnya diterjemahkan pemanggil
  var items = window.__dumulHiddenItems = [], out = [], seen = [];
""" + KEEP_KEY_JS + """  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  function snippet(el) {
    var t = '';
    try { t = (el.textContent || '').replace(/\s+/g, ' ').trim().slice(0, 60); } catch (e) {}
    if (!t) {
      try {
        var f = el.tagName === 'IFRAME' ? el : el.querySelector('iframe[src]');
        if (f) t = 'iframe ' + new URL(f.getAttribute('src'), location.href).hostname;
        else if (el.querySelector('img')) t = ''; // v0.36.485: penanda gambar lewat kolom g, labelnya dari pemanggil
      } catch (e) {}
    }
    return t;
  }
  for (var s = 0; s < SRC.length; s++) {
    var o = window[SRC[s][1]];
    if (!o || !o.saved) continue;
    for (var i = 0; i < o.saved.length; i++) {
      var el = o.saved[i][0];
      if (!el || !el.isConnected) continue;
      var at = seen.indexOf(el);
      if (at >= 0) { items[at].srcs.push({ o: o, flag: SRC[s][2] }); continue; }
      seen.push(el);
      items.push({ el: el, srcs: [{ o: o, flag: SRC[s][2] }] });
      var sn = snippet(el);
      out.push({ s: SRC[s][0], d: describe(el), t: sn, g: sn ? 0 : (el.querySelector('img') ? 1 : 0), k: /[#.]/.test(sig(el)) ? keyOf(el) : '' });
    }
  }
  function undo1(it) {
    var el = it.el, done = 0, s2, o, a, k;
    for (s2 = 0; s2 < it.srcs.length; s2++) {
      o = it.srcs[s2].o; a = null;
      for (k = 0; k < o.saved.length; k++) {
        if (o.saved[k][0] === el) { a = o.saved[k]; o.saved.splice(k, 1); break; }
      }
      if (!a) continue;
      try {
        // v0.36.434: yang disembunyikan lembar gaya CSS hanya kalah oleh inline !important; revert mengembalikan tampilan asli situs
        if (it.srcs[s2].flag === '__dumulCss') {
          if (a[2] === 'important' && a[1]) el.style.setProperty('display', a[1], 'important');
          else el.style.setProperty('display', 'revert', 'important');
        } else {
          el.style.removeProperty('display');
          if (a[1]) el.style.setProperty('display', a[1], a[2]);
        }
        // v0.36.635: flag pulih untuk SEMUA skrip, bukan hanya pemiliknya
        el.__dumulCss = 2; el.__dumulSw = 2; el.__dumulCol = 2; el.__dumulFb = 2; el.__dumulHid = 2;
        // v0.36.635: kotak PUSH di dalam iframe ikut dipulihkan, bukan hanya iframe-nya
        try {
          var frs = el.tagName === 'IFRAME' ? [el] : el.querySelectorAll('iframe');
          for (var fi = 0; fi < frs.length; fi++) if (frs[fi].contentWindow) frs[fi].contentWindow.postMessage({ __dumulAdRestore: 1 }, '*');
        } catch (e) {}
        if (a[3]) { if (o.nl > 0) o.nl--; } else if (o.n > 0) o.n--;
        var ks = ['wraps', 'lbox', 'pbox', 'fbox', 'rbox', 'gbox']; // v0.36.638: owl gaze/promo ikut dibersihkan
        for (k = 0; k < ks.length; k++) {
          if (o[ks[k]]) o[ks[k]] = o[ks[k]].filter(function (x) { return x !== el; });
        }
        if (o.owl) { // v0.36.638: properti owl elemen ini kembali, jangan dipasang lagi owlWatch
          for (k = o.owl.length - 1; k >= 0; k--) {
            if (o.owl[k][0] !== el) continue;
            el.style.removeProperty(o.owl[k][1]);
            if (o.owl[k][2]) el.style.setProperty(o.owl[k][1], o.owl[k][2], o.owl[k][3]);
            o.owl.splice(k, 1);
          }
          try { if (el.__dumulOwlMo) el.__dumulOwlMo.disconnect(); el.__dumulOwlObs = 0; } catch (e) {}
        }
        if (o.seen && o.seen.delete) o.seen.delete(el);
        done = 1;
      } catch (e) {}
    }
    return done;
  }
  window.__dumulHiddenRestore = function (i) {
    var it = items[i], n = 0, p, j;
    if (!it) return 0;
    for (p = it.el; p; p = p.parentElement) {
      for (j = 0; j < items.length; j++) if (items[j].el === p) n += undo1(items[j]);
    }
    return n;
  };
  return JSON.stringify(out);
})()
"""

    /** v0.36.432: urungkan semua skrip penyembunyi sekaligus (sama dengan "Urungkan semua" Sapuan, plus runtuh slot dan kotak FB); skrip berhenti sampai dimuat ulang. */
    internal const val HIDDEN_UNDO_ALL_JS = "(function(){var n=0;try{if(window.__dumulSweepUndo)n+=window.__dumulSweepUndo()}catch(e){}" +
            "try{if(window.__dumulCollapseUndo)n+=window.__dumulCollapseUndo()}catch(e){}" +
            "try{if(window.__dumulFbBoxUndo)n+=window.__dumulFbBoxUndo()}catch(e){}" +
            "try{if(window.__dumulCssUndo)n+=window.__dumulCssUndo()}catch(e){}" +
            "try{if(window.__dumulPushUndo)n+=window.__dumulPushUndo()}catch(e){}return n})()"

    /**
     * v0.36.578 (M5): panggil semua penambah jatah pindai yang terdaftar ([COSMETIC_JS], [SWEEP_JS],
     * collapse, FB box) saat rute SPA berganti. Skrip yang belum terpasang tidak terdaftar, jadi ini
     * no-op; yang sudah di-Undo (off) menolak sendiri. Satu penambah yang melempar tidak menghentikan sisanya.
     */
    internal const val SPA_CAP_RESET_JS =
        "(function(){var r=window.__dumulCapReset||[];for(var i=0;i<r.length;i++){try{r[i]()}catch(e){}}return r.length})()"
}
