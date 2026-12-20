# Pengembangan

Panduan untuk yang mau membangun, mengubah, atau merilis Bungkus. Mau ikut berkontribusi? Baca juga [CONTRIBUTING](../CONTRIBUTING.md).

## Build

APK di-build otomatis oleh GitHub Actions setiap push (atau manual lewat tab Actions).

```
gh run list
gh run download -n dumulbungkus-release-apk
```

Tiap run menghasilkan APK release dan, kalau diminta, debug: `dumulbungkus-release-apk` (R8 + buang resource tak terpakai; lebih kecil dan lebih cepat, ini yang dipakai sehari-hari) dan `dumulbungkus-debug-apk` (untuk investigasi). Keduanya ditandatangani kunci yang sama, jadi bisa saling menimpa tanpa uninstall. Debug hanya dibangun kalau pesan commit memuat `[debug]` atau run manual diberi opsi debug; tanpa itu hanya release, dan kalau release gagal run menjadi merah. `dumulbungkus-mapping` berisi `mapping.txt` untuk membaca stack trace release yang dikaburkan.

### Rilis beta dan pembaruan dari dalam app

Push biasa hanya menghasilkan artifact (tidak bisa diunduh app tanpa login GitHub). Untuk membagikan versi beta, naikkan `versionName` di `app/build.gradle.kts`, commit, lalu beri tag yang sama dan push:

```
git tag v0.35.89
git push --follow-tags
```

Run untuk tag itu membuat GitHub Release bertanda **pre-release** dengan APK release terlampir. Di app, tab Lainnya → Pembaruan: cek otomatis saat app dibuka (maksimal sekali per 6 jam), tombol Cek pembaruan, dan saklar Sertakan versi beta. Workflow menolak tag yang berbeda dari `versionName` supaya app tidak menawarkan update yang sama terus-menerus.

### Metadata F-Droid (fastlane)

Folder `fastlane/metadata/android/` berisi judul, deskripsi pendek dan panjang, ikon 512x512, screenshot, dan changelog dalam dua bahasa: `en-US` dan `id`. F-Droid membacanya dari commit yang ditag, jadi perubahan metadata harus sudah ada di commit sebelum tag yang diajukan.

- Changelog bernama `changelogs/<versionCode>.txt` (versionCode dari `app/build.gradle.kts` pada tag itu), maksimal 500 byte. Tiap rilis yang diajukan ke F-Droid butuh berkasnya di kedua bahasa; tanpa berkas itu build tetap jalan, hanya daftar app-nya tanpa catatan perubahan.
- Batas teks: `title.txt` 50 karakter, `short_description.txt` 80, `full_description.txt` 4000.
- Tag tetap `vX.Y.Z` yang sama dengan `versionName` (lihat atas); metadata fastlane tidak mengubah cara rilis.
- Screenshot ada di `images/phoneScreenshots/` (1.jpg sampai 5.jpg, urutan = urutan tampil) dan sama dengan `docs/screenshots/`. Kalau screenshot di docs diganti, salin ke sini juga.

### Menjadikan rilis beta sebagai rilis stabil

Rilis dari tag selalu bertanda pre-release (beta). Kalau versi itu sudah dites dan mau ditawarkan ke semua pengguna, ubah tandanya:

```
gh release edit v0.36.46 --prerelease=false --latest
```

Build lokal (butuh JDK 17 dan Android SDK):

```
./gradlew assembleDebug     # untuk investigasi
./gradlew assembleRelease   # R8 aktif, dipakai sehari-hari
```

APK ditandatangani dengan kunci rahasia yang sama setiap kali (keystore disimpan di GitHub Secrets `KEYSTORE_BASE64` dan `KEYSTORE_PASSWORD`, tidak ada di repo), jadi APK baru bisa menimpa versi lama tanpa uninstall dan login tidak hilang. Tanpa Secrets itu (mis. fork) build tetap jalan, tapi memakai kunci debug acak dan tidak bisa dipakai untuk memperbarui app yang sudah terpasang.

Sidik jari sertifikat tanda tangan (SHA-256, nilai publik) tiap build release dicetak di ringkasan job GitHub Actions (langkah "Sidik jari sertifikat tanda tangan"), atau dihitung manual dari APK Release: `bash scripts/sidik-jari.sh Bungkus-v<versi>.apk` (pakai `apksigner`, cadangan `keytool`). Barisnya `AllowedAPKSigningKeys: <hex>` siap ditempel ke metadata F-Droid. Kalau yang terlapor kunci debug, build itu tanpa Secrets dan nilainya jangan dipakai.

## Struktur kode

Hampir semua di `app/src/main/java/app/dumulbungkus/`; UI Compose di subpaket `ui`. Package `core` (tipe dan util murni, daun graf) ada di modul Gradle `:core`: `core/src/main/java/app/dumulbungkus/core/` (Android library, package tetap `app.dumulbungkus.core`). Package `script` (registry skrip JS + jembatan, daun tanpa impor package app) ada di modul `:script`: `script/src/main/java/app/dumulbungkus/script/` (v0.36.379, Android library, hanya bergantung androidx.webkit). Package `storage` (prefs, riwayat, sesi, header titipan, Updater; hanya mengimpor `core`) ada di modul `:storage`: `storage/src/main/java/app/dumulbungkus/storage/` (v0.36.382, Android library, bergantung `:core` + androidx.core). Package `media` (parser HLS/DASH, TS ke MP4, ekstrak audio, PlayProxy; hanya mengimpor `core`) ada di modul `:media`: `media/src/main/java/app/dumulbungkus/media/` (v0.36.383, Android library, hanya bergantung `:core`).

