# Bungkus

Aplikasi Android untuk mengunduh semua file dari link share **TeraBox** atau **Google Drive** sekaligus, lalu menyimpannya sebagai satu file `.zip` atau langsung ke folder.

Nama tampilan: **Bungkus** (sejak v0.30.1; sebelumnya DumulBungkus, dan DumulTera sebelum itu). Nama proyek, repo, dan paket tetap `dumulbungkus` / `app.dumulbungkus`, jadi pembaruan tetap menimpa tanpa uninstall.

Nama lama: DumulTera (`app.dumultera`). Sejak v0.27.0 proyeknya bernama DumulBungkus dengan `applicationId` `app.dumulbungkus`, jadi terpasang sebagai app terpisah dari DumulTera (login dan riwayat tidak ikut pindah).

## Tampilan

Empat tab (ketuk ikonnya atau geser kiri-kanan):

| Tab | Isinya |
| --- | --- |
| **Beranda** | Link, Cek, memilih file, Opsi dan tombol Download. Di pojok kanan atas: Riwayat link dan lonceng (menu kecil changelog rilis, titik penanda kalau ada rilis baru) |
| **Antrean** | Unduhan yang berjalan atau menunggu, hasil (selesai, gagal, dibatalkan), dan Riwayat unduhan yang bisa dilanjutkan |
| **Berkas** | Penjelajah folder hasil unduhan: cari, buat, salin, potong, tempel, hapus, ganti nama, penanda zip, Lanjutkan |
| **Lainnya** | Akun, Data, Cadangan, Dukungan (Donasi lewat QR DANA), Tentang (Telegram, kode sumber, Laporkan Bug & Saran), Lisensi |

## Fitur

**Mengambil daftar file**

- Sumber yang didukung:
  - **TeraBox**: login lewat WebView, cookie disimpan hanya di HP.
  - **Google Drive publik**: file dan folder yang bisa dibuka "siapa saja yang punya link", tanpa login.
  - **Google Drive privat**: login Google lewat browser (OAuth 2.0 + PKCE, tanpa Google Play services, jadi jalan juga di HP tanpa GApps). Token disimpan hanya di HP.
  - **Link langsung** (v0.35.110): alamat `https://` ke satu file (zip, video, apk, dan sebagainya), tanpa login. Cek link membaca ukuran, nama, dan dukungan Range dari server; kalau server mendukung Range, mode paralel (Lainnya) berlaku seperti di Drive. Belum didukung: `http://` tanpa enkripsi, link yang butuh cookie atau hanya hidup di sesi browser
  - **Streaming HLS** (v0.36.7, paralel v0.36.8, ubah ke MP4 v0.36.9): alamat playlist `.m3u8` (ditempel, dibagikan, atau temuan browser mini) diunduh dan disambung jadi satu file (`.ts`, atau `.mp4` untuk segmen fMP4). Playlist master dengan beberapa kualitas: di Beranda tiap kualitas jadi satu baris file (hanya yang terbaik tercentang; ukurannya perkiraan dari laju bit x durasi), di browser mini muncul dialog **Pilih kualitas**. Didukung: video biasa (VOD), segmen `.ts` dan fMP4, `EXT-X-BYTERANGE`, enkripsi AES-128; jeda dan lanjutkan memakai catatan ukuran potongan. Sejak v0.36.8 segmen diunduh paralel mengikuti setelan koneksi di Lainnya (Mode unduh; batas laju dan maksimum koneksi sumber tetap berlaku), ditulis tetap berurutan; segmen yang lebih besar dari 24 MB membuat unduhan turun ke satu koneksi. Hasil `.ts` bisa diubah jadi `.mp4` di tab Berkas: tahan lama file `.ts` lalu pilih **Ubah ke MP4**. Isinya dipindah tanpa disandi ulang (MediaExtractor + MediaMuxer bawaan Android), jadi cepat; hanya H.264/H.265 dengan suara AAC yang pasti jalan, codec lain (mis. AC-3, MP3) ditolak dengan alasannya dan file `.ts` asli tidak diubah atau dihapus. Belum: siaran langsung, DRM (SAMPLE-AES), audio yang terpisah dari video (hasilnya tanpa suara, ditandai di pilihan kualitas)
  - **Video Facebook (DASH)** (v0.36.25): di browser mini, video Facebook yang diputar dengan pengintai menyala muncul sebagai temuan **[FB]** (judul halaman + kualitas). Pemutar Facebook mengambil video dan suara sebagai dua file MP4 terpisah di fbcdn.net; keduanya diunduh berurutan ke satu file `.dash` (lewat jalur potongan HLS, satu koneksi), lalu digabung jadi `.mp4` tanpa disandi ulang (MediaExtractor + MediaMuxer). Suara dipasangkan dengan trek suara yang paling dekat urutan terlihatnya; belum terlihat = video saja (tanpa suara). Codec yang tidak diterima MP4 bawaan Android (mis. VP9) = hasilnya dipecah jadi `nama video.mp4` dan `nama suara.m4a`. Hanya mode folder (browser mini selalu mode folder)
  - **Gambar mini di daftar Temuan** (v0.36.26): dialog Temuan menampilkan satu frame per video (diperkecil ke sekitar 160 px) dan durasinya di samping ukuran, supaya iklan pendek mudah dibedakan dari video yang dicari. Diambil hanya saat dialog dibuka (bukan tiap request yang kena pengintai), dua sekaligus, dengan header Referer/Cookie yang sama dan dibatasi sekitar 10 detik serta 12 MB data per video; hasilnya disimpan per temuan. Untuk file langsung (mp4/webm) dan video Facebook; HLS dan audio tetap ikon. File mp4 yang atom `moov`-nya di akhir bisa gagal diambil framenya, dan itu dilewati tanpa mengganggu yang lain
