# Peta Subsistem DumulBungkus — keadaan sekarang & rencana naik kelas

Diperbarui 2026-12-16 ke kode **v0.36.220** (versionCode 424): 141 file Kotlin main,
40.106 baris, 69 file test, 574 unit test. Rencana pegangan: rev4
(`rencana-naik-kelas-dumulbungkus-rev4.md`). Dibaca dari kode langsung, bukan README.
Rincian putaran yang sudah beres disisihkan ke arsip:
`peta-subsistem-dumulbungkus-arsip-v193.md` (keadaan v193 utuh) dan
`peta-subsistem-dumulbungkus-arsip-v170.md`; di sini yang sudah selesai cukup
diringkas, fokusnya keadaan sekarang dan antrean berikutnya.

Ringkas yang sudah beres: **Fase 1 registry JS selesai (v183)** — semua script
document-start terdaftar (`install`/`sync` fingerprint, teardown `stopJs` 1d,
jembatan `ScriptBridges` 1e, ratchet `evaluateJavascript`, inventaris nama),
keep-rule jembatan satu aturan umum `@JavascriptInterface`, baseline checklist
manual terisi, fix ledger ukuran-tak-diketahui (`FolderLedger.trackable`, v179).
**Fase 2 orkestrasi keluar UI selesai (v188)** — `ZipNames` root, satu pintu
`DownloadLauncher.submit`/`submitFolder`, `DownloadFlow` di root dengan callback
`goHome`; impor `root → ui` tinggal 4 Intent `ComposeHostActivity`; ikatan Android
`DownloadFlow` dinyatakan cukup, dimurnikan Fase 3; gerbang manual HP Fase 2
**LUNAS** (A1–A3 + B1–B4 semua lolos, Fase 2 ditutup; bug perilaku A3 kartu
coba ulang masuk antrean terpisah §7). **Fase 3 jalan**: 3a `Hls.kt`
dipecah lima berkas (v189–190); harness test engine server palsu `ServerSocket`
(v191–192, hijau CI), meluas ke `mergeToZip` (v193, karakterisasi
`done >= size` dikunci v195) dan jalur folder (v194, antarmuka `FolderTarget`
+ sink memori); bedah engine v196–204 (`EntrySink.kt`, seam `Entry`/`Ctx`/`Pump`
ke `EngineSeam.kt`, state koneksi bersama ke `EngineWire.kt`, transport
sekuensial ke `SequentialTransport.kt`, chunk paralel ke
`ChunkedTransport.kt`, HLS/VTT ke `HlsTransport.kt`, verbatim,
`ZipDownloader` 2.053→880 baris); pagar HLS v201–203
(`ZipDownloaderHlsTest` 4 test: segmen tersambung ke zip, resume folder
lewati segmen tertulis, paralel urutan playlist + jendela tarikan + progres
tidak mundur, paralel menyerah ke satu koneksi untuk potongan > 24 MiB)
mengunci potongan HLS/VTT v204 (`HLS_BUDGET` tetap top-level global
antar-lane, `abortActive` lambda, `hlsConnections` tinggal di `ZipDownloader`);
penanda `#hls/#dash` jadi tipe `MediaKind` di `RemoteFile.kind` (v205, properti
badan jadi `copy(dlink=…)` hitung ulang; extension ekstensi diganti `fileKind`
v206 sesudah bentrok nama, dikunci `FileKindTest`); remux bentuk akhir
diputuskan **C: callback milik pemanggil, kelas remux jadi isinya, bertahap**
— langkah 1 beres v207 (`afterComplete` turun `EntrySink`→`FolderTarget`,
lambda `Ctx` cuma jalur folder), langkah 2 beres v208 (laporan bertipe
`CompletedFile` hanya di `FolderTarget.completeFile()`, `EntrySink` nol
disentuh, state `doneDir`/`doneName`/`doneKey` dihapus, remux verbatim),
langkah 3 beres v209 (keluarga remux verbatim ke `FolderRemux`, `FolderSink`
559→432 tinggal delegasi, `retargetLedger` tetap milik sink lewat lambda),
langkah 4 beres v210 (konstruksi `FolderRemux` di `DownloadService`,
`afterComplete` dicabut dari `FolderTarget` jadi parameter
`downloadToFolder`, `FolderSink` 429 baris tidak tahu remux/`convertTs`
lagi, ledger tetap milik sink) — remux C selesai; tes manual HP remux
lolos sesudah v209 terpasang (HLS `.ts`→MP4 termasuk nama bentrok `(2)`,
DASH Facebook gabung MP4, unduh ulang tidak menumpuk salinan); murnikan
ikatan Android `DownloadFlow` jalan P1 v211 (16 fungsi probe SAF verbatim
ke `TargetProbe(ctx)` + `DirReader` ikut, `DownloadFlow` 1.565→1.265) dan
P2 v212 (keputusan `folderSummary` dipisah dari SAF ke
`FolderSummaries.tally` murni lewat lambda bukti, badan penyaring + urutan
evaluasi verbatim, dikunci 9 test karakterisasi `FolderSummariesTest`,
529→538 test; pembungkus `folderSummary` masih di `DownloadFlow`) dan
P3 v213 (dedup antrean `covers`/`inQueue`/`zipDuplicateOf` verbatim ke
`QueueDedup` murni lewat tampilan `Flight` + `sameLink` suntikan, toast
tetap di flow, dikunci 22 test `QueueDedupTest`, 538→560 test) dan
P4 v214 (30 Toast `DownloadFlow` jadi `say(...)` lewat lambda `onNotice`
dari host, teks + durasi sama, Toast tinggal di `ComposeHostActivity`,
dikunci ratchet sumber `DownloadFlowNoticeTest` 2 test, 560→562 test) dan
P5 v215 (10 `activity.lifecycleScope.launch` jadi `uiScope.launch`, host
menyuntik `lifecycleScope`-nya sendiri jadi siklus hidup/pembatalan sama,
3 `vm.viewModelScope.launch` sengaja tidak disentuh, dikunci ratchet
sumber `DownloadFlowScopeTest` 2 test, 562→564 test) dan
P6 v216 (`activity: ComponentActivity` jadi `ctx: Context`, 24 titik
`this.ctx` karena `ctx` lokal `ResumeCtx?` menaungi, dikunci ratchet
sumber `DownloadFlowContextTest` 2 test, 564→566 test; hijau CI run
49668460697 commit 68932b1, terpasang di HP) dan
P7 v217 (dialog keputusan `DownloadFlow` lewat antarmuka `DialogSlot`
suntikan host: 31 `vm.pendingDialog` jadi `dialogs.current`, 7
`vm.offerDialog(` jadi `dialogs.offer(`, produksi `MainViewModel.dialogSlot`
hanya meneruskan ke `pendingDialog`/`offerDialog` jadi antrean
`DialogQueue`/`drainDialog` tidak berubah, dikunci ratchet sumber
`DownloadFlowDialogTest` 2 test, 566→568 test) dan
P8a v218 (kartu persiapan `DownloadFlow` lewat antarmuka `PrepareSlot`
suntikan host: 6 `begin` + 3 `stage` + 7 `end` + 1 `current` = 17 titik,
produksi `MainViewModel.prepareSlot` hanya meneruskan ke
`preparing`/`beginPrepare`/`stagePrepare`/`endPrepare` jadi urutan id dan
aturan kartu-masih-milik-id tetap di ViewModel, dikunci ratchet sumber
`DownloadFlowPrepareTest` 2 test, 568→570 test) dan
P8b v219 (state coba ulang/gabung zip `DownloadFlow` lewat antarmuka
`RetryState` suntikan host: 27 titik `retryInfo`/`autoMerge`/`redoSource`/
`redoName`/`pendingName`, produksi `MainViewModel.retryState` hanya
meneruskan getter/setter ke lima properti ViewModel yang sama jadi selamat
dari recreate dan host tetap membaca `vm.retryInfo`/`vm.pendingName` apa
adanya, dikunci ratchet sumber `DownloadFlowRetryTest` 2 test, 570→572
test) dan
P8c v220 (state/pekerjaan Lanjutkan `DownloadFlow` lewat antarmuka
`ResumeState` suntikan host: 36 titik, 9 properti + `startResumeJob`/
`cancelResumeJob`, produksi `MainViewModel.resumeState` hanya meneruskan
jadi state/`resumeJob` privat tetap di ViewModel dan aturan
cancel-lalu-launch tidak berubah, dikunci ratchet sumber
`DownloadFlowResumeTest` 2 test, 572→574 test). Ikatan layar
`DownloadFlow` tinggal `vm` state Cek/link +
`sessionsRev`/`viewModelScope`; berikutnya P8d Cek/link; P2b pembungkus
`folderSummary` opsional (§6/§7). Kumpulan bug bawaan ditunda sampai rencana peta selesai
(§7).
Belum tercakup harness: AES/BYTERANGE/VTT/DASH, batas
laju, offline, dan perilaku `FolderSink` SAF sendiri (ledger/nama bentrok/remux).

