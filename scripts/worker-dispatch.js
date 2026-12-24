#!/usr/bin/env node
// v0.36.532: harness dispatch konstruktor Worker dari NETFAIL_JS asli (AdNetScripts.kt).
// Yang diuji bukan vonis mkBad (itu korpus differential 530), tapi pengirimannya ke Worker:
// blob classic dibungkus shim, data/URL diteruskan apa adanya, SharedWorker tidak dibungkus,
// saklar workerGuard mati / mode tantangan tidak membungkus sama sekali.
// v0.36.533: blob module ikut terbungkus wrapper import, dan shim-nya dijalankan di lingkungan
// worker palsu: fetch/XHR digagalkan, WebSocket/EventSource vonis kuat hanya kalau wsGuard
// nyala, konstruktor Worker di dalam worker rekursif membungkus anak blob.
// NETFAIL_JS dijalankan utuh di vm dengan stub window/location/document/Worker/Blob, penanda
// __HOSTS__ dkk. diganti cfg terkendali kecil (host terdaftar: doubleclick.net).
'use strict';
const fs = require('fs');
const path = require('path');
const vm = require('vm');

const akar = path.join(__dirname, '..');
const src = fs.readFileSync(
  path.join(akar, 'app/src/main/java/app/dumulbungkus/adblock/AdNetScripts.kt'), 'utf8');

