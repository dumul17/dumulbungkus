# DumulTera

Aplikasi Android untuk mengunduh semua file dari link share TeraBox sekaligus, lalu menyimpannya sebagai satu file `.zip`.

## Fitur

- Login TeraBox lewat WebView; cookie disimpan hanya di HP (penyimpanan privat app)
- Paste link share, lalu cek daftar file beserta ukurannya
- Thumbnail foto/video di daftar file (kalau disediakan TeraBox)
- Daftar file berupa pohon folder (bisa dilipat) dengan checkbox: pilih sebagian file/folder saja, total ukuran terpilih tampil di tombol Download
- Folder dibaca rekursif, struktur folder tetap dipertahankan di dalam zip
- Unduh semua file langsung ke satu `.zip` (streaming, tanpa file sementara, tanpa kompresi)
- Pilih sendiri nama dan lokasi simpan zip; sebelum mulai, app cek ruang kosong di lokasi itu dan memperingatkan kalau tidak cukup
- Terima link lewat menu Bagikan dari app lain (otomatis langsung Cek)
- Deteksi link TeraBox di clipboard, tawarkan lewat tombol "Pakai"
- Kecepatan dan perkiraan sisa waktu di layar dan notifikasi
- Unduhan jalan di foreground service: tetap hidup walau app ditutup atau layar mati, progres tampil di notifikasi (ada tombol Batal)
- Tiap file dicoba ulang sampai 3x; kalau putus di tengah jalan dilanjutkan dari byte terakhir (Range)
- Link CDN di-resolve saat file mau diunduh, jadi tidak sempat kedaluwarsa
- Pesan error dalam bahasa yang mudah dipahami, detail teknis tetap ada di bawahnya
- Bisa dibatalkan; zip yang belum selesai otomatis dihapus
- File yang gagal dicatat di `_gagal.txt` di dalam zip

## Cara pakai

1. Buka app, tekan **Login TeraBox**, login dengan email/password, lalu tekan **Saya sudah login, simpan**
2. Paste link TeraBox, tekan **Cek**
3. Tekan **Download semua (.zip)**, pilih lokasi simpan

Catatan: login Google biasanya diblokir di WebView, jadi pakai login email/password.

## Build

APK di-build otomatis oleh GitHub Actions setiap push (atau manual lewat tab Actions).

```
gh run list
gh run download -n dumultera-debug-apk
```

Build lokal (butuh JDK 17 dan Android SDK):

```
gradle assembleDebug
```

## Teknologi

- Kotlin, minSdk 24, target SDK 34
- OkHttp, Kotlin Coroutines, AppCompat, Material 3, Coil (thumbnail), ViewModel + StateFlow

## Catatan

- Memakai endpoint TeraBox tidak resmi, jadi bisa berhenti bekerja kalau TeraBox mengubahnya
- Proyek ini tidak berafiliasi dengan TeraBox
- Gunakan hanya untuk file yang memang boleh kamu akses
