package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.347 (arah dependency, batch 0): pagar graf antar-package. Memindai semua `import app.dumulbungkus.<paket>.<nama>`
 * ke package lain dan referensi fully-qualified di badan kode (komentar dan KDoc tidak dihitung), lalu mengunci jumlah
 * tepi per pasangan `dari>ke` PERSIS sama dengan [impor] dan [fq]. Aturannya:
 * - tepi bertambah = test merah (jangan menambah dependency tanpa sengaja);
 * - tepi berkurang = test juga merah sampai angkanya diturunkan di sini, jadi kemajuan batch dependency terkunci dan
 *   tiap batch wajib menghapus tepi yang diputusnya dari daftar ini.
 * `R` (generated) dan impor ke package yang sama tidak dihitung. Root (`SearchWidget`) dihitung sebagai `root`.
 * Keadaan awal = v0.36.346 (v0.36.345 + buang impor mati). v0.36.348: `core` jadi package tujuan, daftar disesuaikan dengan tepi yang pindah.
 * v0.36.349: `Site`, `RedirectGuard`, `LinkClean`, dan `UrlHost` ke core (batch 1b+1c).
 * v0.36.351: tipe kontrak download pindah dari ui ke download (batch 2).
 * v0.36.352: model data (`RemoteFile`, `ShareInfo`, `DownloadSource`, penanda media) pindah ke core (batch 3a).
 * v0.36.353: pengenal link (LinkSource, Sources, LinkFinder, SourceRouter, pengenal URL tiap sumber) pindah dari extract ke core (batch 3b).
 * v0.36.356: `Backup` keluar dari storage ke package `backup` sendiri; storage tidak lagi mengimpor extract.
 * v0.36.357 (batch 4): registry skrip JS (ScriptRegistry, ScriptHandles, ScriptBridges) keluar dari browser ke package `script` (daun baru);
 * `adblock>browser` menyusut 8 -> 3, `adblock>script` 5 dan `browser>script` 13 muncul (impor sepackage lama jadi lintas, bukan dependency baru).
 * v0.36.358 (batch 5): `AdblockPanel` dan `AdServiceWorker` pindah dari adblock ke browser (penerus `AdBlock.installServiceWorker` dihapus); `adblock>browser` 3 -> 0,
 * adblock sekarang tidak mengimpor browser sama sekali. browser>adblock tetap 26 (impor AdblockPanel hilang, impor AdBlock di AdServiceWorker muncul).
 * v0.36.359 (batch 5, sisa): `extract>browser` 4 -> 0. `WebBanner` pindah ke extract, `SniffHeaders` ke storage (browser>storage 8 -> 15, extract>storage +1),
 * `webOrigin` dari FrameRef ke core.UrlHost (browser>core +1, extract>core +1). extract tidak lagi mengimpor browser sama sekali.
 * v0.36.361 (batch 5, sisa): `extract>download` 1 -> 0. `DirectLanes.pick` pindah ke `download.DirectLanePick` (download>core +2, extract>core -1; download>extract tetap 9).
 * extract sekarang tidak mengimpor browser maupun download.
 * v0.36.362 (batch 5, sisa): `browser>ui` 3 -> 2. Impor `ui.Row` di `HitListAdapter` ternyata mati: kelas bersarang privat `Row` di berkas itu
 * menutupinya, jadi `Row(ctx)` tidak pernah menunjuk ke data class `ui.Row` (ImporLintasPackageTest tidak menangkapnya karena nama `Row` ada di badan).
 * Dua tepi sisanya (`BrowserActivity`, `SniffViews` -> `ui.ComposeHostActivity`) adalah tujuan Intent, pengecualian sah yang tidak diabstraksi:
 * identitasnya dikunci di `PackageDirectionTest` (v0.36.364 memindahkan dan memperluas kuncinya ke semua pengecualian Intent, plus arah lapisan).
 * v0.36.363 (batch 5, sisa): `media>extract` 4 -> 0. `ExtractScope`, `HlsPlaylist`, dan `HeadProbe` (tipe kontrak kecil milik Extractor) pindah ke core;
 * `ExternalPlay.resolveAll` tidak lagi menerima `Extractor` tapi lambda `(HeadProbe) -> List<DownloadSource>` (satu-satunya pemanggil, MainViewModel,
 * meneruskan `extractor.resolveDownload`). media sekarang tidak mengimpor extract sama sekali.
 * v0.36.364 (batch 6): arah dikunci di `PackageDirectionTest` (tiap tepi turun menurut lapisan, pengecualian Intent terdaftar); test ini tetap mengunci jumlah tepi.
 * v0.36.377 (putus pengecualian Intent): `browser>ui` 2 -> 0, `download>ui` 1 -> 0, fq `ui>browser` 1 -> 0; Activity tujuan dibuka lewat nama string
 * `core.ActivityTargets` (browser>core +2, download>core +1, ui>core +1). Tidak ada lagi tepi naik/datar di graf.
 * v0.36.373 (multi-module, langkah 1): berkas dibaca lewat [AkarSumber.semuaBerkas] (semua akar sumber), bukan menebak satu path dari direktori kerja.
 * v0.36.394 (password manager, batch 1): kripto envelope turun dari `Backup` ke `storage.Envelope`; `backup>storage` 2 -> 3.
 * v0.36.395 (password manager, batch 2): package `vault` baru (lapisan 3): `vault>core` 1 (UrlHost), `vault>storage` 2 (Envelope).
 * v0.36.397 (password manager, batch 3): UI vault di `ui/` memakai package `vault`: `ui>vault` 13 (VaultScreen 8, VaultHolder 4, VaultClip 1).
 * v0.36.398 (password manager, batch 4 inti): `VaultExport` memakai `storage.Envelope`; `vault>storage` 2 -> 3.
 * v0.36.399 (password manager, batch 4b): UI ekspor/impor `VaultTransfer.kt` (controller + layar SAF) memakai package `vault`: `ui>vault` 13 -> 22 (VaultTransfer 9, VaultScreen 8, VaultHolder 4, VaultClip 1).
 * v0.36.400 (password manager, batch 5 capture): `VaultHolder` pindah ui -> package baru `vaultsession` (sesi bersama ui+browser):
 * `ui>vault` 22 -> 18, `ui>vaultsession` 2, `vaultsession>vault` 4. Capture di browser: `browser>vault` 12 (CaptureScript 3,
 * CapturePrompt 8, BrowserActivity 1), `browser>vaultsession` 1 (CapturePrompt), `browser>script` 13 -> 16 (CaptureScript). * v0.36.425 (adblock adaptif, patch 5a): `browser.tools.HostWatch` (memori host pihak ketiga, hanya diamati) memakai `core.Site`: `browser>core` 20 -> 21.
 * v0.36.474 (tema ekspor-impor, patch 1): palet warna di `core` (`ActivePalette`, `ThemePalette`) dibaca ui, browser, dan extract:
 * `ui>core` 30 -> 35 (DumulBungkusTheme 2, GlassSurface 2, GlassToast 1), `browser>core` 22 -> 23 (BrowserGlass), `extract>core` 58 -> 59 (LoginActivity).
 * v0.36.475 (tema ekspor-impor, patch 2): `ui.TemaAktif` (state Compose + prefs) jadi satu-satunya pembaca palet di sisi Compose; DumulBungkusTheme dan
 * GlassSurface tidak lagi mengimpor `ActivePalette` (GlassToast tetap, itu sisi View). `ui>core` 35 -> 36 (DumulBungkusTheme 1, GlassSurface 1, GlassToast 1,
 * TemaAktif 3: ActivePalette, ThemeJson, ThemePalette), `ui>storage` 34 -> 35 (TemaAktif: Prefs).
 * v0.36.476 (tema ekspor-impor, patch 3): tema tersimpan pindah ke `storage.TemaStore` supaya layar non-Compose yang jadi pintu pertama proses juga memuatnya:
 * `storage>core` 7 -> 10 (TemaStore: ActivePalette, ThemeJson, ThemePalette), `browser>storage` 15 -> 17 (BrowserActivity, SearchWidgetActivity),
 * `extract>storage` 4 -> 5 (LoginActivity), `ui>storage` 35 -> 36 (GlassToast; TemaAktif ganti Prefs dengan TemaStore). Kartu Tema ekspor-impor:
 * `ui>core` 36 -> 38 (TemaCard +3: ThemeContrast, ThemeJson, ThemePalette; TemaAktif -1: ThemeJson).
 */
