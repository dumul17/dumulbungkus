package app.dumulbungkus.adblock

/**
 * v0.36.296: skrip JS adblock (pencatat jaringan, penggagal fetch, penyembunyi CSS, penyapu, pemburu kotak/ajakan aplikasi
 * Facebook, pemburu spanduk melayang, laporan Diagnosa) dipindah apa adanya dari [AdBlock] (pecah AdBlock, gaya `PageScripts`).
 * Isinya tidak berubah satu karakter pun; yang memakainya tetap [AdBlock] ([AdBlock.cosmeticJs], [AdBlock.buildFrameEntries],
 * [AdBlock.diagJs]). Penanda `__HOSTS__`/`__HP__`/`__TAILS__`/`__CSS__` diganti di sana, bukan di sini.
 */
internal object AdScripts {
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

    /**
     * v0.36.436 (mode tantangan Cloudflare): Turnstile/"Just a moment" memeriksa keaslian API bawaan (`Worker`, `attachShadow`), dan pembungkus
     * kita (shim Worker [NETFAIL_JS], `attachShadow` terbuka paksa [PUSH_JS]) mudah dikenali: `toString` bukan native, shadow root tertutup jadi
     * terbuka, sidik fungsi beda. Hasilnya loop muat ulang atau centang gagal. Menyamarkan pembungkus tidak didukung; yang dilakukan: jangan
     * bungkus di frame `challenges.cloudflare.com` (`on` sejak awal, alasan `frame`), dan di halaman lain kembalikan API aslinya begitu tantangan
     * terdeteksi, SEBELUM skrip tantangan jalan: `window._cf_chl_opt` diisi (halaman penuh, alasan `halaman`) atau tag script/iframe ke
     * `challenges.cloudflare.com` muncul (widget Turnstile tertanam, alasan `turnstile`; MutationObserver menerima simpul lewat parser sebelum skrip
     * selesai diunduh). Tiap pembungkus mendaftarkan pelepasnya di `window.__dumulChal.u`. Blokir jaringan dan kosmetik lain tidak disentuh.
     * Idempoten; dijalankan sebelum [NETFAIL_JS] di tiap frame. Diagnosa: `tantangan=`.
     */
    internal const val CHALLENGE_JS = """
(function () {
  try {
    if (window.__dumulChal) return;
    var C = window.__dumulChal = { on: false, why: '', u: [] };
    C.run = function (why) {
      if (C.on) return;
      C.on = true;
      C.why = why;
      var u = C.u;
      C.u = [];
      for (var i = 0; i < u.length; i++) { try { u[i](); } catch (e) {} }
    };
    if (/(^|\.)challenges\.cloudflare\.com${'$'}/.test((location.hostname || '').toLowerCase())) {
      C.on = true;
      C.why = 'frame';
      return;
    }
    // v0.36.516: penjaga bisa dipasang belakangan (lewat evaluateJavascript), jadi tantangan yang SUDAH ada di dokumen diperiksa dulu
    if (window._cf_chl_opt !== undefined) { C.on = true; C.why = 'halaman'; return; }
    try {
      var have = document.querySelectorAll('script[src],iframe[src]');
      for (var h = 0; h < have.length; h++) {
        if (/^https?:\/\/challenges\.cloudflare\.com\//i.test(have[h].src || '')) { C.on = true; C.why = 'turnstile'; return; }
      }
    } catch (e) {}
    try {
      Object.defineProperty(window, '_cf_chl_opt', {
        configurable: true,
        get: function () { return undefined; },
        set: function (v) {
          try { Object.defineProperty(window, '_cf_chl_opt', { value: v, writable: true, configurable: true, enumerable: true }); } catch (e) {}
          C.run('halaman');
        }
      });
    } catch (e) {}
    try {
      var CH = /^https?:\/\/challenges\.cloudflare\.com\//i;
      var mo = new MutationObserver(function (ms) {
        if (C.on) { mo.disconnect(); return; }
        for (var i = 0; i < ms.length; i++) {
          var a = ms[i].addedNodes;
          for (var j = 0; j < a.length; j++) {
            var n = a[j], t = n && n.tagName;
            if ((t === 'SCRIPT' || t === 'IFRAME') && CH.test(n.src || '')) { C.run('turnstile'); mo.disconnect(); return; }
          }
        }
      });
      mo.observe(document, { childList: true, subtree: true });
    } catch (e) {}
  } catch (e) {}
})();
"""