## 1. Bentuk sekarang dalam satu napas

Satu modul Gradle `:app`, dua package saja: `app.dumulbungkus` (122 file, 31.072 baris —
semuanya yang bukan Compose, termasuk `DownloadFlow` sejak v187) dan
`app.dumulbungkus.ui` (15 file, 8.795 baris). Karena
package utama datar, ketergantungan antar-subsistem **tidak kelihatan dari impor**; batas
subsistem saat ini berupa nama file dan disiplin komentar, bukan pagar compiler. Pola
dominannya 98 top-level `object` singleton global, bukan instance yang di-inject. Tidak ada
DI, Room/DataStore, WorkManager, atau instrumented test; persistensi = SharedPreferences
(9 berkas) + file `filesDir` + SAF.

Alur besar yang nyata:

```text
LinkFinder/Sources (pengenal murni)
  -> Extractors.forUrl().fetch() -> ShareInfo(files: RemoteFile)
  -> MainViewModel (Cek/centang) / BrowserActivity (temuan)
  -> DownloadFlow.begin() (root) / BrowserActivity -> DownloadLauncher.submitFolder()
       DownloadLauncher.submit: Sessions.add + DownloadHub.enqueue + startForegroundService
  -> DownloadService.startWorker(sourceId) per Lane
       gate Wi-Fi + PauseGate(baterai/jadwal) + StallGuard watchdog
       ZipDownloader.plan() -> downloadToZip | downloadToFolder(FolderTarget) | mergeToZip
            copyOne: extractor.resolveDownload() -> Sequential/Chunked/HlsTransport
            EntrySink: ZipSink | FolderTarget -> FolderSink(.part, ledger, nama bentrok); afterComplete -> FolderRemux (dibuat DownloadService)
       finish() -> DownloadHub.results + Sessions + Notifications
```

## 2. Peta subsistem

### 2.1 Browser / WebView (26 file, ±9.129 baris)

| File utama | Baris | Tanggung jawab |
|---|---:|---|
| `BrowserActivity.kt` | 4.498 | Shell browser Views: tab, WebView, navigasi, menu, sniffing, panel adblock, unduhan dari halaman |
| `BrowserPanels.kt` | 872 | Panel/bottom-sheet menu, kustomisasi bar, daftar tab, bookmark/riwayat |
| `BrowserStore.kt` | 486 | State+persistensi browser: tab, parked WebView, hits, riwayat, bookmark, zoom |
| `ScriptRegistry.kt` / `ScriptHandles.kt` / `ScriptBridges.kt` | 86/138/62 | Registry skrip+jembatan (Fase 1 selesai): penyambung Android + pembukuan murni per WebView, `install`/`sync`/`stop`, batas origin jembatan |
| `BrowserTools.kt` | 483 | NetLog, panel log jaringan, lihat sumber halaman |
| `HitThumbs.kt` | 408 | Thumbnail/durasi Temuan media |
| `FrameRef.kt` | 240 | JS semua frame: origin media iframe + sembunyikan AV1 |
| `PageTranslate.kt` | 222 | Ambil teks DOM, terjemahkan, suntik hasil |
| `InlineFile.kt` | 217 | Berkas tanpa jaringan: teks mentah, `blob:`/`data:`, hook `createObjectURL` |
| `StartPage.kt` / `ZoomPanel.kt` / `WebBanner.kt` | 189/173/81 | Halaman awal, panel zoom, spanduk bersama |
| `MediaSniffer.kt` / `SniffHeaders.kt` / `Incognito.kt` | 119/91/94 | Klasifikasi media request; titipan header temuan; profil penyamaran |
| `AutoUnmute.kt` / `NightMode.kt` / `PinchZoom.kt` | 221/94/72 | Script YouTube unmute; mode malam invert; pelonggar viewport |
| `UrlTools.kt` / `MediaPolicy.kt` / `TapGate.kt` / `FrameGuard.kt` / `UserAgents.kt` / `SourceRouter.kt` | 113/21/50/39/23/24 | Util URL, kebijakan autoplay, penjaga ketukan/frame, UA, pengenal halaman share |
| `SearchWidget(.kt/Activity)` | 46+108 | Widget kolom cari + popup ketik |

