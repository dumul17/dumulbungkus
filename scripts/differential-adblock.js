#!/usr/bin/env node
// v0.36.530: differential test adblock sisi JS. Korpus yang sama dengan test JVM
// (app/src/test/resources/differential-korpus.tsv) dijalankan terhadap mkBad ASLI yang diekstrak
// dari NETFAIL_JS di AdNetScripts.kt, dengan cfg dirakit dari konstanta pemiliknya di sumber Kotlin
// (BlockPolicy/AdScore/ListParser/AdFrames/Site) — bukan salinan tangan, jadi konstanta yang
// berubah ikut teruji dan format konstanta yang berubah membuat skrip ini gagal keras.
// Sisi Kotlin: DifferentialAdblockTest (BlockPolicy.decide). Relasi per kasus di korpus:
// sama / js-lolos-saja (Kotlin blokir, JS lolos) / js-blokir-saja (sebaliknya).
'use strict';
const fs = require('fs');
const path = require('path');

const akar = path.join(__dirname, '..');
const baca = (rel) => fs.readFileSync(path.join(akar, rel), 'utf8');
const adblock = 'app/src/main/java/app/dumulbungkus/adblock/';
const srcBlock = baca(adblock + 'BlockPolicy.kt');
const srcScore = baca(adblock + 'AdScore.kt');
const srcList = baca(adblock + 'ListParser.kt');
const srcFrames = baca(adblock + 'AdFrames.kt');
const srcSite = baca('core/src/main/java/app/dumulbungkus/core/Site.kt');
const srcScripts = baca(adblock + 'AdNetScripts.kt');