- Cookie dan token ada di penyimpanan privat app dan tidak ikut backup sistem Android. Satu-satunya jalan keluar adalah **Cadangan** buatanmu sendiri (lihat bagian Lainnya), dan di sana login ikut hanya kalau kamu memilihnya, terenkripsi dengan kata sandi
- Link bisa dari tiga jalan: ditempel, dibagikan dari app lain lewat menu **Bagikan** (langsung di-Cek), atau ditawarkan otomatis kalau ada link baru di clipboard (tombol **Pakai**)
- Riwayat link: link yang berhasil di-Cek disimpan (30 terakhir, hanya di HP). Tombol **Riwayat** di Beranda membukanya: ketuk untuk Cek lagi, tahan untuk hapus satu, atau **Hapus semua**
- Folder dibaca rekursif, struktur folder tetap dipertahankan di dalam zip. Drive: daftar langsung tampil, ukuran file diukur menyusul di latar (sementara tampil "—" atau "X+")
- Kalau TeraBox minta verifikasi ("need verify"): Cek link otomatis diulang lewat WebView tanpa jendela, supaya request-nya sama seperti dari browser. Kalau itu gagal, layar web dibuka. Kalau TeraBox tetap menolak, app menampilkan pesan yang jelas
- Kalau daftar file terbaca tapi TeraBox tidak memberi link unduhan (sesi login hilang atau dibuat di jaringan lain): tombol **Login ulang** menghapus sesi lama, membuka layar login, lalu mengulang Cek atau Lanjutkan yang tadi gagal

**Memilih file**

- Daftar bergaya file manager: masuk-keluar folder (baris `..` dan tombol Kembali sistem), tampilan **Daftar** atau **Grid**, urutan (Asli, Nama, Ukuran, Menurun); pilihan tampilan dan urutan diingat antar sesi
- Checkbox untuk file dan folder (status "sebagian" untuk folder yang isinya baru dicentang sebagian), **Pilih semua** (isi folder yang sedang dibuka), thumbnail foto/video (kalau disediakan sumbernya)
- Kolom cari (nama file atau nama folder): daftar jadi hasil cari saja, **Pilih semua** bekerja pada file hasil itu. Saat mencari muncul chip jenis (Video, Foto, Audio, Dokumen)
- **Pilih cepat** (ikon chip di header daftar): centang sekaligus file `< 50 MB`, file **Belum utuh** (mode folder: melewati file yang sudah utuh di folder tujuan), dan **Sebagian** (file `.part`). Di dalam folder ada dua cakupan: **Seluruh link** dan **Folder ini**. Ketuk lagi untuk melepas; pilihan di luar cakupan tidak berubah
- Setelah Cek, app memindai di latar dan menampilkan chip status zip dan folder tujuan (zip lengkap atau x dari N file ada, folder utuh atau sebagian). Pencocokannya lewat nama dan ukuran file, bukan isi
- Baris kuning untuk TeraBox: file di atas 50 MB kemungkinan dibatasi ±100 KB/s di akun gratis, lengkap dengan perkiraan waktu. Opsi **Dahulukan file < 50 MB (TeraBox)** (bawaan nyala) mengunduh file yang pasti ngebut lebih dulu
- Jumlah dan total ukuran file terpilih tampil di tombol Download. Bar Opsi dan Download sudah tampil sebelum Cek (tombolnya abu-abu "Cek link dulu")