WebView dibuat di enam titik: browser utama dan popup sementara (`BrowserActivity:709,872`),
login (`LoginActivity:163`), WebFetch (`:90`), HeadlessFetch (`:115`), WebGet (`:196`).
Pemasangan script dipusatkan di `newWebView()` (`BrowserActivity:725-750`) dan diulang
sebagian di `onPageStarted`/`onPageCommitVisible`/`onPageFinished`.

### 2.2 Adblock & privasi (8 file, ±3.330 baris)

| File | Baris | Tanggung jawab |
|---|---:|---|
| `AdBlock.kt` | 1.923 | Daftar host/CSS, keputusan blokir jaringan/navigasi, service worker, semua JS pemburu iklan |
| `AdRules.kt` | 649 | Aturan pengguna/repo `adrules.json`, CSS/host/path, JS "Tandai iklan" |
| `Privacy.kt` | 275 | Cookie pihak ketiga, strip parameter pelacak, JS GPC/Privacy Sandbox/farbling |
| `AdblockPanel.kt` | 220 | Kerangka panel pengaturan (isi saklarnya di `BrowserActivity.showAdblock`) |
| `PathMatch.kt` / `Site.kt` / `UrlFast.kt` / `HostList.kt` | 130/94/57/47 | Pencocokan path hot path; definisi eTLD+1 tunggal; parse URL murah; validasi daftar host |
| `PrivateNet.kt` / `RedirectGuard.kt` | 70/39 | Anti-SSRF request otomatis; buang header rahasia saat redirect beda situs |

Keputusan blokir memakai `AdRules` (`AdBlock:496,522,589,681,745`), dan `AdRules` memanggil
balik `AdBlock.isNever` (`AdRules:91,371,517`) — siklus yang sekarang hanya aman karena
se-package.

### 2.3 Extractor per sumber

Kontrak di `Extractor.kt` (225): `RemoteFile` (dengan `kind: MediaKind` properti badan, v205; `MediaKind.kt` 25 baris satu-satunya titik parse penanda), `ShareInfo`, `LinkSource` (murni),
`DownloadSource`, `Extractor` (`fetch`/`resolveDownload`/`refreshFiles`/`hlsPlaylist`/
`fillSizes`), registry murni `Sources`, factory ber-Context `Extractors`.

| File | Baris | Tanggung jawab |
|---|---:|---|
| `DirectExtractor.kt` | 687 | File http(s) biasa + HLS + DASH Facebook + lane direct tambahan `direct2..6` |
| `DriveExtractor.kt` | 638 | Drive publik `embeddedfolderview` + API saat login, crawl, ukur menyusul |
| `TeraBoxExtractor.kt` | 541 | Scraping share, dlink, HLS resmi, refresh alamat kedaluwarsa |
| `PixeldrainExtractor.kt` | 275 | API JSON resmi file/list |
| `WebGet.kt` / `HeadlessFetch.kt` / `WebFetchActivity.kt` | 257/180/586 | Ambil lewat WebView tersembunyi/terlihat untuk situs yang menolak klien biasa |
| `DriveAuth.kt` / `LoginActivity.kt` | 170/331 | OAuth Google; login TeraBox + `CookieStore` (tinggal di file Activity) |
| `ExtractCancel.kt` / `DisguisedHls.kt` / `FbDash.kt` / `LinkFinder.kt` | 101/141/183/28 | Pembatalan per operasi; HLS bersamaran; penanda DASH; cari link di teks |

Registry: `Sources.all = [TeraBox, Drive, Pixeldrain, Direct] + DirectLanes.extra`.
Extractor menerima lambda (`cookieProvider`, `token`, `headersFor`), bukan Context — pola
sehat yang sudah ada. Pengecualian: `DirectLanes.pick(ctx)` membaca `Prefs`+`DownloadHub`,
dan Drive menulis `CheckProgress` global.

### 2.4 Download engine, antrean, lane, gerbang

| File | Baris | Tanggung jawab |
|---|---:|---|
| `ZipDownloader.kt` | 880 | Orkestrasi per file: retry/resume/refresh, keputusan koneksi (`connectionsFor`/`hlsConnections`), tulis ke `EntrySink`, rencana nama, gabung zip |
| `HlsTransport.kt` | 656 | Transport HLS/VTT/DASH `pumpHls`/`pumpVtt`/`hlsParallel` (v204, `wire`+`isPaused`+lambda `rateLimiter`/`abortActive`); `HLS_BUDGET` private top-level = satu anggaran global antar-lane |
| `ChunkedTransport.kt` | 234 | Transport chunk paralel `pumpChunked`/`fetchChunk` (v200, `wire`+`isPaused`+lambda pilihan user/`abortActive`); `connectionsFor` tetap di `ZipDownloader`, `RateLimiter` isi tak disentuh |
| `SequentialTransport.kt` | 263 | Transport sekuensial `pump`/`pumpCall` (v199, `wire`+`isPaused`) + fungsi bebas tunggu/progres/catat `waitUntilAllowed`/`sleepChecked`/`emit`/`note`/`ukur` |
| `DownloadService.kt` | 669 | FGS: worker per sumber, wakelock, notifikasi, watchdog stall, gerbang, finalisasi sesi |
| `DownloadLauncher.kt` | 109 | Satu pintu antrean (2b/2c): `submit`/`submitFolder`, sesi+enqueue+start service |
| `DownloadHub.kt` | 370 | Jembatan memori layar↔service: antrean FIFO, aktif per sumber, slot StateFlow, hasil |
| `Lane.kt` / `PauseGate.kt` / `BatteryGate.kt` / `ScheduleGate.kt` | 64/81/53/84 | Jalur per sumber; keputusan jeda gabungan; baterai; jendela jam+alarm+receiver |
| `ResumeCheck.kt` / `LinkRefresh.kt` / `ParallelCooldown.kt` / `DownloadGuards.kt` | 70/68/30/44 | Validasi Range; refresh 403/410; cooldown paralel; stall+wakelock murni |
| `Bandwidth.kt` / `NetworkCheck.kt` / `SpeedMeter.kt` | 78/78/24 | Deteksi throttling; Wi-Fi gate; kecepatan EMA |

