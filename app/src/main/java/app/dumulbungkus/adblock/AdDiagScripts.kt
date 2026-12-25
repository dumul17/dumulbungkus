package app.dumulbungkus.adblock

/**
 * v0.36.552: skrip JS Diagnosa (pencatat jaringan [DIAGNET_JS] + laporan [DIAG_JS]) dipindah verbatim dari
 * `AdScripts` (diet AdScripts batch 1). Isi string identik byte-per-byte; nol perubahan perilaku/urutan suntik.
 */
internal object AdDiagScripts {
    internal const val DIAGNET_JS = """
(function () {
  try {
    if (window.__dumulDiagNet) return;
    window.__dumulDiagNet = 1;
    var seen = {}, n = 0;
    var abs = function (u) { try { return new URL(String(u), location.href).href; } catch (e) { return String(u); } };
    var log = function (k, u, extra) {
      try {
        var s = (u && u.url) ? u.url : u;
        var a = abs(s);
        var key = k + '|' + a;
        if (seen[key] || n > 300) return;
        seen[key] = 1;
        n++;
        console.debug('__dumul|' + k + (window.top === window ? '' : ' (frame)') + '|' + a.slice(0, 300) + (extra ? '|' + extra : ''));
      } catch (e) {}
    };
    var peek = function (k, u) {
      try {
        var s = abs(u);
        if (s.indexOf('blob:') === 0 || s.indexOf('data:') === 0) {
          fetch(s).then(function (r) { return r.text(); }).then(function (t) {
            log(k + ' isi', s.slice(0, 40), t.replace(/\s+/g, ' ').slice(0, 300));
          }).catch(function () {});
        }
      } catch (e) {}
    };
    ['Worker', 'SharedWorker'].forEach(function (nm) {
      var O = window[nm];
      if (typeof O !== 'function') return;
      var W = function (u, o) { log(nm, u); peek(nm, u); return new O(u, o); };
      W.prototype = O.prototype;
      window[nm] = W;
    });
    try {
      var sw = navigator.serviceWorker, oR = sw && sw.register;
      if (oR) sw.register = function (u) { log('SW.register', u); return oR.apply(this, arguments); };
    } catch (e) {}
    try {
      var oB = navigator.sendBeacon;
      if (oB) navigator.sendBeacon = function (u) { log('beacon', u); return oB.apply(this, arguments); };
    } catch (e) {}
    try {
      var oO = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function (m, u) { log('XHR ' + m, u); return oO.apply(this, arguments); };
    } catch (e) {}
    try {
      var oF = window.fetch;
      if (oF) window.fetch = function (i) { log('fetch', i); return oF.apply(this, arguments); };
    } catch (e) {}
    ['WebSocket', 'EventSource'].forEach(function (nm) {
      var O = window[nm];
      if (typeof O !== 'function') return;
      var W = function (u, p) { log(nm, u); return p === undefined ? new O(u) : new O(u, p); };
      W.prototype = O.prototype;
      window[nm] = W;
    });
    var hook = function (C, prop) {
      try {
        var P = window[C] && window[C].prototype;
        var d = P && Object.getOwnPropertyDescriptor(P, prop);
        if (!d || !d.set) return;
        Object.defineProperty(P, prop, {
          configurable: true, enumerable: d.enumerable, get: d.get,
          set: function (v) { log(C + '.' + prop, v); return d.set.call(this, v); }
        });
      } catch (e) {}
    };
    log('doc', location.href);
    try {
      var scan = function (el) {
        try {
          if (!el || el.nodeType !== 1) return;
          var list = [el];
          if (el.querySelectorAll) list = list.concat(Array.prototype.slice.call(el.querySelectorAll('a[href],img[src],iframe[src],script[src],link[href],[ping],source[src],video[src]'), 0, 60));
          list.forEach(function (x) {
            var t = String(x.tagName).toLowerCase();
            var u = x.getAttribute && (x.getAttribute('href') || x.getAttribute('src') || x.getAttribute('ping'));
            if (!u) return;
            var h = '';
            try { h = new URL(u, location.href).host; } catch (e) {}
            if (t === 'a' && h === location.host) return;
            log('node <' + t + '>', u, String(x.className || '').slice(0, 60) + (x.hasAttribute && x.hasAttribute('ping') ? ' ping' : ''));
          });
        } catch (e) {}
      };
      new MutationObserver(function (ms) {
        ms.forEach(function (m) { Array.prototype.forEach.call(m.addedNodes, scan); });
      }).observe(document, { childList: true, subtree: true });
    } catch (e) {}
    hook('HTMLImageElement', 'src'); hook('HTMLScriptElement', 'src'); hook('HTMLIFrameElement', 'src');
    hook('HTMLLinkElement', 'href'); hook('HTMLEmbedElement', 'src'); hook('HTMLObjectElement', 'data');
    try {
      var oS = Element.prototype.setAttribute;
      Element.prototype.setAttribute = function (a, v) {
        try {
          var l = String(a).toLowerCase();
          if (l === 'src' || l === 'href' || l === 'data' || l === 'ping') log('<' + String(this.tagName).toLowerCase() + '>.' + l, v);
        } catch (e) {}
        return oS.apply(this, arguments);
      };
    } catch (e) {}
  } catch (e) {}
})();
"""