**Mengunduh**

- Mode zip (bawaan): semua file ditulis langsung ke satu `.zip` (streaming, tanpa file sementara, tanpa kompresi), hanya file yang dicentang. Zip disimpan di **folder zip** yang dipilih sekali lalu diingat (ganti lewat Opsi; saklar **Tanya lokasi zip tiap kali** untuk yang mau memilih sendiri). Di Android 11+ folder Download dan root penyimpanan tidak bisa dipilih; pilih atau buat subfolder
- Zip bernama sama untuk link yang sama dipakai ulang: kalau sudah lengkap, tidak ada yang diunduh ("Zip sudah lengkap"); kalau terpotong atau kurang, isinya digabung ke zip baru dan zip lama diganti
- Opsi **Simpan ke folder (tanpa zip)**: file ditulis langsung ke folder pilihan, satu per satu. File yang sedang diunduh bernama `nama.part` dan baru diganti jadi `nama` setelah utuh, jadi file dengan nama asli selalu lengkap. File yang sudah ada dengan ukuran yang sama dilewati, dan sisa `.part` dari unduhan yang gagal atau dibatalkan dilanjutkan dari byte terakhir (header `Range`) hanya kalau isinya cocok dengan file yang sama; yang tidak cocok disisihkan jadi `(lama)`. Saklar **Tanya lokasi folder tiap kali** membuka pemilih folder di tiap Download. Cek ruang kosong di awal hanya untuk mode zip
- **Antrean**: satu unduhan aktif per sumber. TeraBox dan Drive boleh jalan bersamaan; unduhan berikutnya dari sumber yang sama menunggu giliran dan Beranda tetap bebas dipakai. Jeda dan Batal berlaku per item. Selama persiapan (memeriksa folder tujuan, ruang kosong, isi folder) kartu "Menyiapkan unduhan…" tampil di Antrean dan punya Batal sendiri
- Jalan sebagai foreground service: tetap hidup walau app ditutup atau layar mati. Tiap jalur punya notifikasi progres sendiri dengan tombol Jeda/Lanjutkan dan Batal; kecepatan dan perkiraan sisa waktu tampil di layar dan notifikasi
- Jeda tidak menghabiskan jatah 3x percobaan: koneksi ditutup saat dijeda, lalu dilanjutkan dari byte terakhir dengan link CDN yang baru (mode zip maupun folder)
- Opsi **Unduh hanya lewat Wi-Fi**: yang dicek jenis koneksinya, jadi Wi-Fi selalu boleh (termasuk yang ditandai Android berbayar, mis. hotspot dari HP lain); kalau sedang di data seluler, app bertanya dulu; unduhan yang berjalan berhenti sementara saat Wi-Fi putus dan lanjut sendiri begitu Wi-Fi kembali
- Tiap file dicoba ulang sampai 3x; kalau putus di tengah jalan dilanjutkan dari byte terakhir. Kalau server mengabaikan permintaan lanjut (membalas 200, bukan 206), bagian yang sudah ada dilewati dulu lalu sisanya disambung. Link CDN di-resolve saat file mau diunduh, jadi tidak sempat kedaluwarsa
- Kalau sistem melaporkan tidak ada koneksi sama sekali, app menunggu sampai 10 detik; kalau tetap tidak ada, file yang belum selesai langsung ditandai gagal sekaligus dan tombol Coba ulang muncul
- Kartu progres menjelaskan lambatnya unduhan: "kemungkinan dibatasi server TeraBox" untuk file di atas 50 MB, atau "kemungkinan jaringan atau VPN" untuk file kecil yang lambat
- Bisa dibatalkan kapan saja: zip yang belum selesai dihapus, atau disimpan supaya bisa dilanjutkan (pilihan di dialog Batal)
- File yang gagal dicatat di `_gagal.txt` di dalam zip, lengkap dengan alasannya (kode HTTP atau jenis error); alasan juga tampil di layar sebagai detail teknis

**Melanjutkan unduhan**

