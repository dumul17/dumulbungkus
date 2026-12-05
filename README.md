# Bungkus

Aplikasi Android untuk mengunduh semua file dari link share TeraBox sekaligus, lalu menyimpannya sebagai satu file `.zip`.

Nama tampilan: **Bungkus** (sejak v0.30.1; sebelumnya DumulBungkus, dan DumulTera sebelum itu). Nama proyek, repo, dan paket tetap `dumulbungkus` / `app.dumulbungkus`, jadi pembaruan tetap menimpa tanpa uninstall.

Nama lama: DumulTera (`app.dumultera`). Sejak v0.27.0 proyeknya bernama DumulBungkus dengan `applicationId` `app.dumulbungkus`, jadi terpasang sebagai app terpisah dari DumulTera (login dan riwayat tidak ikut pindah).

## Fitur

**Mengambil daftar file**

- Login TeraBox lewat WebView; cookie disimpan hanya di HP (penyimpanan privat app, tidak ikut backup)
- Link bisa dari tiga jalan: ditempel, dibagikan dari app lain lewat menu **Bagikan** (langsung di-Cek), atau ditawarkan otomatis kalau ada link TeraBox baru di clipboard (tombol **Pakai**)
- Riwayat link: link yang berhasil di-Cek disimpan (30 terakhir, hanya di HP, tidak ikut backup). Tombol **Riwayat** di samping judul langkah 1 membukanya: ketuk untuk Cek lagi, tahan untuk hapus satu, atau **Hapus semua**
- Folder dibaca rekursif, struktur folder tetap dipertahankan di dalam zip
- Cadangan kalau TeraBox minta verifikasi ("need verify"): daftar file diambil lewat WebView supaya request-nya sama seperti dari browser. Kalau TeraBox tetap menolak, app menampilkan pesan yang jelas

**Memilih file**

- Daftar berupa pohon folder yang bisa dilipat, dengan checkbox untuk file dan folder (status "sebagian" untuk folder yang isinya baru dicentang sebagian) dan **Pilih semua**
- Thumbnail foto/video di daftar (kalau disediakan TeraBox)
- Kolom cari (nama file atau nama folder): daftar jadi hasil cari saja. Folder yang namanya cocok tampil sebagai baris sendiri (bisa dicentang sekaligus), disusul file yang cocok; **Pilih semua** bekerja pada file hasil itu
- Pilih cepat per jenis (Video, Foto, Audio, Dokumen, dikenali dari ekstensi): ketuk untuk mencentang semua file sejenis yang terlihat, ketuk lagi untuk melepas; pilihan lain tidak berubah
- Jumlah dan total ukuran file terpilih tampil di tombol Download

**Mengunduh**