Masuk antrean satu pintu: `DownloadLauncher.submit` (2b, v185) — satu-satunya tempat
`DownloadHub.enqueue` + start service untuk unduhan baru, dikunci test penghitung sumber.
Jalur browser masuk lewat `submitFolder` (2c, v188) yang merakit `PendingDownload`;
`DownloadFlow` masih merakit `PendingDownload`-nya sendiri lalu `submit`. Kebijakan engine disuntik lambda dari
service; engine tidak membaca `Prefs` sendiri. Tiga lapis gerbang bertemu di engine: jeda
(`slot.paused`), Wi-Fi saja (lambda `allowed`), offline grace (`isOnline`). Paralelisme
direct dicapai dengan memalsukan sumber `direct2..6` karena satu aktif per `sourceId`.

### 2.5 Sink, ledger, nama bentrok

| File | Baris | Tanggung jawab |
|---|---:|---|
| `EntrySink.kt` / `EngineSeam.kt` / `EngineWire.kt` | 43/43/67 | Kontrak tujuan tulis (v196; `afterComplete` dicabut v207) + seam `Entry`/`Ctx`/`Pump` (v197; `Ctx.complete`/`afterComplete` lambda sejak v207–208) + state koneksi bersama `client`/`activeCalls`/`pulledBytes`/`quiet` (v198), verbatim dari file engine |
| `FolderTarget.kt` | 34 | Kontrak folder untuk engine (v194): `EntrySink` + `alreadyThere`/`abort` + `CompletedFile`/`completeFile` laporan bertipe (v208); `afterComplete` dicabut v210 jadi parameter `downloadToFolder`; engine tidak lagi tahu sink konkret |
| `FolderSink.kt` / `FolderRemux.kt` | 429/159 | Pelaksana produksi `FolderTarget`: sink SAF, `.part`, identitas, nama bentrok, ledger (tetap milik sink, `retargetLedger` lambda); keluarga remux `.ts→.mp4`/gabung `.dash` verbatim sejak v209, dibuat `DownloadService` sejak v210 |
| `ShareScan.kt` | 240 | Pindai tujuan vs pilihan untuk chip Utuh/Sebagian/.part |
| `Integrity.kt` / `ZipDirectory.kt` | 198/196 | Verifikasi CRC/SHA; baca central directory zip (murni JDK) |
| `FolderLedger.kt` | 198 | Bukti permanen "sudah diunduh ke folder itu": kunci SHA-256, DONE/STALE, aturan skip |
| `NameClash.kt` / `ZipNames.kt` / `ZipTargets.kt` / `PartIdentity.kt` | 65/59/51/54 | Kebijakan bentrok murni; nama entry zip; pilih zip lama; identitas `.part` |

`EntrySink`+`ZipSink` punya berkas sendiri sejak v196. Orkestrasi remux
selesai dilunasi bentuk C v207–210: sink penulis SAF/bentrok/ledger saja,
`FolderRemux` dibuat pemanggil (`DownloadService`) dan masuk engine sebagai
lambda `afterComplete`; tes manual HP remux lolos (HLS `(2)`, DASH, unduh
ulang tanpa salinan menumpuk).

### 2.6 Media / HLS / remux / audio

| File | Baris | Tanggung jawab |
|---|---:|---|
| `TsMp4.kt` | 841 | Demux TS + tulis MP4 sendiri (H.264+AAC), murni stream/file |
| `TsRemux.kt` | 573 | Orkestrasi `.ts→.mp4`, cadangan MediaMuxer, `muxDash`, cek struktur |
| `HlsParser.kt` | 379 | Parser playlist/rendition, gabung VTT, loader master→media (murni) |
| `HlsIndex.kt` / `HlsMark.kt` / `HlsChoice.kt` / `HlsIo.kt` | 65/23/32/40 | Indeks segmen SharedPreferences; penanda `#hls`; model pilihan kualitas layar; helper baca jaringan |
| `PlayProxy.kt` | 406 | Proxy 127.0.0.1 bertoken untuk pemutar luar, sesi file+HLS |
| `AudioExtract.kt` | 206 | Trek AAC jadi `.m4a` via MediaExtractor/Muxer |
| `HlsBudget.kt` / `RemuxCheck.kt` / `ExternalPlay.kt` | 70/58/70 | Anggaran memori HLS; pemeriksa hasil remux; putar pemutar luar |

Fase 3a (v189) memecah `Hls.kt` (531) yang dulu mencampur empat lapis itu jadi lima
berkas di atas, isi verbatim. Blok impor warisan `Hls.kt` sudah dibersihkan per berkas
di v190, jadi batas lapisnya kelihatan dari impor: `HlsChoice`/`HlsMark` tanpa impor,
hanya `HlsIndex` yang menyentuh `Context`, hanya `HlsIo` yang menyentuh jaringan.
Sisa campurannya: `HlsParser` masih memuat `HlsLoader`+`HlsVtt` di berkas yang sama.

### 2.7 UI Compose (15 file, 8.795 baris) + ViewModel + DownloadFlow