// CHALLENGE_JS + NETFAIL_JS dari sumber Kotlin: dua string mentah """...""", satu-satunya
// interpolasi di dalamnya ${'$'} (dolar harfiah untuk regex).
function stringMentah(nama) {
  const i = src.indexOf('const val ' + nama);
  if (i < 0) throw new Error(nama + ' tidak ketemu di AdNetScripts.kt');
  const buka = src.indexOf('"""', i);
  const tutup = src.indexOf('"""', buka + 3);
  if (buka < 0 || tutup < 0) throw new Error('string mentah ' + nama + ' tidak terbaca');
  return src.slice(buka + 3, tutup).replace(/\$\{'\$'\}/g, '$');
}
const rules = {
  lab: [], nev: [[], []], rum: [], own: [[], []], qp: [], plat: [], sld: [], sldId: [],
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
    __dumulWSG: !!opsi.wsg,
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
  const wrapMod = catat.blob[catat.blob.length - 1];
  cek('blob module ter-wrap: konstruktor asli menerima blob wrapper, type module dipertahankan',
    w2.url.indexOf('blob:') === 0 && w2.url !== 'blob:https://contoh.com/asli-2' &&
    w2.opt && w2.opt.type === 'module', JSON.stringify(w2));
  cek('blob module ter-wrap: wrapper import shim lalu import blob asli',
    String(wrapMod.bagian[0]).indexOf('import "blob:') === 0 &&
    String(wrapMod.bagian[0]).indexOf('import "blob:https://contoh.com/asli-2";') >= 0,
    String(wrapMod.bagian[0]));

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

// --- shim dijalankan di lingkungan worker palsu (v0.36.533) ---
function jalankanShim(wsg) {
  const { window, catat } = lingkungan({ wg: true, wsg });
  new window.Worker('blob:https://contoh.com/induk');
  const shimSrc = String(catat.blob[0].bagian[0]);
  const rekam = { fetch: [], xhr: [], ws: [], es: [], worker: [], blob: [] };
  let nomor = 0;
  class BlobW { constructor(bagian, opt) { this.bagian = bagian; this.type = opt && opt.type; rekam.blob.push(this); } }
  class WorkerW { constructor(url, opt) { rekam.worker.push({ url: String(url), opt }); } }
  class WsW { constructor(url) { rekam.ws.push(String(url)); } }
  WsW.CONNECTING = 0; WsW.OPEN = 1; WsW.CLOSING = 2; WsW.CLOSED = 3;
  class EsW { constructor(url) { rekam.es.push(String(url)); } }
  function XhrW() {}
  XhrW.prototype.open = function (m, u) { rekam.xhr.push(String(u)); };
  const URLW = class extends URL {};
  URLW.createObjectURL = () => 'blob:https://contoh.com/anak-' + (++nomor);
  URLW.revokeObjectURL = () => {};
  const self = {
    fetch: function (u) { rekam.fetch.push(String(u)); return Promise.resolve({ ok: true }); },
    XMLHttpRequest: XhrW,
    navigator: { sendBeacon: function () { return true; } },
    WebSocket: WsW,
    EventSource: EsW,
    Worker: WorkerW,
    Blob: BlobW,
    URL: URLW,
    Reflect,
    location: { href: 'blob:https://contoh.com/induk' },
  };
  self.self = self;
  const sandbox = {
    self, URL: URLW, Blob: BlobW, Reflect, Promise, TypeError,
    DOMException: class extends Error { constructor(pesan, nama) { super(pesan); this.name = nama; } },
    location: self.location, setTimeout: () => 0, console,
  };
  sandbox.globalThis = sandbox;
  vm.createContext(sandbox);
  vm.runInContext(shimSrc, sandbox, { filename: 'shim-worker' });
  return { self, rekam, WsW, EsW };
}

{
  const { self, rekam } = jalankanShim(true);
  let fetchIklan = 'lolos';
  self.fetch('https://doubleclick.net/iklan.js').catch(() => { fetchIklan = 'reject'; });
  const xhr = new self.XMLHttpRequest();
  xhr.open('GET', 'https://doubleclick.net/iklan.js');
  const xhr2 = new self.XMLHttpRequest();
  xhr2.open('GET', 'https://contoh.com/data.json');
  cek('shim worker: XHR host terdaftar dialihkan about:blank, satu situs utuh',
    rekam.xhr[0] === 'about:blank' && rekam.xhr[1] === 'https://contoh.com/data.json',
    JSON.stringify(rekam.xhr));
  let wsIklan = 'lolos';
  try { new self.WebSocket('wss://doubleclick.net/socket'); } catch (e) { wsIklan = e.name; }
  cek('shim worker wsGuard nyala: WebSocket host terdaftar melempar SecurityError',
    wsIklan === 'SecurityError' && rekam.ws.length === 0, wsIklan);
  new self.WebSocket('wss://contoh.com/socket');
  cek('shim worker wsGuard nyala: WebSocket satu situs diteruskan ke konstruktor asli',
    rekam.ws.length === 1, JSON.stringify(rekam.ws));
  let esIklan = 'lolos';
  try { new self.EventSource('https://doubleclick.net/stream'); } catch (e) { esIklan = e.name; }
  cek('shim worker wsGuard nyala: EventSource host terdaftar melempar SecurityError',
    esIklan === 'SecurityError' && rekam.es.length === 0, esIklan);
  new self.Worker('blob:https://contoh.com/anak-klasik');
  const anak = rekam.worker[rekam.worker.length - 1];
  const wrapAnak = rekam.blob[rekam.blob.length - 1];
  cek('shim worker: nested blob classic ter-wrap importScripts shim + asli',
    anak.url !== 'blob:https://contoh.com/anak-klasik' &&
    String(wrapAnak.bagian[0]).indexOf('importScripts(') === 0 &&
    String(wrapAnak.bagian[0]).indexOf('anak-klasik') >= 0, JSON.stringify(anak));
  new self.Worker('blob:https://contoh.com/anak-modul', { type: 'module' });
  const anakMod = rekam.worker[rekam.worker.length - 1];
  const wrapAnakMod = rekam.blob[rekam.blob.length - 1];
  cek('shim worker: nested blob module ter-wrap import shim + asli',
    anakMod.url !== 'blob:https://contoh.com/anak-modul' &&
    String(wrapAnakMod.bagian[0]).indexOf('import "blob:') === 0 &&
    String(wrapAnakMod.bagian[0]).indexOf('anak-modul') >= 0, JSON.stringify(anakMod));
  new self.Worker('/anak-url.js');
  cek('shim worker: nested URL diteruskan apa adanya',
    rekam.worker[rekam.worker.length - 1].url === '/anak-url.js');
  // fetch reject bersifat async: tunggu microtask lalu vonis akhir
  Promise.resolve().then(() => {
    cek('shim worker: fetch host terdaftar reject sungguhan', fetchIklan === 'reject', fetchIklan);
    cek('shim worker: fetch iklan tidak sampai fetch asli', rekam.fetch.length === 0,
      JSON.stringify(rekam.fetch));
    if (gagal) { console.error('worker dispatch: ' + gagal + ' gagal'); process.exit(1); }
    console.log('worker dispatch: semua kasus cocok');
  });
}

{
  const { self, rekam } = jalankanShim(false);
  new self.WebSocket('wss://doubleclick.net/socket');
  cek('shim worker wsGuard mati: WebSocket tidak dibungkus (saklar halaman dihormati)',
    rekam.ws.length === 1, JSON.stringify(rekam.ws));
}