- **Riwayat unduhan** (Antrean, header lipat per sumber): tiap unduhan yang dimulai dicatat. Ikon **Lanjutkan** mengecek link-nya lagi lalu melengkapi sisanya (zip atau folder tujuan yang sama); ikon **Hapus** membuang riwayatnya (file di penyimpanan tidak ikut terhapus). Ikon Lanjutkan nonaktif selama tujuannya sendiri sedang diunduh atau menunggu
- Kartu **Unduhan terputus** muncul kalau app ditutup paksa atau diperbarui di tengah unduhan; kartu hasil **Dibatalkan** (dengan Simpan progres) juga punya Lanjutkan langsung
- Tombol **Lanjutkan dari zip lama…** (mode zip, tidak perlu Cek dulu): untuk zip yang gagal atau terpotong. Kalau zip itu dibuat oleh app ini, app mengenalinya lewat riwayat unduhan, mengecek link-nya sendiri, dan memakai setelan struktur folder zip lama. Zip tanpa riwayat tetap bisa lewat cara manual (Cek, centang, lalu pilih zip). App menyalin yang sudah utuh, meneruskan yang terpotong dari byte terakhir, dan mengunduh yang belum ada ke zip baru
- Kalau ada file gagal (termasuk yang terpotong), muncul tombol **Coba ulang N file gagal**: app menyalin isi zip tadi ke zip baru (nama usulan `<nama> (lengkap).zip`), meneruskan yang terpotong, lalu mengunduh yang belum ada. Setelah selesai, app menawarkan menghapus zip lama (**Hapus zip lama otomatis setelah digabung** menghapusnya tanpa tanya, hanya kalau zip baru tidak lebih kecil). Selama prosesnya ruang kosong yang dibutuhkan sebesar zip lama

**Berkas**

- Pilih folder unduhanmu sekali (diingat). Tampilan Daftar atau Grid, kolom cari (menjangkau subfolder), kategori Video/Audio/Foto/Dokumen, urutan, saklar **Subfolder** untuk daftar datar, thumbnail foto dan video
- **Ketuk gambar mini = tandai** file/folder (masuk mode Pilih-Banyak); **ketuk namanya = buka**. Di mode Pilih-Banyak ada ikon **Salin**, **Potong**, dan Hapus; lembar aksi tahan-lama juga punya Salin dan Potong. Setelah itu buka folder tujuan dan ketuk **Tempel** di bilah yang muncul. **⋮ → Buat baru** membuat folder atau file kosong. Buat dan Tempel tidak tersedia saat saklar Subfolder atau cari aktif (tujuannya jadi tidak jelas). `.part` dan zip yang sedang dipakai unduhan tidak bisa disalin atau dipotong
- Ketuk video, audio, atau foto = lembar aksi singkat (Buka, Buka dengan, Bagikan); file lain langsung ditawari Buka dengan. Semuanya dibuka lewat aplikasi lain; Bungkus tidak punya pemutar atau penampil sendiri. Tahan lama = lembar aksi lengkap (hapus, ganti nama, Informasi) dan mode **Pilih banyak** untuk hapus beberapa sekaligus. File `.part` tidak bisa dihapus atau diganti namanya dari sini
- Zip diberi penanda **Utuh**, **Belum lengkap (x dari y file)**, **Terpotong**, atau **Tidak bisa dicek**; zip atau `.part` yang belum utuh bisa langsung **Dilanjutkan**
- Chip **Sisa (N)** mengumpulkan zip yang sudah punya zip lain yang utuh dan `.part` yang isinya sama dengan awal file jadinya; **Hapus sisa** membuangnya (tidak pernah otomatis)

**Lainnya**

- **Akun**: status dan tombol Login/Keluar untuk TeraBox dan Google. Login, Keluar, dan Hapus sesi terkunci selama ada unduhan
- **Streaming (HLS)**: resolusi yang diminta untuk Streaming di Beranda (240p sampai 1080p, bawaan 480p; akun gratis TeraBox biasanya dikunci 480p). Saklar **Turun otomatis** mati = mode ketat untuk mengetes: kalau server menolak resolusi itu, muncul pesan galatnya. Tiap putar, pemberitahuan menyebut resolusi yang benar-benar didapat
- **Data**: jumlah riwayat link dan riwayat unduhan, dengan tombol hapus
- **Cadangan**: ekspor pengaturan dan riwayat link ke satu berkas, impor di HP lain atau setelah keluar akun. Login bisa ikut; kalau ikut, seluruh isi dienkripsi (AES-256-GCM, kunci dari kata sandi minimal 6 karakter lewat PBKDF2). Kata sandi tidak disimpan di mana pun
- **Tentang**, **Lisensi** (GPL-3.0), dan atribusi pustaka

**Lain-lain**

- Pesan error dalam bahasa yang mudah dipahami, detail teknis tetap ada di bawahnya
- Tema Material 3 gelap dengan aksen cyan; aplikasi dikunci portrait

## Cara pakai