| File | Baris | Tanggung jawab |
|---|---:|---|
| `ui/BerkasScreen.kt` | 3.036 | File manager SAF + status zip/part + remux/audio + sesi |
| `ui/UnduhScreen.kt` | 1.478 | Beranda: link, Cek, pohon file, pilihan |
| `MainViewModel.kt` | 973 | State Cek/tree/sizing/scan/dialog/resume (di package root) |
| `DownloadFlow.kt` | 1.266 | Orkestrasi mulai/resume unduhan — 0 `@Composable`, di root sejak v187, callback `goHome`; probe SAF keluar ke `TargetProbe` v211, keputusan ringkasan folder ke `FolderSummaries` v212, dedup antrean ke `QueueDedup` v213, Toast jadi lambda `onNotice` host v214, scope jadi `uiScope` suntikan host v215, `ctx: Context` v216, dialog lewat `DialogSlot` v217, persiapan lewat `PrepareSlot` v218; ikatan tinggal `vm` state lain + `viewModelScope` |
| `TargetProbe.kt` | 322 | Probe tujuan SAF/ContentResolver (16 fungsi + `DirReader`), cuma butuh `Context` |
| `FolderSummaries.kt` | 41 | Keputusan murni ringkasan Lanjutkan folder (`tally` + `FolderTally`), bukti masuk lambda, 9 test karakterisasi |
| `ui/LainnyaScreen.kt` / `ui/AntreanScreen.kt` / `ui/ComposeHostActivity.kt` | 910/781/789 | Pengaturan/akun; antrean; host pager+intent |
| `ui/DownloadDialogs.kt` / `ui/DownloadJobCard.kt` / `ui/BackupCard.kt` / `ui/VerifyDialog.kt` | 377/350/298/187 | Dialog keputusan; kartu unduhan; cadangan; verifikasi berkas |

Dua sistem UI hidup berdampingan: Compose (`MainViewModel`+`DownloadHub` StateFlow) dan
Views browser (singleton `BrowserStore`/`AdBlock`/`Privacy`). `ui → root` ada 122 baris
impor; `root → ui` tinggal 4 baris, semuanya Intent ke `ui.ComposeHostActivity`
(`BrowserActivity`, `BubbleService`, `ClipPasteActivity`, `Notifications`).

### 2.8 Penyimpanan, sesi, notifikasi, utilitas

| File | Baris | Tanggung jawab |
|---|---:|---|
| `BrowserStore.kt` | 493 | Riwayat/bookmark/tab + state hidup (parked WebView, hits) |
| `Prefs.kt` | 408 | 38 kunci setelan, baca-tulis prefs tiap panggilan |
| `Sessions.kt` | 319 | Catatan unduhan persisten + penanda aktif + tawaran Lanjutkan |
| `Updater.kt` / `BubbleService.kt` / `Notifications.kt` | 271/279/193 | Cek rilis GitHub; gelembung overlay; notifikasi progres/hasil (pemakai tunggal: service) |
| `Backup.kt` / `History.kt` / `FileTree.kt` | 183/119/213 | Ekspor/impor terenkripsi; riwayat link; pohon file hasil Cek |
| Util murni | — | `Format`, `UrlTools`, `Site`, `PathMatch`, `UrlFast`, `HostList`, `FileKind`, `DialogQueue`, `ScanGate`, `CheckProgress` |

Sembilan berkas SharedPreferences, dua di antaranya dipakai rame-rame:
`dumulbungkus_prefs` (4 pemilik: Prefs/History/Sessions/DriveAuth — termasuk refresh token
Google) dan `dumulbungkus_browser` (5 pemilik). Token/cookie di prefs `MODE_PRIVATE` biasa,
tanpa KeyStore; `allowBackup=false`. Antrean unduhan hanya di memori — proses mati, item
menunggu hilang, yang selamat penanda `Sessions`.

Test: 574 di 69 file, semuanya JVM (`MediaKindTest` 7 + `FileKindTest` 1, v205–206; `FolderSummariesTest` 9, v212; `QueueDedupTest` 22, v213; ratchet sumber `DownloadFlowNoticeTest` 2, v214; ratchet sumber `DownloadFlowScopeTest` 2, v215; ratchet sumber `DownloadFlowContextTest` 2, v216; ratchet sumber `DownloadFlowDialogTest` 2, v217; ratchet sumber `DownloadFlowPrepareTest` 2, v218; ratchet sumber `DownloadFlowRetryTest` 2, v219; ratchet sumber `DownloadFlowResumeTest` 2, v220). Yang teruji = logika murni yang sudah dipisah
(parser, gerbang, ledger, TsMp4) plus harness engine (`EngineTestKit` server palsu
`ServerSocket` mentah, nol dependensi baru): `ZipDownloaderEngineTest` 10 test
`downloadToZip`, `ZipDownloaderMergeTest` 5 test `mergeToZip` (termasuk entry lama lebih panjang
dari rencana disalin utuh nol request, v195),
`ZipDownloaderFolderTest` 4 test `downloadToFolder` lawan `MemoryFolder` (v194:
tulis `.part` lalu resmi, sudah-ada dilewati nol request, sisa diteruskan Range,
batal menyimpan `.part`), `ZipDownloaderHlsTest` 4 test HLS (v201–203: playlist VOD
3 segmen tersambung byte-per-byte ke zip + progres akhir ukuran asli; resume
folder hanya ambil segmen ketiga, `.part` dibuka di byte terakhir; paralel
6 segmen/3 koneksi tertulis urutan playlist, jendela tarikan koneksi+1,
progres tidak pernah mundur; cabang paralel menyerah ke satu koneksi
untuk potongan 24 MiB+1, segmen besar diminta 2× dan yang kecil tidak diulang).
Belum tercakup harness: AES/BYTERANGE/VTT/DASH, batas laju, offline,
perilaku `FolderSink` SAF sendiri. Nol test langsung untuk `Prefs`/`Sessions`/
`BrowserStore`/`Backup`/`DownloadService` dan seluruh package `ui` (8.794 baris).

## 3. Titik campur aduk terbesar