// Daftar string dari `val NAMA = ...(...)` pertama sesudah nama; gagal keras kalau tidak ketemu.
function daftar(src, nama) {
  const i = src.indexOf('val ' + nama);
  if (i < 0) throw new Error('konstanta tidak ketemu: ' + nama);
  const m = src.slice(i).match(/(?:listOf|setOf)\(/);
  if (!m) throw new Error('listOf/setOf tidak ketemu: ' + nama);
  const buka = i + m.index + m[0].length - 1;
  let dalam = 0, j = buka;
  for (; j < src.length; j++) {
    if (src[j] === '(') dalam++;
    else if (src[j] === ')' && --dalam === 0) break;
  }
  const isi = src.slice(buka, j);
  return [...isi.matchAll(/"([^"]*)"/g)].map((m) => m[1]);
}
function angka(src, nama) {
  const m = src.match(new RegExp('const val ' + nama + ' = (\\d+)'));
  if (!m) throw new Error('konstanta angka tidak ketemu: ' + nama);
  return Number(m[1]);
}

// cfg persis bentuk AdFrames.rulesJson() + assembleNetFail, dari konstanta pemiliknya.
const lab = daftar(srcBlock, 'TRACK_LABELS');
const rules = {
  lab,
  nev: [daftar(srcList, 'NEVER'), daftar(srcList, 'NEVER_EXACT')],
  sc: {
    host: [...lab, ...daftar(srcScore, 'HOST_LIST')].sort(),
    ps: daftar(srcScore, 'PATH_STRONG_LIST'),
    p: daftar(srcScore, 'PATH_LIST'),
    q: daftar(srcScore, 'QUERY_LIST'),
    m: daftar(srcScore, 'MEDIA_LIST'),
    w: ['W_FIRST', 'W_INNER', 'W_DOMAIN', 'W_PATH_STRONG', 'W_PATH', 'CAP_PATH', 'W_QUERY', 'CAP_QUERY', 'W_POST', 'MEDIA_DROP']
      .map((n) => angka(srcScore, n)),
    block: angka(srcScore, 'BLOCK'),
  },
  rum: daftar(srcBlock, 'RUM_HOSTS'),
  own: [daftar(srcBlock, 'OWN_AD_TAIL'), daftar(srcBlock, 'OWN_AD_PART')],
  qp: [...srcBlock.matchAll(/"([^"]+)" to "([^"]+)"/g)].map((m) => [m[1], m[2]]),
  plat: daftar(srcSite, 'PLATFORMS'),
  sld: daftar(srcFrames, 'NF_SLD'),
  sldId: daftar(srcFrames, 'NF_SLD_ID'),
};
const hp = [...srcBlock.matchAll(/HostPath\("([^"]+)",\s*"([^"]+)",\s*(true|false)\)/g)]
  .map((m) => [m[1], m[2], m[3] === 'true']);
const tails = [daftar(srcBlock, 'TRACK_TAILS'), daftar(srcBlock, 'PATH_HINTS')];
if (!hp.length || !rules.qp.length) throw new Error('HOST_PATH/QUERY_PAIRS tidak terbaca dari BlockPolicy.kt');

// mkBad asli dari NETFAIL_JS; satu-satunya interpolasi Kotlin di dalamnya ${'$'}.
const awal = srcScripts.indexOf('var mkBad = function');
const akhir = srcScripts.indexOf('var bad = mkBad', awal);
if (awal < 0 || akhir < 0) throw new Error('mkBad tidak ketemu di AdNetScripts.kt');
const mkBadSrc = srcScripts.slice(awal, akhir).replace(/\$\{'\$'\}/g, '$');
const mkBad = new Function(mkBadSrc + '\nreturn mkBad;')();

// Korpus bersama.
const korpus = baca('app/src/test/resources/differential-korpus.tsv').split('\n');
const daftarKorpus = {};
const kasus = [];
for (const baris of korpus) {
  if (!baris.trim()) continue;
  if (baris.startsWith('#')) {
    const m = baris.match(/^#(bundled|rules|extra|rulepaths|allow)=(.*)$/);
    if (m) daftarKorpus[m[1]] = m[2].split(',').filter(Boolean);
    continue;
  }
  const [relasi, kotlin, method, page, flags, url, alasan] = baris.split('\t');
  kasus.push({ relasi, kotlin: kotlin === '1', method, page, flags, url, alasan });
}
if (kasus.length < 60 || kasus.length > 120) throw new Error('jumlah kasus di luar 60-120: ' + kasus.length);

let gagal = 0;
for (const k of kasus) {
  const flags = k.flags === '-' ? [] : k.flags.split(',');
  const ph = k.page === '-' ? '' : k.page;
  // Gerbang izin NETFAIL di luar mkBad: halaman diizinkan (diri/subdomain) = skrip tidak dipasang.
  const diizinkan = daftarKorpus.allow.some((a) => ph === a || ph.endsWith('.' + a));
  let js = false;
  if (!diizinkan) {
    // AdFrames.netFailHosts: daftar unduhan ikut hanya kalau <= 6000 host.
    const hosts = [...daftarKorpus.bundled, ...daftarKorpus.rules];
    if (!flags.includes('extraBesar')) hosts.push(...daftarKorpus.extra);
    global.location = { href: 'https://' + (ph || 'news.example.com') + '/', hostname: ph };
    const bad = mkBad(ph, { h: hosts, hp, t: tails, r: rules, rp: daftarKorpus.rulepaths, rm: flags.includes('rum') });
    js = bad(k.url, k.method);
  }
  const harap = k.relasi === 'sama' ? k.kotlin : k.relasi === 'js-lolos-saja' ? false : true;
  const relasiNyata = js === k.kotlin ? 'sama' : js ? 'js-blokir-saja' : 'js-lolos-saja';
  if (js !== harap || relasiNyata !== k.relasi) {
    gagal++;
    console.error(`GAGAL ${k.url} method=${k.method} page=${k.page} flags=${k.flags}: ` +
      `relasi korpus=${k.relasi} kotlin=${k.kotlin} js=${js} (${k.alasan})`);
  }
}
if (gagal) {
  console.error(`differential JS: ${gagal}/${kasus.length} kasus meleset`);
  process.exit(1);
}
console.log(`differential JS: ${kasus.length} kasus cocok dengan korpus`);