class PackageGraphBoundaryTest {
    /** Impor lintas-package per pasangan `dari>ke`. */
    private val impor = mapOf(
        "adblock>core" to 10, // v0.36.702: ExtraLists +core.CatatanDebug (log ADBLOCK); v0.36.536: AdFirstParty core.Site; v0.36.517: PickSidik core.Site; v0.36.509: PickChoice memakai core.Site
        "adblock>script" to 5,
        "adblock>storage" to 3,
        "backup>extract" to 1, // v0.36.647: DriveAuth dicabut
        "backup>storage" to 3,
        "browser>adblock" to 35, // v0.36.643: PrivateNet ke core (BrowserActivity+HitThumbs); // v0.36.535: AdblockSheet + DiagReport memakai AdFirstParty; v0.36.517: PickSidik (AdPicker, RequestTap, AdblockSheet, BrowserStore); v0.36.509: AdPicker +PickChoice; v0.36.464: AdblockSheet +AdPrefs (bawaan); v0.36.462: PrivacySheet (+AdBlock, +Privacy), BrowserMenu +Privacy, AdblockSheet -Privacy; v0.36.447: BrowserStore.clear menghapus tanda WOD adaptif (AdBlock.clearWod)
        "browser>core" to 45, // v0.36.765: HitDownloads + HitNames + SniffCollector +core.MediaName; v0.36.763: spanduk Unduh dibuang, SniffViews -core.formatSize; v0.36.747: BrowserActivity +core.UrlHost (Origin fallback cocok Referer); v0.36.726: BrowserStore +core.CatatanDebug (hapus log debug ikut riwayat); // v0.36.704: PageEvents + HeldWebs +core.CatatanDebug (log APP); v0.36.701: BrowserActivity +core.CatatanDebug +core.UrlHost (log BROWSER); v0.36.680: HitDownloads +core.DirectLinks (attachmentInfo listener); v0.36.669: OwnedHeaders/RequestSpec/HttpClients batch refactor 6; v0.36.667: HitProbe/HitThumbs +core.BodyVerdict (batch refactor 4); v0.36.664: HitProbe/HitThumbs/MediaSniffer +core.ProbeReading (batch refactor 2); // v0.36.643: PrivateNet dari adblock; // v0.36.478: tinta navbar dari palet aktif (BrowserActivity, BrowserBar, BottomBar +ActivePalette; BrowserGlass +ThemePalette); v0.36.425: HostWatch core.Site; v0.36.450: core.TeraBoxLinks
        "browser>download" to 9, // v0.36.737: HitDownloads +download.DownloadHub (label antrean dibaca hidup); v0.36.680: HitDownloads +download.ErrorMessages (toast galat Cek); v0.36.630: InlineSaver lewat SaveFolder.writeFinal, tepi SafFinal-nya hilang; v0.36.629: BrowserActivity +DownloadHub; v0.36.583: SaveFolder mengumumkan berkas final (SafFinal); v0.36.563 (M9): BrowserLifecycle memanggil DownloadLauncher.resumeQueued
        "browser>extract" to 6,
        "browser>media" to 9, // v0.36.765: SniffCollector +media.HlsParser; v0.36.681 r2: Incognito +media.TsRemux (tmp remux aktif dilewati wipe); v0.36.678: HitThumbs +media.PlaylistSession batch refactor 15; v0.36.646: HitDownloads tidak lagi menyaring titipan (alias SniffHeaders)
        "browser>script" to 16,
        "browser>vault" to 18, // v0.36.405 batch 6: AutofillPrompt 4 + VaultUnlockDialog 1; v0.36.407 BrowserActivity +CaptureKind
        "browser>vaultsession" to 5, // v0.36.622: BrowserActivity +VaultClip (fokus browser membersihkan clipboard); v0.36.405: CapturePrompt + AutofillPrompt + VaultUnlockDialog; v0.36.407 BrowserLifecycle latar vault
        "browser>storage" to 20, // v0.36.653: SniffViews menitipkan header Grab penyamaran memori saja (SniffHeaders); v0.36.629: BrowserActivity +SafPerms; // v0.36.612: BrowserStore membersihkan SniffHeaders ikut riwayat/cookie; v0.36.476: BrowserActivity + SearchWidgetActivity memuat tema (TemaStore)
        "download>core" to 84, // v0.36.807: BeginGate +core.SubfolderLane (dialog kembaran folder utama); v0.36.790: AutoZipFlow +core.SubfolderLane; v0.36.785: FolderSink/TargetProbe/ResumeFolder/ShareScan/DownloadService +core.SubfolderLane; v0.36.699: DownloadService +core.CatatanDebug (log debug); v0.36.677: Sequential/Chunked/HlsTransport/ZipDownloader +core.CompletionProof batch refactor 14; v0.36.675: HlsTransport +core.UnitValidator batch refactor 12; v0.36.673: FreeName batch refactor 10 (NameClash/ZipNames/SafFinal/FolderSink/FolderRemux/TargetProbe/ZipDownloader); v0.36.672: ZipDownloader FailureKind/SourcePlan + LinkRefresh FailureKind batch refactor 9; v0.36.669 fix-test: impor mati core.RedirectGuard di EngineWire dibuang (preset HttpClients yang memasangnya); v0.36.669: OwnedHeaders/RequestSpec/HttpClients batch refactor 6; v0.36.667: Sequential/Chunked/HlsTransport +core.BodyVerdict; v0.36.664: ChunkedTransport/ZipDownloader +core.ProbeReading; // v0.36.563 (H6): ZipNames.planNames memakai core.RemoteFile
        "download>extract" to 11, // v0.36.699: DownloadService +4 exception extract buat nama galat log debug
        "download>media" to 12,
        "download>storage" to 41, // v0.36.629: Submit/Resume/AutoZip +SafPerms; // v0.36.575 (NB-L7): DownloadLauncher membaca Prefs.autoMp4 untuk kunci target
        "extract>core" to 74, // v0.36.813: DriveExtractor +core.DriveConfirm; v0.36.765: DirectExtractor +core.MediaName; v0.36.673: Drive/Pixeldrain +core.FreeName batch refactor 10; v0.36.672: Direct/Pixeldrain/Drive/TeraBox +core.FailureKind batch refactor 9; v0.36.669: OwnedHeaders/RequestSpec/HttpClients batch refactor 6; v0.36.667: Direct/Drive +core.BodyVerdict; v0.36.664: Direct/Drive +core.ProbeReading; // v0.36.647: DriveAuth pergi, DriveExtractor +RedirectGuard
        "extract>media" to 6, // v0.36.678: DirectExtractor +media.PlaylistSession batch refactor 15; v0.36.646: TeraBoxExtractor/Extractor tidak lagi menyaring header (pemilik asal + alias)
        "extract>storage" to 4, // v0.36.647: DriveAuth/AppPrefs pergi; v0.36.476: LoginActivity memuat tema (TemaStore)
        "media>core" to 20, // v0.36.672: PlayProxy +core.SourcePlan batch refactor 9; v0.36.669: OwnedHeaders/RequestSpec/HttpClients batch refactor 6; v0.36.667: HlsIo/PlayProxy +core.BodyVerdict; v0.36.664: ExternalPlay/PlayProxy +core.ProbeReading; // v0.36.647: ExternalPlay +DriveLinks; v0.36.643: HlsIo core.RedirectGuard + PlayProxy core.PrivateNet
        "root>browser" to 1,
        "storage>core" to 14, // v0.36.669: SniffHeaders snapshot OwnedHeaders batch refactor 6; v0.36.477: TemaStore +TemaMode, +paletBawaan; v0.36.476: 10 TemaStore (ActivePalette, ThemeJson, ThemePalette)
        "ui>backup" to 1,
        "ui>core" to 59, // v0.36.785: BerkasSisa +core.SubfolderLane; v0.36.761: ui/Ringkasan.kt; v0.36.758: TotalSpeedCard +core.formatSize; v0.36.735: LinkHistory +core.CatatanDebug (log ikut riwayat link); v0.36.704: ComposeHostActivity +core.CatatanDebug (log APP); v0.36.700: MainViewModel +core.CatatanDebug +core.UrlHost (log EXTRACT); v0.36.699: LainnyaScreen +core.CatatanDebug (log debug); v0.36.683: ResultHeader +core.ShareInfo (peringatan daftar sebagian); v0.36.673: BerkasClip/BerkasConvert +core.FreeName batch refactor 10; v0.36.669: SpeedTest RequestSpec/HttpClients batch refactor 6; v0.36.667: SpeedTest +core.BodyVerdict; v0.36.664: SpeedTest +core.ProbeReading; // v0.36.647: MainViewModel +DriveLinks; v0.36.647: LainnyaScreen +ActivityTargets, SpeedTest +RedirectGuard; // v0.36.477: TemaAktif +TemaMode, TemaCard +TemaMode; // v0.36.476: kartu Tema ekspor-impor (TemaCard 3, TemaAktif 2); v0.36.475: 36: palet tema (DumulBungkusTheme 1, GlassSurface 1, GlassToast 1, TemaAktif 3); v0.36.474: 35
        "ui>download" to 85, // v0.36.803 (M2): BerkasModel + BerkasScreen +NamaPenyimpanan; v0.36.761: ui/Ringkasan.kt; v0.36.758: TotalSpeedCard +DownloadHub, formatEta, totalSpeed; v0.36.736: BerkasClip/BerkasConvert +PartNames (nama final menghormati sisa .part); v0.36.674: PickerExport satu pintu SafFinal, tiga kartu ekspor lepas impor SafFinal batch refactor 11; v0.36.666: BerkasOps/TemaCard/VaultTransfer/BackupCard +SafFinal (announce satu pintu O1); // v0.36.659: BerkasModel/BerkasScreen/BerkasSisa/BerkasConfirm +PartNames (satu penafsir nama part); // v0.36.585: BerkasClip salin/pindah mengumumkan hasil final (SafFinal); v0.36.583: BerkasConvert mengumumkan MP4/M4A manual (SafFinal); v0.36.563 (M9): ComposeHostActivity memanggil DownloadLauncher.resumeQueued
        "ui>extract" to 17, // v0.36.700: MainViewModel +Friendly/NoFiles buat nama galat log EXTRACT; v0.36.647: DriveAuth dicabut dari ComposeHostActivity + LainnyaScreen
        "ui>media" to 13, // v0.36.457: BerkasConvert mengimpor RemuxLog (failAlert + log remux)
        "ui>storage" to 41, // v0.36.761: ui/Ringkasan.kt; v0.36.674: PickerExport satu pintu SafPerms, tiga kartu ekspor lepas impor SafPerms batch refactor 11; v0.36.629: BerkasScreen, BackupCard, TemaCard, VaultTransfer +SafPerms; // v0.36.476: TemaAktif (TemaStore) + GlassToast (TemaStore); v0.36.475: 35
        "ui>vault" to 18, // v0.36.622: VaultClip pindah ui -> vaultsession
        "ui>vaultsession" to 5, // v0.36.622: VaultScreen/VaultActivity/ComposeHostActivity +VaultClip
        "vault>core" to 2, // v0.36.703: Vault +core.CatatanDebug (log VAULT)
        "vault>storage" to 3,
        "vaultsession>vault" to 5 // v0.36.622: VaultClip +ClipGuard
    )