- Semua file ditulis langsung ke satu `.zip` (streaming, tanpa file sementara, tanpa kompresi), hanya file yang dicentang
- Opsi **Simpan ke folder (tanpa zip)**: file ditulis langsung ke folder pilihan (struktur folder mengikuti opsi di atas), satu per satu, tanpa file zip. File yang sedang diunduh bernama `nama.part` dan baru diganti jadi `nama` setelah utuh, jadi file dengan nama asli selalu lengkap. File yang sudah ada dengan ukuran yang sama dilewati, dan sisa `.part` dari unduhan yang gagal atau dibatalkan dilanjutkan dari byte terakhir (header `Range`), bukan diulang dari awal. File yang gagal bisa dilanjutkan ke folder yang sama lewat tombol **Coba ulang**. Cek ruang kosong di awal hanya untuk mode zip. Di Android 11+ folder Download dan root penyimpanan tidak bisa dipilih; pilih atau buat subfolder
- Nama dan lokasi simpan dipilih sendiri; sebelum mulai, app cek ruang kosong di lokasi itu dan memperingatkan kalau tidak cukup
- Jalan sebagai foreground service: tetap hidup walau app ditutup atau layar mati, progres tampil di notifikasi (ada tombol Jeda/Lanjutkan dan Batal)
- Tombol **Jeda** / **Lanjutkan** di kartu progres dan di notifikasi: koneksi ditutup saat dijeda, lalu dilanjutkan dari byte terakhir dengan link CDN yang baru. Jeda tidak menghabiskan jatah 3x percobaan, berlaku di mode zip maupun folder
- Kecepatan dan perkiraan sisa waktu di layar dan notifikasi
- Opsi **Unduh hanya lewat Wi-Fi**: yang dicek jenis koneksinya, jadi Wi-Fi selalu boleh (termasuk yang ditandai Android berbayar, mis. hotspot dari HP lain); kalau sedang di data seluler, app bertanya dulu; unduhan yang berjalan berhenti sementara saat Wi-Fi putus dan lanjut sendiri begitu Wi-Fi kembali
- Tombol **Lanjutkan dari zip lama…** (muncul di mode zip, tidak perlu Cek dulu): untuk zip yang gagal atau terpotong, termasuk kalau app ditutup paksa sehingga tombol Coba ulang hilang. Pilih zip lamanya. Kalau zip itu dibuat oleh app ini (mulai v0.23), app mengenalinya lewat catatan unduhan (alamat atau nama zip, plus link dan daftar file yang dulu diminta), mengecek link-nya sendiri, dan memakai setelan struktur folder zip lama; user tidak perlu Cek dan memilih file. Kalau sudah ada centangan, user memilih: daftar lama, centangan sekarang, atau gabungan keduanya (untuk menambah file yang kurang). Zip tanpa catatan tetap bisa lewat cara manual (Cek, centang, lalu pilih zip). App membandingkannya dengan file yang dicentang, menyalin yang sudah utuh, meneruskan yang terpotong dari byte terakhir, dan mengunduh yang belum ada ke zip baru. Zip yang terpotong dibaca sampai bagian yang rusak. Kalau opsi **Pertahankan struktur folder** beda dari unduhan pertama, app mengintip nama entry di awal zip, memberi tahu, dan user memilih: pakai setelan zip lama (yang sudah ada tidak diunduh ulang) atau tetap setelan sekarang (semua diunduh ulang). Pilih zip yang paling baru supaya tidak ada zip lama yang menumpuk
- Tiap file dicoba ulang sampai 3x; kalau putus di tengah jalan dilanjutkan dari byte terakhir (header `Range`)
- Kalau sistem melaporkan tidak ada koneksi sama sekali (mode pesawat, tanpa sinyal), app menunggu sampai 10 detik (pindah Wi-Fi ke data seluler butuh waktu); kalau tetap tidak ada, file yang belum selesai langsung ditandai gagal sekaligus dan tombol Coba ulang muncul, tidak perlu menunggu tiap file gagal satu per satu. File gagal tidak dihitung sebagai terunduh di persen dan kecepatan
- Link CDN di-resolve saat file mau diunduh, jadi tidak sempat kedaluwarsa
- Bisa dibatalkan kapan saja; zip yang belum selesai otomatis dihapus
- File yang gagal dicatat di `_gagal.txt` di dalam zip, lengkap dengan alasannya (kode HTTP atau jenis error); alasan juga tampil di layar sebagai detail teknis
- Kalau server mengabaikan permintaan lanjut dari byte terakhir (membalas 200, bukan 206), bagian yang sudah ada dilewati dulu lalu sisanya disambung
- Kalau ada file gagal (termasuk yang terpotong di tengah jalan), muncul tombol **Coba ulang N file gagal**. App menyalin isi zip tadi ke zip baru (nama usulan `<nama> (lengkap).zip`), meneruskan file yang terpotong dari byte terakhir, lalu mengunduh yang belum ada. Hasilnya satu zip utuh. Setelah selesai, app menawarkan menghapus zip lama (sudah tercakup di zip baru) dengan nama dan ukurannya. Opsi **Hapus zip lama otomatis setelah digabung** (atau tombol "Hapus, lain kali otomatis" di dialog) menghapusnya tanpa tanya, hanya kalau zip baru tidak lebih kecil dari zip lama. Selama prosesnya ruang kosong yang dibutuhkan sebesar zip lama, jadi zip lama dan baru sempat ada berdampingan. Kalau masih ada yang gagal, tombolnya muncul lagi

