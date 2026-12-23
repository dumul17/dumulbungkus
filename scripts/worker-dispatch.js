#!/usr/bin/env node
// v0.36.532: harness dispatch konstruktor Worker dari NETFAIL_JS asli (AdScripts.kt).
// Yang diuji bukan vonis mkBad (itu korpus differential 530), tapi pengirimannya ke Worker:
// blob classic dibungkus shim fetch, blob module/data/URL diteruskan apa adanya, SharedWorker
// tidak dibungkus, saklar workerGuard mati / mode tantangan tidak membungkus sama sekali.
// NETFAIL_JS dijalankan utuh di vm dengan stub window/location/document/Worker/Blob, penanda
// __HOSTS__ dkk. diganti cfg terkendali kecil (host terdaftar: doubleclick.net).
'use strict';
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const akar = path.join(__dirname, '..');
const src = fs.readFileSync(
  path.join(akar, 'app/src/main/java/app/dumulbungkus/adblock/AdScripts.kt'), 'utf8');

// CHALLENGE_JS + NETFAIL_JS dari sumber Kotlin: dua string mentah """...""", satu-satunya
// interpolasi di dalamnya ${'$'} (dolar harfiah untuk regex).
function stringMentah(nama) {
  const i = src.indexOf('const val ' + nama);
  if (i < 0) throw new Error(nama + ' tidak ketemu di AdScripts.kt');
  const buka = src.indexOf('"""', i);
  const tutup = src.indexOf('"""', buka + 3);
  if (buka < 0 || tutup < 0) throw new Error('string mentah ' + nama + ' tidak terbaca');
  return src.slice(buka + 3, tutup).replace(/\$\{'\$'\}/g, '$');
}
const rules = {
  lab: [], nev: [[], []], rum: [], own: [[], []], qp: [], plat: [], sld: [],
  sc: { host: [], ps: [], p: [], q: [], m: [], w: [0, 0, 0, 0, 0, 0, 0, 0, 0, 0], block: 70 },
};
const netfail = (stringMentah('CHALLENGE_JS') + stringMentah('NETFAIL_JS'))
  .replace('__HOSTS__', JSON.stringify(['doubleclick.net']))
  .replace('__HP__', '[]')
  .replace('__TAILS__', '[[],[]]')
  .replace('__RULES__', JSON.stringify(rules))
  .replace('__RPATHS__', '[]');
if (/__[A-Z]+__/.test(netfail)) throw new Error('penanda NETFAIL belum terganti semua');

// Satu lingkungan halaman palsu per skenario: catat konstruksi Worker/SharedWorker asli dan
// blob yang dibuat shim, supaya "ter-wrap" vs "diteruskan" bisa dibedakan dari luar.
function lingkungan(opsi) {
  const catat = { worker: [], shared: [], blob: [], cabut: [] };
  let nomorBlob = 0;
  class BlobPalsu {
    constructor(bagian, opt) { this.bagian = bagian; this.type = opt && opt.type; catat.blob.push(this); }
  }
  class WorkerPalsu {
    constructor(url, opt) { catat.worker.push({ url: String(url), opt }); }
  }
  class SharedPalsu {
    constructor(url, opt) { catat.shared.push({ url: String(url), opt }); this.port = {}; }
  }
  const URLPalsu = class extends URL {};
  URLPalsu.createObjectURL = () => 'blob:https://contoh.com/shim-' + (++nomorBlob);
  URLPalsu.revokeObjectURL = (u) => { catat.cabut.push(String(u)); };
  function XHRPalsu() {}
  XHRPalsu.prototype.open = function () {};
  function NavigatorPalsu() {}
  NavigatorPalsu.prototype.sendBeacon = function () { return true; };
  const window = {
    __dumulWG: !!opsi.wg,
    __dumulAdAllow: opsi.allow || [],
    fetch: function () { return Promise.resolve({ ok: true }); },
    Worker: WorkerPalsu,
    SharedWorker: SharedPalsu,
    Blob: BlobPalsu,
    XMLHttpRequest: XHRPalsu,
    Navigator: NavigatorPalsu,
    addEventListener: function () {},
  };
  window.top = window;
  window.window = window;
  const sandbox = {
    window,
    location: { hostname: 'contoh.com', href: 'https://contoh.com/', ancestorOrigins: [] },
    document: { querySelectorAll: () => [], },
    MutationObserver: class { observe() {} disconnect() {} },
    URL: URLPalsu,
    Blob: BlobPalsu,
    Worker: WorkerPalsu,
    SharedWorker: SharedPalsu,
    Reflect, Promise, TypeError, DOMException: class extends Error {},
    setTimeout: (fn) => 0,
    console,
  };
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  if (opsi.tantangan) {
    // Mode tantangan menyala sebelum NETFAIL jalan (halaman _cf_chl_opt), seperti urutan aslinya.
    window._cf_chl_opt = {};
  }
  vm.runInContext(netfail, sandbox, { filename: 'NETFAIL_JS' });
  return { window, catat, WorkerPalsu, SharedPalsu, URLPalsu };
}