    /** Referensi fully-qualified di badan kode (bukan KDoc) yang lolos dari ratchet impor. */
    private val fq = mapOf(
        "ui>core" to 1,
        "ui>media" to 1 // v0.36.457: BerkasScreen mengambil RemuxLog.takePending() (kegagalan remux dari Service)
    )

    private val paket = setOf("core", "backup", "browser", "download", "ui", "adblock", "extract", "media", "script", "storage", "vault", "vaultsession")

    private fun files() = AkarSumber.semuaBerkas()

    private val imporApp = Regex("""^import app\.dumulbungkus\.(\w+)\.(.+)$""")
    private val rujukanFq = Regex("""\bapp\.dumulbungkus\.(core|backup|browser|download|ui|adblock|extract|media|script|storage|vault|vaultsession)\.[A-Za-z_]\w*""")

    private fun hitungImpor(berkas: List<AkarSumber.Berkas> = files()): Map<String, Int> {
        val hasil = sortedMapOf<String, Int>()
        for (b in berkas) {
            val dari = b.paket
            for (l in b.file.readLines()) {
                val m = imporApp.matchEntire(l.trim()) ?: continue
                val ke = m.groupValues[1]
                if (ke !in paket || ke == dari) continue
                hasil.merge("$dari>$ke", 1, Int::plus)
            }
        }
        return hasil
    }

