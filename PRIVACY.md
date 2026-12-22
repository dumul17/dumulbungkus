# Kebijakan Privasi / Privacy Policy — Bungkus

_Terakhir diperbarui / Last updated: 22 Desember 2026_

## Bahasa Indonesia

Bungkus adalah app Android open source (GPL-3.0) untuk mengunduh file dari tautan, termasuk dari Google Drive.

**Data yang diakses.** Kalau kamu login dengan Google, Bungkus meminta izin `drive.readonly` (lihat dan unduh file Google Drive). Izin ini dipakai hanya untuk membaca daftar dan mengunduh file Drive yang kamu minta di dalam app.

**Cara data diproses.** Semua proses berjalan di HP kamu. Bungkus tidak punya server. Token login (refresh token) disimpan hanya di penyimpanan privat app di HP kamu. Riwayat, bookmark, dan daftar tab browser mini juga hanya disimpan di HP kamu (tab penyamaran tidak mencatat riwayat). Isi file, daftar file, token, dan data akun Google kamu tidak dikirim ke pengembang maupun pihak ketiga mana pun. App ini tidak memakai analitik, iklan, atau pelacak.

**Koneksi jaringan lain.** Selain ke sumber link yang kamu buka (TeraBox, Google), Bungkus terhubung ke github.com untuk memeriksa dan mengunduh pembaruan app hanya setelah kamu mengizinkannya: cek otomatis mati secara bawaan (app menanyakannya sekali, bisa diubah di Lainnya → Pembaruan), dan tanpa itu GitHub baru dihubungi saat kamu mengetuk Cek pembaruan atau membuka lonceng catatan rilis. APK pembaruan diunduh dari GitHub, di luar pemeriksaan F-Droid; kalau kamu memasang Bungkus dari F-Droid, pembaruan lewat F-Droid saja yang diperiksa F-Droid. Bungkus juga terhubung ke pgl.yoyo.org serta raw.githubusercontent.com (daftar ABPindo) kalau kamu memilih mengunduh daftar iklan untuk browser mini. Permintaan itu tidak membawa data akun, token, atau isi file kamu.

**Terjemahan halaman (browser mini).** Kalau kamu memakai fitur terjemahkan halaman, teks halaman yang sedang dibuka dikirim ke layanan terjemahan Google (translate.googleapis.com). Yang dikirim hanya teks halaman, tanpa cookie, alamat halaman, token, atau data akun Google kamu. Halaman yang kamu buka di browser mini, termasuk mesin pencari yang kamu pilih (bawaan DuckDuckGo), tersambung langsung ke situs itu seperti browser biasa.

**Perlindungan data.** Login Google memakai OAuth 2.0 dengan PKCE (S256) lewat browser sistem, tanpa client secret di dalam app. Semua koneksi ke Google memakai HTTPS; app melarang lalu lintas HTTP polos (cleartext) kecuali ke perangkat itu sendiri (localhost). Access token hanya disimpan di memori dan kedaluwarsa sekitar satu jam; refresh token disimpan di penyimpanan privat app (MODE_PRIVATE, hanya bisa dibaca app ini) dan cadangan Android untuk app ini dimatikan (`allowBackup=false`), jadi token tidak ikut cadangan sistem. Bungkus tidak punya server, jadi data Google tidak pernah meninggalkan HP kecuali ke Google sendiri. Kalau kamu membuat berkas cadangan yang menyertakan login, seluruh berkas dienkripsi AES-256-GCM dengan kunci dari kata sandi lewat PBKDF2 (120.000 iterasi, garam dan IV acak); kata sandi tidak disimpan di mana pun, dan cadangan tanpa login tidak menyertakan token. Metadata Drive yang diminta dibatasi pada yang dibutuhkan untuk menampilkan dan mengunduh file yang kamu pilih (id, nama, mimeType, ukuran, thumbnail), dan isi file hanya diunduh atas permintaanmu.

**Penggunaan data Google.** Penggunaan dan pengalihan informasi yang diterima dari Google APIs oleh Bungkus mematuhi [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), termasuk persyaratan Limited Use.

**Mengontrol data kamu.** Pilih "Keluar" di app untuk menghapus token dari HP. Untuk mencabut izin sepenuhnya, buka https://myaccount.google.com/permissions lalu hapus akses Bungkus. Menghapus data app atau meng-uninstall juga menghapus semua data yang tersimpan.

**Kontak.** dumuldumbowl@gmail.com

## English

Bungkus is an open-source (GPL-3.0) Android app for downloading files from links, including Google Drive.

**Data accessed.** If you sign in with Google, Bungkus requests the `drive.readonly` scope (view and download your Google Drive files). It is used only to list and download the Drive files you ask for inside the app.

**How data is handled.** Everything runs on your device. Bungkus has no server. The sign-in token (refresh token) is stored only in the app's private storage on your phone. The built-in browser's history, bookmarks and tab list are also stored only on your phone (incognito tabs keep no history). File contents, file lists, tokens and Google account data are never sent to the developer or to any third party. The app contains no analytics, ads or trackers.

**Other network connections.** Besides the link sources you open (TeraBox, Google), Bungkus connects to github.com to check for and download app updates only after you allow it: the automatic check is off by default (the app asks once; change it under More → Updates), and without it GitHub is contacted only when you tap Check for updates or open the release-notes bell. Update APKs are downloaded from GitHub, outside F-Droid's checks; if you installed Bungkus from F-Droid, only updates delivered through F-Droid are checked by F-Droid. Bungkus also connects to pgl.yoyo.org and raw.githubusercontent.com (the ABPindo list) if you choose to download an ad-host list for the built-in browser. These requests carry no account data, tokens or file contents.

**Page translation (built-in browser).** If you use the translate-page feature, the text of the page you are viewing is sent to Google's translation service (translate.googleapis.com). Only the page text is sent: no cookies, page address, tokens or Google account data. Pages you open in the built-in browser, including the search engine you choose (DuckDuckGo by default), connect directly to those sites like any browser.

**Data protection.** Google sign-in uses OAuth 2.0 with PKCE (S256) through the system browser, with no client secret in the app. All connections to Google use HTTPS; the app forbids cleartext HTTP traffic except to the device itself (localhost). The access token is kept only in memory and expires in about one hour; the refresh token is stored in the app's private storage (MODE_PRIVATE, readable only by this app) and Android backup is disabled for this app (`allowBackup=false`), so the token is not included in system backups. Bungkus has no server, so Google data never leaves your phone except to Google itself. If you create a backup file that includes your sign-in, the whole file is encrypted with AES-256-GCM using a key derived from your password via PBKDF2 (120,000 iterations, random salt and IV); the password is not stored anywhere, and a backup made without sign-in contains no token. Drive metadata requests are limited to what is needed to show and download the files you choose (id, name, mimeType, size, thumbnail), and file contents are downloaded only at your request.

**Google user data.** Bungkus's use and transfer of information received from Google APIs adheres to the [Google API Services User Data Policy](https://developers.google.com/terms/api-services-user-data-policy), including the Limited Use requirements.

**Your controls.** Choose "Sign out" in the app to delete the token from your device. To fully revoke access, go to https://myaccount.google.com/permissions and remove Bungkus. Clearing app data or uninstalling deletes everything stored.

**Contact.** dumuldumbowl@gmail.com