| File | Peran |
| --- | --- |
| `MainViewModel` | State layar: hasil Cek, pilihan file, kolom link dan cari, tampilan Beranda, pemindai zip/folder, dialog yang menunggu keputusan |
| `Extractor` (`LinkSource`, `Sources`, `Extractors`) | Antarmuka sumber link: `canHandle`, `fetch` (daftar file), `resolveDownload` (alamat unduh, dipanggil tiap percobaan), `needsLogin`. `LinkSource`/`Sources` murni (tanpa jaringan) dan dipakai `LinkFinder`, `History`, `Sessions`; `Extractors` memegang yang berjaringan. Sumber baru didaftarkan di dua tempat itu |
| `TeraBoxExtractor` | Sumber TeraBox: mengubah link share menjadi daftar file (endpoint tidak resmi) dan menyiapkan alamat unduh (CDN lalu dlink) |
| `DriveExtractor`, `DriveAuth` | Sumber Google Drive: link publik (daftar dari halaman folder tertanam, ukuran diukur di latar) dan privat (Drive API dengan token dari login AppAuth) |
| `WebFetchActivity`, `HeadlessFetch` | Cadangan lewat WebView saat TeraBox minta verifikasi: tanpa jendela (`HeadlessFetch`), atau layar web kalau itu gagal |
| `LoginActivity` | Login TeraBox lewat WebView dan penyimpanan cookie |
| `DownloadService`, `Lane`, `DownloadHub` | Unduhan di foreground service (satu `Lane` per sumber) dan jembatan keadaan ke layar (antrean, slot per sumber, hasil) |
| `ZipDownloader`, `FolderSink` | Streaming file ke zip atau langsung ke folder (lewat `EntrySink`), retry, dan lanjut dari byte terakhir |
| `Sessions`, `History`, `PartIdentity` | Riwayat unduhan (zip atau folder, link, daftar file), riwayat link, dan identitas `.part` supaya hanya sisa yang cocok yang diteruskan |
| `ShareScan`, `ZipDirectory`, `ZipTargets` | Pemindai zip dan folder tujuan (chip Utuh/Sebagian), pembaca isi zip tanpa ekstrak, dan pemilihan zip lama yang dipakai ulang |
| `FileTree`, `FileKind`, `Bandwidth` | Pohon dan baris daftar file (checkbox, cari, urutan), jenis file dari ekstensi, penafsiran batas kecepatan akun gratis TeraBox |
| `Backup` | Ekspor dan impor cadangan (AES-GCM kalau login ikut) |
| `Notifications`, `SpeedMeter`, `Format`, `CheckProgress` | Notifikasi per jalur, kecepatan/ETA, format ukuran, teks progres Cek |
| `Prefs`, `NetworkCheck` | Pengaturan (Wi-Fi saja, mode folder, folder tersimpan, tampilan Beranda) dan pengecekan jenis koneksi |
| `ErrorMessages`, `LinkFinder` | Pesan error ramah dan pencari link sumber yang didukung di teks |
| `PendingDialog`, `ResumeJob` | Dialog yang menunggu keputusan (disimpan di ViewModel supaya selamat dari recreate layar) dan bahan untuk Lanjutkan |
| `ui/ComposeHostActivity`, `ui/UnduhScreen`, `ui/AntreanScreen`, `ui/BerkasScreen`, `ui/LainnyaScreen` | UI Compose, satu-satunya UI dan launcher (tema gelap cyberpunk, 4 tab). **Beranda** (`UnduhScreen`): link, Cek, daftar file, bar Opsi + Download. **Antrean** (`AntreanScreen`): kartu unduhan (`DownloadJobCard`), antrean, riwayat unduhan, Lanjutkan dari zip lama. **Berkas** (`BerkasScreen`): penjelajah folder unduhan. **Lainnya** (`LainnyaScreen`, `BackupCard`). `ComposeHostActivity` juga menerima menu Bagikan (pindah ke Beranda) |
| `ui/DownloadFlow`, `ui/DownloadDialogs`, `ui/DumulBungkusTheme`, `ui/HomePill` | Alur memulai unduhan (pemilih lokasi, ruang, Wi-Fi, gabung zip), dialognya, tema, dan ikon di pojok kanan atas Beranda |

## Teknologi

- Kotlin, minSdk 24, target SDK 34
- Jetpack Compose + Material 3 (UI utama; paket `ui`). `LoginActivity` dan `WebFetchActivity` masih berbasis View (AppCompat)
- OkHttp, Kotlin Coroutines, Coil (thumbnail), AndroidX WebKit, AndroidX DocumentFile, AppAuth (login Google), ViewModel + StateFlow
