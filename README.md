<p align="center">
  <img src="docs/logo.png" width="128" alt="Logo Bungkus">
</p>

<h1 align="center">Bungkus</h1>

<p align="center">
  <a href="https://github.com/dumul17/dumulbungkus/releases"><img src="https://img.shields.io/github/v/release/dumul17/dumulbungkus?label=rilis" alt="Rilis"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/dumul17/dumulbungkus" alt="Lisensi"></a>
  <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84" alt="Android">
</p>

<p align="center">
  <a href="https://github.com/dumul17/dumulbungkus/releases"><b>⬇️ Unduh APK Terbaru</b></a>
</p>

Aplikasi Android untuk mengunduh semua file dari link share **TeraBox**, **Google Drive**, atau **Pixeldrain** sekaligus, lalu menyimpannya sebagai satu file `.zip` atau langsung ke folder. Gratis, open source (GPL-3.0), tanpa iklan dan tanpa pelacak.

Nama tampilan: **Bungkus** (sejak v0.30.1; sebelumnya DumulBungkus, dan DumulTera sebelum itu). Nama proyek, repo, dan paket tetap `dumulbungkus` / `app.dumulbungkus`, jadi pembaruan tetap menimpa tanpa uninstall.

## Tampilan

<p align="center">
  <img src="docs/screenshots/beranda.jpg" width="19%" alt="Beranda">
  <img src="docs/screenshots/antrean.jpg" width="19%" alt="Antrean">
  <img src="docs/screenshots/berkas.jpg" width="19%" alt="Berkas">
  <img src="docs/screenshots/lainnya.jpg" width="19%" alt="Lainnya">
  <img src="docs/screenshots/browser.jpg" width="19%" alt="Browser mini">
</p>

<p align="center"><sub>Beranda · Antrean · Berkas · Lainnya · Browser mini</sub></p>

## Kenapa Bungkus

- **Satu link, banyak file**: folder dibaca sampai ke dalam, strukturnya tetap utuh, dan kamu tinggal centang yang mau diambil (ada kolom cari dan pilih cepat per jenis file)
- **Bisa dijeda dan dilanjutkan**: unduhan yang putus, zip yang terpotong, atau file `.part` dilanjutkan dari byte terakhir, bukan dari nol
- **Banyak sumber**: TeraBox, Google Drive (publik dan privat), Pixeldrain (file dan daftar), link langsung `https://`, dan streaming HLS (`.m3u8`); ada juga browser mini yang bisa menemukan video di halaman web
- **Antrean dan notifikasi**: jalan di latar walau layar mati, dengan tombol Jeda dan Batal di notifikasi
- **Ringan**: APK kecil (beberapa MB saja) dan dirancang tetap enak di HP ber-RAM kecil
- **Saklar iklan YouTube opsional**: panel Adblock punya saklar **Bersihkan iklan YouTube**, mati secara bawaan. Bila dinyalakan, aturan khusus `youtube.com` membersihkan data iklan pemutar tanpa perlu aturan manual; YouTube bisa mengubah datanya atau mendeteksi pemblokiran, jadi saklar ini bisa berhenti bekerja atau perlu dimatikan kalau pemutar bermasalah
- **Privat**: semua berjalan di HP kamu; login disimpan hanya di HP dan tidak ada server milik pengembang (satu pengecualian opsional: terjemahan halaman di browser mini mengirim teks halaman ke layanan terjemahan Google, lihat [PRIVACY.md](PRIVACY.md))

Rincian lengkap setiap fitur ada di [docs/FITUR.md](docs/FITUR.md).

## Pasang

1. Buka halaman [Rilis](https://github.com/dumul17/dumulbungkus/releases) dan unduh berkas `Bungkus-v0.36.502.apk` dari bagian **Assets** pada rilis penuh terbaru v0.36.502. Rilis bertanda **Pre-release** adalah versi beta
2. Buka berkas APK-nya. Kalau Android meminta, izinkan memasang dari sumber ini
3. Butuh Android 7.0 (API 24) atau lebih baru

Pembaruan berikutnya bisa langsung dari dalam app: **Lainnya → Pembaruan** (cek otomatis saat app dibuka, **mati secara bawaan**: app menanyakannya sekali dan tidak menghubungi GitHub sebelum kamu setuju; ada saklar untuk ikut versi beta). APK selalu ditandatangani kunci yang sama, jadi pembaruan menimpa app lama tanpa uninstall dan login tidak hilang.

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

## Izin yang diminta

| Izin | Untuk apa |
| --- | --- |
| Internet dan status jaringan | Mengambil daftar file dan mengunduh; opsi "hanya Wi-Fi" perlu tahu jenis koneksi |
| Layanan latar (data sync) dan Wake lock | Unduhan tetap jalan walau layar mati atau app ditutup |
| Notifikasi | Progres unduhan dengan tombol Jeda dan Batal |
| Tampil di atas app lain | Hanya untuk gelembung tempel link (opsional, mati bawaan) |
| Pasang paket | Memasang pembaruan yang diunduh dari Rilis GitHub (Android tetap meminta konfirmasimu) |

Kebijakan privasi lengkap: [PRIVACY.md](PRIVACY.md). Ketentuan layanan: [TERMS.md](TERMS.md).

## Catatan

- Memakai endpoint TeraBox tidak resmi dan halaman Google Drive yang tidak didokumentasikan, jadi bisa berhenti bekerja kalau mereka mengubahnya
- Login Google (Drive privat): app ini belum lolos verifikasi Google, jadi untuk sementara dibatasi 100 akun dan menampilkan peringatan "Google belum memverifikasi aplikasi ini". TeraBox, Drive publik, dan link langsung tidak terpengaruh
- Proyek ini tidak berafiliasi dengan TeraBox maupun Google
- Gunakan hanya untuk file yang memang boleh kamu akses

## Ikut membantu

- Menemukan bug atau punya usul fitur? [Buka issue](https://github.com/dumul17/dumulbungkus/issues/new/choose) (jangan sertakan link pribadi, cookie, atau token)
- Mau mengubah kode? Baca [CONTRIBUTING.md](CONTRIBUTING.md) dan [docs/PENGEMBANGAN.md](docs/PENGEMBANGAN.md)
- Menemukan celah keamanan? Lihat [SECURITY.md](SECURITY.md)
- Suka Bungkus? Beri bintang di repo ini, atau lihat tab **Lainnya → Dukungan** di app
- Ngobrol atau tanya cepat: Telegram [@dumul17](https://t.me/dumul17)

## Teknologi

Kotlin, Jetpack Compose + Material 3, OkHttp, Coroutines, Coil, AppAuth. Daftar lengkap dan struktur kode ada di [docs/PENGEMBANGAN.md](docs/PENGEMBANGAN.md).

## Lisensi

[GNU General Public License v3.0](LICENSE). Turunan yang disebarkan harus ikut terbuka dengan lisensi yang sama. Ikon dari [Material Design Icons](https://github.com/google/material-design-icons) (Apache-2.0). Daftar host iklan yang bisa diunduh di browser mini berasal dari [Peter Lowe's Ad server list](https://pgl.yoyo.org/adservers/) dan [ABPindo](https://github.com/ABPindo/indonesianadblockrules) (GPL-3.0 / CC BY-SA 3.0); daftarnya tidak dibundel di app, diunduh langsung dari sumbernya saat kamu menekan Perbarui.