- **`BrowserActivity` 4.498** — shell browser, tab manager, WebView factory, JS installer,
  network interceptor, media sniffer, panel+editor adblock, diagnostik, file saver, blob
  extractor, pemilih kualitas HLS, orkestrator unduhan. `onCreate` saja ±427 baris UI
  programatis.
- **`BerkasScreen` 3.036** — file manager SAF, persistence UI (`BerkasStore` privat di file
  layar), operasi destruktif, clipboard engine, converter media, thumbnail engine,
  rekonsiliasi sesi unduhan, pemeriksa zip, dan satu composable utama ±913 baris.
- **`ZipDownloader` 880** — orkestrasi batch zip/folder/merge, penamaan
  rencana, retry/resume/refresh, keputusan koneksi; tiga transport keluar
  v199/v200/v204, `RateLimiter` masih tinggal di berkas ini. Hanya mengimpor
  `android.util.Log`; sejak v194 tidak lagi tahu `FolderSink` konkret (kontrak
  `FolderTarget`), tapi masih terikat tipe lain (`FolderLedger`, `MediaKind`,
  `Bandwidth`, `ParallelCooldown`).
- **`AdBlock` 1.923** — daftar host, keputusan blokir, service worker, dan tujuh script JS
  pemburu iklan dalam satu file; panel pengaturannya justru tinggal di `BrowserActivity`.
- **`DownloadFlow` 1.266** — controller alur, perencana
  resume, kebijakan ganti zip. Sudah di root (v187) dan antre lewat
  `DownloadLauncher`, probe SAF sudah keluar (P1 v211), keputusan ringkasan
  folder sudah murni (P2 v212), dedup antrean sudah murni (P3 v213), Toast
  sudah jadi lambda `onNotice` host (P4 v214), scope sudah `uiScope`
  suntikan host (P5 v215), `ctx: Context` bukan `ComponentActivity`
  lagi (P6 v216), tinggal menulis state `MainViewModel`
  langsung — dinyatakan cukup untuk Fase 2, dimurnikan Fase 3.

## 4. JavaScript suntikan (Fase 1 selesai, ringkas)

Semua script document-start terdaftar di `ScriptRegistry` (pembukuan murni
`ScriptHandles` per WebView + penyambung Android): PinchZoom, NightMode, Privacy,
FrameRef+AV1, enam entri AdBlock (`netfail/push/fb-box/fb-appbar/diagnet/sweep`),
AutoUnmute (origin ketat YouTube). `install` untuk isi tetap, `sync` fingerprint
isi penuh untuk isi bergantung setelan (baru dipasang dulu, lama dilepas,
`sync(null)`=lepas). Teardown 1d: `stopJs` PUSH/FB/sweep/AutoUnmute menghentikan
yang hidup di dokumen terbuka; batasnya stop hanya frame teratas, nyala lagi baru
sesudah reload, tab held/parkir menyusul `onPageStarted`, stopJs AutoUnmute belum
ada pemanggil, netfail/diagnet sengaja tanpa stopJs. Jembatan `dumulFrame` (semua
origin) dan `dumulUnmute` (YouTube, TapGate) terdaftar `ScriptBridges` dengan batas
origin terkunci konstruktor; `Android`/`dumulGet` WebView sementara tidak jadi
BridgeEntry tapi jumlahnya dikunci ratchet. `RegistryRatchetTest` mengunci
`evaluateJavascript` daftar putih 30 panggilan/7 berkas dan jumlah
`addWebMessageListener`/`addDocumentStartJavaScript`/`addJavascriptInterface`;
`ScriptInventoryTest` mengunci nama entri incl. `privacy` dinamis. Evaluate
sekali-jalan yang dinyatakan tetap ada (cosmetic, blob, terjemahan, diagnosa, dll).
Belum terdaftar: HOOK WebFetch/Headless (WebView sekali pakai, paling tidak mendesak).

Utang sadar: broadcast `av1Webs` masih pola sendiri (registry belum punya enumerasi
WebView; AV1 menyapu tab held/parkir, NightMode tidak); `removeAll`/`removeBridge`
belum dipanggil di destroy (sengaja); komentar basi `ScriptRegistry.kt:14`;
callback global `FrameRef.onMedia`/`AutoUnmute.permit` manual oleh Activity.
Rincian inventaris per script ada di arsip v193 §4.

## 5. Arah ketergantungan: sehat vs terbalik

**Sudah sehat, pertahankan:** keputusan murni dipisah dari efek Android
(`PauseGate.step`, `FolderLedger.skip`, `ResumeCheck`, `LinkRefresh`, `NameClash`,
`RemuxCheck`, `MediaPolicy`); extractor menerima lambda bukan Context; engine menerima
kebijakan sebagai lambda dari service; `Site` satu definisi eTLD+1; `Notifications` dan
`Privacy` masing-masing satu pemakai.

**Terbalik/liar, dengan contoh:**

1. ~~ViewModel mengimpor UI~~ — tertutup v184/v187: `ZipNames` di root, `DownloadFlow`
   pindah root; `root → ui` tinggal 4 Intent `ComposeHostActivity`.
2. Notifikasi/service tahu layar: `Notifications:11`, `BubbleService:26`,
   `BrowserActivity:43` mengimpor `ui.ComposeHostActivity`; dua shell saling membuka.
3. Siklus `AdBlock ↔ AdRules` (di atas).
4. Storage tahu registry extractor: `History`/`Sessions` bergantung `Sources`/`ShareInfo`.
5. `Prefs` tahu internal unduhan: `Prefs:111` memakai `DirectLanes.MAX`, `:246` enum
   `NameClash`. `Prefs` juga fan-in terbesar (19 file).
6. Extractor tahu antrean: `DirectExtractor:174-183` membaca `Prefs`+`DownloadHub`; lane
   menyamar jadi identitas sumber dan bocor ke sesi/riwayat permanen.
7. ~~Engine tahu sink konkret / sink tahu remux~~ — tertutup v194
   (`FolderTarget`) dan v210 (konstruksi remux di `DownloadService`, ledger
   tetap milik sink lewat lambda `retargetLedger`).
8. ~~Ledger/engine tahu encoding penanda media~~ — tertutup v205–206 (`MediaKind`
   di `RemoteFile.kind`; parse penanda tinggal di `MediaKind.of` + string masukan
   `DirectExtractor.fetch`, ratchet test). `DashMark.parse` info suara tetap di ledger.
