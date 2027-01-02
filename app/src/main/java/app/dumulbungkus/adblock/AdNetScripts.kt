package app.dumulbungkus.adblock

/**
 * v0.36.555: skrip JS jaringan (mode tantangan [CHALLENGE_JS], penggagal fetch/XHR/WS/worker [NETFAIL_JS],
 * pemburu awal dokumen [PUSH_JS]) dipindah verbatim dari `AdScripts` (diet AdScripts batch 4).
 * Isi string identik byte-per-byte; nol perubahan perilaku/urutan suntik. Penanda __HOSTS__/__HP__/__TAILS__/__RULES__/__RPATHS__
 * tetap diganti pemakai, bukan di sini.
 */
internal object AdNetScripts {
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
        if (s[n - 1].length === 2 && (R.sld.indexOf(s[n - 2]) >= 0 || (s[n - 1] === 'id' && R.sldId.indexOf(s[n - 2]) >= 0))) return s.slice(n - 3).join('.');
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
          // v0.36.817: media hanya dikecualikan dari skor, sesudah daftar host/path (paritas BlockPolicy media=false)
          return !strong && !never(h) && R.sc.m.indexOf(pl.split('.').pop()) < 0 && score(x.href, m) >= R.sc.block;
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
     *
     * v0.36.597 (D1): jalur label diperketat, jalur typing utuh. Label "Ad"/"Ads"/"Advertisement"/"Sponsored" di kotak melayang
     * tidak lagi cukup: kotaknya harus berisi iframe, gambar, atau tautan ke situs lain, dan header/nav/dialog dikecualikan; role dialog/banner/aria-modal (v0.36.619) hanya bila terbukti modal/landmark sah, bukan overlay iklan.
     * Sebelumnya header/nav/modal sah berlabel itu ikut disembunyikan (terbukti di HP, modal selagi tertutup).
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
  var hand = __TYPING__; var typing = hand ? /\bis\s+typing\b/i : /(?!)/, badge = /^\s*(ad|ads|advertisement|sponsored)\s*$/i;
  var last = 0, timer = 0, budget = 0, obs = null, LOG = window.__dumulAdLog = [];
  var off = false, iv = 0, ticks = 0; // v0.36.182 (1d): [off] dinyalakan __dumulAdPushStop; sesudahnya tidak ada pindai baru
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
  // v0.36.631: hasil pemburu label dicatat seperti skrip kosmetik lain (saved + flag 1),
  // supaya masuk daftar "Disembunyikan di halaman ini", bisa dikembalikan per elemen (flag 2 =
  // dipulihkan, tidak disembunyikan lagi), dan Undo semua. kept user di kotak/anaknya menang.
  var PH = window.__dumulPushHidden = { n: 0, saved: [], off: false };
  // v0.36.635: flag pulih skrip mana pun menang, bukan hanya CSS
  function pulih(el) { return !!el && (el.__dumulCss === 2 || el.__dumulSw === 2 || el.__dumulCol === 2 || el.__dumulFb === 2 || el.__dumulHid === 2); }
  function pushKept(el) {
    if (pulih(el) || (window.__dumulKept && window.__dumulKept(el))) return true;
    try {
      var all = el.querySelectorAll('*'), lim = Math.min(all.length, 60);
      for (var i = 0; i < lim; i++) if (pulih(all[i]) || (window.__dumulKept && window.__dumulKept(all[i]))) return true;
    } catch (e) {}
    return false;
  }
  function hide(el) {
    if (!el || el.__dumulHid || pushKept(el)) return false;
    if (PH.saved.length >= 512) {
      PH.saved = PH.saved.filter(function (a) { return a[0] && a[0].isConnected; });
      PH.n = PH.saved.length;
      if (PH.saved.length >= 512) return false;
    }
    el.__dumulHid = 1;
    PH.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    PH.n++;
    el.style.setProperty('display', 'none', 'important');
    log('hid ' + desc(el) + (isTop ? '' : ' @frame'));
    return true;
  }
  window.__dumulPushUndo = function () {
    PH.off = true;
    var n = 0;
    for (var i = PH.saved.length - 1; i >= 0; i--) {
      var a = PH.saved[i];
      try {
        a[0].style.removeProperty('display');
        if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
        a[0].__dumulHid = 2;
        n++;
      } catch (e) {}
    }
    PH.saved = []; PH.n = 0;
    // v0.36.635: kotak PUSH frame anak yang dilaporkan ke sini ikut dipulihkan di frame-nya
    try {
      var frs = document.getElementsByTagName('iframe');
      for (var fi = 0; fi < frs.length; fi++) if (frs[fi].contentWindow) frs[fi].contentWindow.postMessage({ __dumulAdRestore: 1 }, '*');
    } catch (e) {}
    try { if (window.__dumulAdPushStop) window.__dumulAdPushStop(); } catch (e) {}
    return n;
  };
  // v0.36.597 (D1, terbukti di HP): label "Ads"/"Sponsored" saja tidak cukup — header, nav, dan modal sah berlabel itu ikut
  // disembunyikan, modalnya bahkan selagi tertutup. Kotak berlabel baru disembunyikan kalau isinya juga iklan: iframe,
  // gambar, atau tautan ke situs lain; header/nav/dialog dikecualikan apa pun isinya. Jalur "is typing" tidak diubah.
  // Harga yang diterima: iklan yang cuma teks + label lolos dari pemburu ini (daftar host/collapse masih bisa kena).
  var SLD = ['ac', 'co', 'com', 'edu', 'go', 'gov', 'ne', 'net', 'or', 'org', 'sch']; // cermin AdFrames.NF_SLD, dikunci test
  var SLD_ID = ['biz', 'desa', 'mil', 'my', 'ponpes', 'web']; // cermin AdFrames.NF_SLD_ID, dikunci test
  var PLAT = ['github.io','gitlab.io','blogspot.com','wordpress.com','pages.dev','workers.dev','vercel.app','netlify.app','herokuapp.com','web.app','firebaseapp.com','appspot.com','azurewebsites.net','cloudfront.net','s3.amazonaws.com','fly.dev','onrender.com','glitch.me','repl.co','weebly.com','wixsite.com','tumblr.com']; // v0.36.627: cermin Site.PLATFORMS, tenant beda = situs beda
  function base(h) {
    h = (h || '').toLowerCase().replace(/\.$/, '');
    for (var i = 0; i < PLAT.length; i++) {
      if (h === PLAT[i]) return h;
      if (h.length > PLAT[i].length + 1 && h.slice(-PLAT[i].length - 1) === '.' + PLAT[i]) {
        var left = h.slice(0, h.length - PLAT[i].length - 1);
        return left.slice(left.lastIndexOf('.') + 1) + '.' + PLAT[i];
      }
    }
    var p = h.split('.'), n = p.length;
    if (n < 3) return p.join('.');
    return p.slice(p[n - 1].length === 2 && (SLD.indexOf(p[n - 2]) >= 0 || (p[n - 1] === 'id' && SLD_ID.indexOf(p[n - 2]) >= 0)) ? -3 : -2).join('.');
  }
  // r2: [el] sendiri ikut dinilai (banner yang kotaknya <a>), dan shadow root terbuka ikut ditelusuri
  function isiIklan(el, budget) {
    // v0.36.627: anggaran simpul bersama untuk DOM + shadow; habis = belum terbukti, jangan sembunyikan.
    // Iframe cangkang kosong (tanpa src/about:blank/srcdoc kosong) bukan bukti isi iklan.
    budget = budget || { n: 500 };
    if (!el || budget.n-- <= 0) return false;
    var tag = el.localName;
    if (tag === 'img') return true;
    if (tag === 'iframe') {
      var src = (el.getAttribute('src') || '').trim();
      if (src && !/^about:blank(?:[?#].*)?$/i.test(src)) {
        try {
          var fx = new URL(src, location.href);
          if (/^https?:$/i.test(fx.protocol) && fx.hostname) return true;
        } catch (err) {}
      }
      if ((el.getAttribute('srcdoc') || '').trim().length > 20) return true;
    }
    if (tag === 'a' && el.hasAttribute('href')) {
      try {
        var x = new URL(el.getAttribute('href'), location.href);
        if (/^https?:$/i.test(x.protocol) && x.hostname && base(x.hostname) !== base(location.hostname)) return true;
      } catch (err) {}
    }
    var kids = el.children || [];
    for (var i = 0; i < kids.length; i++) if (isiIklan(kids[i], budget)) return true;
    var sh = el.shadowRoot;
    if (sh) for (var j = 0; j < sh.children.length; j++) if (isiIklan(sh.children[j], budget)) return true;
    return false;
  }
  // Tautan se-situs yang sungguhan: href kosong dan jangkar # bukan bukti apa-apa.
  function tautanSeSitus(n) {
    var same = 0, all = n.querySelectorAll('a[href]');
    for (var i = 0; i < all.length; i++) {
      var href = (all[i].getAttribute('href') || '').trim();
      if (!href || href.charAt(0) === '#') continue;
      try {
        var x = new URL(href, location.href);
        if (/^https?:$/i.test(x.protocol) && base(x.hostname) === base(location.hostname)) same++;
      } catch (err) {}
    }
    return same;
  }
  // v0.36.619 r2 (M9): role=dialog/aria-modal juga dipakai interstitial iklan, jadi peran saja
  // tidak bebas. Modal sah dibuktikan isinya: tanpa iframe, ada isian form, atau teks cukup
  // dengan tautan se-situs/tombol pilihan. Overlay iklan (label + gambar/tautan lintas situs
  // + tombol tutup, teks pendek) tetap kena.
  function modalSah(n) {
    if (n.querySelector('iframe')) return false;
    var text = (n.innerText || '').replace(/\s+/g, ' ').trim().length;
    var fields = n.querySelectorAll('input:not([type="hidden" i]):not([disabled]),select:not([disabled]),textarea:not([disabled])').length;
    var ctl = n.querySelectorAll('button:not([disabled]),[role="button"],input:not([type="hidden" i]):not([disabled])').length;
    if (fields >= 1 && text >= 20) return true;
    if (text >= 50 && (tautanSeSitus(n) >= 1 || ctl >= 2)) return true;
    return text >= 40 && ctl >= 1 && !!n.querySelector('h1,h2,h3,h4,h5,h6,[role="heading"]');
  }
  // role=banner landmark situs, tapi kotak iklan markup asal juga memakainya: wajib bukti
  // landmark (tautan se-situs/judul/pencarian) dan tanpa iframe.
  function bannerSah(n) {
    if (n.querySelector('iframe')) return false;
    var same = tautanSeSitus(n);
    if (same >= 2) return true;
    if (same >= 1 && n.querySelector('h1,h2,h3,h4,h5,h6,[role="heading"],input[type="search" i]')) return true;
    return false;
  }
  // '' = kotak berlabel ini iklan; selain itu alasan dilewati (untuk Diagnosa)
  // Frame berisi pemutar/iframe lain di luar kotak, atau kotaknya kecil: konten sah, jangan korbankan frame-nya.
  function cumaIklan(root) {
    if (document.querySelector('video')) return false;
    var f = document.getElementsByTagName('iframe');
    for (var i = 0; i < f.length; i++) if (!root.contains(f[i])) return false;
    var r = root.getBoundingClientRect();
    if (!(innerWidth > 0 && innerHeight > 0 && r.width * r.height >= 0.6 * innerWidth * innerHeight)) return false;
    return !adaIsiLain(root);
  }
  // v0.36.635 r4: teks berarti (> 40 huruf) atau gambar/kendali yang tampil di luar kotak = frame berisi konten.
  // Anggaran habis = belum terbukti cuma iklan, jadi dianggap berisi.
  function adaIsiLain(root) {
    var sisa = 1500, huruf = 0;
    function tampil(e) {
      var s = getComputedStyle(e), b = e.getBoundingClientRect();
      return s.visibility !== 'hidden' && s.opacity !== '0' && b.width >= 24 && b.height >= 16;
    }
    function jalan(n) {
      for (var c = n.firstChild; c; c = c.nextSibling) {
        if (c === root) continue;
        if (--sisa < 0) return true;
        if (c.nodeType === 3) {
          var t = c.nodeValue.trim();
          if (t && c.parentElement && tampil(c.parentElement)) huruf += t.length;
          if (huruf > 40) return true;
          continue;
        }
        if (c.nodeType !== 1 || /^(SCRIPT|STYLE|NOSCRIPT|TEMPLATE)$/.test(c.tagName) || getComputedStyle(c).display === 'none') continue;
        if (/^(IMG|CANVAS|SVG|INPUT|TEXTAREA|SELECT|BUTTON|OBJECT|EMBED|AUDIO)$/i.test(c.tagName)) { if (tampil(c)) return true; continue; }
        if (c.shadowRoot && jalan(c.shadowRoot)) return true;
        if (jalan(c)) return true;
      }
      return false;
    }
    return !document.body || jalan(document.body);
  }
  function badgeWhy(root, labelNode) {
    for (var n = labelNode; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      if (n.tagName === 'HEADER' || n.tagName === 'NAV' || n.tagName === 'DIALOG') return 'header/nav/dialog sah';
      // v0.36.619 (M9): modal/toolbar sah modern jarang pakai tag DIALOG/NAV; perannya yang
      // menyatakan, tetapi dialog/banner harus lolos bukti isi di atas (r2).
      var role = ' ' + (n.getAttribute('role') || '').toLowerCase().replace(/\s+/g, ' ').trim() + ' ';
      if (role.indexOf(' toolbar ') >= 0 || role.indexOf(' navigation ') >= 0) return 'header/nav/dialog sah';
      if ((role.indexOf(' dialog ') >= 0 || role.indexOf(' alertdialog ') >= 0 || (n.getAttribute('aria-modal') || '').toLowerCase() === 'true') && modalSah(n)) return 'header/nav/dialog sah';
      if (role.indexOf(' banner ') >= 0 && bannerSah(n)) return 'header/nav/dialog sah';
    }
    if (!isiIklan(root)) return 'tanpa isi iklan';
    // v0.36.619 (M9): wadah kendali tanpa peran (toolbar buatan sendiri): banyak tombol dan
    // tautan se-situs = perkakas halaman, bukan kotak iklan; menyembunyikannya menghapus
    // seluruh wadah hanya karena satu badge di dalamnya. Input hidden dan href="#" bukan
    // bukti kendali (r2). Kotak iklan biasa tombolnya sedikit dan tautannya ke situs lain.
    var ctl = 0, all = root.querySelectorAll('button:not([disabled]),[role="button"],input:not([type="hidden" i]):not([disabled])');
    for (var i = 0; i < all.length; i++) ctl++;
    if (ctl >= 3 && tautanSeSitus(root) >= 2) return 'wadah kendali sah';
    return '';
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
    if (!typ) { var why = badgeWhy(root, t.parentNode); if (why) { log('lewati label ' + why + ' di ' + desc(root)); return; } }
    // v0.36.635: badge di frame anak melapor ke induk sekelas typing, supaya iframe-nya masuk
    // daftar tersembunyi/Undo dokumen utama (dulu hanya kotak di dalam frame yang hilang)
    // r2: induk menyembunyikan SELURUH iframe, jadi lapor hanya kalau frame ini memang cuma iklan (diukur sebelum disembunyikan)
    var utuh = !isTop && !typ && cumaIklan(root);
    if (hide(root) && !isTop && !typ) if (utuh) { try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (e) {} }
  }
  // v0.36.47: kotak melayang ber-z-index nyaris maksimum yang isinya cuma iframe kosong (about:blank/srcdoc, isi ditulis skrip).
  // Tidak ada teks \"typing\" untuk dikenali, jadi dikenali dari bentuknya: kecil, melayang, tanpa teks sendiri, tanpa video di dalam.
  function bigFrame(f) {
    if (!hand) return;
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
    // v0.36.635: induk memulihkan iframe ini: kotak PUSH di sini ikut pulih (flag 2), teruskan ke anak
    if (d.__dumulAdRestore === 1 && !isTop && e.source === parent) {
      try { if (window.__dumulPushUndo) window.__dumulPushUndo(); } catch (x) {}
      return;
    }
    var fr = document.getElementsByTagName('iframe'), i;
    if (d.__dumulAdPing) {
      log('pong ' + location.hostname + (isTop ? ' (utama)' : ' (frame)'));
      for (i = 0; i < fr.length; i++) { try { fr[i].contentWindow.postMessage({ __dumulAdPing: 1 }, '*'); } catch (x) {} }
      return;
    }
    if (d.__dumulAd !== 1) return;
    // anak frame melapor: sembunyikan iframe yang memuatnya (beserta pembungkus melayangnya).
    // v0.36.635 r3: frame TENGAH tidak meneruskan laporan begitu saja — induknya menyembunyikan
    // SELURUH frame tengah ini, jadi teruskan hanya kalau frame ini memang cuma iklan
    // (gerbang cumaIklan yang sama dengan badge bersarang, diukur sebelum disembunyikan) dan
    // kotaknya benar-benar disembunyikan (kept/pulih tidak boleh dikalahkan laporan anak).
    for (i = 0; i < fr.length; i++) {
      if (fr[i].contentWindow !== e.source) continue;
      var kotak = box(fr[i], true) || fr[i];
      var utuhTengah = !isTop && cumaIklan(kotak);
      if ((hide(kotak) || kotak.__dumulHid === 1) && utuhTengah) {
        try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (x) {}
      }
      return;
    }
  });
  try {
    obs = new MutationObserver(sched);
    obs.observe(document, { childList: true, subtree: true, characterData: true }); // dokumen, bukan <html>: di awal dokumen <html> bisa belum ada
  } catch (e) {}
  // v0.36.627: jaring pengaman tidak memindai tiap 3 detik selamanya. 20x3dtk lalu 20x15dtk, sesudah itu
  // MutationObserver tetap jalan; rute SPA (__dumulCapReset) atau tab kembali terlihat menghidupkan jaring lagi.
  function arm() {
    if (off || iv || ticks >= 40) return;
    iv = setTimeout(function () {
      iv = 0;
      if (off) return;
      ticks++;
      if (!document.hidden) sched();
      arm();
    }, ticks < 20 ? 3000 : 15000);
  }
  (window.__dumulCapReset = window.__dumulCapReset || []).push(function () { if (!off) { ticks = 0; arm(); } });
  document.addEventListener('visibilitychange', function () { if (!document.hidden && !off && ticks >= 40) { ticks = 0; arm(); } });
  arm();
  // v0.36.182 (1d): hentikan pemburu di dokumen yang sudah berjalan (interval, pengamat, pindai tertunda). Elemen yang sudah disembunyikan tetap.
  window.__dumulAdPushStop = function () {
    off = true;
    try { if (obs) obs.disconnect(); } catch (e) {}
    obs = null;
    try { clearTimeout(iv); } catch (e) {}
    iv = 0;
    try { if (timer) clearTimeout(timer); } catch (e) {}
    timer = 0;
  };
  sched();
})();
"""
}