let gagal = 0;
function cek(nama, syarat, detail) {
  if (syarat) console.log('ok   ' + nama);
  else { gagal++; console.log('GAGAL ' + nama + (detail ? ' — ' + detail : '')); }
}

// --- saklar nyala: matriks dispatch ---
{
  const { window, catat, WorkerPalsu, SharedPalsu, URLPalsu } = lingkungan({ wg: true });
  cek('saklar nyala: window.Worker diganti pembungkus', window.Worker !== WorkerPalsu);
  cek('saklar nyala: SharedWorker tidak dibungkus', window.SharedWorker === SharedPalsu);

  new window.Worker('blob:https://contoh.com/asli-1');
  const w1 = catat.worker[catat.worker.length - 1];
  cek('blob classic ter-wrap: konstruktor asli menerima blob shim, bukan blob asli',
    w1.url.indexOf('blob:') === 0 && w1.url !== 'blob:https://contoh.com/asli-1', JSON.stringify(w1));
  const wrap = catat.blob[catat.blob.length - 1];
  cek('blob classic ter-wrap: blob pembungkus importScripts shim + blob asli',
    String(wrap.bagian[0]).indexOf('importScripts(') === 0 &&
    String(wrap.bagian[0]).indexOf('blob:https://contoh.com/asli-1') >= 0, String(wrap.bagian[0]));
  const shim = catat.blob[0];
  cek('shim memuat mkBad + penggagal fetch + host halaman pembuat',
    String(shim.bagian[0]).indexOf('self.fetch') >= 0 &&
    String(shim.bagian[0]).indexOf('doubleclick.net') >= 0 &&
    String(shim.bagian[0]).indexOf('"contoh.com"') >= 0);

  new window.Worker('blob:https://contoh.com/asli-2', { type: 'module' });
  const w2 = catat.worker[catat.worker.length - 1];
  cek('blob module diteruskan apa adanya (celah yang dikunci, bukan ditutup diam-diam)',
    w2.url === 'blob:https://contoh.com/asli-2' && w2.opt && w2.opt.type === 'module', JSON.stringify(w2));

  new window.Worker('data:text/javascript,self.onmessage=function(){}');
  const w3 = catat.worker[catat.worker.length - 1];
  cek('data: diteruskan apa adanya', w3.url.indexOf('data:') === 0, JSON.stringify(w3));

  new window.Worker('/worker.js');
  const w4 = catat.worker[catat.worker.length - 1];
  cek('classic URL diteruskan apa adanya', w4.url === '/worker.js', JSON.stringify(w4));

  new window.Worker('/worker-modul.js', { type: 'module' });
  const w5 = catat.worker[catat.worker.length - 1];
  cek('module URL diteruskan apa adanya', w5.url === '/worker-modul.js', JSON.stringify(w5));

  new window.SharedWorker('/shared.js');
  cek('SharedWorker URL diteruskan apa adanya',
    catat.shared.length === 1 && catat.shared[0].url === '/shared.js', JSON.stringify(catat.shared));

  // pencabutan blob asli yang ter-wrap ditunda (importScripts di worker harus sempat jalan),
  // blob lain dicabut langsung
  URLPalsu.revokeObjectURL('blob:https://contoh.com/asli-1');
  URLPalsu.revokeObjectURL('blob:https://contoh.com/lain');
  cek('revoke blob ter-wrap ditunda, blob lain langsung',
    catat.cabut.length === 1 && catat.cabut[0] === 'blob:https://contoh.com/lain',
    JSON.stringify(catat.cabut));
}

// --- saklar mati: tidak ada pembungkus sama sekali ---
{
  const { window, catat, WorkerPalsu } = lingkungan({ wg: false });
  cek('saklar mati: window.Worker asli utuh', window.Worker === WorkerPalsu);
  new window.Worker('blob:https://contoh.com/asli-1');
  cek('saklar mati: blob classic diteruskan apa adanya',
    catat.worker[0].url === 'blob:https://contoh.com/asli-1' && catat.blob.length === 0);
}

// --- mode tantangan: shim tidak dipasang walau saklar nyala ---
{
  const { window, WorkerPalsu } = lingkungan({ wg: true, tantangan: true });
  cek('tantangan: window.Worker asli utuh walau saklar nyala', window.Worker === WorkerPalsu);
}

// --- situs diizinkan: NETFAIL berhenti sebelum shim ---
{
  const { window, WorkerPalsu } = lingkungan({ wg: true, allow: ['contoh.com'] });
  cek('situs diizinkan: window.Worker asli utuh', window.Worker === WorkerPalsu);
}

if (gagal) { console.error('worker dispatch: ' + gagal + ' gagal'); process.exit(1); }
console.log('worker dispatch: semua kasus cocok');