9. Kontrak extractor membawa semantik transport engine (`DownloadSource.hls/dash`,
   `RemoteFile.fsid` khusus TeraBox).
10. Singleton state global: `BrowserStore.parked: WebView?`, `DownloadHub`,
    `CheckProgress`, `ParallelCooldown`, `BerkasNav`/`BerkasStore` di file layar.
11. Duplikasi akibat batas tak terlihat: UA disalin 4 tempat, `HeadProbe` dua implementasi,
    tiap extractor bikin OkHttpClient sendiri (sebagian tanpa `RedirectGuard`).

## 6. Rencana naik kelas bertahap

Prinsip: **bukan big bang, bukan NDK.** Native Core artinya inti Kotlin murni tanpa
ketergantungan UI Android. Multi-module Gradle belakangan, sesudah batas terbukti.
Setiap fase berakhir ship-able, test lama hijau **tanpa diubah**; kalau test harus diubah
karena refactor, perilaku ikut berubah — berhenti dan periksa. Komentar "kenapa" yang
sekarang ada ikut pindah bersama kodenya.

### Fase 0–2 — SELESAI (ringkas)
Pagar karakterisasi, registry JS (Fase 1, v183), dan orkestrasi unduhan keluar UI
(Fase 2, v188) selesai; rincian per langkah di arsip v193 §6. Sisa yang dibawa:
utangan sadar §4, ikatan Android `DownloadFlow` (dimurnikan Fase 3). Gerbang manual
HP Fase 2 **LUNAS** 2026-12-15 (paket A unduhan nyata + antre 2 item + putus
Wi-Fi, paket B 4 skenario browser 2c, semua lolos) — Fase 2 ditutup; satu bug
perilaku dari A3 dicatat di §7 sebagai antrean terpisah, bukan penahan refactor.

### Fase 3 — Bedah engine dan sink (Native Core) — jalan
Sudah: 3a pecah `Hls.kt` (v189–190); harness test engine server palsu (v191–192,
hijau CI) meluas ke `mergeToZip` (v193); antarmuka `FolderTarget` +
`ZipDownloaderFolderTest` sink memori (v194) — engine tidak lagi tahu `FolderSink`
konkret, jalur folder terkarakterisasi tanpa SAF; bedah v196–204
(`EntrySink.kt`, seam `Entry`/`Ctx`/`Pump` ke `EngineSeam.kt`, state koneksi
bersama ke `EngineWire.kt`, transport sekuensial `pump`/`pumpCall` +
keluarga tunggu ke `SequentialTransport.kt`, chunk paralel
`pumpChunked`/`fetchChunk` ke `ChunkedTransport.kt`, HLS/VTT
`pumpHls`/`pumpVtt`/`hlsParallel` ke `HlsTransport.kt`, verbatim;
`gaveUp`/`isPaused` masih kebijakan `ZipDownloader`, `HLS_BUDGET` tetap
global top-level, `abortActive` lambda supaya `refreshScope` ikut batal,
`hlsConnections` tinggal). Pagar HLS v201–203 (4 test zip+resume
folder+paralel+menyerah > 24 MiB) mengunci potongan v204; penanda
`#hls/#dash` jadi tipe `MediaKind` di kontrak `RemoteFile` (v205, bentrok
`fileKind` dibereskan v206). Remux: bentuk akhir diputuskan **C — callback
milik pemanggil sebagai bentuk akhir, kelas remux jadi isinya, dikerjakan
bertahap**, tiap langkah satu patch, perilaku tetap sama: (1) kontrak
`afterComplete` turun ke `FolderTarget`, engine menerimanya lambda
`Ctx.afterComplete` cuma dari jalur folder — **beres v207**; (2) laporan
bertipe `CompletedFile(dir, name, key)` hanya di `FolderTarget.completeFile()`
(default `complete(); return null`), `afterComplete(done, …)`, lambda
`Ctx.complete` sejajar, state basi `done*` dihapus — **beres v208**; (3) keluarga remux
pindah verbatim ke `FolderRemux(ctx, convertTs, retargetLedger, failure)`
(sink masih memegangnya dan mendelegasikan `afterComplete`; pagar `freeName`
menyusul dari rumah barunya, `mp4Good` nilai test tipis) — **beres v209**;
(4) konstruksi kelas itu pindah ke
`DownloadService`, `afterComplete` dicabut dari `FolderTarget` jadi parameter
`downloadToFolder` (default no-op, trailing lambda test lama tetap kebaca),
`convertTs`/`failure` dari service, `retargetLedger` tetap lambda milik sink
— **beres v210, remux C selesai**. Tes manual HP sesudah v209 terpasang
lolos: HLS `.ts`→MP4 termasuk nama MP4 terpakai jadi `(2)`, DASH Facebook
digabung MP4, unduh ulang tidak menumpuk salinan (retarget ledger jalan). Jebakan nama `(2)`, `freeName` menyerah di 100, dan urutan
catat-ledger **jangan disentuh** di langkah 2–4, itu patch terpisah. Sesudahnya
ikatan Android `DownloadFlow` dimurnikan. Selesai bila: test lama hijau tanpa diubah + harness
engine hijau. Belum tercakup harness: AES/BYTERANGE/VTT/DASH, batas
laju, offline, perilaku
`FolderSink` SAF sendiri. Karakterisasi `done >= size` `mergeToZip` dikunci
apa adanya v195 (entry lebih panjang disalin utuh, nol request); sama-ukuran-
isi-beda belum dikunci terpisah.

### Fase 4 — Batas penyimpanan dan singleton (Dependency Management)
Satu pemilik per berkas prefs; token/cookie pindah ke penyimpanan khusus; `BrowserStore`
berhenti memegang WebView/handler (pemilik lifecycle tab yang memegang); `CheckProgress`
jadi bagian kontrak Cek, bukan global; `Prefs` berhenti tahu `DirectLanes`/`NameClash`
(kebijakan dibaca di pinggir, diteruskan sebagai nilai). Aturan arah ditegakkan review:
UI → engine → inti, tidak pernah sebaliknya. Selesai bila: fan-in `Prefs` turun dan tidak
ada siklus antar-subsistem yang diketahui.

