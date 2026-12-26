# Kebijakan Privasi / Privacy Policy — Bungkus

_Terakhir diperbarui / Last updated: 26 Desember 2026_

## Bahasa Indonesia

Bungkus adalah app Android open source (GPL-3.0) untuk mengunduh file dari tautan, termasuk dari Google Drive.

**Data yang diakses.** Bungkus tidak meminta izin OAuth Google dan tidak memakai Drive API. Untuk link Drive privat, kamu login Google di browser mini; cookie login itu hanya dikirim ke host Google Drive untuk membaca daftar dan mengunduh file yang kamu minta.

**Cara data diproses.** Semua proses berjalan di HP kamu. Bungkus tidak punya server. Cookie browser mini, riwayat, bookmark, dan daftar tab hanya disimpan di HP kamu (tab penyamaran tidak mencatat riwayat). Isi file, daftar file, cookie, dan data akun Google kamu tidak dikirim ke pengembang maupun pihak ketiga mana pun. App ini tidak memakai analitik, iklan, atau pelacak.

**Koneksi jaringan lain.** Selain ke sumber link yang kamu buka (TeraBox, Google), Bungkus terhubung ke github.com untuk memeriksa dan mengunduh pembaruan app hanya setelah kamu mengizinkannya: cek otomatis mati secara bawaan (app menanyakannya sekali, bisa diubah di Lainnya → Pembaruan), dan tanpa itu GitHub baru dihubungi saat kamu mengetuk Cek pembaruan atau membuka lonceng catatan rilis. APK pembaruan diunduh dari GitHub, di luar pemeriksaan F-Droid; kalau kamu memasang Bungkus dari F-Droid, pembaruan lewat F-Droid saja yang diperiksa F-Droid. Bungkus juga terhubung ke pgl.yoyo.org serta raw.githubusercontent.com (daftar ABPindo) kalau kamu memilih mengunduh daftar iklan untuk browser mini. Permintaan itu tidak membawa data akun, token, atau isi file kamu.

**Terjemahan halaman (browser mini).** Kalau kamu memakai fitur terjemahkan halaman, teks halaman yang sedang dibuka dikirim ke layanan terjemahan Google (translate.googleapis.com). Yang dikirim hanya teks halaman, tanpa cookie, alamat halaman, token, atau data akun Google kamu. Halaman yang kamu buka di browser mini, termasuk mesin pencari yang kamu pilih (bawaan DuckDuckGo), tersambung langsung ke situs itu seperti browser biasa.

**Perlindungan data.** Semua koneksi ke Google Drive memakai HTTPS; app melarang lalu lintas HTTP polos (cleartext) kecuali ke perangkat itu sendiri (localhost). Cookie login Google awalnya hanya dikirim ke host Drive persis; redirect ke subdomain google.com lain masih bisa membawanya, dan cookie dibuang saat redirect beda situs atau turun ke HTTP. Cadangan Android untuk app ini dimatikan (`allowBackup=false`), jadi cookie tidak ikut cadangan sistem. Bungkus tidak punya server, jadi data Google tidak pernah meninggalkan HP kecuali ke Google sendiri. Berkas cadangan yang menyertakan login TeraBox dienkripsi AES-256-GCM dengan kunci dari kata sandi lewat PBKDF2; login Google browser tidak ikut cadangan. Isi file hanya diunduh atas permintaanmu.


**Mengontrol data kamu.** Keluar dari Google di browser mini atau hapus data browser untuk menghapus cookie login. Menghapus data app atau meng-uninstall juga menghapus semua data yang tersimpan.

**Kontak.** dumuldumbowl@gmail.com

## English

Bungkus is an open-source (GPL-3.0) Android app for downloading files from links, including Google Drive.

**Data accessed.** Bungkus requests no Google OAuth scope and does not use the Drive API. For private Drive links, you sign in to Google in the mini browser; those sign-in cookies are sent only to Google Drive hosts to list and download files you request.

**How data is handled.** Everything runs on your device. Bungkus has no server. Mini-browser cookies, history, bookmarks and tab list are stored only on your phone (incognito tabs keep no history). File contents, file lists, cookies and Google account data are never sent to the developer or to any third party. The app contains no analytics, ads or trackers.

**Other network connections.** Besides the link sources you open (TeraBox, Google), Bungkus connects to github.com to check for and download app updates only after you allow it: the automatic check is off by default (the app asks once; change it under More → Updates), and without it GitHub is contacted only when you tap Check for updates or open the release-notes bell. Update APKs are downloaded from GitHub, outside F-Droid's checks; if you installed Bungkus from F-Droid, only updates delivered through F-Droid are checked by F-Droid. Bungkus also connects to pgl.yoyo.org and raw.githubusercontent.com (the ABPindo list) if you choose to download an ad-host list for the built-in browser. These requests carry no account data, tokens or file contents.

**Page translation (built-in browser).** If you use the translate-page feature, the text of the page you are viewing is sent to Google's translation service (translate.googleapis.com). Only the page text is sent: no cookies, page address, tokens or Google account data. Pages you open in the built-in browser, including the search engine you choose (DuckDuckGo by default), connect directly to those sites like any browser.

**Data protection.** All connections to Google Drive use HTTPS; the app forbids cleartext HTTP traffic except to the device itself (localhost). Google sign-in cookies are initially sent only to exact Drive hosts; a redirect to another google.com subdomain can still carry them, and they are stripped on cross-site redirects or downgrades to HTTP. Android backup is disabled for this app (`allowBackup=false`), so cookies are not included in system backups. Bungkus has no server, so Google data never leaves your phone except to Google itself. Backup files that include a TeraBox sign-in are encrypted with AES-256-GCM using a key derived from your password via PBKDF2; the Google browser sign-in is not included in backups. File contents are downloaded only at your request.


**Your controls.** Sign out of Google in the mini browser or clear browser data to delete sign-in cookies. Clearing app data or uninstalling deletes everything stored.

**Contact.** dumuldumbowl@gmail.com