    internal const val NETFAIL_JS = CHALLENGE_JS + """
(function () {
  try {
    if (window.__dumulNetFail) return;
    // v0.36.402 (adblock adaptif 2a): jalan di SEMUA frame. Host halaman utama (untuk izin dan satu-situs) di iframe diambil dari
    // ancestorOrigins (induk teratas), sama dengan RequestTap.pageHost; kalau kosong/opak jatuh ke hostname frame sendiri.
    var ph = (location.hostname || '').toLowerCase();
    try {
      if (window.top !== window) {
        var ao = location.ancestorOrigins;
        if (ao && ao.length) {
          var th = new URL(ao[ao.length - 1]).hostname.toLowerCase();
          if (th) ph = th;
        }
      }
    } catch (e) {}
    if (ph.indexOf('www.') === 0) ph = ph.slice(4);
    var allow = window.__dumulAdAllow || [];
    for (var i = 0; i < allow.length; i++) {
      if (ph === allow[i] || ph.endsWith('.' + allow[i])) return;
    }
    var of = window.fetch;
    if (typeof of !== 'function') return;
    window.__dumulNetFail = true;
    // rp (v0.36.408, 2c): potongan path dari aturan repo dan pengguna ([AdRules.paths]), dicocokkan seperti AdRules.pathHitLow (contains pada path)
    // rm (v0.36.430, patch 6): saklar RUM ([AdPrefs.rumGuard]) lewat `__dumulRUM`; dibaca di sini, bukan di mkBad, supaya shim Worker ikut lewat cfg
    var cfg = {h: __HOSTS__, hp: __HP__, t: __TAILS__, r: __RULES__, rp: __RPATHS__, rm: !!window.__dumulRUM};
    // Penentu vonis dibuat lewat satu fungsi tanpa variabel bebas, supaya shim Worker memuat salinannya lewat toString() tanpa ada yang tertinggal.
    // Cermin BlockPolicy.decide (sub=true): berkas iklan situs sendiri, satu situs/izin mengalahkan, daftar path, label pelacak, daftar host;
    // ditambah skor >= ambang (AdScore, pihak ketiga saja). Set host dibangun malas pada panggilan pertama.
    var mkBad = function (ph, cfg) {
      var R = cfg.r, hp = cfg.hp, tails = cfg.t, rp = cfg.rp || [], hs = null, lab = null, SC = null, rs = null;
      var MEDIA = {mp4:1,m3u8:1,mpd:1,webm:1,m4s:1,ts:1,mp3:1,m4a:1,aac:1,mov:1,mkv:1};
      var IPV4 = /^\d{1,3}(\.\d{1,3}){3}${'$'}/;
      var set = function (a) { var o = Object.create(null); for (var i = 0; i < a.length; i++) o[a[i]] = 1; return o; };
      // eTLD+1 aproksimasi: dua label terakhir; tiga label kalau label kedua dari belakang akhiran dua tingkat umum + TLD 2 huruf, atau
      // platform multi-tenant. Beda dari Site.of untuk PSL privat/akhiran eksotik (kebanyakan fail-open: dianggap satu situs).
      var site = function (h) {
        if (!h || h.indexOf('.') < 0 || h.indexOf(':') >= 0 || IPV4.test(h)) return h;
        var pl = R.plat;
        for (var i = 0; i < pl.length; i++) {
          var p = pl[i];
          if (h === p) return h;
          if (h.length > p.length + 1 && h.endsWith('.' + p)) {
            var l = h.slice(0, h.length - p.length - 1);
            return l.slice(l.lastIndexOf('.') + 1) + '.' + p;
          }
        }
        var s = h.split('.'), n = s.length;
        if (n <= 2) return h;
        if (s[n - 1].length === 2 && R.sld.indexOf(s[n - 2]) >= 0) return s.slice(n - 3).join('.');
        return s.slice(n - 2).join('.');
      };
      var never = function (h) {
        var a = R.nev[0];
        for (var i = 0; i < a.length; i++) if (h === a[i] || h.endsWith('.' + a[i])) return true;
        return R.nev[1].indexOf(h) >= 0;
      };
      var trackLabel = function (h) {
        var k = h.indexOf('.');
        if (k < 3 || k > 9) return false;
        if (!lab) lab = set(R.lab);
        return lab[h.slice(0, k)] === 1 && h !== site(h) && !never(h);
      };
      var isTok = function (c) { return (c >= 97 && c <= 122) || (c >= 65 && c <= 90) || (c >= 48 && c <= 57); };
      // cermin AdScore.of: token UTUH, host (label pertama/tengah/domain), path <=1024, query <=512, POST, ekstensi media menurunkan
      var score = function (s, m) {
        if (!SC) SC = {host: set(R.sc.host), ps: set(R.sc.ps), p: set(R.sc.p), q: set(R.sc.q), m: set(R.sc.m)};
        var w = R.sc.w, n = s.length, a = s.indexOf('://') + 3, i, c;
        if (a < 3) return -1;
        var ae = a;
        while (ae < n) { c = s.charAt(ae); if (c === '/' || c === '?' || c === '#') break; ae++; }
        if (ae === a) return -1;
        var hb = a;
        for (i = a; i < ae; i++) if (s.charAt(i) === '@') hb = i + 1;
        var he = ae;
        for (i = hb; i < ae; i++) if (s.charAt(i) === ':') { he = i; break; }
        if (he <= hb) return -1;
        var labels = 1;
        for (i = hb; i < he; i++) if (s.charAt(i) === '.') labels++;
        var host = 0, idx = 0, ls = hb;
        for (i = hb; i <= he; i++) {
          if (i === he || s.charAt(i) === '.') {
            if (idx < labels - 1 && i - ls >= 2 && SC.host[s.slice(ls, i).toLowerCase()] === 1) {
              var first = labels >= 3 && idx === 0;
              var wt = first ? w[0] : (idx === labels - 2 ? w[2] : w[1]);
              if (wt > host) host = wt;
            }
            idx++;
            ls = i + 1;
          }
        }
        var pe = ae, pl = ae + 1024 < n ? ae + 1024 : n;
        while (pe < pl) { c = s.charAt(pe); if (c === '?' || c === '#') break; pe++; }
        var strong = 0, weak = 0, j = ae, k, t;
        while (j < pe) {
          if (isTok(s.charCodeAt(j))) {
            k = j + 1;
            while (k < pe && isTok(s.charCodeAt(k))) k++;
            if (k - j >= 2) { t = s.slice(j, k).toLowerCase(); if (SC.ps[t] === 1) strong++; else if (SC.p[t] === 1) weak++; }
            j = k;
          } else j++;
        }
        var path = strong * w[3] + weak * w[4];
        if (path > w[5]) path = w[5];
        var query = 0;
        if (pe < n && s.charAt(pe) === '?') {
          var qs = pe + 1, qe = qs, ql = qs + 512 < n ? qs + 512 : n;
          while (qe < ql && s.charAt(qe) !== '#') qe++;
          var q = qs;
          while (q < qe) {
            if (isTok(s.charCodeAt(q))) {
              k = q + 1;
              while (k < qe && isTok(s.charCodeAt(k))) k++;
              if (k - q >= 2 && SC.q[s.slice(q, k).toLowerCase()] === 1) query += w[6];
              q = k;
            } else q++;
          }
          if (query > w[7]) query = w[7];
        }
        var sco = host + path + query;
        if (sco > 0 && String(m).toUpperCase() === 'POST') sco += w[8];
        var d = pe - 1;
        while (d > ae && s.charAt(d) !== '.' && s.charAt(d) !== '/') d--;
        if (d > ae && s.charAt(d) === '.' && SC.m[s.slice(d + 1, pe).toLowerCase()] === 1) sco = sco > w[9] ? sco - w[9] : 0;
        return sco > 100 ? 100 : sco;
      };
      // [strong] (v0.36.406, WebSocket/EventSource): hanya vonis kuat = host-path, label pelacak, daftar host; tanpa berkas iklan baku,
      // ekor path, dan skor. Skema ws:/wss: hanya diterima di mode ini.
      return function (u, m, strong) {
        try {
          if (!ph) return false;
          var x = new URL(u, location.href);
          var pt = x.protocol;
          if (pt !== 'http:' && pt !== 'https:' && !(strong && (pt === 'ws:' || pt === 'wss:'))) return false;
          var h = x.hostname.toLowerCase();
          if (h.indexOf('www.') === 0) h = h.slice(4);
          if (!h) return false;
          var pl = x.pathname.toLowerCase(), a, e;
          // berkas iklan baku milik situs sendiri: sebelum cek satu-situs, seperti BlockPolicy.decide
          if (!strong) {
            for (a = 0; a < R.own[0].length; a++) if (pl.endsWith(R.own[0][a])) return true;
            for (a = 0; a < R.own[1].length; a++) if (pl.indexOf(R.own[1][a]) >= 0) return true;
          }
          if (h === ph || site(h) === site(ph)) return false;
          if (MEDIA[pl.split('.').pop()]) return false;
          var pr = (x.pathname + x.search).toLowerCase();
          for (a = 0; a < hp.length; a++) {
            e = hp[a];
            if (h === e[0] || h.endsWith('.' + e[0])) {
              if (e[2] ? pr.indexOf(e[1]) === 0 : pl.indexOf(e[1]) >= 0) return true;
            }
          }
          if (!strong) {
            for (a = 0; a < tails[0].length; a++) if (pl.endsWith(tails[0][a])) return true;
            for (a = 0; a < tails[1].length; a++) if (pl.indexOf(tails[1][a]) >= 0) return true;
            for (a = 0; a < rp.length; a++) if (pl.indexOf(rp[a]) >= 0) return true;
          }
          if (trackLabel(h)) return true;
          // pasangan query server iklan ([BlockPolicy.QUERY_PAIRS])
          if (!strong && !never(h)) {
            var qs = '&' + x.search.slice(1).toLowerCase();
            for (a = 0; a < R.qp.length; a++) if (qs.indexOf('&' + R.qp[a][0] + '=') >= 0 && qs.indexOf('&' + R.qp[a][1] + '=') >= 0) return true;
          }
          if (!hs) hs = set(cfg.h);
          var hh = h;
          while (true) {
            if (hs[hh] === 1) return true;
            var k = hh.indexOf('.');
            if (k < 0) break;
            hh = hh.slice(k + 1);
            if (hh.indexOf('.') < 0) break;
          }
          // v0.36.430 (patch 6): domain telemetri/RUM/replay ([BlockPolicy.RUM_HOSTS]) hanya kalau saklar nyala; bukan untuk WebSocket/EventSource
          if (cfg.rm && !strong && !never(h)) {
            if (!rs) rs = set(R.rum);
            var rh = h;
            while (true) {
              if (rs[rh] === 1) return true;
              var rk = rh.indexOf('.');
              if (rk < 0) break;
              rh = rh.slice(rk + 1);
              if (rh.indexOf('.') < 0) break;
            }
          }
          return !strong && !never(h) && score(x.href, m) >= R.sc.block;
        } catch (e) { return false; }
      };
    };
    var bad = mkBad(ph, cfg);
    window.fetch = function (input, init) {
      try {
        var u = typeof input === 'string' ? input : ((input && input.url) || String(input));
        var m = (init && init.method) || (input && input.method) || 'GET';
        if (bad(u, m)) return Promise.reject(new TypeError('Failed to fetch'));
      } catch (e) {}
      return of.apply(this, arguments);
    };
    // v0.36.402: XHR ke tujuan yang digagalkan dialihkan ke about:blank (skema yang tidak didukung XHR), jadi urutan event gagal jaringan,
    // readyState, status 0, dan galat sinkron untuk XHR sinkron semuanya bawaan browser, bukan tiruan.
    try {
      var XP = window.XMLHttpRequest && window.XMLHttpRequest.prototype;
      if (XP && typeof XP.open === 'function') {
        var oOpen = XP.open;
        XP.open = function (method, url) {
          try {
            if (bad(String(url), method || 'GET')) {
              var a = Array.prototype.slice.call(arguments);
              a[1] = 'about:blank';
              return oOpen.apply(this, a);
            }
          } catch (e) {}
          return oOpen.apply(this, arguments);
        };
      }
    } catch (e) {}
    // sendBeacon ke tujuan yang digagalkan: false tanpa kirim (UA menolak mengantre), tidak pernah "true" palsu
    try {
      var NP = window.Navigator && window.Navigator.prototype;
      if (NP && typeof NP.sendBeacon === 'function') {
        var oBeacon = NP.sendBeacon;
        NP.sendBeacon = function (url) {
          try { if (bad(String(url), 'POST')) return false; } catch (e) {}
          return oBeacon.apply(this, arguments);
        };
      }
    } catch (e) {}
    // v0.36.408 (adblock adaptif 2c): atribut `ping` pada <a>/<area>. Browser mengirim POST ke alamat ping saat tautan diklik; alamat yang
    // vonisnya sama dengan transport lain dibuang dari atribut SEBELUM navigasi (pendengar tangkap di window jalan paling awal, termasuk
    // klik tengah dan Enter). Navigasinya sendiri tidak disentuh: klik tidak dibatalkan, tautan tetap terbuka. Form submit sengaja tidak
    // dibungkus: itu navigasi ketukan user (Kotlin juga sub=false untuk itu) dan JS tidak punya sinyal gesture yang setara.
    try {
      var pingClean = function (ev) {
        try {
          var pth = ev.composedPath ? ev.composedPath() : [ev.target];
          for (var pi = 0; pi < pth.length; pi++) {
            var an = pth[pi];
            if (!an || an.nodeType !== 1 || (an.tagName !== 'A' && an.tagName !== 'AREA')) continue;
            if (an.hasAttribute('ping')) {
              var ps = String(an.getAttribute('ping')).split(/\s+/), keep = [], drop = false;
              for (var pj = 0; pj < ps.length; pj++) {
                if (!ps[pj]) continue;
                if (bad(ps[pj], 'POST')) drop = true; else keep.push(ps[pj]);
              }
              if (drop) {
                if (keep.length) an.setAttribute('ping', keep.join(' ')); else an.removeAttribute('ping');
              }
            }
            return;
          }
        } catch (e) {}
      };
      window.addEventListener('click', pingClean, true);
      window.addEventListener('auxclick', pingClean, true);
    } catch (e) {}
    // v0.36.406 (adblock adaptif 2b): WebSocket/EventSource, satu-satunya transport yang tidak lewat intercept sama sekali. Hanya aktif kalau
    // saklar `wsGuard` menyalakan `__dumulWSG` (bawaan MATI) dan hanya untuk vonis kuat. Gagal = konstruktor melempar SecurityError sinkron:
    // BEDA dari browser asli (gagal koneksi = event error lalu close 1006, asinkron); beda itu diakui dan jadi ongkos pilihan user.
    // Tanpa objek palsu: konstruktor asli dipanggil apa adanya lewat Reflect.construct (instanceof, subclass, konstanta tetap bekerja).
    try {
      if (window.__dumulWSG && window.Reflect && typeof Reflect.construct === 'function') {
        var wrapCtor = function (name) {
          var O = window[name];
          if (typeof O !== 'function') return;
          var W = function (url) {
            if (!new.target) return O.apply(this, arguments);
            var hit = false;
            try { hit = bad(String(url), 'GET', true); } catch (e) {}
            if (hit) throw new DOMException("Failed to construct '" + name + "': the connection was blocked.", 'SecurityError');
            return Reflect.construct(O, arguments, new.target);
          };
          W.prototype = O.prototype;
          var cs = ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED'];
          for (var q = 0; q < cs.length; q++) if (cs[q] in O) W[cs[q]] = O[cs[q]];
          try { Object.defineProperty(W, 'name', { value: O.name }); } catch (e) {}
          window[name] = W;
        };
        wrapCtor('WebSocket');
        wrapCtor('EventSource');
      }
    } catch (e) {}
    // v0.36.533: penjaga di dalam worker, satu fungsi tanpa variabel bebas supaya bisa diserialisasi ke shim (dan shim memasang
    // dirinya lagi untuk nested worker). fetch/XHR/sendBeacon vonis penuh, WebSocket/EventSource vonis kuat hanya kalau saklar
    // wsGuard ikut nyala (wsg), sama seperti halaman. Konstruktor Worker rekursif: anak blob classic/module ikut terbungkus.
    var mkGuard = function mkGuard(ph, cfg, wsg, mkBad) {
      try {
        var bad = mkBad(ph, cfg);
        var of = self.fetch;
        if (typeof of === 'function') {
          self.fetch = function (i, n) {
            try {
              var u = typeof i === 'string' ? i : ((i && i.url) || String(i));
              var m = (n && n.method) || (i && i.method) || 'GET';
              if (bad(u, m)) return Promise.reject(new TypeError('Failed to fetch'));
            } catch (e) {}
            return of.apply(this, arguments);
          };
        }
        try {
          var XP = self.XMLHttpRequest && self.XMLHttpRequest.prototype;
          if (XP && typeof XP.open === 'function') {
            var oOpen = XP.open;
            XP.open = function (method, url) {
              try {
                if (bad(String(url), method || 'GET')) {
                  var a = Array.prototype.slice.call(arguments);
                  a[1] = 'about:blank';
                  return oOpen.apply(this, a);
                }
              } catch (e) {}
              return oOpen.apply(this, arguments);
            };
          }
        } catch (e) {}
        try {
          var nav = self.navigator;
          if (nav && typeof nav.sendBeacon === 'function') {
            var oBeacon = nav.sendBeacon;
            nav.sendBeacon = function (url) {
              try { if (bad(String(url), 'POST')) return false; } catch (e) {}
              return oBeacon.apply(this, arguments);
            };
          }
        } catch (e) {}
        try {
          if (wsg && self.Reflect && typeof Reflect.construct === 'function') {
            var wrapCtor = function (name) {
              var O = self[name];
              if (typeof O !== 'function') return;
              var W = function (url) {
                if (!new.target) return O.apply(this, arguments);
                var hit = false;
                try { hit = bad(String(url), 'GET', true); } catch (e) {}
                if (hit) throw new DOMException("Failed to construct '" + name + "': the connection was blocked.", 'SecurityError');
                return Reflect.construct(O, arguments, new.target);
              };
              W.prototype = O.prototype;
              var cs = ['CONNECTING', 'OPEN', 'CLOSING', 'CLOSED'];
              for (var q = 0; q < cs.length; q++) if (cs[q] in O) W[cs[q]] = O[cs[q]];
              try { Object.defineProperty(W, 'name', { value: O.name }); } catch (e) {}
              self[name] = W;
            };
            wrapCtor('WebSocket');
            wrapCtor('EventSource');
          }
        } catch (e) {}
        try {
          if (typeof self.Worker === 'function' && self.Blob && self.URL && URL.createObjectURL) {
            var shimUrl = null, kept = {};
            var mkShim = function () {
              if (shimUrl) return shimUrl;
              var src = '(' + mkGuard.toString() + ')(' + JSON.stringify(ph) + ',' + JSON.stringify(cfg) + ',' + (wsg ? 'true' : 'false') + ',' + mkBad.toString() + ');';
              shimUrl = URL.createObjectURL(new Blob([src], { type: 'text/javascript' }));
              return shimUrl;
            };
            var OW = self.Worker;
            var WW = function (u, o) {
              try {
                var s = String(u);
                if (s.indexOf('blob:') === 0) {
                  var mod = !!(o && o.type === 'module');
                  var wrapSrc = mod
                    ? 'import ' + JSON.stringify(mkShim()) + ';import ' + JSON.stringify(s) + ';'
                    : 'importScripts(' + JSON.stringify(mkShim()) + ',' + JSON.stringify(s) + ');';
                  var wrap = URL.createObjectURL(new Blob([wrapSrc], { type: 'text/javascript' }));
                  kept[s] = 1;
                  return o === undefined ? new OW(wrap) : new OW(wrap, o);
                }
              } catch (e) {}
              return o === undefined ? new OW(u) : new OW(u, o);
            };
            WW.prototype = OW.prototype;
            self.Worker = WW;
            var oRev = URL.revokeObjectURL;
            URL.revokeObjectURL = function (u) {
              if (kept[u]) {
                var a = arguments, t = this;
                setTimeout(function () { try { oRev.apply(t, a); } catch (e) {} }, 20000);
                return;
              }
              return oRev.apply(this, arguments);
            };
          }
        } catch (e) {}
      } catch (e) {}
    };
    // v0.36.86: worker blob: dibungkus supaya transport-nya juga digagalkan ([workerGuard]).
    // v0.36.533: blob module ikut lewat wrapper module (import shim lalu import asli; ekspor entri worker tidak dipakai,
    // impor relatif di dalam asli tetap relatif ke blob aslinya). Worker URL/data: diteruskan apa adanya: membungkusnya
    // jadi blob mengubah base URL, impor relatif, dan identitas, jadi transport-nya hanya kena intercept Kotlin.
    if (window.__dumulWG && !(window.__dumulChal && window.__dumulChal.on) && typeof Worker === 'function' && window.Blob && URL.createObjectURL) {
      var shimUrl = null, kept = {};
      var mkShim = function () {
        if (shimUrl) return shimUrl;
        var src = '(' + mkGuard.toString() + ')(' + JSON.stringify(ph) + ',' + JSON.stringify(cfg) + ',' + (window.__dumulWSG ? 'true' : 'false') + ',' + mkBad.toString() + ');';
        shimUrl = URL.createObjectURL(new Blob([src], { type: 'text/javascript' }));
        return shimUrl;
      };
      var OW = window.Worker;
      var W = function (u, o) {
        try {
          var s = String(u);
          if (s.indexOf('blob:') === 0) {
            var mod = !!(o && o.type === 'module');
            var wrapSrc = mod
              ? 'import ' + JSON.stringify(mkShim()) + ';import ' + JSON.stringify(s) + ';'
              : 'importScripts(' + JSON.stringify(mkShim()) + ',' + JSON.stringify(s) + ');';
            var wrap = URL.createObjectURL(new Blob([wrapSrc], { type: 'text/javascript' }));
            kept[s] = 1;
            return o === undefined ? new OW(wrap) : new OW(wrap, o);
          }
        } catch (e) {}
        return o === undefined ? new OW(u) : new OW(u, o);
      };
      W.prototype = OW.prototype;
      window.Worker = W;
      // blob asli harus tetap hidup sampai importScripts di worker jalan; pencabutan ditunda
      var oRev = URL.revokeObjectURL;
      URL.revokeObjectURL = function (u) {
        if (kept[u]) {
          var a = arguments, t = this;
          setTimeout(function () { try { oRev.apply(t, a); } catch (e) {} }, 20000);
          return;
        }
        return oRev.apply(this, arguments);
      };
      // v0.36.436: tantangan Cloudflare terdeteksi sesudah shim terpasang: kembalikan API aslinya ([CHALLENGE_JS])
      if (window.__dumulChal) window.__dumulChal.u.push(function () { window.Worker = OW; URL.revokeObjectURL = oRev; });
    }
  } catch (e) {}
})();
"""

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
  function hide(el, bar) {
    if (!el || el.__dumulFbApp || el === document.body || el === document.documentElement) return;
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
      var h = b && b.el.isConnected ? b.h : 0;
      S.dbg = 'h=' + h;
      // wadah bar yang dipakai ulang Facebook buat isi lain (teksnya bukan ajakan gabung lagi) dikembalikan tampil;
      // teks kosong sesaat saat render ulang tidak cukup bukti, jadi bar tetap tersembunyi sampai ada teks lain
      for (i = S.barHidden.length - 1; i >= 0; i--) {
        var bh = S.barHidden[i];
        if (!bh.isConnected) { S.barHidden.splice(i, 1); continue; }
        if (isJoin(bh) || !txt(bh)) continue;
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
        if (h && m.el.isConnected && !isJoin(m.el) && Math.abs(r.bottom - m.dy - (vh - h)) <= 10) continue;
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
        if (el.__dumulFbApp) continue; // sudah disembunyikan (spanduk/bar gabung); rect-nya nol, jangan diproses ulang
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
  var S = window.__dumulCssHidden = { n: 0, saved: [], off: false, runs: 0 };
  var q = '';
  (function () {
    var ok = [], frag = null;
    try { frag = document.createDocumentFragment(); } catch (e) {}
    for (var i = 0; i < SEL.length; i++) {
      try { if (frag) { frag.querySelector(SEL[i]); ok.push(SEL[i]); } } catch (e) {}
    }
    q = ok.join(',');
  })();
  function scan() {
    if (S.off || !q || !document.body) return;
    var list;
    try { list = document.querySelectorAll(q); } catch (e) { return; }
    var lim = Math.min(list.length, 300);
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (!el || el.__dumulCss || el === document.body || el === document.documentElement) continue;
      try {
        if (window.__dumulKept && window.__dumulKept(el)) {
          el.style.setProperty('display', 'revert', 'important');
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
    if (S.off || S.runs >= 30 || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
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
  var S = window.__dumulSweep = { n: 0, log: [], off: false, saved: [], runs: 0 };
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
  function base(h) { var p = h.split('.'); return p.length > 2 ? p.slice(-2).join('.') : h; }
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
  function hide(el, why) {
    if (!el || el.__dumulSw || el === document.body || el === document.documentElement || (window.__dumulKept && window.__dumulKept(el))) return;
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
    if (S.off || S.runs >= 40 || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
  function layerSettled(el) {
    try {
      if (el.getAttribute('role') === 'dialog' || el.getAttribute('aria-modal') === 'true') return false;
      if (el.querySelector('svg,button,[role=button],picture')) return false;
    } catch (e) { return false; }
    var now = Date.now();
    if (!el.__dumulLy) { el.__dumulLy = now; setTimeout(sched, 4100); return false; }
    return now - el.__dumulLy >= 3900;
  }
  function scan() {
    if (S.off || !document.body) return;
    var vw = window.innerWidth || 1, vh = window.innerHeight || 1, i, el, r, q;
    try {
      q = document.querySelectorAll('ins.adsbygoogle,[id^="google_ads_"],[id^="div-gpt-ad"],[id^="aswift_"],[data-ad-slot],[data-ad-client],[data-ad-unit],[data-google-query-id]');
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
        if (el.children.length !== 0 || el.__dumulSw) continue;
        var t = (el.textContent || '').trim();
        if (t.length === 0 || t.length > 16 || !LABEL.test(t)) continue;
        var box = el, up = el.parentElement, k = 0;
        while (up && k < 3 && up !== document.body && up !== document.documentElement) {
          var ur = up.getBoundingClientRect();
          if (ur.width * ur.height > vw * vh * 0.3 || keepInside(up, false) || (up.textContent || '').trim().length > 300) break;
          box = up; up = up.parentElement; k++;
        }
        if (box === el) continue;
        if (!box.querySelector('a[href],iframe,img')) continue;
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
     * v0.36.414 (adblock adaptif 4): "sweep-lite" + runtuhkan slot. Bawaan NYALA, ikut saklar CSS (bukan saklar [SWEEP_JS]), dipasang hanya
     * lewat [CosmeticJs.build] (halaman utama). `__SEL__` = daftar selektor CSS yang sama dengan yang dipasang [COSMETIC_JS] (bawaan + situs
     * + aturan pengguna). Semuanya `display:none` yang bisa diurungkan (`window.__dumulCollapseUndo()`), tanpa heuristik bentuk:
     * (1) elemen yang cocok selektor itu disembunyikan juga lewat style inline kalau CSS-nya tidak berlaku (CSP, WebView lama);
     * (2) pembungkus yang isinya tinggal slot tersembunyi, label "Advertisement"/"Iklan" berdiri sendiri, atau kotak kosong ikut
     * disembunyikan, naik paling banyak 3 tingkat, supaya tidak tersisa lubang kosong; (3) label yang bersebelahan langsung dengan slot
     * ikut disembunyikan; (4) pembungkus yang kemudian diisi konten lain dikembalikan; (5) v0.36.415: label "Advertisement"/"Iklan" juga
     * jadi pemicu (slotnya tidak perlu cocok selektor): kotak terdekat yang isinya HANYA label + iframe pihak ketiga/`ins`/kotak kosong
     * setinggi slot (tanpa teks, tautan, gambar besar, media, formulir) diruntuhkan; label yang terpisah dari slotnya dihapus bersama saudara
     * slotnya. (6) v0.36.514: promo rumah sempit ("baca dengan sedikit/tanpa iklan", "ad-free") ikut diruntuhkan HANYA bila kotak
     * sticky/fixed, teks <= 240 huruf, ada tautan/tombol, di luar artikel, dan tanpa media/formulir; data bayangan 512-513
     * (Tempo 4 calon sticky/fixed bukan artikel, Kompas nol) jadi gerbang promosinya. (7) v0.36.519: kotak `.adsinfo` berlabel CSS
     * "Ad" yang isinya iframe `srcdoc` KOSONG ikut diruntuhkan lewat jalur label-CSS yang sama (dua pindai, teks pendek, tautan http
     * menolak). (8) v0.36.522: kotak yang sama berisi SATU iframe `srcdoc` HIDUP (kreatif iklan: tautan http/gambar/media di dalam,
     * tanpa formulir/input/tombol, teks dalam <= 300 huruf, kotak <= 760x620) ikut diruntuhkan; kandidat label-CSS lain tetap menolak
     * srcdoc terisi, dan kotak hidup dihidupkan lagi bila isinya berubah jadi bukan slot. (9) v0.36.543: sisa Missav tanpa
     * label/selektor (collapse disembunyikan=0): iframe ukuran baku iklan yang path-nya `/smartpop/` lintas situs (sudah divonis
     * jaringan sejak 538, elemennya tertinggal) atau `about:blank` yang dokumennya benar-benar kosong/berisi iframe iklan saja,
     * dan banner fixed sudut bawah tanpa teks dengan tepat satu tautan lintas situs; ketiganya harus menetap >= 3,9 dtk di dua
     * pindai, kept menang, revive/Undo ikut. (10) v0.36.546: frasa perabot Indonesia "Scroll kebawah untuk membaca
     * artikel" (parallax Okezone tanpa label, slot dalamnya sudah runtuh) jadi pemicu pengganti label; kotak leluhur
     * atau saudara sebelum bilah frasa hanya runtuh bila isinya slot + perabot saja, di luar artikel, dua pindai.
     * (11) v0.36.547: pemicu teks label/frasa scroll menilai teks SESUDAH trim/normalisasi (cap panjang mentah
     * sebelum trim membuat label berpadding Detik dan bilah Okezone tidak pernah masuk pindai), dan Diagnosa
     * mencatat penghitung scanScroll + sebab tolak banner fixed + ringkasan isi iframe about:blank ukuran baku
     * (host+path saja, tanpa query) supaya sisa 548/549 diputuskan dari data, bukan dugaan. (12) v0.36.551:
     * promosi owl gaze dari bayangan 549/550 (gerbang daftar nyala: Okezone margin-top 500, Sindo top 480 +
     * padding-top 173, Detik saudara billboard 525 berteks perabot; Kompas pushdown sesaat + Tempo bersih jadi
     * lawan): celah menetap dua rekaman berurutan dengan sebab yang sama + bukti iklan yang menempel pada
     * elemen penyebab (slot runtuh/perabot di dalam atau tepat di sebelahnya; slot di atas hero tidak
     * membuktikan margin hero) -> saudara slot perabot tinggi diruntuhkan dulu lalu celah diukur ulang,
     * properti penyebab persis dinetralisasi inline hanya bila menjelaskan >= separuh celah sisa, dengan
     * pengurangan dibatasi celah dikurangi tinggi header fixed/sticky di atas (konten tidak naik ke bawah
     * header; BUKAN cabut kelas, tanpa nama domain/kelas di keputusan). Sebab berubah antar rekaman dan
     * sisa sesudah bertindak dinilai rekaman ulang terjadwal sendiri (dibatasi), elemen yang disentuh
     * diawasi MutationObserver atribut style. kept menang, Undo memulihkan properti, revive mengembalikan
     * saudara yang jadi konten, owlWatch memasang lagi bila situs mengembalikan properti/tampilan,
     * dibatasi 3 kali per elemen lalu menyerah tercatat Diagnosa (anti loop observer situs), dan header
     * fixed/sticky sesudah 3000 elemen tetap terbaca lewat titik tepi atas + calon semantik. Risiko sadar:
     * hero sah tepat di bawah slot berparabot bisa kena, Undo jalannya, bukti tidak diperketat sampai
     * Okezone/Sindo ikut lolos.
     * Widget hidup lintas situs (KEEP `widget`) dan iframe lintas generik ukuran baku
     * (wilayah sapuan opt-in) sengaja tidak disentuh. Elemen tersembunyi LAIN (menu, dialog) membuat
     * pembungkus dianggap berisi, jadi tidak disentuh. Tidak menyentuh slot yang memuat media/formulir, tag struktur (main, article,
     * nav, form, tabel, dst.), atau role penting. Satu `querySelectorAll` per pindai, jeda minimal 1,5 dtk, paling banyak 30 pindai.
     */
    // Susulan 551: COLLAPSE_JS melewati batas 65535 byte konstanta UTF8 JVM (CI run 51298363697),
    // jadi dipecah dua konstanta dan digabung sekali saat object init. Isi JS-nya identik persis;
    // jangan jadikan const lagi, gabungan const akan dilipat compiler jadi satu konstanta raksasa.
    private const val COLLAPSE_JS_1 = """
(function () {
  if (window.top !== window || window.__dumulCollapse) return;
  var host = (location.hostname || '').toLowerCase().replace(/^www\./, '');
  var SKIP = /(^|\.)(terabox\.com|1024tera\.com|1024terabox\.com|teraboxapp\.com|drive\.google\.com|docs\.google\.com|youtube\.com|whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|reddit\.com|twitch\.tv|github\.com)${'$'}/;
  if (!host || SKIP.test(host)) return;
  var S = window.__dumulCollapse = { n: 0, log: [], off: false, saved: [], wraps: [], lbox: [], pbox: [], fbox: [], rbox: [], runs: 0, lab: null, scr: null, ban: [], frm: [], gap: [], gbox: [], owl: [], owlObs: [], owlGive: [], owlAgainN: 0, owlSeen: '', owlSeenN: 0 }; // v0.36.551: gbox/owl = owl gaze; v0.36.544: lab = penghitung pindai label terakhir; v0.36.547: scr/ban/frm = why Diagnosa // v0.36.514: rbox = promo rumah
  var SEL = __SEL__;
  var LABEL = /^(ad|ads|advertisement|advertisements|sponsored|sponsor|promoted|iklan|promosi|adchoices|ad choices)${'$'}/i;
  // v0.36.539: teks perabot slot kosong (Detik parallax/interstitial: label ADVERTISEMENT + "SCROLL TO CONTINUE WITH CONTENT" +
  // "CLOSE AD") bukan konten. Frasa persis saja; teks lain tetap menolak, formulir/media hidup/artikel tetap menolak di jalurnya.
  var FURNITURE = /^(scroll to continue( with content)?|close ads?|close|tutup iklan|tutup|(gulir|scroll) untuk melanjutkan( konten)?|(scroll|gulir) ke ?bawah untuk (membaca|melanjutkan)( artikel| konten)?)${'$'}/i; // v0.36.542: "close" polos (Sindo); v0.36.546: frasa Indonesia Okezone
  function furniture(t) { return FURNITURE.test(String(t || '').replace(/[\s\u00a0]+/g, ' ').trim()); }
  var STRUCT = /^(BODY|HTML|HEAD|MAIN|ARTICLE|NAV|HEADER|FOOTER|FORM|DIALOG|TABLE|THEAD|TBODY|TFOOT|TR|TD|TH|COLGROUP|COL|CAPTION|SELECT|OPTION|VIDEO|AUDIO|OBJECT|EMBED|CANVAS)${'$'}/;
  var ROLE = /^(main|navigation|banner|contentinfo|form|search|dialog|alertdialog|application|complementary|article)${'$'}/i;
  var INERT = /^(SCRIPT|STYLE|NOSCRIPT|LINK|META|TEMPLATE|BR)${'$'}/;
  var SPACER = /^(DIV|SPAN|P|INS)${'$'}/;
  var STRUCT2 = /^(INPUT|TEXTAREA|BUTTON|PICTURE|UL|OL|DL)${'$'}/;
  var KEEP = /(youtube|youtu\.be|vimeo|dailymotion|twitch|player|embed|stream|video|tiktok|facebook|instagram|disqus|recaptcha|hcaptcha|turnstile|challenges|maps|spotify|soundcloud|paypal|stripe|login|oauth|accounts\.|captcha|chat|widget)/i;
  var LABWORDS = /(advertisements?|sponsored|sponsor|promoted|iklan|promosi|adchoices|ad choices|\bads?\b)/gi;
  var MEDIAQ = 'video,audio,object,embed,input,select,textarea,form,canvas';
  var q = '';
  (function () {
    var ok = ['[id^="google_ads_"]', '[id^="aswift_"]'], frag = null;
    try { frag = document.createDocumentFragment(); } catch (e) {}
    for (var i = 0; i < SEL.length; i++) {
      try { if (frag) { frag.querySelector(SEL[i]); ok.push(SEL[i]); } } catch (e) {}
    }
    q = ok.join(',');
  })();
  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  function hide(el, why) {
    if (!el || el.__dumulCol || el === document.body || el === document.documentElement || (window.__dumulKept && window.__dumulKept(el))) return false;
    el.__dumulCol = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    el.style.setProperty('display', 'none', 'important');
    S.n++;
    if (S.log.length < 60) S.log.push(why + ': ' + describe(el));
    return true;
  }
  function unhide(el) {
    try {
      for (var j = 0; j < S.saved.length; j++) {
        if (S.saved[j][0] === el) {
          el.style.removeProperty('display');
          if (S.saved[j][1]) el.style.setProperty('display', S.saved[j][1], S.saved[j][2]);
          S.saved.splice(j, 1);
          break;
        }
      }
      el.__dumulCol = 0;
      S.n--;
    } catch (e) {}
  }
  function label(el) {
    return el.nodeType === 1 && el.children.length === 0 && LABEL.test((el.textContent || '').trim());
  }
  function isSlot(el) {
    if (el.__dumulCol === 1) return true;
    try { return el.matches(q); } catch (e) { return false; }
  }
  function spacer(el) {
    return SPACER.test(el.tagName) && el.children.length === 0 && (el.textContent || '').trim().length === 0;
  }
  function emptyShell(w) {
    if (!w || w.nodeType !== 1 || STRUCT.test(w.tagName)) return false;
    var role = w.getAttribute && w.getAttribute('role');
    if (role && ROLE.test(role)) return false;
    var kids = w.childNodes, any = false;
    for (var i = 0; i < kids.length; i++) {
      var c = kids[i];
      if (c.nodeType === 3) {
        var t = (c.nodeValue || '').trim();
        if (t.length && !LABEL.test(t) && !furniture(t)) return false;
        continue;
      }
      if (c.nodeType !== 1 || INERT.test(c.tagName)) continue;
      if (isSlot(c) || label(c)) { any = true; continue; }
      if (spacer(c)) continue;
      return false;
    }
    return any;
  }
  function base(h) { var p = h.split('.'); return p.length > 2 ? p.slice(-2).join('.') : h; }
  function tinyEl(el) {
    try { var r = el.getBoundingClientRect(); return r.width <= 40 && r.height <= 40; } catch (e) { return false; }
  }
  var ADSUB = /^(ad|ads[a-z0-9-]*|adx[a-z0-9-]*|adv[a-z0-9-]*|iklan[a-z0-9-]*)\./;
  function adFrame(f) {
    var src = f.getAttribute('src') || '';
    if (!src || /^(about:|javascript:|data:)/i.test(src)) return true;
    var sh = '';
    try { sh = new URL(src, location.href).hostname.toLowerCase().replace(/^www\./, ''); } catch (e) {}
    // v0.36.420: kreatif dari subdomain iklan SATU situs (ads.x.com, adsimg.x.com di halaman x.com) tetap iklan; pemutar/login/dst. (KEEP) tetap aman
    if (sh && ADSUB.test(sh) && sh !== base(sh) && base(sh) === base(host) && !KEEP.test(src)) return true;
    if (!sh || base(sh) === base(host) || KEEP.test(src)) return false;
    return true;
  }
  // v0.36.415: isi [root] HANYA label, iframe pihak ketiga, slot, kotak kosong, atau elemen kecil (ikon AdChoices); st.slot = ada slotnya
  function adOnly(root) {
    var st = { ok: true, slot: false, n: 0 };
    function walk(el) {
      if (++st.n > 60) { st.ok = false; st.why = 'simpul>60'; return; }
      var kids = el.childNodes;
      for (var i = 0; i < kids.length && st.ok; i++) {
        var c = kids[i];
        if (c.nodeType === 3) {
          var t = (c.nodeValue || '').trim();
          if (t.length && !LABEL.test(t) && !furniture(t)) { st.ok = false; st.why = 'teks "' + t.slice(0, 24) + '"'; }
          continue;
        }
        if (c.nodeType !== 1 || INERT.test(c.tagName)) continue;
        var tg = String(c.tagName).toUpperCase();
        var role = c.getAttribute && c.getAttribute('role');
        if (STRUCT.test(tg) || STRUCT2.test(tg) || (role && ROLE.test(role))) { st.ok = false; st.why = 'tag ' + tg + (role ? ' role=' + role : ''); return; }
        if (tg === 'IFRAME') {
          if (adFrame(c)) st.slot = true; else { st.ok = false; st.why = 'iframe aman ' + String(c.getAttribute('src') || '').slice(0, 40); }
          continue;
        }
        if (tg === 'INS' || isSlot(c)) { st.slot = true; continue; }
        if (label(c)) continue;
        if (c.childNodes.length === 0) {
          if (spacer(c)) {
            try { if (c.getBoundingClientRect().height >= 40) st.slot = true; } catch (e) {}
          } else if (!tinyEl(c)) { st.ok = false; st.why = 'daun besar ' + describe(c); }
          continue;
        }
        if (tinyEl(c)) continue;
        walk(c);
      }
    }
    walk(root);
    return st;
  }
  function labelBox(he, vw, vh) {
    var leaf = he.children.length === 0 && LABEL.test((he.textContent || '').trim());
    var cur = leaf ? he.parentElement : he, top = leaf ? he : null, box = null, n = 0;
    while (cur && n < 3 && cur !== document.body && cur !== document.documentElement && !STRUCT.test(cur.tagName)) {
      var r = adOnly(cur);
      if (!r.ok) break;
      if (r.slot) box = cur; else if (!box) top = cur;
      cur = cur.parentElement; n++;
    }
    var rc;
    if (box) {
      try { rc = box.getBoundingClientRect(); if (rc.height > vh * 1.5 || rc.width > vw * 1.5) return; } catch (e) {}
      if (hide(box, 'label-slot')) { S.lbox.push(box); he.__dumulLab = 1; shellUp(box); } // v0.36.540: cangkang luar ikut dinilai
      return;
    }
    if (!top) return;
    var sib = [top.nextElementSibling, top.previousElementSibling];
    for (var i = 0; i < sib.length; i++) {
      var s = sib[i];
      if (!s || s.__dumulCol || STRUCT.test(s.tagName)) continue;
      var r2 = adOnly(s);
      if (!r2.ok || !r2.slot) continue;
      try { rc = s.getBoundingClientRect(); if (rc.height > vh * 1.5 || rc.width > vw * 1.5) continue; } catch (e) {}
      if (hide(top, 'label')) S.lbox.push(top);
      if (hide(s, 'slot-label')) { S.lbox.push(s); shellUp(s); } // v0.36.540
      he.__dumulLab = 1;
      return;
    }
  }
  function hiddenAnc(el) {
    var a = el;
    while (a && a !== document.documentElement) {
      if (a.__dumulCol) return true;
      try { var cs = getComputedStyle(a); if (cs.display === 'none' || cs.visibility === 'hidden') return true; } catch (e) {}
      a = a.parentElement;
    }
    return false;
  }
  function scanLabels(vw, vh) {
    var tw;
    try { tw = document.createTreeWalker(document.body, 4, null); } catch (e) { return; }
    var n = 0, tn, cand = 0, seen = 0, skip = 0;
    // v0.36.542: cap 8000 simpul teks kehabisan sebelum label parallax Detik yang dalam di list-content
    // (Diagnosa: label tampil ok=true slot=true tapi tidak pernah dinilai). Jalan lebih jauh, tapi
    // labelBox dibatasi 80 kandidat supaya pindai tetap murah.
    while ((tn = tw.nextNode()) && n < 40000 && cand < 80) {
      n++;
      var v = tn.nodeValue;
      // v0.36.547: cap panjang dinilai SESUDAH trim. Label Detik berpadding spasi/newline (mentah > 24)
      // tidak pernah terhitung seen (lab seen=3 skip=3, label parallax tampil ok=true slot=true).
      // Batas mentah 512 hanya pagar biaya trim, bukan syarat label.
      if (!v || v.length > 512) continue;
      var tr = v.trim();
      if (!tr.length || tr.length > 24 || !LABEL.test(tr)) continue;
      seen++;
      var he = tn.parentElement;
      if (!he || he.__dumulCol || INERT.test(he.tagName) || STRUCT.test(he.tagName)) { skip++; continue; }
      // v0.36.544: label di kotak yang sudah tersembunyi (collapse/CSS/menu tertutup) tidak boleh
      // menghabiskan cap 80 kandidat sebelum label tampil yang dalam (Detik parallaxindetail:
      // ok=true slot=true lbox=0). Dilewati sebelum cand++, penghitungnya tampil di Diagnosa.
      if (hiddenAnc(he)) { skip++; continue; }
      // v0.36.540: tanda selesai hanya berlaku selama kotaknya memang tersembunyi; label yang tampil lagi
      // (revive/DOM berubah, Detik parallax) dinilai ulang, bukan dilewati selamanya.
      if (he.__dumulLab) {
        var anc = he, hid = false;
        while (anc) { if (anc.__dumulCol) { hid = true; break; } anc = anc.parentElement; }
        if (hid) continue;
        he.__dumulLab = 0;
      }
      cand++; labelBox(he, vw, vh);
    }
    S.lab = { n: n, seen: seen, cand: cand, skip: skip, cap: (cand >= 80 || n >= 40000) ? 1 : 0 };
  }
  function collapseUp(el) {
    var p = el.parentElement, n = 0;
    while (p && n < 3 && emptyShell(p)) {
      if (!hide(p, 'slot')) break;
      S.wraps.push(p);
      p = p.parentElement; n++;
    }
  }
  // v0.36.417: label iklan BUATAN CSS (::before/::after, tanpa simpul teks) jadi pemicu. Kandidat sempit (kelas/id bertoken reserved, nativeads,
  // ol_big, pushdown, anchor; v0.36.519 + kelas persis adsinfo), label cocok LABEL, isi hanya slot + perabot slot (tombol tutup, teks pendek),
  // dan harus lolos dua pindai berurutan.
  var PSQ = '[class*="reserved"],[class*="nativeads"],[class*="ol_big"],[class*="pushdown"],[class*="anchor"],[class~="adsinfo"],[id*="pushdown"],[id*="anchor"]';
  var CLOSE = /(close|tutup|dismiss|closebtn|btnclose|closeiklan)/i;
  var PROSE = /^(P|H[1-6]|BLOCKQUOTE|FIGURE|FIGCAPTION|TIME|LI)${'$'}/;
  function pseudoLabel(el) {
    for (var w = 0; w < 2; w++) {
      var pc = '';
      try { pc = getComputedStyle(el, w ? '::after' : '::before').content; } catch (e) {}
      if (!pc || pc === 'none' || pc === 'normal') continue;
      var pt = /^["']/.test(pc) ? pc.slice(1, -1) : pc;
      if (LABEL.test(pt.trim())) return true;
    }
    return false;
  }
  // v0.36.519: iframe srcdoc hanya slot bila dokumennya benar-benar kosong (tanpa teks/tautan/media/formulir).
  // srcdoc terisi = isi nyata, menolak; tidak terbaca = menolak juga (salah ke arah aman).
  function srcdocKosong(f) {
    if (!f.hasAttribute || !f.hasAttribute('srcdoc')) return false;
    try {
      var d = f.contentDocument;
      if (!d || !d.body) return true;
      if (d.body.querySelector('a[href],img,picture,video,audio,iframe,object,embed,canvas,svg,form,input,select,textarea,button')) return false;
      var all = d.body.querySelectorAll('*'), lim = Math.min(all.length, 40);
      for (var i = 0; i < lim; i++) {
        try { var bg = d.defaultView.getComputedStyle(all[i]).backgroundImage; if (bg && bg !== 'none') return false; } catch (e) {}
      }
      var st = [d.body], n = 0;
      while (st.length) {
        var e = st.pop();
        if (++n > 200) return false;
        for (var c = e.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) { if ((c.nodeValue || '').trim() && !INERT.test(e.tagName)) return false; }
          else if (c.nodeType === 1 && !INERT.test(c.tagName)) st.push(c);
        }
      }
      return true;
    } catch (e) { return false; }
  }
  function adsInfo(el) { return /(^|\s)adsinfo(\s|${'$'})/.test(typeof el.className === 'string' ? el.className : ''); }
  // v0.36.522: srcdoc HIDUP hanya untuk kotak adsinfo berlabel "Ad": kreatif iklan di dalam (tautan http/gambar/media/latar),
  // tanpa formulir/input/tombol (login/persetujuan menolak), teks tampil pendek, iframe bersarang pemutar/login menolak.
  function srcdocHidup(f) {
    if (!f.hasAttribute || !f.hasAttribute('srcdoc')) return false;
    try {
      var d = f.contentDocument;
      if (!d || !d.body) return false;
      if (d.body.querySelector('form,input,select,textarea,button')) return false;
      var fr = d.body.querySelectorAll('iframe[src]');
      for (var i = 0; i < fr.length; i++) if (KEEP.test(fr[i].getAttribute('src') || '')) return false;
      var kreatif = !!d.body.querySelector('a[href^="http"],img,picture,video,audio,canvas,svg,iframe[src^="http"]');
      if (!kreatif) {
        var all = d.body.querySelectorAll('*'), lim = Math.min(all.length, 40);
        for (var j = 0; j < lim && !kreatif; j++) {
          try { var bg = d.defaultView.getComputedStyle(all[j]).backgroundImage; if (bg && bg !== 'none') kreatif = true; } catch (e) {}
        }
      }
      if (!kreatif) return false;
      var st = [d.body], n = 0, txt = 0;
      while (st.length) {
        var e = st.pop();
        if (++n > 200) return false;
        for (var c = e.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) { if (!INERT.test(e.tagName)) txt += (c.nodeValue || '').trim().length; }
          else if (c.nodeType === 1 && !INERT.test(c.tagName)) st.push(c);
        }
      }
      return txt <= 300;
    } catch (e) { return false; }
  }
  function closeLike(c) {
    var t = (c.textContent || '').trim();
    if (/^(close|tutup|close ad|tutup iklan)${'$'}/i.test(t)) return true; // v0.36.542: tombol "close" polos Sindo
    if (t.length > 2) return false;
    if (/^[x\u2715\u00d7\u2716\u2573]${'$'}/i.test(t)) return true;
    return CLOSE.test(String(c.id || '') + ' ' + (typeof c.className === 'string' ? c.className : '') + ' ' + (c.getAttribute('aria-label') || ''));
  }
  function scriptOnly(el, d) {
    if (d > 3) return false;
    var k = el.childNodes;
    for (var i = 0; i < k.length; i++) {
      var c = k[i];
      if (c.nodeType === 3) { if ((c.nodeValue || '').trim().length) return false; continue; }
      if (c.nodeType !== 1 || INERT.test(c.tagName)) continue;
      if (c.tagName === 'IFRAME') { if (adFrame(c)) continue; return false; }
      if (SPACER.test(c.tagName) && scriptOnly(c, d + 1)) continue;
      return false;
    }
    return true;
  }
  function gptSlot(c) { return /^div-/i.test(String(c.id || '')) && scriptOnly(c, 0); }
  function pseudoWalk(root, hidup) {
    var st = { ok: true, slot: false, n: 0, txt: 0 };
    function walk(el, d) {
      var k = el.childNodes;
      for (var i = 0; i < k.length && st.ok; i++) {
        var c = k[i];
        if (c.nodeType === 3) { var tt = (c.nodeValue || '').trim(); if (tt.length && !LABEL.test(tt) && !furniture(tt)) { st.txt += tt.length; if (!st.tx) st.tx = tt.slice(0, 40); } continue; }
        if (c.nodeType !== 1 || INERT.test(c.tagName)) continue;
        if (++st.n > 80 || d > 6) { st.ok = false; st.why = 'simpul>80 atau dalam>6'; return; }
        var tg = String(c.tagName).toUpperCase();
        var role = c.getAttribute && c.getAttribute('role');
        if (STRUCT.test(tg) || PROSE.test(tg) || (role && ROLE.test(role))) { st.ok = false; st.why = 'tag ' + tg + (role ? ' role=' + role : ''); return; }
        if (tg === 'IFRAME') {
          if (c.hasAttribute && c.hasAttribute('srcdoc')) {
            if (srcdocKosong(c)) st.slot = true;
            else if (hidup && !st.hidup && srcdocHidup(c)) { st.slot = true; st.hidup = 1; } // v0.36.522: satu srcdoc hidup saja
            else { st.ok = false; st.why = 'srcdoc terisi'; }
          } else if (adFrame(c)) st.slot = true; else { st.ok = false; st.why = 'iframe aman'; }
          continue;
        }
        if (tg === 'INS' || isSlot(c) || gptSlot(c)) { st.slot = true; continue; }
        if (label(c)) continue;
        if (STRUCT2.test(tg)) { if (tg === 'BUTTON' && closeLike(c)) continue; st.ok = false; st.why = 'tag ' + tg; return; }
        if (tg === 'A') {
          if (closeLike(c)) continue;
          if (/^https?:/i.test(c.getAttribute('href') || '')) { st.ok = false; st.why = 'tautan http'; return; }
        }
        if (tg === 'IMG') { if (tinyEl(c)) continue; st.ok = false; st.why = 'gambar besar'; return; }
        if (closeLike(c)) continue;
        if (tinyEl(c)) continue;
        walk(c, d + 1);
      }
    }
    walk(root, 0);
    return st;
  }
  // v0.36.421: cangkang luar slot yang sudah runtuh (overlay, header iklan pendek, tombol tutup). emptyShell menolaknya (teks bukan label, tombol),
  // jadi dinilai pseudoWalk: tinggal slot terbungkam + perabot, teks <= 60, tanpa konten. Masuk S.pbox (BUKAN S.wraps: revive wraps memakai
  // emptyShell yang akan membukanya lagi tiap pindai). Naik paling banyak 2 tingkat dari ancestor tersembunyi teratas.
  function shellUp(el) {
    var t = el, p, n = 0;
    while (t.parentElement && t.parentElement.__dumulCol === 1) t = t.parentElement;
    p = t.parentElement;
    while (p && n < 2 && p !== document.body && p !== document.documentElement && !STRUCT.test(p.tagName) && !p.__dumulCol) {
      var role = p.getAttribute && p.getAttribute('role');
      if (role && ROLE.test(role)) break;
      if (p.closest && p.closest('article')) break; // v0.36.540: cangkang di dalam artikel tidak diruntuhkan
      if (promoKept(p)) break; // v0.36.540: pengecualian pengguna di cangkang/anaknya menang
      var r = pseudoWalk(p);
      if (!r.ok || !r.slot || r.txt > 60) break;
      if (!hide(p, 'cangkang')) break;
      S.pbox.push(p);
      p = p.parentElement; n++;
    }
  }
  function scanPseudo(vw, vh) {
    var list;
    try { list = document.body.querySelectorAll(PSQ); } catch (e) { return; }
    var lim = Math.min(list.length, 120);
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (el.__dumulCol || (el.__dumulNoPs && S.runs - el.__dumulNoPs < 3) || STRUCT.test(el.tagName)) continue;
      var role = el.getAttribute && el.getAttribute('role');
      if (role && ROLE.test(role)) continue;
      if (!pseudoLabel(el)) { el.__dumulNoPs = S.runs || 1; continue; }
      try { if (getComputedStyle(el).display === 'none') continue; } catch (e) { continue; }
      var r = pseudoWalk(el, adsInfo(el));
      if (!r.ok || !r.slot || r.txt > 60) { el.__dumulPend = 0; continue; }
      try { var rc = el.getBoundingClientRect(); if (rc.height > vh * 0.9 || rc.width > vw * 1.5) continue;
        if (r.hidup && (rc.width > 760 || rc.height > 620 || rc.width < 50 || rc.height < 30)) continue; } catch (e) {} // v0.36.522: ukuran slot saja
      if (!el.__dumulPend) { el.__dumulPend = S.runs; again(); continue; }
      if (el.__dumulPend >= S.runs) continue;
      if (promoKept(el)) continue; // v0.36.519: pengecualian pengguna di kotak/anaknya menang
      if (hide(el, 'label-css')) { if (r.hidup) el.__dumulHidup = 1; S.pbox.push(el); collapseUp(el); shellUp(el); }
    }
  }
  // v0.36.422: widget MELAYANG di sudut layar yang isinya media pihak ketiga (cam live, kartu "tonton sekarang"), tanpa label "Advertisement"
  // dan tanpa kelas yang bisa ditebak (kelas modul CSS berhash). Dikenali dari BENTUK + ISI: fixed/sticky, z-index tinggi, kecil, menempel
  // ke sudut, isinya hanya gambar/iframe iklan/video pihak ketiga + teks pendek, tanpa formulir dan tanpa media/tautan satu situs.
  // Dua pindai berurutan sebelum disembunyikan, bisa diurungkan (Undo), dikembalikan kalau kemudian berisi teks panjang/formulir.
  var FSAFE = /(chat|support|help|consent|cookie|gdpr|captcha|player|login|modal|dialog|toast|snackbar)/i;
  function hostBase(u) {
    try {
      var a = new URL(u, location.href);
      return /^https?:${'$'}/i.test(a.protocol) ? base(a.hostname.toLowerCase().replace(/^www\./, '')) : '';
    } catch (e) { return ''; }
  }
  function xsite(u) {
    var b = hostBase(u), h = '';
    if (!b || b === base(host)) return false;
    try { h = new URL(u, location.href).hostname; } catch (e) {}
    return !KEEP.test(h);
  }
  function floatWhy(el, vw, vh) {
    var role = el.getAttribute && el.getAttribute('role');
    if (role && ROLE.test(role)) return 'role';
    if (FSAFE.test(String(el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : ''))) return 'nama aman';
    var r = el.getBoundingClientRect();
    if (r.width < 80 || r.height < 40) return 'kecil';
    if (r.width * r.height > 0.4 * vw * vh || r.width > vw * 0.9 || r.height > vh * 0.5) return 'besar';
    if (Math.min(r.left, vw - r.right) > 60 || Math.min(r.top, vh - r.bottom) > 60) return 'bukan sudut';
    var z = NaN;
    try { z = parseInt(getComputedStyle(el).zIndex, 10); } catch (e) {}
    if (!(z >= 1000)) return 'z rendah';
    var q;
    try { q = el.querySelectorAll('img,video,iframe,audio,canvas,input,textarea,select,form,a[href]'); } catch (e) { return 'gagal'; }
    if (q.length > 80) return 'terlalu banyak';
    var cs = 0, vid = 0;
    for (var i = 0; i < q.length; i++) {
      var c = q[i], tg = String(c.tagName).toUpperCase();
      if (tg === 'IFRAME') { if (adFrame(c)) cs++; else return 'iframe aman'; continue; }
      if (tg === 'IMG') {
        var is = c.currentSrc || c.getAttribute('src') || '';
        if (!is || /^data:/i.test(is)) continue;
        if (xsite(is)) cs++; else if (hostBase(is)) return 'gambar situs ini';
        continue;
      }
      if (tg === 'VIDEO') {
        var vs = c.currentSrc || c.getAttribute('src') || '';
        if (!vs) { var sr = c.querySelector('source[src]'); if (sr) vs = sr.getAttribute('src') || ''; }
        if (vs && hostBase(vs)) { if (xsite(vs)) cs++; else return 'video situs ini'; } else vid++;
        continue;
      }
      if (tg === 'A') {
        var hb = hostBase(c.getAttribute('href') || '');
        if (hb && hb === base(host)) return 'tautan situs ini';
        continue;
      }
      return 'tag ' + tg;
    }
    var all = el.querySelectorAll('*'), lim = Math.min(all.length, 15);
    for (var j = 0; j < lim; j++) {
      var bg = '';
      try { bg = getComputedStyle(all[j]).backgroundImage; } catch (e) {}
      var m = bg && /url\(["']?([^"')]+)["']?\)/.exec(bg);
      if (m && xsite(m[1])) cs++;
    }
    if (liveText(el) > 120) return 'teks panjang';
    if (cs < 1 || cs + vid < 2) return 'bukti kurang (pihak ketiga=' + cs + ' video=' + vid + ')';
    return '';
  }
  function scanFloat(vw, vh) {
    var qu = [], seen = 0, d = 0, el, i;
    for (i = 0; i < document.body.children.length && i < 60; i++) qu.push([document.body.children[i], 0, false]);
    while (qu.length && seen < 400) {
      var it = qu.shift();
      el = it[0]; d = it[1]; seen++;
      if (el.nodeType !== 1 || el.__dumulCol || INERT.test(el.tagName) || STRUCT.test(el.tagName)) continue;
      var pos = '';
      try { pos = getComputedStyle(el).position; } catch (e) { continue; }
      var fl = pos === 'fixed' || pos === 'sticky' || (it[2] && pos === 'absolute');
      if (fl) {
        var why = '';
        try { why = floatWhy(el, vw, vh); } catch (e) { why = 'gagal'; }
        el.__dumulFw = why;
        if (!why) {
          if (!el.__dumulFp) { el.__dumulFp = S.runs || 1; again(); continue; } // v0.36.548: melayang juga dua pindai, jangan menggantung di halaman diam
          if (el.__dumulFp >= S.runs) continue;
          if (hide(el, 'melayang')) S.fbox.push(el);
          continue;
        }
        el.__dumulFp = 0;
      }
      if (d < 3) {
        var ch = el.children;
        for (var k = 0; k < ch.length && k < 40; k++) qu.push([ch[k], d + 1, it[2] || fl]);
      }
    }
  }
  // v0.36.514: promo rumah ("baca dengan sedikit iklan") dipromosikan dari bayangan 512-513 ke collapse, syaratnya SEMPIT:
  // frasa promo + kotak sticky/fixed + teks <= 240 huruf + ada aksi + di luar artikel + tanpa media/formulir. kept menang,
  // izin per situs menang di CosmeticJs.build (collapse tidak dipasang), bisa diurungkan dan dihidupkan lagi revive() bila isi berubah.
  var PROMO = /(sedikit|minim|tanpa|bebas)\s+iklan|iklan\s+(yang\s+)?(lebih\s+)?sedikit|(fewer|less|without|no)\s+ads\b|\bad[- ]free\b/i;
  var PROMOMEDIA = 'img,picture,video,audio,iframe,object,embed,canvas,svg,form,input,select,textarea';
  function promoTxt(e) { return (e.textContent || '').replace(/[\s\u00a0]+/g, ' ').trim(); }
  function promoKept(box) {
    if (box.__dumulCss === 2) return true;
    if (window.__dumulKept && window.__dumulKept(box)) return true;
    try {
      var all = box.querySelectorAll('*'), lim = Math.min(all.length, 60);
      for (var i = 0; i < lim; i++) if (all[i].__dumulCss === 2 || (window.__dumulKept && window.__dumulKept(all[i]))) return true;
    } catch (e) {}
    return false;
  }
  function promoOk(box) {
    if (!box || box === document.body || box === document.documentElement || STRUCT.test(box.tagName)) return false;
    var role = box.getAttribute && box.getAttribute('role');
    if (role && ROLE.test(role)) return false;
    var pos = '';
    try { pos = getComputedStyle(box).position; } catch (e) { return false; }
    if (pos !== 'sticky' && pos !== 'fixed') return false;
    if (box.closest && box.closest('article')) return false;
    var t = promoTxt(box);
    if (t.length > 240 || !PROMO.test(t)) return false;
    try {
      if (box.querySelector(PROMOMEDIA) || box.querySelector('article,main,nav,header,footer')) return false;
      var act = box.querySelectorAll('a[href],button,[role=button]').length + (box.closest('a[href],button') ? 1 : 0);
      if (!act) return false;
    } catch (e) { return false; }
    return !promoKept(box);
  }
  function scanPromo() {
    var tw;
    try { tw = document.createTreeWalker(document.body, 4, null); } catch (e) { return; }
    var tn, k = 0, done = [];
    while ((tn = tw.nextNode()) && k++ < 8000 && done.length < 4) {
      if (!/iklan|\bads?\b|ad-free/i.test(tn.nodeValue || '')) continue;
      var he = tn.parentElement, t = '';
      for (var i = 0; he && i < 3; he = he.parentElement, i++) {
        t = promoTxt(he);
        if (t.length > 160 || PROMO.test(t)) break;
      }
      if (!he || INERT.test(he.tagName) || he.tagName === 'TEXTAREA' || !PROMO.test(t)) continue;
      var box = he, pos = '';
      for (var j = 0; j < 8; j++) {
        try { pos = getComputedStyle(box).position; } catch (e) { pos = ''; }
        if (pos === 'fixed' || pos === 'sticky') break;
        var up = box.parentElement;
        if (!up || up === document.body || promoTxt(up).length > 240) break;
        box = up;
      }
      if (done.indexOf(box) >= 0) continue;
      done.push(box);
      if (box.__dumulCol) continue;
      var shown = false;
      try { var cs = getComputedStyle(box); shown = cs.display !== 'none' && cs.visibility !== 'hidden' && box.getClientRects().length > 0; } catch (e) {}
      if (!shown || !promoOk(box)) continue;
      if (hide(box, 'promo')) { S.rbox.push(box); collapseUp(box); } // pembungkus kosongnya ikut runtuh
    }
  }
  // v0.36.539: kotak kelas ads-slot* kosong (Detik #MgSlot.ads-slot--mb fixed 320x510 tanpa label/teks) tidak kena selektor
  // slot dan tidak punya label pemicu. Kelasnya sinyalnya; isinya tetap dinilai pseudoWalk: teks perabot saja, tanpa tautan
  // http/gambar besar/formulir/prosa, dua pindai berurutan, kept menang, masuk pbox (revive/Undo ikut).
  function scanAdsSlot(vw, vh) {
    var list;
    try { list = document.body.querySelectorAll('[class*="ads-slot"]'); } catch (e) { return; }
    var lim = Math.min(list.length, 60);
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (el.__dumulCol || STRUCT.test(el.tagName)) continue;
      var role = el.getAttribute && el.getAttribute('role');
      if (role && ROLE.test(role)) continue;
      if (el.closest && el.closest('article')) continue;
      try { if (getComputedStyle(el).display === 'none') continue; } catch (e) { continue; }
      var r = pseudoWalk(el);
      if (!r.ok || r.txt > 60 || (!r.slot && r.txt > 0)) { el.__dumulPend2 = 0; continue; }
      try { var rc = el.getBoundingClientRect(); if (rc.width < 50 || rc.height < 30 || rc.height > vh * 1.5 || rc.width > vw * 1.5) continue; } catch (e) { continue; }
      if (!el.__dumulPend2) { el.__dumulPend2 = S.runs || 1; again(); continue; }
      if (el.__dumulPend2 >= S.runs) continue;
      if (promoKept(el)) continue;
      if (hide(el, 'ads-slot')) { S.pbox.push(el); collapseUp(el); shellUp(el); }
    }
  }
  // v0.36.546: parallax Okezone (Diagnosa WA0002 collapse disembunyikan=12, ads-mega sudah cangkang runtuh,
  // label teks=0): layar putih kosong + bilah "Scroll kebawah untuk membaca artikel" tetap makan layar karena
  // frasa Indonesia itu bukan perabot yang dikenal dan tidak ada label pemicu. Frasa scroll/gulir persis jadi
  // pemicu pengganti label, syaratnya tetap sempit: kotak leluhur (atau saudara tepat sebelum bilah frasa)
  // isinya HANYA slot runtuh/iklan + perabot (pseudoWalk, teks non-perabot <= 60), lebar >= separuh layar,
  // tinggi 80..1,5 layar, di luar artikel, dua pindai berurutan, kept menang, revive/Undo ikut pbox.
  // Artikel/konten/formulir/media/tautan http di dalam kotak = pseudoWalk menolak, tidak disentuh.
  function scanScroll(vw, vh) {
    var tw;
    try { tw = document.createTreeWalker(document.body, 4, null); } catch (e) { return; }
    var n = 0, tn, cand = 0, seen = 0, skip = 0, why = '';
    while ((tn = tw.nextNode()) && n < 40000 && cand < 20) {
      n++;
      var v = tn.nodeValue;
      // v0.36.547: sama seperti scanLabels, cap sesudah normalisasi; bilah Okezone berpadding
      // (mentah > 60) tidak pernah jadi kandidat dan Diagnosa tidak mencatat apa-apa.
      if (!v || v.length > 512) continue;
      var tr = v.replace(/[\s\u00a0]+/g, ' ').trim();
      if (tr.length > 60 || !furniture(tr) || !/scroll|gulir/i.test(tr)) continue;
      seen++;
      var he = tn.parentElement;
      if (!he || he.__dumulCol || INERT.test(he.tagName) || STRUCT.test(he.tagName)) { skip++; why = 'induk tidak layak'; continue; }
      if (hiddenAnc(he)) { skip++; why = 'tersembunyi'; continue; }
      if (he.closest && he.closest('article')) { skip++; why = 'di artikel'; continue; }
      cand++;
      var cur = he, box = null, bar = he, up = 0;
      while (cur && up < 4 && cur !== document.body && cur !== document.documentElement && !STRUCT.test(cur.tagName)) {
        if ((cur.textContent || '').replace(/[\s\u00a0]+/g, ' ').trim() === tr) bar = cur;
        var r = pseudoWalk(cur);
        if (r.ok && r.slot && r.txt <= 60) box = cur;
        cur = cur.parentElement; up++;
      }
      var target = box, alsoBar = null;
      if (!target && bar.previousElementSibling) {
        var sib = bar.previousElementSibling;
        if (!sib.__dumulCol && !STRUCT.test(sib.tagName) && !(sib.closest && sib.closest('article'))) {
          var rs = pseudoWalk(sib);
          if (rs.ok && rs.slot && rs.txt <= 60) { target = sib; alsoBar = bar; }
        }
      }
      if (!target) { why = 'tanpa target slot+perabot'; continue; }
      try {
        var rc = target.getBoundingClientRect();
        if (rc.width < vw * 0.5 || rc.width > vw * 1.5 || rc.height < 80 || rc.height > vh * 1.5) { why = 'ukuran ' + Math.round(rc.width) + 'x' + Math.round(rc.height); continue; }
      } catch (e) { why = 'ukuran gagal'; continue; }
      if (promoKept(target) || (alsoBar && promoKept(alsoBar))) { why = 'kept'; continue; }
      if (!target.__dumulPend3) { target.__dumulPend3 = S.runs || 1; why = 'menunggu pindai kedua'; again(); continue; }
      if (target.__dumulPend3 >= S.runs) { why = 'menunggu pindai kedua'; continue; }
      if (hide(target, 'parallax-scroll')) {
        S.pbox.push(target);
        if (alsoBar && hide(alsoBar, 'parallax-scroll')) S.pbox.push(alsoBar);
        collapseUp(target); shellUp(target);
        why = 'runtuh';
      }
    }
    S.scr = { n: n, seen: seen, cand: cand, skip: skip, why: why };
  }
  // v0.36.543: sisa Missav tanpa label/selektor (Diagnosa WA0045: collapse runs=14 disembunyikan=0). Tiga pemicu sempit
  // pengganti label, semuanya bentuk terbukti + menetap >= 3,9 dtk di dua pindai (pelajaran 438: kerangka loading):
  // (a) iframe ukuran baku iklan, path /smartpop/ lintas situs: jaringan sudah memvonisnya (PATH_HINTS 538), elemennya saja
  //     yang tertinggal; (b) iframe ukuran baku about:blank/tanpa src yang dokumennya kosong atau hanya berisi iframe iklan
  //     lintas situs (slot pembungkus kreatif yang diblokir); (c) banner fixed sudut bawah tanpa teks, tepat satu tautan
  //     lintas situs, tanpa formulir/media/tombol selain tutup. Widget hidup (KEEP) dan iframe lintas generik ukuran baku
  //     (wilayah SWEEP_JS opt-in) tidak disentuh; kept menang, revive menilai isi lagi, Undo ikut saved.
  var ADSIZES = [[300,250],[336,280],[728,90],[970,90],[970,250],[320,50],[320,100],[300,600],[160,600],[120,600],[468,60],[300,50],[250,250],[300,100],[980,120]];
  function adSize(w, h) {
    for (var i = 0; i < ADSIZES.length; i++) if (Math.abs(w - ADSIZES[i][0]) <= 2 && Math.abs(h - ADSIZES[i][1]) <= 2) return true;
    return false;
  }
  function frameName(el) {
    return String(el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '') + ' ' +
      String(el.getAttribute('name') || '') + ' ' + String(el.getAttribute('title') || '') + ' ' + String(el.getAttribute('aria-label') || '');
  }
  function blankSlot(f) {
    try {
      var d = f.contentDocument;
      if (!d || !d.body) return false;
      if (d.body.querySelector('a[href],img,picture,video,audio,object,embed,canvas,svg,form,input,select,textarea,button')) return false;
      var fr = d.body.querySelectorAll('iframe');
      for (var i = 0; i < fr.length; i++) if ((fr[i].hasAttribute && fr[i].hasAttribute('srcdoc')) || !adFrame(fr[i])) return false;
      var all = d.body.querySelectorAll('*'), lim = Math.min(all.length, 40);
      for (var j = 0; j < lim; j++) {
        try { var bg = d.defaultView.getComputedStyle(all[j]).backgroundImage; if (bg && bg !== 'none') return false; } catch (e) {}
      }
      var st = [d.body], n = 0;
      while (st.length) {
        var e = st.pop();
        if (++n > 200) return false;
        for (var c = e.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) { if ((c.nodeValue || '').trim() && !INERT.test(e.tagName)) return false; }
          else if (c.nodeType === 1 && !INERT.test(c.tagName)) st.push(c);
        }
      }
      return true;
    } catch (e) { return false; }
  }
  // v0.36.547: ringkasan isi iframe about:blank ukuran baku yang DITOLAK blankSlot (bokepking 300x250
  // a=1 img=1), buat syarat sempit 548. Host+path saja, query/fragment/userinfo tidak pernah dicatat;
  // skema bukan http hanya disebut namanya. Nol vonis baru, hanya Diagnosa.
  function urlRingkas(u) {
    try {
      var a = new URL(u, location.href);
      if (!/^https?:$/i.test(a.protocol)) return a.protocol.replace(':', '');
      return a.hostname.toLowerCase().replace(/^www\./, '') + a.pathname.slice(0, 60);
    } catch (e) { return '?'; }
  }
  function blankWhy(f) {
    try {
      var d = f.contentDocument;
      if (!d || !d.body) return 'dokumen tidak terbaca';
      var a = d.body.querySelectorAll('a[href]'), im = d.body.querySelectorAll('img[src]'), fr = d.body.querySelectorAll('iframe');
      var out = 'a=' + a.length + ' img=' + im.length + ' iframe=' + fr.length;
      if (a.length) out += ' href=' + urlRingkas(a[0].getAttribute('href') || '');
      if (im.length) out += ' imgSrc=' + urlRingkas(im[0].getAttribute('src') || '');
      var tx = (d.body.innerText || '').replace(/\s+/g, ' ').trim();
      if (tx) out += ' teks=' + tx.length;
      if (d.body.querySelector('form,input,select,textarea,button,video,audio,canvas,svg,picture')) out += ' media/formulir';
      return out;
    } catch (e) { return 'dokumen tidak terbaca'; }
  }
  function frameSlotWhy(f) {
    if (f.hasAttribute && f.hasAttribute('srcdoc')) return '';
    var nm = frameName(f);
    if (KEEP.test(nm) || FSAFE.test(nm)) return '';
    var src = f.getAttribute('src') || '';
    if (!src || /^about:/i.test(src)) return blankSlot(f) ? 'iframe-kosong' : '';
    var path = '';
    try { path = new URL(src, location.href).pathname; } catch (e) {}
    if (path.indexOf('/smartpop/') >= 0 && adFrame(f)) return 'iframe-smartpop';
    return '';
  }
  function settled(el, at, pend) {
    if (!el[at]) { el[at] = Date.now(); el[pend] = S.runs || 1; setTimeout(sched, 4100); return false; }
    return el[pend] < S.runs && Date.now() - el[at] >= 3900;
  }
  function scanFrames(vw, vh) {
    var list;
    try { list = document.body.querySelectorAll('iframe'); } catch (e) { return; }
    var lim = Math.min(list.length, 120), frm = [];
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (el.__dumulCol) continue;
      var why = '', rc = null;
      try {
        if (getComputedStyle(el).display !== 'none') { rc = el.getBoundingClientRect(); if (adSize(Math.round(rc.width), Math.round(rc.height))) why = frameSlotWhy(el); }
      } catch (e) {}
      if (!why) {
        el.__dumulFrameAt = 0;
        // v0.36.547: iframe about:blank ukuran baku yang ditolak dicatat isinya (maks 4) buat 548
        try {
          var src0 = el.getAttribute('src') || '';
          if (rc && frm.length < 4 && !el.hasAttribute('srcdoc') && (!src0 || /^about:/i.test(src0))) {
            frm.push(Math.round(rc.width) + 'x' + Math.round(rc.height) + ' ' + blankWhy(el));
          }
        } catch (e) {}
        continue;
      }
      if (promoKept(el)) continue;
      var par = el.parentElement;
      if (par && par !== document.body && par.children.length <= 8 && promoKept(par)) continue;
      if (!settled(el, '__dumulFrameAt', '__dumulFramePend')) continue;
      if (hide(el, why)) { el.__dumulFrame = 1; S.pbox.push(el); collapseUp(el); shellUp(el); }
    }
    S.frm = frm;
  }
"""
    private const val COLLAPSE_JS_2 = """  // v0.36.547: bannerContentOk/bannerOk jadi versi why ('' = lolos) supaya Diagnosa mencatat penolak
  // persis banner fixed Missav (fbox=0 tanpa sebab); syaratnya sendiri tidak berubah satu pun.
  function bannerContentWhy(el) {
    var role = el.getAttribute && el.getAttribute('role');
    if (role && ROLE.test(role)) return 'role';
    var nm = String(el.id || '') + ' ' + (typeof el.className === 'string' ? el.className : '');
    if (FSAFE.test(nm)) return 'nama aman';
    try {
      var semua = el.querySelectorAll('*').length;
      if (semua > 40) return 'simpul ' + semua;
      var med = el.querySelector('form,input,textarea,select,video,audio,iframe,object,embed,canvas,svg,picture');
      if (med) return 'media/formulir ' + med.tagName.toLowerCase();
      var btns = el.querySelectorAll('button');
      for (var b = 0; b < btns.length; b++) if (!closeLike(btns[b])) return 'tombol bukan tutup';
      var links = el.querySelectorAll('a[href]'), cross = 0;
      for (var i = 0; i < links.length; i++) {
        var href = links[i].getAttribute('href') || '', hb = hostBase(href);
        if (hb && hb !== base(host)) { if (KEEP.test(href)) return 'tautan aman'; cross++; }
        else if (hb) return 'tautan situs ini';
        else if (!closeLike(links[i])) return 'tautan bukan tutup';
      }
      if (cross !== 1) return 'tautan lintas ' + cross;
      var txt = liveText(el);
      for (var c = 0; c < btns.length; c++) txt -= (btns[c].textContent || '').trim().length; // teks tombol tutup bukan isi
      return txt <= 0 ? '' : 'teks ' + txt;
    } catch (e) { return 'gagal'; }
  }
  function bannerContentOk(el) { return !bannerContentWhy(el); }
  function bannerWhy(el, vw, vh) {
    if (!el || el === document.body || el.__dumulCol || STRUCT.test(el.tagName)) return 'bukan kandidat';
    if (el.closest && el.closest('article,nav,header,footer')) return 'leluhur artikel/nav/header/footer';
    var pos = '';
    try { pos = getComputedStyle(el).position; } catch (e) { return 'gagal'; }
    if (pos !== 'fixed') return 'posisi ' + pos;
    var r = el.getBoundingClientRect();
    if (r.width < 180 || r.width > vw * 0.98 || r.height < 50 || r.height > 170) return 'ukuran ' + Math.round(r.width) + 'x' + Math.round(r.height);
    if (vh - r.bottom > 60 || r.top < vh * 0.35 || Math.min(r.left, vw - r.right) > 60) return 'bukan sudut bawah';
    return bannerContentWhy(el);
  }
  function bannerOk(el, vw, vh) { return !bannerWhy(el, vw, vh); }
  function scanBanner(vw, vh) {
    var pts = [[0.97,0.97],[0.03,0.97],[0.5,0.97],[0.97,0.85],[0.03,0.85]], done = [], ban = [], banEl = [];
    for (var pi = 0; pi < pts.length; pi++) {
      var stack = [];
      try { stack = document.elementsFromPoint(pts[pi][0] * vw, pts[pi][1] * vh); } catch (e) { return; }
      for (var si = 0; si < stack.length && si < 6; si++) {
        var cur = stack[si], hops = 0;
        while (cur && hops < 5 && cur !== document.body && cur !== document.documentElement) {
          hops++;
          if (done.indexOf(cur) >= 0) break;
          var bw = bannerWhy(cur, vw, vh);
          if (!bw) {
            done.push(cur);
            if (promoKept(cur)) { if (ban.length < 4) ban.push(describe(cur) + ' kept'); }
            else if (!settled(cur, '__dumulBannerAt', '__dumulBannerPend')) { if (ban.length < 4) ban.push(describe(cur) + ' menunggu menetap'); }
            else if (hide(cur, 'banner-melayang')) { cur.__dumulBanner = 1; S.fbox.push(cur); }
            break;
          }
          // v0.36.547: hanya kandidat fixed yang dicatat sebab tolaknya (maks 4, sekali per elemen);
          // leluhur static/absolute di atasnya bukan kandidat dan hanya mengotori Diagnosa.
          if (bw.indexOf('posisi ') !== 0 && ban.length < 4 && banEl.indexOf(cur) < 0) { banEl.push(cur); ban.push(describe(cur) + ' tolak=' + bw); }
          cur = cur.parentElement;
        }
      }
    }
    S.ban = ban;
  }
  function sideLabels(el) {
    var a = [el.previousElementSibling, el.nextElementSibling];
    for (var i = 0; i < a.length; i++) {
      if (a[i] && !a[i].__dumulCol && label(a[i])) hide(a[i], 'label');
    }
  }
  // v0.36.419: teks yang benar-benar tampil: simpul teks selain di dalam script/style/dst. (textContent ikut menghitung isi script GPT)
  function liveText(el) {
    var n = 0, len = 0, tw, tn;
    try { tw = document.createTreeWalker(el, 4, null); } catch (e) { return 0; }
    while ((tn = tw.nextNode()) && n < 200) {
      n++;
      var pe = tn.parentElement;
      if (pe && INERT.test(pe.tagName)) continue;
      var v = (tn.nodeValue || '').trim();
      if (v.length && !LABEL.test(v) && !furniture(v)) len += v.length;
    }
    return len;
  }
  function revive() {
    var keep = [];
    for (var i = 0; i < S.wraps.length; i++) {
      if (emptyShell(S.wraps[i])) keep.push(S.wraps[i]); else unhide(S.wraps[i]);
    }
    S.wraps = keep;
    var kl = [];
    for (var j = 0; j < S.lbox.length; j++) {
      var b = S.lbox[j];
      // v0.36.540: revive dinilai dengan kriteria yang sama seperti hide (adOnly). Teks kecil di dalam slot
      // (mis. "Close" di parallax Detik) bukan konten; sebelumnya liveText>0 menghidupkan kotaknya lagi dan
      // label bertanda selesai tidak pernah meruntuhkannya kembali. Isi jadi konten/formulir/media aman =
      // adOnly menolak = kotak kembali tampil.
      var live = !adOnly(b).ok;
      if (live) unhide(b); else kl.push(b);
    }
    S.lbox = kl;
    var kp = [];
    for (var m = 0; m < S.pbox.length; m++) {
      var pb = S.pbox[m], plive = false;
      try { if (liveText(pb) > 60) plive = true; } catch (e) {}
      try { if (!plive && pb.querySelector(MEDIAQ + ',a[href^="http"]')) plive = true; } catch (e) {}
      if (!plive && pb.__dumulHidup) { var rr = pseudoWalk(pb, true); if (!rr.ok || !rr.slot || rr.txt > 60) plive = true; } // v0.36.522: isi berubah jadi bukan slot = kembali
      // iframe pihak ketiga = bukti slot (pseudoWalk menyembunyikannya), jadi hanya iframe satu situs/pemutar yang menghidupkan lagi
      try {
        var fr = pb.querySelectorAll('iframe');
        for (var f = 0; f < fr.length && !plive; f++) {
          if (fr[f].hasAttribute && fr[f].hasAttribute('srcdoc')) { if (!srcdocKosong(fr[f]) && !pb.__dumulHidup) plive = true; } // v0.36.519/522: srcdoc terisi menghidupkan lagi, kecuali kotak hidup yang memang diruntuhkan karena itu
          else if (fr[f].getAttribute('src')) { if (!adFrame(fr[f])) plive = true; }
        }
      } catch (e) {}
      try {
        var im = pb.querySelectorAll('img[src]');
        for (var n = 0; n < im.length && !plive; n++) if (im[n].naturalWidth > 40) plive = true;
      } catch (e) {}
      if (!plive && pb.__dumulFrame && !frameSlotWhy(pb)) plive = true; // v0.36.543: slot iframe terisi konten/pemutar = kembali
      if (plive) { unhide(pb); pb.__dumulPend = 0; pb.__dumulFrameAt = 0; } else kp.push(pb);
    }
    S.pbox = kp;
    var kf = [];
    for (var u = 0; u < S.fbox.length; u++) {
      var fb = S.fbox[u], flive = false;
      try { if (liveText(fb) > 160) flive = true; } catch (e) {}
      try { if (!flive && fb.querySelector('input,textarea,select,form,audio,canvas')) flive = true; } catch (e) {}
      if (!flive && fb.__dumulBanner && !bannerContentOk(fb)) flive = true; // v0.36.543: banner berteks/berformulir = kembali
      if (flive) { unhide(fb); fb.__dumulFp = 0; fb.__dumulBannerAt = 0; } else kf.push(fb);
    }
    S.fbox = kf;
    var kr = [];
    for (var w = 0; w < S.rbox.length; w++) {
      if (promoOk(S.rbox[w])) kr.push(S.rbox[w]); else unhide(S.rbox[w]); // v0.36.514: isi berubah jadi konten nyata = kembali
    }
    S.rbox = kr;
    var kg = [];
    for (var y = 0; y < S.gbox.length; y++) {
      var gb = S.gbox[y], glive = false; // v0.36.551: saudara owl gaze jadi konten nyata = kembali
      try { if (liveText(gb) > 60) glive = true; } catch (e) {}
      try { if (!glive && gb.querySelector('form,input,textarea,select,video,audio,canvas')) glive = true; } catch (e) {}
      try {
        var gim = gb.querySelectorAll('img[src]');
        for (var gi = 0; gi < gim.length && !glive; gi++) if (gim[gi].naturalWidth > 40) glive = true;
      } catch (e) {}
      if (glive) unhide(gb); else kg.push(gb);
    }
    S.gbox = kg;
  }
  function scan() {
    if (S.off || !document.body) return;
    var list;
    try { list = document.querySelectorAll(q); } catch (e) { return; }
    revive();
    var lim = Math.min(list.length, 300);
    for (var i = 0; i < lim; i++) {
      var el = list[i];
      if (STRUCT.test(el.tagName)) continue;
      var role = el.getAttribute && el.getAttribute('role');
      if (role && ROLE.test(role)) continue;
      try { if (el.querySelector('video,audio,object,embed,input,select,textarea,form,canvas')) continue; } catch (e) {}
      try { if (!el.__dumulCol && getComputedStyle(el).display !== 'none') hide(el, 'slot-aktif'); } catch (e) {}
      sideLabels(el);
      collapseUp(el);
      // v0.36.540: cangkang luar slot biasa ikut dinilai (Sindo div.warp-ads-paralax fixed berteks "close":
      // slot dalamnya runtuh, pembungkus kosongnya tertinggal makan layar). shellUp syaratnya sempit:
      // pseudoWalk lolos, ada slot runtuh di dalam, teks <= 60, luar artikel, kept menang.
      // v0.36.542: pemicunya bukan hanya el yang disembunyikan collapse sendiri. Di Sindo slot dalamnya
      // runtuh lewat wrap collapseUp / CSS kosmetik, el-nya sendiri tidak __dumulCol, jadi shellUp tidak
      // pernah terpanggil (harness 540 menyembunyikan el langsung, beda dari DOM nyata). Nilai juga bila
      // el/leluhurnya tersembunyi collapse atau display:none dari CSS.
      var col = false, anc = el;
      while (anc) { if (anc.__dumulCol) { col = true; break; } anc = anc.parentElement; }
      if (!col) { try { col = getComputedStyle(el).display === 'none'; } catch (e) {} }
      if (col) shellUp(el);
    }
    try { scanLabels(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {}
    try { scanPseudo(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {}
    try { scanFloat(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {}
    try { scanPromo(); } catch (e) {} // v0.36.514
    try { scanAdsSlot(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {} // v0.36.539
    try { scanScroll(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {} // v0.36.546
    try { scanFrames(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {} // v0.36.543
    try { scanBanner(window.innerWidth || 1, window.innerHeight || 1); } catch (e) {} // v0.36.543
    try { owlWatch(); } catch (e) {} // v0.36.551: situs memasang lagi properti/tampilan owl gaze = pasang lagi
  }
  // v0.36.548: syarat "dua pindai" dulu hanya maju kalau halaman kebetulan berubah lagi; di halaman yang diam
  // kandidatnya menggantung. Sekarang pindai keduanya dijadwalkan sendiri (tetap dibatasi 30 pindai di sched).
  var againTimer = 0;
  function again() { if (againTimer) return; againTimer = setTimeout(function () { againTimer = 0; sched(); }, 1600); }
  // v0.36.548: untuk Diagnosa, apa yang menempati kotak kosong di tengah atas layar + vonis pseudoWalk tiap leluhur.
  // Hanya tag/id/kelas dan ukuran, tidak mengubah apa pun.
  window.__dumulBlankWhy = function () {
    var out = [];
    try {
      var el = document.elementFromPoint((window.innerWidth || 2) / 2, (window.innerHeight || 3) / 3);
      for (var i = 0; el && i < 7 && el !== document.body && el !== document.documentElement; el = el.parentElement, i++) {
        var rc = el.getBoundingClientRect(), cs = getComputedStyle(el), r = pseudoWalk(el);
        out.push(describe(el) + ' ' + Math.round(rc.width) + 'x' + Math.round(rc.height) + ' pos=' + cs.position
          + ' minH=' + cs.minHeight + ' padT=' + cs.paddingTop + ' anak=' + el.children.length
          + ' ok=' + r.ok + ' slot=' + r.slot + ' teks=' + r.txt + (r.why ? ' sebab=' + r.why : ''));
      }
    } catch (e) { out.push('gagal: ' + e.message); }
    return out;
  };

  // v0.36.549: bayangan ruang kosong atas (bedah ABPindo rc/:style). Diagnosa saja, nol mutasi: celah direkam
  // otomatis 2/6/12 dtk sesudah skrip jalan (bukan saat Diagnosa diklik, posisi scroll saat itu menipu),
  // koordinat dokumen rect.top+scrollY. Konten bermakna = teks bukan LABEL/furniture() dan bukan fixed,
  // atau img/video besar; perabot di dalam celah dihitung, bukan dihitung konten. Penyebab ditelusuri dari
  // konten pertama ke leluhur (padding/margin/top/min-height) + saudara sebelumnya (spacer/slot kosong).
  // Kelas dikenal (content-wrap/wrap-all/t480/hasBillboard) cuma label pembanding, tidak ikut keputusan calon.
  function gapPx(v) { var n = parseFloat(v); return isFinite(n) ? Math.round(n) : 0; }
  function gapFixed(e) {
    for (var n = e; n && n.nodeType === 1; n = n.parentElement) {
      try { var cs = getComputedStyle(n); if (cs.position === 'fixed' || cs.opacity === '0') return true; } catch (x) { return true; }
    }
    return false;
  }
  function gapShown(e) {
    try {
      var cs = getComputedStyle(e);
      if (cs.display === 'none' || cs.visibility === 'hidden') return false;
      var r = e.getBoundingClientRect();
      return r.width > 0 && r.height > 0 && r.right > 0 && r.left < (window.innerWidth || 1); // di luar layar (skip link, laci) bukan konten
    } catch (x) { return false; }
  }
  // v0.36.550: probe saudara ruang kosong. Semua saudara tinggi >= 80px sebelum konten pertama dicatat,
  // termasuk slot yang isinya CLOSE AD + SCROLL sekaligus (probe 549 melewatkannya karena teksnya bukan
  // kosong/label persis). Yang dicatat tag/id/kelas + h/topDok + token perabot yang dikenal saja; teks isi
  // tidak pernah dicetak, cuma kelasnya (kosong/perabot/campuran/isi). Revisi 550: teks diambil sambil
  // melewati SCRIPT/STYLE/NOSCRIPT/TEMPLATE, spasi dirapikan dulu baru dipotong 2000 (indentasi/script
  // panjang tidak lagi menggeser label); kandidat dikumpulkan semua, 8 tertinggi yang dicatat urut topDok;
  // elemen kecil/tak tampil tidak menghabiskan jatah, batas periksa mentah 500 ditandai bila tercapai.
  function gapSiblingText(sib) {
    var pieces = [], total = 0, stack = [sib], seen = 0;
    while (stack.length && total < 2000 && seen++ < 500) {
      var nd = stack.pop();
      if (!nd) continue;
      if (nd.nodeType === 3) {
        var piece = String(nd.nodeValue || '').replace(/[\s\u00a0]+/g, ' ').trim();
        if (piece) { pieces.push(piece); total += piece.length + 1; }
        continue;
      }
      if (nd.nodeType !== 1 || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(nd.tagName)) continue;
      var kids = nd.childNodes || [];
      for (var ki = kids.length - 1; ki >= 0; ki--) stack.push(kids[ki]);
    }
    var st = pieces.join(' ').slice(0, 2000).trim();
    if (st.length < 3) return 'kosong';
    var toks = [], rest = ' ' + st + ' ';
    var pats = [[/scroll to continue( with content)?/i, 'scroll-continue'], [/close ads?/i, 'close-ad'],
      [/(scroll|gulir) ke ?bawah untuk (membaca|melanjutkan)( artikel| konten)?/i, 'scroll-bawah'],
      [/(gulir|scroll) untuk melanjutkan( konten)?/i, 'gulir-lanjut'], [/advertisements?/i, 'advertisement'],
      [/sponsored|promoted/i, 'sponsored'], [/tutup iklan/i, 'tutup-iklan'], [/ad ?choices/i, 'adchoices'],
      [/\biklan\b/i, 'iklan']];
    for (var i = 0; i < pats.length && toks.length < 4; i++) {
      if (pats[i][0].test(rest)) { toks.push(pats[i][1]); rest = rest.replace(new RegExp(pats[i][0].source, 'gi'), ' '); }
    }
    if (!toks.length) return 'isi';
    return (rest.replace(/[^A-Za-z0-9]+/g, '').length < 3 ? 'perabot' : 'campuran') + ':' + toks.join('+');
  }
  // v0.36.551: promosi owl gaze, revisi pengaman. Keputusan hanya dari bentuk celah + sebab properti/saudara
  // + bukti iklan yang MENEMPEL pada elemen penyebab (slot runtuh/perabot di dalam atau tepat di sebelah
  // elemen berproperti itu (slot sebelah saja tanpa perabot belum bukti), bukan di mana saja sebelum
  // konten: slot runtuh di atas hero tidak membuktikan
  // margin hero-nya ruang iklan); kelas dikenal tetap label saja, tidak ada nama domain, tidak ada cabut
  // kelas. Syarat sempit: celah >= 180 dan >= 20% layar menetap dua rekaman berurutan dengan tanda sebab
  // yang sama. Saudara perabot diruntuhkan DULU lalu celah diukur ulang; properti hanya disentuh bila
  // jumlahnya menjelaskan >= separuh celah SESUDAH saudara runtuh (adanya saudara tidak lagi melewati
  // syarat separuh). Offset yang memberi ruang header fixed/sticky di atas tidak dinolkan membabi buta:
  // pengurangan total dibatasi celah dikurangi tinggi header, jadi konten tidak naik ke bawah header.
  // Sebab yang berubah antar rekaman (Sindo: top 480 dulu, padding-top 173 menyusul) tidak menggantung:
  // status menunggu dan selesai bertindak sama-sama menjadwalkan rekaman ulang sendiri (dibatasi), jadi
  // rekaman keempat dst. ada walau preset 2/6/12 dtk habis. Elemen yang dinetralisasi/diruntuhkan diawasi
  // MutationObserver atribut style, margin yang dipasang lagi situs (mis. detik ke-13, tanpa mutasi anak)
  // dinetralisasi lagi. Hero/spacer sah tanpa bukti menempel, pushdown sesaat, sticky/paywall/video/
  // login/carousel berkelas banner tidak disentuh. Revisi2: pasang-ulang owlWatch dibatasi 3 kali per
  // elemen lalu menyerah dan dicatat Diagnosa (observer situs yang menjaga margin-nya tidak boleh diajak
  // loop tanpa akhir); header fixed/sticky dicari juga lewat titik tepi atas + header/nav/[role=banner]
  // supaya header sesudah 3000 elemen tetap terbaca tanpa memindai semua elemen. Risiko sadar yang
  // diterima: hero sah tepat di bawah slot iklan berparabot masih bisa kena netralisasi margin-nya,
  // karena dari DOM bentuknya sama dengan ruang iklan Okezone/Sindo; memperketat bukti sampai hero itu
  // lolos akan meloloskan dua situs itu juga, jadi jalannya Undo, bukan pagar baru.
  function owlContains(a, e) { for (var n = e; n; n = n.parentElement) if (n === a) return true; return false; }
  function owlAttached(e, el) { // bukti menempel: di dalam elemen penyebab atau tepat di sebelahnya
    return !!e && (owlContains(el, e) || e.previousElementSibling === el || e.nextElementSibling === el);
  }
  function owlEvidence(p, best, perabotEls, sibs, props) {
    for (var i = 0; i < perabotEls.length; i++) if (owlAttached(perabotEls[i], p.el)) return true;
    for (var j = 0; j < sibs.length; j++) {
      if (/^(perabot|campuran):/.test(sibs[j].teks) && owlAttached(sibs[j].el, p.el)) return true;
    }
    var all = null;
    for (var k = 0; k < S.saved.length; k++) {
      var e = S.saved[k][0];
      if (!e || e === best || owlContains(e, best)) continue;
      // slot runtuh di dalam elemen penyebab = bukti; tepat di sebelahnya saja belum (slot di atas hero
      // tidak membuktikan margin hero), kecuali slot itu sendiri membawa perabot iklan
      var nempel = owlContains(p.el, e);
      if (!nempel) { // sebab bersarang: slot di dalam sebab luar (bukan body) yang memuat sebab ini
        for (var o = 0; o < props.length && !nempel; o++) {
          if (props[o].el !== document.body && props[o].el !== p.el && owlContains(props[o].el, e) && owlContains(props[o].el, p.el)) nempel = true;
        }
        for (var v = 0; v < S.owl.length && !nempel; v++) { // sebab luar sudah dinetralisasi rekaman lalu
          if (S.owl[v][0] !== document.body && S.owl[v][0] !== p.el && owlContains(S.owl[v][0], e) && owlContains(S.owl[v][0], p.el)) nempel = true;
        }
      }
      if (!nempel && (e.previousElementSibling === p.el || e.nextElementSibling === p.el)) {
        for (var q = 0; q < perabotEls.length && !nempel; q++) if (owlContains(e, perabotEls[q])) nempel = true;
        for (var w = 0; w < sibs.length && !nempel; w++) {
          if (/^(perabot|campuran):/.test(sibs[w].teks) && owlContains(e, sibs[w].el)) nempel = true;
        }
      }
      if (!nempel) continue;
      if (!all) { try { all = document.body.querySelectorAll('*'); } catch (x) { return false; } }
      var ei = -1, bi = -1;
      for (var m = 0; m < all.length && m < 20000; m++) { if (all[m] === e) ei = m; if (all[m] === best) bi = m; }
      if (ei >= 0 && bi >= 0 && ei < bi) return true; // slot runtuh menempel penyebab, sebelum konten
    }
    return false;
  }
  function owlReserve(vh) { // tinggi header fixed/sticky di tepi atas yang harus tetap diberi ruang
    var reserve = 0, vw = window.innerWidth || 1, seen = [];
    function nilai(e) {
      if (!e || seen.indexOf(e) >= 0) return;
      seen.push(e);
      try {
        var r = e.getBoundingClientRect();
        if (r.top > 8 || r.bottom <= 0 || r.height < 30 || r.height > vh * 0.6) return;
        if (r.width < vw * 0.5 || r.left >= vw * 0.5 || r.right <= 0) return; // laci samping bukan header
        var cs = getComputedStyle(e);
        if (cs.position !== 'fixed' && cs.position !== 'sticky') return;
        if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') return;
        if (r.bottom > reserve) reserve = Math.round(r.bottom);
      } catch (x) {}
    }
    try {
      var all = document.body.querySelectorAll('*');
      for (var i = 0; i < all.length && i < 3000; i++) nilai(all[i]);
      // header bisa duduk sesudah 3000 elemen: jangan naikkan cap pindai semua, tanya titik tepi atas
      // (header fixed/sticky di atas pasti kena titik itu) + calon semantik header/nav/banner saja.
      if (document.elementFromPoint) {
        var xs = [0.1, 0.5, 0.9];
        for (var xi = 0; xi < xs.length; xi++) {
          var hit = document.elementFromPoint(Math.round(vw * xs[xi]), 2);
          for (var n = hit, d = 0; n && n.nodeType === 1 && d < 12; n = n.parentElement, d++) nilai(n);
        }
      }
      var sem = document.body.querySelectorAll('header,nav,[role="banner"]');
      for (var j = 0; j < sem.length && j < 200; j++) nilai(sem[j]);
    } catch (x) {}
    return reserve;
  }
  function owlSibOk(x, vh) {
    var el = x.el;
    if (!el || el.__dumulCol || x.h < 180 || x.h > vh * 1.5) return false;
    if (!/^(perabot|campuran):/.test(x.teks)) return false;
    if (STRUCT.test(el.tagName)) return false;
    var role = el.getAttribute && el.getAttribute('role');
    if (role && ROLE.test(role)) return false;
    if (el.closest && el.closest('article')) return false;
    if (promoKept(el)) return false;
    try { if (liveText(el) > 60) return false; } catch (e) { return false; }
    try { if (el.querySelector('form,input,textarea,select,video,audio,canvas')) return false; } catch (e) { return false; }
    try {
      var im = el.querySelectorAll('img[src]');
      for (var i = 0; i < im.length; i++) if (im[i].naturalWidth > 40) return false;
    } catch (e) { return false; }
    return true;
  }
  function owlObserve(el) { // awasi atribut style: situs memasang lagi tanpa mutasi anak tetap ketahuan
    if (!el || el.__dumulOwlObs) return;
    el.__dumulOwlObs = 1;
    try {
      var mo = new MutationObserver(function () { try { owlWatch(); } catch (e) {} });
      mo.observe(el, { attributes: true, attributeFilter: ['style'] });
      el.__dumulOwlMo = mo;
      S.owlObs.push(mo);
    } catch (e) {}
  }
  function owlNeutralize(p, target) {
    if (promoKept(p.el)) return false;
    for (var i = 0; i < S.owl.length; i++) {
      if (S.owl[i][0] === p.el && S.owl[i][1] === p.prop) {
        S.owl[i][4] = target;
        p.el.style.setProperty(p.prop, target + 'px', 'important');
        owlObserve(p.el);
        return true;
      }
    }
    S.owl.push([p.el, p.prop, p.el.style.getPropertyValue(p.prop), p.el.style.getPropertyPriority(p.prop), target]);
    p.el.style.setProperty(p.prop, target + 'px', 'important');
    owlObserve(p.el);
    if (S.log.length < 60) S.log.push('owl-gaze: ' + describe(p.el) + ' ' + p.prop + '=' + p.val + '->' + target);
    return true;
  }
  function owlGiveUp(el, what) { // menyerah sesudah 3x pasang-ulang: catat Diagnosa, putus observer elemen ini
    if (el.__dumulOwlGive) return;
    el.__dumulOwlGive = 1;
    try { if (el.__dumulOwlMo) el.__dumulOwlMo.disconnect(); } catch (e) {}
    var line = 'owl-gaze-menyerah: ' + describe(el) + ' ' + what + ' pasang-lagi=3';
    if (S.owlGive.length < 8) S.owlGive.push(line);
    if (S.log.length < 60) S.log.push(line);
  }
  function owlRetry(el, what) { // true = masih boleh pasang lagi; maks 3 kali per elemen, lalu menyerah
    if (el.__dumulOwlGive) return false;
    el.__dumulOwlN = (el.__dumulOwlN || 0) + 1;
    if (el.__dumulOwlN > 3) { owlGiveUp(el, what); return false; }
    return true;
  }
  function owlWatch() {
    if (S.off) return;
    for (var i = 0; i < S.owl.length; i++) {
      var a = S.owl[i];
      try {
        if (a[0].style.getPropertyValue(a[1]) !== a[4] + 'px' || a[0].style.getPropertyPriority(a[1]) !== 'important') {
          if (!owlRetry(a[0], a[1])) continue; // observer situs menjaga margin-nya: jangan loop tanpa akhir
          a[0].style.setProperty(a[1], a[4] + 'px', 'important'); // situs memasang lagi = netralisasi lagi
          if (S.log.length < 60) S.log.push('owl-gaze-pasang-lagi: ' + describe(a[0]) + ' ' + a[1]);
        }
      } catch (e) {}
    }
    for (var j = 0; j < S.gbox.length; j++) {
      var gb = S.gbox[j];
      try {
        if (gb.__dumulCol && gb.style.getPropertyValue('display') !== 'none') {
          if (!owlRetry(gb, 'display')) continue;
          gb.style.setProperty('display', 'none', 'important');
          if (S.log.length < 60) S.log.push('owl-gaze-pasang-lagi: ' + describe(gb) + ' display');
        }
      } catch (e) {}
    }
  }
  function owlAgain() { // rekaman ulang terjadwal sendiri: sebab berubah / sisa sesudah bertindak dinilai lagi
    if (S.off || S.owlAgainN >= 6) return;
    S.owlAgainN++;
    setTimeout(function () { gapMeasure('ulang'); }, 4000);
  }
  function owlConsider(best, gap, vh, perabotEls, props, sibs) {
    var cand = [];
    for (var i = 0; i < sibs.length; i++) if (owlSibOk(sibs[i], vh)) cand.push(sibs[i]);
    var eligible = [], sum = 0;
    for (var j = 0; j < props.length; j++) {
      if (owlEvidence(props[j], best, perabotEls, sibs, props)) { eligible.push(props[j]); sum += props[j].val; }
    }
    var layak = gap >= 180 && gap >= vh * 0.2 && (cand.length > 0 || (eligible.length > 0 && sum >= gap * 0.5));
    if (!layak) { S.owlSeen = ''; S.owlSeenN = 0; return ' owl-gaze=tidak'; }
    var sig = eligible.map(function (p) { return describe(p.el) + ':' + p.prop + ':' + Math.round(p.val / 20); }).join('|')
      + '#' + cand.map(function (x) { return describe(x.el) + ':' + Math.round(x.h / 20); }).join('|');
    if (S.owlSeen === sig) S.owlSeenN++; else { S.owlSeen = sig; S.owlSeenN = 1; }
    if (S.owlSeenN < 2) { owlAgain(); return ' owl-gaze=menunggu-rekaman-kedua'; }
    var reserve = owlReserve(vh), done = [], sisa = gap;
    if (cand.length > 0) { // saudara dulu, ukur ulang, baru properti dinilai dari celah sisanya
      var hid = [];
      for (var b = 0; b < cand.length; b++) {
        if (hide(cand[b].el, 'owl-gaze')) { S.gbox.push(cand[b].el); owlObserve(cand[b].el); hid.push(cand[b].el); }
        else if (cand[b].el.__dumulCol) hid.push(cand[b].el);
      }
      if (hid.length > 0) {
        sisa = Math.max(0, Math.round(best.getBoundingClientRect().top + (window.scrollY || window.pageYOffset || 0)));
        if (reserve > 0 && sisa < reserve) { // konten naik ke bawah header = batalkan, aman di atas bersih
          for (var u = 0; u < hid.length; u++) {
            unhide(hid[u]);
            var gi = S.gbox.indexOf(hid[u]); if (gi >= 0) S.gbox.splice(gi, 1);
          }
          return ' owl-gaze=ruang-header';
        }
        done.push('saudara');
      }
    }
    if (eligible.length > 0 && sisa >= 180 && sisa >= vh * 0.2 && sum >= sisa * 0.5) {
      var allowed = sisa - reserve; // sisakan ruang setinggi header, jangan nolkan membabi buta
      if (allowed <= 0) return ' owl-gaze=' + (done.length ? done.join('+') + '+ruang-header' : 'ruang-header');
      for (var a = 0; a < eligible.length && allowed > 0; a++) {
        var red = Math.min(eligible[a].val, allowed);
        if (red <= 0) continue;
        if (owlNeutralize(eligible[a], eligible[a].val - red)) { done.push(eligible[a].prop); allowed -= red; }
      }
    }
    if (done.length > 0) owlAgain(); // sebab menyusul (padding sesudah top) ketangkap rekaman ulang
    return ' owl-gaze=' + (done.length ? done.join('+') : 'kept');
  }
  function gapMeasure(tag) {
    try {
      if (S.off || S.gap.length >= 8) return; // preset 2/6/12 + rekaman ulang owl gaze
      var sy = window.scrollY || window.pageYOffset || 0, vh = window.innerHeight || 1;
      var best = null, bestTop = 1e9, perabot = [];
      function consider(e, top) { if (top >= -20 && top < bestTop) { bestTop = top; best = e; } }
      var tw = document.createTreeWalker(document.body, 4, null), tn, k = 0;
      while ((tn = tw.nextNode()) && k++ < 20000) {
        var t = String(tn.nodeValue || '').replace(/[\s\u00a0]+/g, ' ').trim();
        if (t.length < 3) continue;
        var he = tn.parentElement;
        if (!he || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE|TEXTAREA)$/.test(he.tagName)) continue;
        var r = he.getBoundingClientRect(), topDok = r.top + sy;
        if (topDok < -20 || topDok >= bestTop) continue; // saring murah dulu, baru getComputedStyle (HP kecil)
        if (gapFixed(he) || !gapShown(he)) continue;
        if (LABEL.test(t) || furniture(t)) { if (topDok >= -20) perabot.push({ top: topDok, el: he }); continue; }
        if (r.width < 20) continue;
        consider(he, topDok);
      }
      var med = document.body ? document.body.querySelectorAll('img,video') : [];
      for (var i = 0; i < med.length && i < 200; i++) {
        var m = med[i];
        var mr = m.getBoundingClientRect();
        if (mr.top + sy >= bestTop || gapFixed(m) || !gapShown(m)) continue;
        if (mr.width >= 120 && mr.height >= 60) consider(m, mr.top + sy);
      }
      if (!best) { S.gap.push('t=' + tag + ' gap=? konten-bermakna tidak ketemu'); return; }
      var gap = Math.max(0, Math.round(bestTop)), perabotDiCelah = 0;
      var perabotEls = [];
      for (var pi = 0; pi < perabot.length; pi++) if (perabot[pi].top < bestTop) { perabotDiCelah++; perabotEls.push(perabot[pi].el); }
      var sebab = [], known = [], kuat = false, saudara = [], saudaraDicek = 0, saudaraBatas = false, props = [];
      for (var n = best, depth = 0; n && n.nodeType === 1 && depth < 30; n = n.parentElement, depth++) {
        var cs = null;
        try { cs = getComputedStyle(n); } catch (x) {}
        if (cs) {
          var pad = gapPx(cs.paddingTop), mar = gapPx(cs.marginTop);
          var off = (cs.position === 'relative' || cs.position === 'absolute') ? gapPx(cs.top) : 0;
          var minH = gapPx(cs.minHeight);
          if (pad >= 80 || mar >= 80 || off >= 80) kuat = true;
          // v0.36.551: properti penyebab persis buat owl gaze; tag struktur (selain body) tidak disentuh
          var roleN = n.getAttribute && n.getAttribute('role');
          if ((!STRUCT.test(n.tagName) || n === document.body) && !(roleN && ROLE.test(roleN))) {
            if (pad >= 80) props.push({ el: n, prop: 'padding-top', val: pad });
            if (mar >= 80) props.push({ el: n, prop: 'margin-top', val: mar });
            if (off >= 80) props.push({ el: n, prop: 'top', val: off });
          }
          if (pad >= 20 || mar >= 20 || off >= 20) sebab.push(describe(n) + ' padT=' + pad + ' marT=' + mar + (off ? ' top=' + off : '') + (minH ? ' minH=' + minH : ''));
        }
        var cls = typeof n.className === 'string' ? n.className.split(/\s+/) : [];
        for (var c = 0; c < cls.length; c++) {
          if (/^(content-wrap|wrap-all|t480|hasBillboard)$/.test(cls[c]) && known.indexOf(cls[c]) < 0) known.push(cls[c]);
        }
        for (var sib = n.previousElementSibling; sib; sib = sib.previousElementSibling) {
          if (saudaraDicek >= 500) { saudaraBatas = true; break; }
          saudaraDicek++;
          var sr = sib.getBoundingClientRect(), sTop = sr.top + sy;
          if (sr.height < 80 || sTop >= bestTop || sTop + sr.height <= 0) continue; // kecil/di luar celah tidak makan jatah catat
          if (gapFixed(sib) || !gapShown(sib)) continue;
          var teksSib = gapSiblingText(sib);
          saudara.push({ seq: saudara.length, el: sib, h: Math.round(sr.height), top: Math.round(sTop), teks: teksSib,
            txt: describe(sib) + ' h=' + Math.round(sr.height) + ' topDok=' + Math.round(sTop) + ' teks=' + teksSib });
        }
        if (n === document.body) break;
      }
      var saudaraAll = saudara.slice(); // v0.36.551: kandidat owl gaze dari semua saudara, bukan 8 catatan saja
      saudara.sort(function (a, b) { return b.h - a.h || a.top - b.top; }); // 8 tertinggi, bukan 8 terdekat
      var saudaraLebih = Math.max(0, saudara.length - 8);
      saudara = saudara.slice(0, 8).sort(function (a, b) { return a.top - b.top || b.seq - a.seq; })
        .map(function (x) { return x.txt; });
      var calon = gap >= 180 && gap >= vh * 0.2 && (perabotDiCelah > 0 || kuat);
      var owl = owlConsider(best, gap, vh, perabotEls, props, saudaraAll); // v0.36.551 promosi owl gaze
      S.gap.push('t=' + tag + ' gap=' + gap + ' calon=' + (calon ? 'ya' : 'tidak') + ' pertama=' + describe(best)
        + ' topDok=' + gap + ' vh=' + vh + ' perabot=' + perabotDiCelah
        + (known.length ? ' kelas-dikenal=' + known.join('|') + '(label saja)' : '')
        + (sebab.length ? ' sebab: ' + (sebab.length > 8 ? sebab.slice(0, 5).concat('...', sebab.slice(-3)) : sebab).join(' ; ') : ' sebab: (tidak ada properti)')
        + (saudara.length || saudaraBatas ? ' saudara=[' + saudara.concat(saudaraLebih ? ['+' + saudaraLebih + ' lagi'] : [])
            .concat(saudaraBatas ? ['batas-periksa'] : []).join(' ; ') + ']' : ' saudara=[]') + owl);
    } catch (e) { S.gap.push('t=' + tag + ' gap=gagal ' + e.message); }
  }
  var timer = 0, last = 0;
  function sched() {
    if (S.off || S.runs >= 30 || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
  // v0.36.416: untuk Diagnosa ([DIAG_JS]): kenapa kotak di sekitar label ini (tidak) diruntuhkan, tanpa mengubah apa pun
  window.__dumulCollapseWhy = function (he) {
    var out = [], leaf = he.children.length === 0 && LABEL.test((he.textContent || '').trim());
    var cur = leaf ? he.parentElement : he, n = 0;
    while (cur && n < 4) {
      if (cur === document.body || cur === document.documentElement || STRUCT.test(cur.tagName)) { out.push('berhenti di ' + cur.tagName.toLowerCase()); break; }
      var r = adOnly(cur);
      out.push(describe(cur) + ' ok=' + r.ok + ' slot=' + r.slot + (r.why ? ' sebab=' + r.why : ''));
      if (!r.ok) break;
      cur = cur.parentElement; n++;
    }
    return out.join(' | ');
  };
  // v0.36.419: untuk Diagnosa ([DIAG_JS]): kenapa kotak berlabel CSS ini (tidak) diruntuhkan + sketsa isinya, tanpa mengubah apa pun
  window.__dumulPseudoWhy = function (el) {
    var o = [];
    try {
      var r = pseudoWalk(el, adsInfo(el)), rc = el.getBoundingClientRect();
      o.push('ok=' + r.ok + ' slot=' + r.slot + (r.hidup ? ' hidup=1' : '') + ' teks=' + r.txt + (r.why ? ' tolak=' + r.why : '') + (r.tx ? ' contoh="' + r.tx + '"' : ''));
      o.push('pend=' + (el.__dumulPend || 0) + ' noPs=' + (el.__dumulNoPs || 0) + ' disembunyikan=' + (el.__dumulCol ? 'ya' : 'tidak') + ' kotak=' + Math.round(rc.width) + 'x' + Math.round(rc.height) + ' vh=' + (window.innerHeight || 0) + ' runs=' + S.runs);
      if (rc.height > 0) {
        var sk = [];
        (function g(e, d) {
          for (var i = 0; i < e.children.length && sk.length < 14; i++) {
            var c = e.children[i], sg = c.tagName.toLowerCase();
            if (c.id) sg += '#' + String(c.id).slice(0, 24);
            var cl = (typeof c.className === 'string' ? c.className : '').trim().split(/\s+/)[0];
            if (cl) sg += '.' + cl.slice(0, 20);
            if (c.children.length === 0) { var tx = (c.textContent || '').trim(); if (tx) sg += '"' + tx.slice(0, 30) + '"'; }
            if (c.tagName === 'A') sg += '[href=' + String(c.getAttribute('href') || '').slice(0, 24) + ']';
            if (c.tagName === 'IFRAME') sg += '[src=' + String(c.getAttribute('src') || '').slice(0, 30) + ']';
            sk.push(new Array(d + 1).join('>') + sg);
            if (d < 3) g(c, d + 1);
          }
        })(el, 0);
        o.push('isi: ' + sk.join(' '));
      }
    } catch (e) { o.push('(gagal: ' + e + ')'); }
    return o.join(' | ');
  };
  window.__dumulCollapseUndo = function () {
    S.off = true;
    var n = 0;
    for (var i = S.saved.length - 1; i >= 0; i--) {
      var a = S.saved[i];
      try {
        a[0].style.removeProperty('display');
        if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
        a[0].__dumulCol = 0;
        n++;
      } catch (e) {}
    }
    for (var k = S.owl.length - 1; k >= 0; k--) { // v0.36.551: Undo memulihkan properti owl gaze juga
      var o = S.owl[k];
      try {
        o[0].style.removeProperty(o[1]);
        if (o[2]) o[0].style.setProperty(o[1], o[2], o[3]);
        n++;
      } catch (e) {}
    }
    for (var d = 0; d < S.owlObs.length; d++) { try { S.owlObs[d].disconnect(); } catch (e) {} }
    S.saved = []; S.wraps = []; S.lbox = []; S.fbox = []; S.pbox = []; S.rbox = []; S.gbox = []; S.owl = []; S.owlObs = []; S.owlGive = []; S.owlAgainN = 0;
    S.owlSeen = ''; S.owlSeenN = 0; S.log = []; S.n = 0;
    return n;
  };
  [800, 2500, 6000, 12000].forEach(function (ms) { setTimeout(sched, ms); });
  [2000, 6000, 12000].forEach(function (ms) { setTimeout(function () { gapMeasure((ms / 1000) + 's'); }, ms); }); // v0.36.549
  function watch() {
    try { new MutationObserver(sched).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { watch(); sched(); });
  else { watch(); sched(); }
})();
"""
    internal val COLLAPSE_JS = COLLAPSE_JS_1 + COLLAPSE_JS_2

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
  var S = window.__dumulFbBox = { n: 0, nl: 0, log: [], off: false, saved: [], runs: 0, seen: new WeakMap() };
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
  function hide(el, why, lo) {
    if (!el || el.__dumulFb || el === document.body || el === document.documentElement || (window.__dumulKept && window.__dumulKept(el))) return;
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
    if (S.off || S.runs >= 300 || timer) return;
    var wait = Math.max(ms || 0, 1000 - (Date.now() - last), 300);
    timer = setTimeout(function () {
      timer = 0; last = Date.now(); S.runs++; scan();
      if (again) sched(2600);
    }, wait);
  }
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

    /**
     * v0.36.47: pemburu spanduk melayang ("in-page push" / chat palsu: "Erika is typing... Join me!" + tombol Continue + label Ad).
     * Iklan jenis ini sering datang dari skrip yang domainnya berganti-ganti, jadi daftar host dan selektor CSS tidak kena. Di sini
     * dikenali dari isinya: elemen melayang (fixed/sticky/absolute) yang memuat teks "... is typing" dan sesuatu yang bisa diketuk,
     * atau label "Ad" berdiri sendiri di elemen melayang, lalu disembunyikan. Murni tampilan (display:none), tidak menyentuh
     * jaringan, jadi tidak mempengaruhi pengintai media. Ikut saklar CSS dan izin per situs; situs chat dikecualikan.
     *
     * v0.36.48: tiga lubang ditutup. (1) Iklan di dalam iframe lintas situs: skrip ini sekarang dipasang di awal dokumen SEMUA frame
     * ([installFrames]); frame iklan menyembunyikan isinya sendiri dan melapor ke induknya lewat postMessage, induk menyembunyikan
     * iframe beserta pembungkus melayangnya. (2) Tombol bukan button/a: cukup elemen ber-`cursor:pointer`, `[onclick]`, atau
     * `[role=button]`. (3) Shadow DOM: akarnya ikut dipindai, dan shadow root tertutup dipaksa terbuka (`attachShadow` dibungkus)
     * selagi skrip jalan di awal dokumen. Spasi non-breaking (NBSP) di "is typing" juga dikenali.
     *
     * v0.36.49: pengamat juga dipasang di tiap shadow root (isinya sering diisi belakangan), mengamati perubahan teks, memindai dari
     * `<html>` (bukan hanya `<body>`), memindai iframe satu situs yang skripnya tidak terpasang di dalamnya, dan ada pindai berkala
     * tiap 3 detik sebagai jaring pengaman.
     *
     * v0.36.516: diawali [CHALLENGE_JS] sendiri, karena skrip ini juga jalan lewat `evaluateJavascript` ([CosmeticJs]) yang bisa mendahului
     * skrip awal dokumen; tanpa penjaga, `attachShadow` terbungkus tanpa pelepas walau tantangan terdeteksi. Tiap frame mencatat temuan ke `window.__dumulAdLog` (anak frame meneruskan ke induk
     * lewat postMessage) untuk [diagJs].
     */
    internal const val PUSH_JS = CHALLENGE_JS + """
(function () {
  if (window.__dumulAdPush) return;
  if (window.__dumulChal && window.__dumulChal.on) return; // v0.36.436: frame tantangan Cloudflare tidak disentuh
  window.__dumulAdPush = true;
  var CHAT = /(^|\.)(whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|teams\.microsoft\.com|linkedin\.com|x\.com|twitter\.com|reddit\.com|twitch\.tv|youtube\.com|youtube-nocookie\.com)$/; // v0.36.244: label Sponsored di pemutar YouTube = iklan video, bukan spanduk
  var isTop = window.top === window;
  var allow = window.__dumulAdAllow || [];
  function allowed(h) {
    h = (h || '').toLowerCase().replace(/^www\./, '');
    for (var i = 0; i < allow.length; i++) {
      if (h === allow[i] || h.slice(-allow[i].length - 1) === '.' + allow[i]) return true;
    }
    return false;
  }
  try {
    var th = location.hostname, ao = location.ancestorOrigins;
    if (!isTop && ao && ao.length) th = new URL(ao[ao.length - 1]).hostname; // situs induk paling atas
    if (CHAT.test(th) || allowed(th)) return;
  } catch (e) {}
  var typing = /\bis\s+typing\b/i, badge = /^\s*(ad|ads|advertisement|sponsored)\s*$/i;
  var last = 0, timer = 0, budget = 0, obs = null, LOG = window.__dumulAdLog = [];
  var off = false, iv = 0; // v0.36.182 (1d): [off] dinyalakan __dumulAdPushStop; sesudahnya tidak ada pindai baru
  function desc(e) {
    try {
      var c = typeof e.className === 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
      return e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + c;
    } catch (x) { return '?'; }
  }
  // catatan untuk Diagnosa iklan: frame anak meneruskannya ke induk lewat postMessage sampai ke dokumen utama
  function log(m) {
    m = String(m).slice(0, 160);
    if (LOG.length < 40 && LOG.indexOf(m) < 0) LOG.push(m);
    if (!isTop) { try { parent.postMessage({ __dumulAdLog: m }, '*'); } catch (e) {} }
  }
  function watch(root) {
    try { obs.observe(root, { childList: true, subtree: true, characterData: true }); } catch (e) {}
  }
  // shadow root tertutup dipaksa terbuka supaya bisa dipindai, dan langsung diawasi (isinya sering diisi belakangan)
  try {
    var attach = Element.prototype.attachShadow;
    Element.prototype.attachShadow = function (o) {
      var c = {};
      for (var k in o) c[k] = o[k];
      c.mode = 'open';
      var r = attach.call(this, c);
      try { if (obs) { r.__dumulW = true; watch(r); } } catch (e) {}
      return r;
    };
    // v0.36.436: tantangan Cloudflare terdeteksi sesudah pembungkus terpasang: kembalikan `attachShadow` asli ([CHALLENGE_JS])
    if (window.__dumulChal) window.__dumulChal.u.push(function () { Element.prototype.attachShadow = attach; });
  } catch (e) {}
  function clickable(root) {
    if (root.querySelector('button,a,[role="button"],[onclick],input[type="button"],input[type="submit"]')) return true;
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length && i < 60; i++) {
      if (getComputedStyle(all[i]).cursor === 'pointer') return true;
    }
    return false;
  }
  // elemen melayang terbesar di sekitar [n] yang teksnya masih pendek (kotak iklan, bukan pembungkus seluruh halaman)
  function box(n, absOk) {
    var root = null;
    for (; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      if ((n.innerText || '').length >= 400) break;
      var p = getComputedStyle(n).position;
      if (p === 'fixed' || p === 'sticky' || (absOk && p === 'absolute')) root = n;
    }
    return root;
  }
  function hide(el) {
    el.__dumulHid = true;
    el.style.setProperty('display', 'none', 'important');
    log('hid ' + desc(el) + (isTop ? '' : ' @frame'));
  }
  function check(t) {
    var s = (t.nodeValue || '').replace(/[\s\u00a0\u200b]+/g, ' ');
    if (!s || s.length > 80) return;
    var typ = typing.test(s);
    if (!typ && !badge.test(s)) return;
    var doc = t.ownerDocument;
    if (doc !== document) {
      // teks di iframe satu situs yang skripnya tidak terpasang di dalamnya: sembunyikan iframe-nya dari sini
      var fe = doc.defaultView && doc.defaultView.frameElement;
      if (typ && fe && !fe.__dumulHid && doc.body && (doc.body.innerText || '').length < 400 && clickable(doc.body)) hide(box(fe, true) || fe);
      return;
    }
    if (typ) log('typing di ' + (isTop ? 'dokumen utama' : 'frame ' + location.hostname) + ': ' + desc(t.parentNode));
    // frame anak yang isinya cuma kotak iklan kecil: sembunyikan isinya dan minta induknya menyembunyikan iframe-nya
    // (induk lintas situs tidak bisa disentuh dari sini, jadi lewat postMessage)
    if (!isTop && typ) {
      if (document.documentElement.__dumulHid) return;
      if ((document.body.innerText || '').length < 400 && clickable(document.body)) {
        hide(document.documentElement);
        try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (e) {}
      }
      return;
    }
    var root = box(t.parentNode, typ);
    if (!root) { if (typ) log('tidak ada pembungkus melayang untuk ' + desc(t.parentNode)); return; }
    if (root.__dumulHid) return;
    // v0.36.244: kotak berisi video = pemutar (label iklan ada di dalamnya); menyembunyikannya membuat layar hitam, audio tetap jalan
    if (root.tagName === 'VIDEO' || root.querySelector('video')) { log('lewati pemutar ' + desc(root)); return; }
    if (typ && !clickable(root)) { log('tidak ada tombol di ' + desc(root)); return; }
    hide(root);
  }
  // v0.36.47: kotak melayang ber-z-index nyaris maksimum yang isinya cuma iframe kosong (about:blank/srcdoc, isi ditulis skrip).
  // Tidak ada teks \"typing\" untuk dikenali, jadi dikenali dari bentuknya: kecil, melayang, tanpa teks sendiri, tanpa video di dalam.
  function bigFrame(f) {
    if (!isTop || f.ownerDocument !== document || document.fullscreenElement) return;
    if ((f.getAttribute('src') || 'about:blank') !== 'about:blank') return; // iframe beralamat: urusan daftar host
    var anc = null;
    for (var n = f; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      var c = getComputedStyle(n);
      if ((c.position === 'fixed' || c.position === 'sticky') && parseInt(c.zIndex, 10) >= 2147483000) anc = n;
    }
    if (!anc || anc.__dumulHid) return;
    var r = anc.getBoundingClientRect();
    if (r.width < 100 || r.width > 480 || r.height < 60 || r.height > 300) return;
    if ((anc.innerText || '').replace(/\s+/g, '').length > 20) return;
    try {
      var d = f.contentDocument;
      if (d && d.querySelector('video,canvas')) return;
    } catch (e) {}
    hide(anc);
  }
  function visit(root) {
    var w = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode()) && budget-- > 0) {
      if (n.nodeType === 3) { check(n); continue; }
      if (n.shadowRoot) {
        if (!n.shadowRoot.__dumulW) { n.shadowRoot.__dumulW = true; watch(n.shadowRoot); }
        visit(n.shadowRoot);
      } else if (n.nodeName === 'IFRAME') {
        bigFrame(n);
        try {
          var d = n.contentDocument;
          if (d && d.documentElement && !(d.defaultView && d.defaultView.__dumulAdPush)) visit(d.documentElement);
        } catch (e) {}
      }
    }
  }
  function scan() {
    timer = 0;
    last = Date.now();
    if (!document.documentElement) return;
    budget = 8000;
    visit(document.documentElement);
  }
  function sched() {
    if (off || timer) return;
    timer = setTimeout(scan, Math.max(300, 1500 - (Date.now() - last)));
  }
  window.addEventListener('message', function (e) {
    var d = e.data;
    if (!d || typeof d !== 'object') return;
    if (d.__dumulAdLog) { log(d.__dumulAdLog); return; }
    var fr = document.getElementsByTagName('iframe'), i;
    if (d.__dumulAdPing) {
      log('pong ' + location.hostname + (isTop ? ' (utama)' : ' (frame)'));
      for (i = 0; i < fr.length; i++) { try { fr[i].contentWindow.postMessage({ __dumulAdPing: 1 }, '*'); } catch (x) {} }
      return;
    }
    if (d.__dumulAd !== 1) return;
    // anak frame melapor: sembunyikan iframe yang memuatnya (beserta pembungkus melayangnya), lalu teruskan ke atas
    for (i = 0; i < fr.length; i++) {
      if (fr[i].contentWindow !== e.source) continue;
      hide(box(fr[i], true) || fr[i]);
      if (!isTop) { try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (x) {} }
      return;
    }
  });
  try {
    obs = new MutationObserver(sched);
    obs.observe(document, { childList: true, subtree: true, characterData: true }); // dokumen, bukan <html>: di awal dokumen <html> bisa belum ada
  } catch (e) {}
  iv = setInterval(function () { if (!document.hidden) sched(); }, 3000); // jaring pengaman: perubahan yang tidak terpantau pengamat
  // v0.36.182 (1d): hentikan pemburu di dokumen yang sudah berjalan (interval, pengamat, pindai tertunda). Elemen yang sudah disembunyikan tetap.
  window.__dumulAdPushStop = function () {
    off = true;
    try { if (obs) obs.disconnect(); } catch (e) {}
    obs = null;
    try { clearInterval(iv); } catch (e) {}
    try { if (timer) clearTimeout(timer); } catch (e) {}
    timer = 0;
  };
  sched();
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
  var SRC = [['CSS', '__dumulCssHidden', '__dumulCss'], ['sweep', '__dumulSweep', '__dumulSw'], ['collapse', '__dumulCollapse', '__dumulCol'], ['fbbox', '__dumulFbBox', '__dumulFb']]; // v0.36.485: kode sumber, labelnya diterjemahkan pemanggil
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
        el[it.srcs[s2].flag] = 2;
        if (a[3]) { if (o.nl > 0) o.nl--; } else if (o.n > 0) o.n--;
        var ks = ['wraps', 'lbox', 'pbox', 'fbox'];
        for (k = 0; k < ks.length; k++) {
          if (o[ks[k]]) o[ks[k]] = o[ks[k]].filter(function (x) { return x !== el; });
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
    internal const val HIDDEN_UNDO_ALL_JS =
        "(function(){var n=0;try{if(window.__dumulSweepUndo)n+=window.__dumulSweepUndo()}catch(e){}" +
            "try{if(window.__dumulCollapseUndo)n+=window.__dumulCollapseUndo()}catch(e){}" +
            "try{if(window.__dumulFbBoxUndo)n+=window.__dumulFbBoxUndo()}catch(e){}" +
            "try{if(window.__dumulCssUndo)n+=window.__dumulCssUndo()}catch(e){}return n})()"

    internal const val DIAG_JS = """
(function () {
  var out = [], budget = 20000, shadows = 0, frames = [], floats = [], typing = [], imgs = [], links = [];
  function site(h) { return (h || '').split('.').slice(-2).join('.'); }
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
        frames.push((n.getAttribute('src') || (n.hasAttribute('srcdoc') ? 'srcdoc' : 'about:blank')).slice(0, 90) + ' ' + rect(n) + ' ' + ok +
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