    private fun hitungFq(berkas: List<AkarSumber.Berkas> = files()): Map<String, Int> {
        val hasil = sortedMapOf<String, Int>()
        for (b in berkas) {
            val dari = b.paket
            val badan = b.file.readLines().filterNot { it.trim().startsWith("import ") || it.trim().startsWith("package ") }.joinToString("\n")
                .replace(Regex("/\\*.*?\\*/", RegexOption.DOT_MATCHES_ALL), "")
                .replace(Regex("//.*"), "")
            for (m in rujukanFq.findAll(badan)) {
                val ke = m.groupValues[1]
                if (ke == dari) continue
                hasil.merge("$dari>$ke", 1, Int::plus)
            }
        }
        return hasil
    }

    private fun banding(nama: String, ada: Map<String, Int>, boleh: Map<String, Int>) {
        val naik = (ada.keys + boleh.keys).filter { (ada[it] ?: 0) > (boleh[it] ?: 0) }.map { "$it: ${boleh[it] ?: 0} -> ${ada[it]}" }
        val turun = (ada.keys + boleh.keys).filter { (ada[it] ?: 0) < (boleh[it] ?: 0) }.map { "$it: ${boleh[it]} -> ${ada[it] ?: 0}" }
        assertEquals("$nama bertambah (dependency baru, jangan ditambah tanpa sengaja)", emptyList<String>(), naik)
        assertEquals("$nama berkurang: turunkan angkanya di PackageGraphBoundaryTest", emptyList<String>(), turun)
    }