### Fase 5 — Package per subsistem, lalu multi-module bila terbukti
Pindahkan file ke package `browser/`, `adblock/`, `extract/`, `download/`, `media/`,
`storage/`, `ui/` — murni pindah, tanpa ubah logika; impor yang muncul adalah peta
ketergantungan sebenarnya, dan yang melanggar arah Fase 4 diperbaiki di situ. Sesudah
satu-dua rilis stabil, package inti (`extract`, `download` inti, `media` parser) boleh
jadi modul Gradle terpisah agar compiler yang menjaga batasnya. Selesai bila: tidak ada
impor melanggar arah, dan build/test sama hijau.

Urutan ini sengaja risiko terkecil dulu: registry JS menyelesaikan kelas bug lifecycle
yang berulang tanpa menyentuh engine; orkestrasi UI sesudahnya; engine yang paling
berisiko di tengah saat jaring test sudah lebih rapat; package/module terakhir karena
itu hanya menegakkan batas yang sudah terbukti, bukan menciptakan batas baru.

## 7. Keadaan antrean (rev4, per v220)

- **Berikutnya: P8 state `vm` di `DownloadFlow` per tema** — dialog beres
  v217 lewat `DialogSlot`, persiapan beres v218 lewat `PrepareSlot`,
  retry/merge beres v219 lewat `RetryState`, Lanjutkan beres v220
  lewat `ResumeState`; ikatan layar terakhir
  tinggal `vm` (`viewModelScope` + state Cek/link + `sessionsRev`;
  Cek/link paling akhir;
  jangan satu antarmuka raksasa)
  (P1 probe ke `TargetProbe` beres v211, P2 keputusan `folderSummary`
  murni + 9 test karakterisasi beres v212, P3 dedup antrean murni + 22
  test beres v213, P4 Toast jadi lambda `onNotice` host + ratchet
  sumber 2 test beres v214, P5 `uiScope` suntikan host + ratchet
  sumber 2 test beres v215, P6 `ctx: Context` + ratchet sumber 2 test
  beres v216 hijau CI run 49668460697 commit 68932b1 terpasang,
  P7 dialog lewat `DialogSlot` + ratchet sumber 2 test beres v217,
  P8a persiapan lewat `PrepareSlot` + ratchet sumber 2 test beres v218,
  P8b retry/merge lewat `RetryState` + ratchet sumber 2 test beres v219,
  P8c Lanjutkan lewat `ResumeState` + ratchet sumber 2 test beres v220,
  crosscheck v220 beres: bersih, layak ship, backing dan aturan job
  tetap di ViewModel, suite lokal 574 test, tepat 36 titik, cancel-lalu-launch
  tidak berubah (ship/CI menyusul),
  remux bentuk C selesai v207–210; P2b = pembungkus
  `folderSummary` pindah verbatim ke
  `TargetProbe` opsional;
  pagar `freeName` bisa dipisah dari `DocumentFile` lewat
  predikat `findFile` untuk test karakterisasi kecil menyusul, `mp4Good`
  nilai test tipis; jebakan nama `(2)`/`freeName` 100/urutan ledger jangan
  disentuh). Harness zip+gabung+folder+HLS sebagai pagar; remux sendiri
  belum ada test unit-nya, bukti perilakunya tes manual HP lolos di atas.
- **Gerbang manual HP Fase 2: LUNAS** 2026-12-15 — A1 file kecil, A2 antre
  2 item tanpa nyalip, A3 putus Wi-Fi (retry lalu gagal, file aman), B1 file
  biasa dari web lewat `submitFolder`, B2 temuan media, B3 folder/banyak file
  jadi 1 antrean, B4 pindah tab/minimize tetap jalan — semua lolos, Fase 2
  ditutup. Form terisi di luar repo.
- **Kumpulan bug bawaan (ditunda sampai rencana peta subsistem selesai)**,
  baru dibereskan sesudahnya, bukan penahan refactor: (1) bug perilaku A3 —
  kartu coba ulang 1 file gagal tidak hilang otomatis sesudah percobaan
  selesai dan unduhan sudah utuh, berpotensi spam/menyesatkan; (2) hapus
  sesi TeraBox ikut me-logout situs lain (mis. GitHub) karena
  `CookieStore.signOut` memakai `removeAllCookies` + `deleteAllData()`
  global, dialognya cuma menyebut TeraBox; (3) akar cookie verifikasi
  TeraBox — `ndus` tidak sampai domain share `1024terabox.com` karena
  `restoreToWebView` berhenti di snapshot per-alamat, file perlu verifikasi
  selalu `nofiles`/tanpa `dlink` walau hapus sesi + verifikasi ulang (file
  tanpa verifikasi normal; login lewat browser tampilan desktop terbukti
  menyembuhkan), dan kartu "Login ulang" menyesatkan karena mengarahkan ke
  jalan yang tidak menyembuhkan. Perbaikannya di akar cookie, bukan cuma
  kartu; (4) thumbnail video player basi kalau judulnya sama, normal
  sesudah rename (ditemukan tes manual remux v209).
- **Baseline checklist manual: terisi, semua lolos**, dua masalah sejak baseline
  jangan dituduhkan ke refactor: YouTube layar hitam kunjungan pertama (lolos
  sesudah reload); widget cari menimpa tab terakhir bukan tab baru. Versi persis
  yang diuji tidak tercatat; berkas terisi di luar repo, `docs/CHECKLIST-MANUAL.md`
  tidak ada di salinan repo terakhir.
- **Bug ledger codeload tertutup (v179)** — rincian di arsip v193 §7.
- **Utang disengaja** (rev4 §7): `BerkasScreen` 3.036 baris dan singleton tidak
  dilunasi rencana ini kecuali disentuh Fase 3/4. Utang sadar §4 dibawa.
- Keputusan rasa terbuka: OVERWRITE nama bentrok tetap melewati file terbukti sama
  (v0.36.161, dikunci test) — belum ada keputusan mengubahnya.