**Lainnya**

- Pesan error dalam bahasa yang mudah dipahami, detail teknis tetap ada di bawahnya
- Tema Material 3 dengan mode terang/gelap mengikuti sistem
- Aplikasi dikunci portrait

## Cara pakai

1. Buka app, tekan **Login TeraBox**, login dengan email/password, lalu tekan **Saya sudah login, simpan**
2. Masukkan link: tempel lalu tekan **Cek**, atau bagikan link dari app lain, atau tekan **Pakai** saat app menawarkan link dari clipboard
3. Centang file atau folder yang mau diunduh, lalu tekan tombol **Download** (isinya jumlah dan ukuran terpilih)
4. Pilih lokasi simpan zip (di Android 13+ app juga meminta izin notifikasi; kalau ditolak, unduhan tetap jalan tanpa notifikasi)
5. Pantau di layar atau di notifikasi; tekan **Jeda** untuk menahan sementara, atau **Batal** kalau perlu
6. Kalau ada file gagal, tekan **Coba ulang** untuk melengkapinya di zip baru

Catatan:

- Login Google biasanya diblokir di WebView, jadi pakai login email/password
- Kalau unduhan sering berhenti saat app di background, set app ini ke "Tanpa pembatasan" di pengaturan baterai HP

## Masalah umum

| Pesan | Artinya | Yang dicoba |
| --- | --- | --- |
| Verifikasi TeraBox belum selesai | TeraBox menahan permintaan daftar file | Tekan **Cek** lagi, atau login ulang |
| Akses ditolak / login kedaluwarsa | Cookie sudah tidak berlaku | Login ulang |
| Coba ulang file gagal tetap gagal | Link unduhan dari hasil Cek sudah kedaluwarsa (biasanya setelah beberapa jam) | Cek link yang sama lagi (bisa lewat **Riwayat**), lalu unduh file yang gagal |
| Tidak ada file yang bisa diunduh | Link kosong atau privat | Login dulu, lalu Cek lagi |
| Ruang penyimpanan mungkin tidak cukup | Sisa ruang di lokasi simpan kurang dari ukuran zip | Pilih lokasi lain, atau lanjut kalau yakin cukup |
| Daftar file terbaca tapi tidak ada link unduhan | Sesi login dibuat di jaringan lain (pindah Wi-Fi/data, VPN) | Samakan koneksi seperti saat login, atau Login TeraBox, **Hapus sesi lama**, lalu login ulang |

Di Android 12+ membaca isi clipboard memunculkan toast sistem. App hanya membacanya saat isi clipboard berubah, jadi toast itu muncul sekali per salinan baru.

## Build

APK di-build otomatis oleh GitHub Actions setiap push (atau manual lewat tab Actions).

```
gh run list
gh run download -n dumulbungkus-release-apk
```

Tiap run menghasilkan APK release dan, kalau diminta, debug: `dumulbungkus-release-apk` (R8 + buang resource tak terpakai; lebih kecil dan lebih cepat, ini yang dipakai sehari-hari) dan `dumulbungkus-debug-apk` (untuk investigasi). Keduanya ditandatangani kunci yang sama, jadi bisa saling menimpa tanpa uninstall. Debug hanya dibangun kalau pesan commit memuat `[debug]` atau run manual diberi opsi debug; tanpa itu hanya release, dan kalau release gagal run menjadi merah. `dumulbungkus-mapping` berisi `mapping.txt` untuk membaca stack trace release yang dikaburkan.

Build lokal (butuh JDK 17 dan Android SDK):

```
gradle assembleDebug     # untuk investigasi
gradle assembleRelease   # R8 aktif, dipakai sehari-hari
```

APK ditandatangani dengan kunci rahasia yang sama setiap kali (keystore disimpan di GitHub Secrets `KEYSTORE_BASE64` dan `KEYSTORE_PASSWORD`, tidak ada di repo), jadi APK baru bisa menimpa versi lama tanpa uninstall dan login tidak hilang. Tanpa Secrets itu (mis. fork) build tetap jalan, tapi memakai kunci debug acak dan tidak bisa dipakai untuk memperbarui app yang sudah terpasang.