    @Test fun imporLintasPackageSamaDenganDaftar() = banding("impor", hitungImpor(), impor)

    @Test fun rujukanFullyQualifiedSamaDenganDaftar() = banding("fq", hitungFq(), fq)

    @Test fun tidakAdaImporBintangKePackageApp() {
        val bintang = files().flatMap { b -> b.file.readLines().filter { it.trim().startsWith("import app.dumulbungkus.") && it.trim().endsWith(".*") }.map { "${b.file.name}: ${it.trim()}" } }
        assertEquals(emptyList<String>(), bintang)
    }

    /** Dua akar sumber (dua "modul"): tepi lintas akar dihitung sama seperti satu akar, sehingga pindah package antar-modul tidak mengubah angka. */
    @Test fun menghitungTepiLintasBanyakAkar() {
        val tmp = java.nio.file.Files.createTempDirectory("graf").toFile()
        try {
            val a = File(tmp, "a")
            val b = File(tmp, "b")
            File(a, "ui").mkdirs()
            File(b, "download").mkdirs()
            File(a, "ui/Layar.kt").writeText("package app.dumulbungkus.ui\n\nimport app.dumulbungkus.download.Antre\nimport app.dumulbungkus.download.Lain\n")
            File(b, "download/Antre.kt").writeText("package app.dumulbungkus.download\n\nval x = app.dumulbungkus.core.Model\n")
            val semua = AkarSumber.berkasDi(listOf(a, b))
            assertEquals(mapOf("ui>download" to 2), hitungImpor(semua))
            assertEquals(mapOf("download>core" to 1), hitungFq(semua))
        } finally {
            tmp.deleteRecursively()
        }
    }
}