    internal const val DIAG_JS = """
(function () {
  var out = [], budget = 20000, shadows = 0, frames = [], floats = [], typing = [], imgs = [], links = [];
  var SLD = ['ac','co','com','edu','go','gov','ne','net','or','org','sch'];
  var SLD_ID = ['biz','desa','mil','my','ponpes','web'];
  function site(h) { var p = (h || '').toLowerCase().split('.'), n = p.length; return n > 2 ? p.slice(p[n - 1].length === 2 && (SLD.indexOf(p[n - 2]) >= 0 || (p[n - 1] === 'id' && SLD_ID.indexOf(p[n - 2]) >= 0)) ? -3 : -2).join('.') : (h || ''); }
  function shown(e) { var p = cs(e); return p && p.display !== 'none' && p.visibility !== 'hidden' && e.getClientRects().length > 0; }
  function cs(e) { try { return getComputedStyle(e); } catch (x) { return null; } }
  function rect(e) {
    var r = e.getBoundingClientRect();
    return Math.round(r.left) + ',' + Math.round(r.top) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height);
  }
  function desc(e) {
    var c = typeof e.className === 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
    return e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + c;
  }
  function floatAnc(e) {
    for (var n = e; n && n.nodeType === 1; n = n.parentNode || n.host) {
      var p = cs(n);
      if (p && (p.position === 'fixed' || p.position === 'sticky' || p.position === 'absolute')) return n;
    }
    return null;
  }
  function path(e) {
    var a = [];
    for (var n = e, i = 0; n && n.nodeType && i < 5; n = n.parentNode || n.host, i++) if (n.nodeType === 1) a.push(desc(n));
    return a.join(' < ');
  }
  function walk(root) {
    var w = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode()) && budget-- > 0) {
      if (n.nodeType === 3) {
        var s = n.nodeValue.replace(/[\s\u00a0]+/g, ' ');
        if (s.length < 120 && /typing|join me|alone today/i.test(s) && typing.length < 6) {
          var p = n.parentNode, f = p && floatAnc(p);
          typing.push('"' + s.trim().slice(0, 40) + '" [' + path(p) + ']' + (n.getRootNode() !== document ? ' (shadow)' : '') +
            (f ? ' float=' + desc(f) + ' ' + cs(f).position + ' ' + rect(f) : ' tanpa-float') +
            ' tampil=' + (p.getClientRects().length > 0));
        }
        continue;
      }
      if (n.shadowRoot) { shadows++; walk(n.shadowRoot); }
      if (n.tagName === 'IFRAME' && frames.length < 12) {
        var ok = 'lintas-situs';
        try { if (n.contentDocument) ok = 'satu-situs' + (n.contentWindow.__dumulAdPush ? ' +pemburu' : ''); } catch (x) {}
        var fa = floatAnc(n);
        var isi = '';
        try {
          var cd = n.contentDocument;
          if (cd && cd.body) isi = ' isi=[\"' + (cd.body.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 40) + '\" a=' + cd.querySelectorAll('a').length + ' img=' + cd.querySelectorAll('img').length + ' video=' + cd.querySelectorAll('video').length + ' canvas=' + cd.querySelectorAll('canvas').length + ']';
        } catch (x) {}
        frames.push((n.getAttribute('src') || (n.hasAttribute('srcdoc') ? 'srcdoc' : 'about:blank')).split('#')[0].split('?')[0].slice(0, 90) + ' ' + rect(n) + ' ' + ok +
          isi + (fa ? ' float=' + desc(fa) + ' ' + cs(fa).position : '') + (n.__dumulHid || (fa && fa.__dumulHid) ? ' DISEMBUNYIKAN' : ''));
      }
      if (n.tagName === 'IMG' && imgs.length < 8) {
        var ri = n.getBoundingClientRect();
        if (ri.width >= 200 && ri.height >= 100 && shown(n)) {
          var ai = n.closest ? n.closest('a[href]') : null;
          imgs.push((n.currentSrc || n.src || '').slice(0, 100) + ' ' + rect(n) + (ai ? ' -> ' + ai.href.slice(0, 70) : ''));
        }
      }
      if (n.tagName === 'A' && links.length < 8 && n.href) {
        var rl = n.getBoundingClientRect(), hh = '';
        try { hh = new URL(n.href).hostname; } catch (x) {}
        if (rl.width >= 150 && rl.height >= 80 && (n.innerText || '').trim().length < 5 && hh && site(hh) !== site(location.hostname) && shown(n)) {
          links.push(rect(n) + ' ' + n.href.slice(0, 90) + ' target=' + n.target + ' rel=' + n.rel);
        }
      }
      var p2 = cs(n);
      if (p2 && (p2.position === 'fixed' || p2.position === 'sticky') && p2.display !== 'none' && floats.length < 12) {
        var r = n.getBoundingClientRect();
        if (r.width > 60 && r.height > 30) floats.push(desc(n) + ' ' + p2.position + ' z' + p2.zIndex + ' ' + rect(n) + (n.shadowRoot ? ' [shadow]' : '') +
          (n.__dumulFw !== undefined ? ' melayang=' + (n.__dumulFw || 'lolos') : '') +
          ' transform=' + p2.transform +
          (n.style && n.style.getPropertyValue('transform') ? ' inline-transform=' + n.style.getPropertyValue('transform') : '') +
          ' "' + (n.innerText || '').replace(/\s+/g, ' ').slice(0, 30) + '"');
      }
    }
  }
  // v0.36.341: keadaan spanduk FB apa adanya, buat membedakan noteBanner tidak mencatat, h salah ukur,
  // elemen spanduk terlepas dari DOM, dan bar yang dilewati gerbang transform di settle().
  function fbApp() {
    try {
      var s = window.__dumulFbApp, a = ['viewport=' + window.innerWidth + 'x' + window.innerHeight];
      if (!s) { a.push('__dumulFbApp=(tidak terpasang)'); return a; }
      a.push('__dumulFbApp disembunyikan=' + s.n + ' log=' + JSON.stringify(s.log || []));
      var saved = s.saved || [], sd = [];
      for (var i = 0; i < saved.length && i < 6; i++) sd.push(desc(saved[i][0]) + ' terhubung=' + !!saved[i][0].isConnected);
      a.push('saved=' + saved.length + (sd.length ? ' [' + sd.join(', ') + ']' : ''));
      var b = s.banner;
      if (!b) a.push('banner=null (noteBanner tidak mencatat spanduk)');
      else {
        var bc = b.el ? cs(b.el) : null;
        a.push('banner h=' + (typeof b.h === 'number' ? Math.round(b.h * 10) / 10 : b.h) +
          ' el=' + (b.el ? desc(b.el) : '?') + ' terhubung=' + !!(b.el && b.el.isConnected) +
          ' rect=' + (b.el ? rect(b.el) : '?') + ' display=' + (bc ? bc.display : '?') +
          ' transform=' + (bc ? bc.transform : '?'));
      }
      var mv = s.moved || [];
      a.push('moved=' + mv.length + ' settle=' + (s.dbg || '-'));
      for (var j = 0; j < mv.length; j++) {
        var m = mv[j], mc = m.el ? cs(m.el) : null;
        a.push(' moved[' + j + '] dy=' + m.dy + ' el=' + (m.el ? desc(m.el) : '?') +
          ' terhubung=' + !!(m.el && m.el.isConnected) + ' rect=' + (m.el ? rect(m.el) : '?') +
          ' transform=' + (mc ? mc.transform : '?') +
          ' inline=' + ((m.el && m.el.style.getPropertyValue('transform')) || '(kosong)') +
          ' asal=' + (m.val || '(kosong)'));
      }
      // v0.36.345: bar "Bergabung grup" yang disembunyikan settle(), buat membuktikan di HP bar hilang karena
      // disembunyikan (bukan kegeser/dibuang Facebook) dan teksnya masih ajakan gabung
      var bh = s.barHidden || [];
      a.push('barGabungTersembunyi=' + bh.length);
      for (var k = 0; k < bh.length; k++) {
        var bc2 = bh[k] ? cs(bh[k]) : null;
        a.push(' barGabung[' + k + '] el=' + (bh[k] ? desc(bh[k]) : '?') +
          ' terhubung=' + !!(bh[k] && bh[k].isConnected) +
          ' display=' + (bc2 ? bc2.display : '?') +
          ' "' + ((bh[k] && bh[k].textContent) || '').replace(/\s+/g, ' ').trim().slice(0, 30) + '"');
      }
      return a;
    } catch (e) { return ['__dumulFbApp=(gagal dibaca: ' + e + ')']; }
  }
  // v0.36.416: kenapa label "Advertisement" tidak diruntuhkan COLLAPSE_JS: keadaan sesi, tiap label teks beserta rantai kotaknya,
  // dan label buatan CSS (::before/::after) yang tidak punya simpul teks untuk dipindai.
  var LABRE = /^(ad|ads|advertisement|advertisements|sponsored|sponsor|promoted|iklan|promosi|adchoices|ad choices)${'$'}/i;
  function collapseDiag() {
    var a = [];
    try {
      var c = window.__dumulCollapse;
      if (!c) a.push('__dumulCollapse=(tidak terpasang: situs diizinkan/dikecualikan, saklar CSS mati, atau skrip belum jalan)');
      else {
        a.push('__dumulCollapse runs=' + c.runs + ' off=' + c.off + ' disembunyikan=' + c.n + ' wraps=' + (c.wraps || []).length + ' lbox=' + (c.lbox || []).length + ' pbox=' + (c.pbox || []).length + ' fbox=' + (c.fbox || []).length + (c.lab ? ' lab[n=' + c.lab.n + ' seen=' + c.lab.seen + ' cand=' + c.lab.cand + ' skip=' + c.lab.skip + ' cap=' + c.lab.cap + ']' : '') + (c.scr ? ' scr[n=' + c.scr.n + ' seen=' + c.scr.seen + ' cand=' + c.scr.cand + ' skip=' + c.scr.skip + (c.scr.why ? ' why=' + c.scr.why : '') + ']' : '') + ' log=' + JSON.stringify((c.log || []).slice(0, 12)));
        // v0.36.547: sebab tolak banner fixed + isi iframe about:blank ukuran baku (host+path saja)
        if (c.ban && c.ban.length) a.push('banner tolak: ' + c.ban.join(' | '));
        if (c.frm && c.frm.length) a.push('iframe blank tolak: ' + c.frm.join(' | '));
        // v0.36.548
        if (window.__dumulBlankWhy) { a.push('kotak di 1/3 atas layar (dalam -> luar):'); window.__dumulBlankWhy().forEach(function (l) { a.push('  ' + l); }); }
      }
      var tw = document.createTreeWalker(document.body, 4, null), tn, k = 0, seen = 0;
      while ((tn = tw.nextNode()) && k < 8000 && seen < 8) {
        k++;
        var v = (tn.nodeValue || '').trim();
        if (!v || v.length > 24 || !LABRE.test(v)) continue;
        var he = tn.parentElement;
        if (!he) continue;
        seen++;
        a.push('label "' + v + '" di ' + desc(he) + ' ' + rect(he) + ' tampil=' + shown(he));
        a.push('  sebab: ' + (window.__dumulCollapseWhy ? window.__dumulCollapseWhy(he) : '(tanpa __dumulCollapseWhy)'));
        var chain = [];
        for (var n = he, i = 0; n && n.nodeType === 1 && i < 4; n = n.parentElement, i++) {
          var p = cs(n);
          chain.push(desc(n) + ' ' + rect(n) + ' anak=' + n.children.length + ' pe=' + (p ? p.pointerEvents : '?'));
        }
        a.push('  rantai: ' + chain.join(' < '));
      }
      a.push('label bersimpul teks=' + seen);
      var all = document.getElementsByTagName('*'), ps = [], pel = [];
      for (var q = 0; q < all.length && q < 3500 && ps.length < 6; q++) {
        var el = all[q];
        for (var w2 = 0; w2 < 2; w2++) {
          var pc = '';
          try { pc = getComputedStyle(el, w2 ? '::after' : '::before').content; } catch (x) {}
          if (!pc || pc === 'none' || pc === 'normal') continue;
          var pt = /^["']/.test(pc) ? pc.slice(1, -1) : pc;
          pt = pt.trim();
          if (pt.length && pt.length <= 24 && LABRE.test(pt)) { ps.push(desc(el) + ' ' + rect(el) + ' ' + (w2 ? '::after' : '::before') + '="' + pt + '"'); pel.push(el); break; }
        }
      }
      a.push('label buatan CSS (::before/::after)=' + (ps.length ? ps.length : '(tidak ada)'));
      for (var z = 0; z < ps.length; z++) {
        a.push('  ' + ps[z]);
        if (window.__dumulPseudoWhy) a.push('    sebab: ' + window.__dumulPseudoWhy(pel[z]));
      }
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a;
  }
  // v0.36.438: keadaan sapuan otomatis ([SWEEP_JS], saklar Sapu): dulu tidak tercetak, jadi kasus lapisan yang tersapu tidak kelihatan di Diagnosa
  function sweepDiag() {
    var a = [];
    try {
      var sw = window.__dumulSweep;
      if (!sw) a.push('__dumulSweep=(tidak terpasang: saklar Sapu mati, situs diizinkan/dikecualikan, atau skrip belum jalan)');
      else a.push('__dumulSweep runs=' + sw.runs + ' off=' + sw.off + ' disembunyikan=' + sw.n + ' log=' + JSON.stringify((sw.log || []).slice(0, 12)));
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a;
  }
  // v0.36.518: dinding anti-adblock mode bayangan (kasus TSI: overlay fixed layar penuh "matikan adblock" menahan
  // masuk walau iklan aslinya sudah bersih). Hanya dibisikkan di Diagnosa, nol mutasi; promosi ke collapse menunggu
  // data lapangan bahwa syarat sempitnya tidak menangkap dinding persetujuan/login yang sah.
  function dindingDiag() {
    var a = [], done = [];
    var DINDING = /(matikan|nonaktifkan|disable|turn off|izinkan|allow|whitelist|white list)[^.!?]{0,40}(ad ?block|pemblokir iklan)|(ad ?block\w*|adblocking)[^.!?]{0,40}(menyala|nyala|terdeteksi|detected|aktif)/i;
    function txt(e) { return (e.textContent || '').replace(/[\s\u00a0\-_]+/g, ' ').trim(); }
    try {
      var tw = document.createTreeWalker(document.body, 4, null), tn, k = 0;
      while ((tn = tw.nextNode()) && k++ < 8000 && done.length < 4) {
        if (!/ad ?block|adblocking|pemblokir iklan/i.test((tn.nodeValue || '').replace(/[-_]+/g, ' '))) continue;
        var he = tn.parentElement;
        if (!he || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|TEXTAREA)$/.test(he.tagName)) continue;
        var box = he, pos = '';
        for (var j = 0; j < 10 && box && box !== document.body; j++) {
          var st = cs(box);
          if (st && st.position === 'fixed') { pos = 'fixed'; break; }
          box = box.parentElement;
        }
        if (!box || box === document.body) box = he;
        if (done.indexOf(box) >= 0) continue;
        var t = txt(box);
        if (!DINDING.test(t)) continue;
        if (!shown(box) && !box.__dumulCol) continue;
        done.push(box);
        var r = box.getBoundingClientRect();
        var act = box.querySelectorAll('a[href],button,[role=button]').length + (box.closest('a[href],button') ? 1 : 0);
        var med = box.querySelectorAll('img,picture,video,audio,iframe,object,embed,canvas,svg,form,input,select,textarea').length;
        var art = !!(box.closest && box.closest('article'));
        var besar = r.width >= innerWidth * 0.5 && r.height >= innerHeight * 0.3;
        var bst = cs(box);
        a.push('calon=' + (pos === 'fixed' && besar && act > 0 && t.length <= 800 ? 'ya' : 'tidak') +
          ' huruf=' + t.length + ' aksi=' + act + ' media=' + med + ' posisi=' + (pos || 'biasa') +
          ' artikel=' + (art ? 'ya' : 'tidak') + ' z=' + (bst ? bst.zIndex : '?') + ' ' + rect(box) + ' "' + t.slice(0, 60) + '"');
        a.push('  kotak: ' + path(box));
      }
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a.length ? a : ['(tidak ada)'];
  }
  // v0.36.512-513: promo rumah mode bayangan; v0.36.514 dipromosikan ke COLLAPSE_JS dengan syarat sempit yang sama seperti
  // calon=ya di sini (sticky/fixed + pendek + aksi + bukan artikel + tanpa media). Fungsi ini tetap hanya membaca.
  function promoDiag() {
    var a = [], done = [];
    var PROMO = /(sedikit|minim|tanpa|bebas)\s+iklan|iklan\s+(yang\s+)?(lebih\s+)?sedikit|(fewer|less|without|no)\s+ads\b|\bad[- ]free\b/i;
    function txt(e) { return (e.textContent || '').replace(/[\s\u00a0]+/g, ' ').trim(); }
    try {
      var tw = document.createTreeWalker(document.body, 4, null), tn, k = 0;
      while ((tn = tw.nextNode()) && k++ < 8000 && done.length < 4) { // v0.36.513: batas per calon, bukan per baris cetak
        if (!/iklan|\bads?\b|ad-free/i.test(tn.nodeValue || '')) continue;
        var he = tn.parentElement, t = '';
        for (var i = 0; he && i < 3; he = he.parentElement, i++) {
          t = txt(he);
          if (t.length > 160 || PROMO.test(t)) break;
        }
        if (!he || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|TEXTAREA)$/.test(he.tagName) || !PROMO.test(t)) continue;
        var hid = false;
        for (var hp = he; hp; hp = hp.parentElement) if (hp.__dumulCol) { hid = true; break; }
        if (!shown(he) && !hid) continue;
        var box = he, pos = '';
        for (var j = 0; j < 8; j++) {
          var st = cs(box);
          if (st && (st.position === 'fixed' || st.position === 'sticky')) { pos = st.position; break; }
          var up = box.parentElement;
          if (!up || up === document.body || txt(up).length > 240) break;
          box = up;
        }
        // v0.36.513: kotak di tingkat terakhir belum sempat dicek posisinya oleh perulangan di atas
        var last = pos ? null : cs(box);
        if (last && (last.position === 'fixed' || last.position === 'sticky')) pos = last.position;
        if (done.indexOf(box) >= 0) continue;
        done.push(box);
        var len = txt(box).length, act = box.querySelectorAll('a[href],button,[role=button]').length + (box.closest('a[href],button') ? 1 : 0);
        var med = box.querySelectorAll('img,picture,video,audio,iframe,object,embed,canvas,svg,form,input,select,textarea').length;
        var art = !!(box.closest && box.closest('article'));
        a.push('calon=' + (len <= 240 && act > 0 && (pos === 'sticky' || pos === 'fixed') && !art && med === 0 ? 'ya' : 'tidak') +
          ' huruf=' + len + ' aksi=' + act + ' media=' + med + ' posisi=' + (pos || 'biasa') +
          ' artikel=' + (art ? 'ya' : 'tidak') + ' disembunyikan=' + (box.__dumulCol ? 'ya' : 'tidak') + ' ' + rect(box) + ' "' + t.slice(0, 60) + '"');
        a.push('  kotak: ' + path(box));
      }
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a.length ? a : ['(tidak ada)'];
  }

  // v0.36.549: rekaman ruang kosong atas dari COLLAPSE_JS (2/6/12 dtk, koordinat dokumen); v0.36.551 owl gaze
  // bertindak di rekaman kedua dst., Diagnosa menampilkan semua rekaman sampai 8 + baris owl-gaze-menyerah.
  function gapDiag() {
    try {
      var c = window.__dumulCollapse;
      if (c && c.gap && c.gap.length) return c.gap.slice(0, 8).concat(c.owlGive || []); // semua rekaman (Sindo bertindak di rekaman ke-4) + menyerah owlWatch
      return ['(belum terekam: tunggu >2 dtk sesudah halaman dimuat, atau collapse tidak terpasang)'];
    } catch (e) { return ['(gagal dibaca: ' + e + ')']; }
  }

  // v0.36.557: morfem kelas/id mode bayangan (bedah general_hide ABPindo: iklan/ads/advert + posisi/slot).
  // Token harus terpecah habis (periklanan/header/download tidak kena), banner polos dan carousel/hero
  // berkelas banner dicatat sebagai lawan, artikel/teks panjang/formulir/media banyak = risiko generichide
  // (peta salah tangkap pengecualian ABPindo). Hanya membaca, nol mutasi; promosi menunggu data mode tes.
  function morfemDiag() {
    var a = [], done = [], pindai = 0, cocok = 0, tampil = 0, runtuh = 0, lawan = 0, nol = 0, nKuat = 0, nLemah = 0, penuh = false;
    var INTI = { iklan: 1, ads: 1, advert: 1, advertisement: 1, adsense: 1, adchoices: 1 };
    var POS = { atas: 1, bawah: 1, tengah: 1, kanan: 1, kiri: 1, samping: 1, header: 1, footer: 1, sidebar: 1, sticky: 1, float: 1, floating: 1, paralax: 1, parallax: 1, skin: 1, top: 1, bottom: 1, left: 1, right: 1, center: 1, middle: 1, side: 1, anchor: 1 };
    var SLOT = { slot: 1, box: 1, unit: 1, zone: 1, container: 1, wrap: 1, wrapper: 1, frame: 1, space: 1, area: 1, block: 1, billboard: 1, megabillboard: 1, leaderboard: 1, skyscraper: 1, gpt: 1 };
    var LAWAN = { hero: 1, carousel: 1, slider: 1, slideshow: 1, galeri: 1, gallery: 1 };
    function token(x) {
      return String(x || '').replace(/([a-z])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2')
        .toLowerCase().split(/[^a-z]+/).filter(function (t) { return t; });
    }
    try {
      var all = document.getElementsByTagName('*');
      for (var q = 0; q < all.length && q < 20000; q++) {
        var el = all[q];
        pindai++;
        if (/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|TEXTAREA|HTML|BODY|HEAD)$/.test(el.tagName)) continue;
        var nama = (typeof el.className === 'string' ? el.className : '') + ' ' + (el.id || '');
        var aria = '';
        try { aria = el.getAttribute('aria-label') || ''; } catch (x) {}
        var inti = [], pos = [], slot = [], lwn = [], banner = false, ad = false, tmpl = '';
        token(nama).forEach(function (t) {
          if (INTI[t]) inti.push(t);
          else if (t === 'ad') ad = true;
          else if (t === 'banner') banner = true;
          else if (POS[t]) pos.push(t);
          else if (SLOT[t]) slot.push(t);
          else if (LAWAN[t]) lwn.push(t);
          else if (t === 'idmuvi' || t === 'gmr' || t === 'ktz') tmpl = t;
        });
        if (/^(iklan|advertisement|ads?)$/i.test(aria.trim())) inti.push('aria:' + aria.trim().toLowerCase());
        var ukuran = /\d{2,4}x\d{2,4}/.test(nama);
        var kuat = inti.length > 0 || (ad && (pos.length || slot.length || banner)) || (banner && (pos.length || slot.length));
        if (!kuat && !banner && !ad && !tmpl) continue;
        // jatah kuat dan lemah dipisah: banner polos/template tidak boleh menghabiskan tempat calon iklan
        if (kuat ? nKuat >= 12 : nLemah >= 4) { penuh = true; continue; }
        var dup = false;
        for (var up = el.parentElement; up; up = up.parentElement) if (done.indexOf(up) >= 0) { dup = true; break; }
        if (dup) continue;
        cocok++;
        if (kuat) nKuat++; else nLemah++;
        var r = el.getBoundingClientRect();
        var hid = !!el.__dumulCol;
        for (var hp = el.parentElement; hp; hp = hp.parentElement) if (hp.__dumulCol) { hid = true; break; }
        var st = cs(el);
        var sembunyi = hid || (st && st.display === 'none');
        var kempes = !sembunyi && (r.width === 0 || r.height === 0);
        var tlen = (el.textContent || '').replace(/\s+/g, ' ').trim().length;
        var med = el.querySelectorAll ? el.querySelectorAll('img,picture,video,iframe,object,embed,canvas').length : 0;
        var frm = el.querySelectorAll ? el.querySelectorAll('form,input,select,textarea').length : 0;
        var art = !!(el.closest && el.closest('article'));
        var bentuk = r.width >= 200 && r.height >= 50;
        var risiko = [];
        if (lwn.length) risiko.push('lawan:' + lwn.join('+'));
        if (banner && !inti.length && !pos.length && !slot.length) risiko.push('banner-polos');
        if (ad && !inti.length && !pos.length && !slot.length && !banner) risiko.push('ad-polos');
        if (tmpl) risiko.push('template:' + tmpl);
        if (art) risiko.push('artikel');
        if (tlen > 400) risiko.push('teks-panjang');
        if (frm > 0) risiko.push('formulir');
        if (med > 3) risiko.push('media-banyak');
        var calon = kuat && !risiko.length && (pos.length || slot.length || ukuran || bentuk) ? 'ya' : 'tidak';
        if (sembunyi) runtuh++; else if (kempes) nol++; else if (calon === 'ya') tampil++; else lawan++;
        // hanya calon=ya berukuran yang menelan anaknya: pembungkus tema/halaman/jangkar 0px tidak boleh menutupi iklan di dalam
        if (calon === 'ya' && !kempes) done.push(el);
        a.push('calon=' + calon + ' status=' + (sembunyi ? 'sudah-runtuh' : kempes ? 'ukuran-nol' : 'tampil') +
          ' morfem=' + (inti.concat(ad ? ['ad'] : [], banner ? ['banner'] : []).join('+') || '-') +
          (pos.length ? ' posisi=' + pos.join('+') : '') + (slot.length ? ' slot=' + slot.join('+') : '') +
          (ukuran ? ' ukuran-nama=ya' : '') + ' bentuk=' + (bentuk ? 'slot' : 'biasa') +
          ' teks=' + tlen + ' media=' + med + ' formulir=' + frm + ' artikel=' + (art ? 'ya' : 'tidak') +
          (risiko.length ? ' risiko=' + risiko.join(',') : '') + ' ' + rect(el) + ' ' + desc(el));
      }
      a.unshift('pindai=' + pindai + ' cocok=' + cocok + ' calon-tampil=' + tampil + ' sudah-runtuh=' + runtuh +
        ' lawan/lemah=' + lawan + ' ukuran-nol=' + nol + (penuh || all.length > 20000 ? ' TERPOTONG' : '') + ' (would-hit general_hide; risiko=generichide salah tangkap)');
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a.length > 1 ? a : a.concat(['(tidak ada)']);
  }

  // v0.36.559: kunci gulir mode bayangan (bedah :style ABPindo: body/html overflow:auto + position:unset
  // berulang +-10 situs = sidik dinding/age-gate yang mengunci halaman). Diagnosa mencatat kunci
  // html/body (overflow hidden/clip, body fixed; tinggi se-layar hanya dicatat) + overlay tampil yang jadi
  // bukti (dinding adblock/age-gate/paywall/popup iklan menutup tengah layar); modal sah, menu,
  // login, cookie, header fixed/sticky/absolute, dan popup kecil bawah dicatat sebagai lawan.
  // Overlay sembunyi (runtuh/wrap runtuh/CSS display:none/ukuran-nol) dicatat statusnya, bukan bukti.
  // Hanya membaca, nol mutasi; promosi netralisasi menunggu data mode tes + lawan bersih.
  function gulirDiag() {
    var a = [], catat = [], pindai = 0, penuh = false, nBukti = 0, nLain = 0;
    var BUKTI = /(matikan|nonaktifkan|disable|turn off|izinkan|allow|whitelist|white list)[^.!?]{0,40}(ad ?block|pemblokir iklan)|(ad ?block\w*|adblocking)[^.!?]{0,40}(menyala|nyala|terdeteksi|detected|aktif)|verifikasi (usia|umur)|konfirmasi (usia|umur)|berusia (di atas )?(18|21)|18\s*\+|age (gate|verification|confirm)|paywall|berlangganan|subscribe to (read|continue)|langganan untuk (membaca|melanjutkan)/i;
    var NAMA = { modal: 1, overlay: 1, popup: 1, pop: 1, gate: 1, wall: 1, paywall: 1, consent: 1, cookie: 1, age: 1, login: 1, menu: 1, drawer: 1, dialog: 1, lightbox: 1, backdrop: 1, dinding: 1 };
    function token(x) {
      return String(x || '').replace(/([a-z])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2')
        .toLowerCase().split(/[^a-z]+/).filter(function (t) { return t; });
    }
    function sebaris(el, prop) {
      var s = '';
      try { s = el.getAttribute('style') || ''; } catch (x) {}
      var m = new RegExp('(?:^|;)\\s*' + prop + '\\s*:\\s*([^;!]+)', 'i').exec(s);
      return m ? m[1].trim().toLowerCase() : '';
    }
    function kunciEl(el) {
      var st = cs(el);
      if (!st) return null;
      return { ov: st.overflowY || st.overflow || '', pos: st.position || '', h: st.height || '',
        inlOv: sebaris(el, 'overflow') || sebaris(el, 'overflow-y'), inlPos: sebaris(el, 'position'),
        inlH: sebaris(el, 'height') || sebaris(el, 'max-height') };
    }
    try {
      var de = document.documentElement, bd = document.body;
      var kh = kunciEl(de), kb = bd ? kunciEl(bd) : null;
      var vh = innerHeight || 0, vw = innerWidth || 0;
      var scrollH = Math.max(de ? de.scrollHeight : 0, bd ? bd.scrollHeight : 0);
      var ovKunci = function (k) { return k && (k.ov === 'hidden' || k.ov === 'clip'); };
      var bodyFixed = !!(kb && kb.pos === 'fixed');
      var tinggiKunci = !!(kb && (/^(100%|100vh|100dvh)$/.test(kb.inlH) || (vh > 0 && parseFloat(kb.h) > 0 && parseFloat(kb.h) <= vh + 2)) && scrollH > vh * 1.2);
      var terkunci = !!(ovKunci(kh) || ovKunci(kb) || bodyFixed);
      var bukti = 0, lawan = 0, sembunyiN = 0;
      var all = document.getElementsByTagName('*');
      for (var q = 0; q < all.length && q < 20000; q++) {
        var el = all[q];
        pindai++;
        if (/^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|TEXTAREA|HTML|BODY|HEAD)$/.test(el.tagName)) continue;
        var nama = (typeof el.className === 'string' ? el.className : '') + ' ' + (el.id || '');
        var bernama = token(nama).some(function (t) { return NAMA[t]; });
        var role = '';
        try { role = (el.getAttribute('role') || '').toLowerCase(); } catch (x) {}
        var inlFixed = sebaris(el, 'position') === 'fixed';
        var dikenal = bernama || role === 'dialog' || role === 'alertdialog' || role === 'banner' || role === 'navigation' || /^(HEADER|NAV)$/.test(el.tagName) || inlFixed;
        var r = el.getBoundingClientRect();
        var besar = r.width >= vw * 0.5 && r.height >= vh * 0.3;
        // saring sebelum computed style: yang tidak dikenal dan tidak besar tidak akan dicatat,
        // jadi halaman besar tidak membayar getComputedStyle untuk semua elemen
        if (!dikenal && !besar) continue;
        var st = cs(el);
        if (!st) continue;
        // dinding berkelas acak dengan fixed dari stylesheet tetap terbaca
        if (!dikenal && !(st.position === 'fixed' && besar)) continue;
        var dup = false;
        for (var up = el.parentElement; up; up = up.parentElement) if (catat.indexOf(up) >= 0) { dup = true; break; }
        if (dup) continue;
        var hid = !!el.__dumulCol;
        for (var hp = el.parentElement; hp; hp = hp.parentElement) if (hp.__dumulCol) { hid = true; break; }
        var cssNone = st.display === 'none' || st.visibility === 'hidden' || st.opacity === '0';
        // opacity tidak diwariskan ke computed style anak: cek leluhur (modal tersimpan)
        for (var op = el.parentElement; op && !cssNone; op = op.parentElement) { var ps = cs(op); if (ps && ps.opacity === '0') cssNone = true; }
        var nol = !hid && !cssNone && (r.width === 0 || r.height === 0);
        var tampil = !hid && !cssNone && !nol;
        var tengah = r.left <= vw / 2 && r.right >= vw / 2 && r.top <= vh / 2 && r.bottom >= vh / 2;
        var t = (el.textContent || '').replace(/\s+/g, ' ').trim();
        var frm = el.querySelectorAll ? el.querySelectorAll('form,input[type=password]').length : 0;
        var risiko = [];
        if (/^(HEADER|NAV)$/.test(el.tagName) || role === 'navigation' || role === 'banner') risiko.push('header');
        if (token(nama).indexOf('menu') >= 0 || token(nama).indexOf('drawer') >= 0) risiko.push('menu');
        if (frm > 0 || token(nama).indexOf('login') >= 0) risiko.push('login');
        if (token(nama).indexOf('cookie') >= 0 || token(nama).indexOf('consent') >= 0) risiko.push('cookie');
        if ((role === 'dialog' || role === 'alertdialog') && !BUKTI.test(t)) risiko.push('modal-sah');
        if (tampil && !besar) risiko.push('kecil');
        if (tampil && besar && !tengah) risiko.push('tidak-menutup-tengah');
        if (t.length > 800) risiko.push('teks-panjang'); // kerangka aplikasi fixed bukan dinding
        var jenis = BUKTI.test(t) ? 'bukti-dinding' : (bernama || role ? 'overlay' : inlFixed ? 'fixed-sebaris' : 'fixed');
        var calon = terkunci && tampil && besar && tengah && jenis === 'bukti-dinding' && !risiko.length ? 'ya' : 'tidak';
        // jatah dipisah: menu/header tidak boleh menghabiskan tempat dinding yang biasanya di akhir body
        var utama = tampil && jenis === 'bukti-dinding';
        if (utama ? nBukti >= 8 : nLain >= 8) { penuh = true; continue; }
        if (utama) nBukti++; else nLain++;
        if (calon === 'ya') bukti++; else if (tampil) lawan++; else sembunyiN++;
        // hanya calon=ya yang menelan anaknya: pembungkus tinggi 0 tidak boleh menutupi dinding di dalam
        if (calon === 'ya') catat.push(el);
        a.push('calon=' + calon + ' status=' + (hid ? 'sudah-runtuh' : cssNone ? 'css-none' : nol ? 'ukuran-nol' : 'tampil') +
          ' jenis=' + jenis + ' posisi=' + st.position + ' besar=' + (besar ? 'ya' : 'tidak') +
          ' tengah=' + (tengah ? 'ya' : 'tidak') + ' teks=' + t.length +
          (risiko.length ? ' lawan=' + risiko.join(',') : '') + ' ' + rect(el) + ' ' + desc(el) +
          (t ? ' "' + t.slice(0, 60) + '"' : ''));
      }
      var why = bukti > 0 ? 'kunci+overlay-bukti' : !terkunci ? 'tidak-terkunci' : lawan > 0 ? 'kunci-tanpa-bukti-overlay' : 'kunci-tanpa-overlay';
      a.unshift('kunci=' + (terkunci ? 'ya' : 'tidak') + ' calon=' + (bukti > 0 ? 'ya' : 'tidak') + ' why=' + why +
        ' html[overflowY=' + (kh ? kh.ov : '?') + ' pos=' + (kh ? kh.pos : '?') + ']' +
        ' body[overflowY=' + (kb ? kb.ov : '?') + ' pos=' + (kb ? kb.pos : '?') + ' tinggi=' + (kb ? kb.h : '?') +
        (kb && kb.inlOv ? ' sebaris-overflow=' + kb.inlOv : '') + (kb && kb.inlPos ? ' sebaris-pos=' + kb.inlPos : '') +
        (kb && kb.inlH ? ' sebaris-tinggi=' + kb.inlH : '') + ']' +
        ' tinggi-terkunci=' + (tinggiKunci ? 'ya' : 'tidak') + ' scrollH=' + scrollH + ' vh=' + vh +
        ' pindai=' + pindai + ' overlay-bukti=' + bukti + ' lawan-tampil=' + lawan + ' sembunyi=' + sembunyiN +
        (penuh || all.length > 20000 ? ' TERPOTONG' : '') + ' (would-hit :style overflow ABPindo; lawan=modal/menu/login/cookie/header sah)');
    } catch (e) { a.push('(gagal dibaca: ' + e + ')'); }
    return a.length > 1 ? a : a.concat(['(tidak ada overlay)']);
  }
  walk(document.documentElement);
  var patched = false;
  try { patched = !/native code/.test(Function.prototype.toString.call(Element.prototype.attachShadow)); } catch (x) {}
  var ch = window.__dumulChal;
  out.push('pemburu=' + (window.__dumulAdPush ? 'ya' : 'TIDAK') + ' attachShadowDibungkus=' + patched + ' tantangan=' + (ch ? (ch.on ? 'lepas(' + ch.why + ')' : 'siaga') : 'tidak-terpasang') + ' allow=' + JSON.stringify(window.__dumulAdAllow || []));
  try { var sl = window.__dumulSlet; out.push('scriptlet=' + (sl ? JSON.stringify({on: sl.on, skip: sl.skip, defused: sl.defused, boosted: sl.boosted, pruned: sl.pruned || 0, log: (sl.log || []).slice(0, 5)}) : 'tidak-terpasang')); } catch (x) {} // v0.36.442
  try { var ud = navigator.userAgentData; out.push('sinyal: uaData=' + (ud ? JSON.stringify({b: (ud.brands || []).map(function (x) { return x.brand + '/' + x.version; }), m: ud.mobile, p: ud.platform}) : 'tidak-ada') + ' chrome=' + (typeof window.chrome) + ' webdriver=' + navigator.webdriver + ' wv=' + /; wv\)/.test(navigator.userAgent) + ' webrtc=' + (typeof window.RTCPeerConnection)); } catch (x) { out.push('sinyal: (gagal dibaca)'); }
  out.push('shadowOpen=' + shadows + ' elemen~' + (20000 - budget));
  out.push('--- promo rumah (collapse syarat sempit) ---'); out.push.apply(out, promoDiag());
  out.push('--- dinding anti-adblock (bayangan, belum disembunyikan) ---'); out.push.apply(out, dindingDiag());
  out.push('--- ruang kosong atas (owl gaze 551, bayangan 549/550 dipromosikan) ---'); out.push.apply(out, gapDiag());
  out.push('--- morfem kelas/id (bayangan 557, belum disembunyikan) ---'); out.push.apply(out, morfemDiag());
  out.push('--- kunci gulir (bayangan 559, belum dinetralisasi) ---'); out.push.apply(out, gulirDiag());
  out.push('--- teks typing/join me ---'); typing.length ? out.push.apply(out, typing) : out.push('(tidak ada di dokumen utama/shadow terbuka)');
  out.push('--- iframe ---'); frames.length ? out.push.apply(out, frames) : out.push('(tidak ada)');
  out.push('--- elemen fixed/sticky (>60x30) ---'); floats.length ? out.push.apply(out, floats) : out.push('(tidak ada)');
  out.push('--- spanduk FB (__dumulFbApp) ---'); out.push.apply(out, fbApp());
  out.push('--- runtuh slot dan label iklan (COLLAPSE_JS) ---'); out.push.apply(out, collapseDiag());
  out.push('--- sapuan otomatis (SWEEP_JS) ---'); out.push.apply(out, sweepDiag());
  out.push('--- catatan pemburu (frame lain ikut melapor) ---'); (window.__dumulAdLog || []).length ? out.push.apply(out, window.__dumulAdLog) : out.push('(kosong)');
  out.push('--- tautan besar tanpa teks ke situs lain ---'); links.length ? out.push.apply(out, links) : out.push('(tidak ada)');
  out.push('--- gambar besar (>=200x100) ---'); imgs.length ? out.push.apply(out, imgs) : out.push('(tidak ada)');
  return out.join('\n');
})()
"""
}