1. Buka app. Untuk TeraBox: buka tab Lainnya, pilih **Login TeraBox**, login dengan email/password, lalu tekan **Saya sudah login, simpan**. Untuk Drive privat: **Login Google** di tempat yang sama. Link publik (TeraBox publik atau Drive publik) tidak perlu login
2. Masukkan link: tempel lalu tekan **Cek**, atau bagikan link dari app lain, atau tekan **Pakai** saat app menawarkan link dari clipboard
3. Centang file atau folder yang mau diunduh, lalu tekan tombol **Download** (isinya jumlah dan ukuran terpilih). Lewat **Opsi** kamu mengatur struktur folder, mode zip atau folder, Wi-Fi saja, dan lokasi simpan
4. Pertama kali di mode zip atau folder, pilih folder tujuan (di Android 13+ app juga meminta izin notifikasi; kalau ditolak, unduhan tetap jalan tanpa notifikasi). Berikutnya folder itu diingat
5. Pantau di tab Antrean atau di notifikasi; **Jeda** untuk menahan sementara, **Batal** kalau perlu. Unduhan berikutnya boleh langsung ditambahkan, dia masuk antrean
6. Kalau ada file gagal, tekan **Coba ulang**. Kalau unduhan terputus, **Lanjutkan** dari Antrean atau Berkas

Catatan:

- Login Google biasanya diblokir di WebView, jadi TeraBox memakai login email/password, dan Drive privat dibuka lewat browser
- Kalau unduhan sering berhenti saat app di background, set app ini ke "Tanpa pembatasan" di pengaturan baterai HP

## Masalah umum

| Pesan | Artinya | Yang dicoba |
| --- | --- | --- |
| Verifikasi TeraBox belum selesai | TeraBox menahan permintaan daftar file | Tekan **Cek** lagi, atau login ulang |
| Akses ditolak / login kedaluwarsa | Cookie sudah tidak berlaku | Login ulang |
| Coba ulang file gagal tetap gagal | Link unduhan dari hasil Cek sudah kedaluwarsa (biasanya setelah beberapa jam) | Cek link yang sama lagi (bisa lewat **Riwayat**), lalu unduh file yang gagal |
| Tidak ada file yang bisa diunduh | Link kosong atau privat | Login dulu, lalu Cek lagi |
| Ruang penyimpanan mungkin tidak cukup | Sisa ruang di lokasi simpan kurang dari ukuran zip | Pilih lokasi lain, atau lanjut kalau yakin cukup |
| Daftar file terbaca tapi tidak ada link unduhan | Sesi login dibuat di jaringan lain (pindah Wi-Fi/data, VPN) | Ketuk **Login ulang**, atau samakan koneksi seperti saat login |
| Kuota unduhan Google Drive untuk file ini habis | Google membatasi unduhan file yang sangat ramai diunduh | Biasanya pulih dalam sekitar 24 jam |
| Unduhan sangat lambat (±100 KB/s) di TeraBox | File di atas 50 MB kemungkinan dibatasi akun gratis; bukan salah app | Pilih file `< 50 MB` lewat Pilih cepat, atau sabar |

Di Android 12+ membaca isi clipboard memunculkan toast sistem. App hanya membacanya saat isi clipboard berubah, jadi toast itu muncul sekali per salinan baru.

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

Build lokal (butuh JDK 17 dan Android SDK):

```
gradle assembleDebug     # untuk investigasi
gradle assembleRelease   # R8 aktif, dipakai sehari-hari
```

APK ditandatangani dengan kunci rahasia yang sama setiap kali (keystore disimpan di GitHub Secrets `KEYSTORE_BASE64` dan `KEYSTORE_PASSWORD`, tidak ada di repo), jadi APK baru bisa menimpa versi lama tanpa uninstall dan login tidak hilang. Tanpa Secrets itu (mis. fork) build tetap jalan, tapi memakai kunci debug acak dan tidak bisa dipakai untuk memperbarui app yang sudah terpasang.

## Struktur kode

Semua di `app/src/main/java/app/dumulbungkus/`; UI Compose di subpaket `ui`.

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

## Catatan

- Memakai endpoint TeraBox tidak resmi dan halaman Google Drive yang tidak didokumentasikan, jadi bisa berhenti bekerja kalau mereka mengubahnya
- Proyek ini tidak berafiliasi dengan TeraBox maupun Google
- Gunakan hanya untuk file yang memang boleh kamu akses

## Lisensi

[GNU General Public License v3.0](LICENSE). Turunan yang disebarkan harus ikut terbuka dengan lisensi yang sama.
