# Tampilan dan fitur lengkap

Ringkasan ada di [README](../README.md). Halaman ini memuat rincian lengkap tiap fitur, termasuk nomor versi tempat fitur itu masuk.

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
  - **Privasi browser mini** (v0.36.82): di Adblock > Privasi. Cookie pihak ketiga diblokir (situs yang iklannya diizinkan dikecualikan); sinyal opt-out (`navigator.globalPrivacyControl`, `doNotTrack`) dipasang dan API iklan Privacy Sandbox dibuang (header `Sec-GPC` tidak bisa dikirim dari WebView); parameter pelacak (utm_*, fbclid, gclid, ...) dibuang dari tautan yang diketuk; derau kanvas/audio (eksperimental, bawaan mati). Panel juga menampilkan versi WebView sistem dan memperingatkan kalau sudah tua. Tidak ada yang menyentuh unduhan atau ekstraktor.
  - **Adblock lebih luas** (v0.36.83): pelacak yang hidup di host campuran diblokir per path (Facebook Pixel `fbevents.js` dan `facebook.com/tr`, Pinterest Tag, Reddit Pixel; SDK Facebook dan situsnya sendiri tidak tersentuh), ujung path baku (`/analytics/collect`, `/matomo.php`, ...) dan subdomain `ads.`/`track.`/`pixel.`/`analytics.` pada permintaan pihak ketiga, plus host `openfpcdn.io` (FingerprintJS). Semuanya mengikuti saklar Adblock dan "Izinkan iklan di situs ini".
  - **Privasi dan iklan video** (v0.36.84): daftar API Privacy Sandbox yang dibuang dilengkapi (attribution reporting, `cookieDeprecationLabel`, private tokens, opsi `browsingTopics`/`attributionReporting` di fetch), saklar baru "Blokir SDK iklan video (IMA)" (bawaan mati), dan nama kelas iklan video, jangkar, dan umpan sosial di daftar CSS.
  - **Service Worker dan diagnostik** (v0.36.85): permintaan yang dibuat Service Worker kini ikut disaring aturan Adblock dan dicatat di log jaringan (awalan "SW"). Saklar baru "Catat panggilan JS ke log jaringan (diagnostik)" (bawaan mati) menulis Worker, beacon, XHR, fetch, WebSocket, dan src/href yang diset skrip sebagai baris "JS ..." di log yang sama, untuk mencari permintaan yang lolos dari adblock.
  - **Fetch di Web Worker** (v0.36.86): saklar eksperimental "Saring fetch di Web Worker" (bawaan mati) membungkus worker `blob:` supaya fetch ke host iklan gagal sungguhan (bukan 200 kosong). Pencatat diagnostik ikut mencatat elemen yang ditambahkan ke halaman (tautan luar, gambar, iframe, skrip) dan alamat dokumen tiap frame.
  - **Fetch ikut aturan path** (v0.36.87): skrip penggagal fetch (halaman dan worker) kini memakai aturan path yang sama dengan sisi Kotlin (Facebook Pixel `/tr`, Pinterest `/ct/`, Reddit `/ads/`, `/analytics/collect`, dst.), jadi fetch ke pelacak yang diblokir per path gagal sungguhan, bukan "berhasil" dengan balasan kosong.
  - **Catatan popup di Diagnosa** (v0.36.88): popup `window.open` yang ditolak (tanpa ketukan, host iklan, skrip), jendela popup tanpa alamat, skema non-http yang ditolak, dan spanduk popup yang didiamkan kini tercatat di bagian "navigasi halaman utama" laporan Diagnosa iklan melayang (POPUP-TOLAK, POPUP-IKLAN, POPUP-SKRIP, POPUP-TAB, POPUP-KOSONG, SKEMA-TOLAK, SPANDUK-DIAM). Jendela sementara yang tak pernah dapat alamat dibuang setelah 5 detik.
  - **Tab link yang tidak mau terbuka** (v0.36.89): link yang membuka tab baru (`target=_blank`, `window.open` dari ketukan) dulu diputuskan "buka tab" tapi tab-nya tidak pernah dibuat, karena `post()` pada WebView sementara yang tidak menempel di layar tidak pernah dijalankan. Kini lewat Handler utama.
  - **Spanduk popup muncul lagi** (v0.36.90): X di spanduk "Popup diblokir" kini mendiamkan host itu 15 detik saja (dulu sampai halaman dimuat ulang), jadi ketukan berikutnya memunculkan spanduk lagi.
  - **Folder simpan yang sudah dipindah** (v0.36.91): folder simpan browser dan Coba ulang mode folder kini dicek ada dan bisa ditulis sebelum dipakai (dulu cuma izinnya, jadi folder yang dipindah atau diganti nama lolos lalu gagal jadi kartu merah "Tidak bisa menulis"); kalau tidak bisa dipakai, muncul toast dan pemilih folder (browser) atau pesan untuk mulai Download lagi (Coba ulang).
  - **Daftar host ABPindo** (v0.36.92): "Perbarui daftar host iklan" kini mengunduh dua sumber, Peter Lowe dan ABPindo (`subscriptions/abpindo.txt`), masing-masing disimpan di berkasnya sendiri di penyimpanan app (daftar sumber yang gagal tidak menghapus daftar lamanya). Dari ABPindo hanya aturan domain polos (`||host^`, `$third-party`, `$popup`) yang dipakai; aturan path, pengecualian, `domain=`, dan jenis permintaan tertentu dilewati. Domain di daftar `NEVER` tetap tidak pernah diblokir. Sembunyi elemen (`##`) belum diambil.
  - **Ajakan "Buka aplikasi" Facebook** (v0.36.93): tombol biru "Buka aplikasi" (pojok kanan atas Reels, spanduk bawah di feed) di facebook.com / m.facebook.com kini disembunyikan. Dicari lewat teks tombolnya (kelas CSS Facebook acak), lalu dibuang bersama pembungkus yang isinya cuma tombol itu; header dan tombol lain tidak tersentuh. Ikut saklar CSS dan izin per situs. Hanya halaman utama (bukan iframe).
  - **Ajakan "Buka aplikasi" lebih tuntas** (v0.36.94): kotak kosong sisa spanduk bawah di feed ikut hilang (pembungkus dinaikkan sampai 10 tingkat selama isinya cuma tombol itu), dan tombol di Reels dikenali walau teksnya terbelah di beberapa elemen atau hanya ada di aria-label.
  - **Sisa kotak biru di feed** (v0.36.95): spanduk bawah di feed Facebook kini hilang utuh; dulu hanya teksnya yang disembunyikan karena naik ke pembungkus berhenti di tombol itu sendiri.
  - **Widget cari** (v0.36.96): widget layar utama "Cari di Bungkus" (4x1, bisa diperlebar): ketuk, ketik kata kunci atau alamat, Enter membuka browser mini (mesin pencari mengikuti pilihan di menu Mesin pencari). Widget standar tanpa pustaka tambahan dan tanpa pembaruan berkala, jadi tidak menambah pemakaian RAM saat tidak dipakai.
  - **Widget cari lebih ramping** (v0.36.97): pill setinggi 48dp di tengah kotak widget (dulu mengisi seluruh tinggi kotak dari launcher, jadi gemuk); bisa diubah ukurannya ke samping dan ke atas-bawah. Pencarian kedua dari widget juga beres: kalau browser masih hidup di latar, alamat barunya dimuat di browser itu (`onNewIntent`), tidak lagi membuka activity browser kedua yang berebut tab dan WebView dengan yang pertama.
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