## Struktur kode

| File | Peran |
| --- | --- |
| `MainViewModel` | State layar: hasil Cek, pilihan file, kolom link dan cari, dialog yang menunggu keputusan |
| `Extractor` (`LinkSource`, `Sources`, `Extractors`) | Antarmuka sumber link: `canHandle`, `fetch` (daftar file), `resolveDownload` (alamat unduh, dipanggil tiap percobaan), `needsLogin`. `LinkSource`/`Sources` murni (tanpa jaringan) dan dipakai `LinkFinder`, `History`, `Sessions`; `Extractors` memegang yang berjaringan. Sumber baru didaftarkan di dua tempat itu |
| `TeraBoxExtractor` | Sumber TeraBox: mengubah link share menjadi daftar file (endpoint tidak resmi) dan menyiapkan alamat unduh (CDN lalu dlink) |
| `WebFetchActivity` | Cadangan lewat WebView saat TeraBox minta verifikasi |
| `LoginActivity` | Login lewat WebView dan penyimpanan cookie |
| `DownloadService`, `DownloadHub` | Unduhan di foreground service dan jembatan keadaan ke layar |
| `ZipDownloader`, `FolderSink` | Streaming file ke zip atau langsung ke folder (lewat `EntrySink`), retry, dan lanjut dari byte terakhir |
| `FileTree` | Pohon folder: urutan baris, status checkbox, pencarian, dan jenis file |
| `FileKind` | Jenis file dari ekstensi (video/foto/audio/dokumen) untuk pilih cepat |
| `Notifications`, `SpeedMeter`, `Format` | Notifikasi, kecepatan/ETA, dan format ukuran |
| `Prefs`, `NetworkCheck` | Pengaturan kecil (hanya Wi-Fi) dan pengecekan jenis koneksi |
| `ErrorMessages`, `LinkFinder` | Pesan error ramah dan pencari link sumber yang didukung di teks |
| `PendingDialog` | Dialog yang menunggu keputusan (hapus zip lama, ruang kurang, Wi-Fi, struktur folder); disimpan di ViewModel supaya selamat dari recreate layar |
| `ui/DumulBungkusTheme`, `ui/ComposeHostActivity`, `ui/UnduhScreen`, `ui/AntreanScreen`, `ui/DownloadJobCard`, `ui/DownloadFlow`, `ui/DownloadDialogs` | UI Compose, satu-satunya UI dan launcher (tema gelap cyberpunk, 3 tab: Beranda, Antrean, Lainnya). **Beranda** (`UnduhScreen`): status login, link, Tempel, Riwayat, Cek, galat, ringkasan hasil, daftar file (folder lipat, thumbnail, checkbox tri-state, Pilih semua, chip jenis, kolom cari yang menempel saat digulir), serta bar bawah Opsi (bottom sheet) + Download. **Antrean** (`AntreanScreen`): kartu unduhan aktif (`DownloadJobCard`: progres dengan Jeda/Batal, lalu hasil dengan Coba ulang) dan Lanjutkan dari zip lama. Unduhan yang mulai memindahkan layar ke Antrean; tap notifikasi juga membuka Antrean; tab Antrean bertitik selama ada unduhan berjalan. `ComposeHostActivity` juga menerima menu Bagikan (pindah ke Beranda) |

## Teknologi

- Kotlin, minSdk 24, target SDK 34
- Jetpack Compose + Material 3 (UI utama; paket `ui`). `LoginActivity` dan `WebFetchActivity` masih berbasis View (AppCompat)
- OkHttp, Kotlin Coroutines, AppCompat, Material 3, RecyclerView, Coil (thumbnail), AndroidX WebKit, ViewModel + StateFlow

## Catatan

- Memakai endpoint TeraBox tidak resmi, jadi bisa berhenti bekerja kalau TeraBox mengubahnya
- Proyek ini tidak berafiliasi dengan TeraBox
- Gunakan hanya untuk file yang memang boleh kamu akses

## Lisensi

[GNU General Public License v3.0](LICENSE). Turunan yang disebarkan harus ikut terbuka dengan lisensi yang sama.
