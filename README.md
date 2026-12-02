# DumulTera

Aplikasi Android untuk mengunduh semua file dari link share TeraBox sekaligus, lalu menyimpannya sebagai satu file `.zip`.

## Fitur

- Login TeraBox lewat WebView; cookie disimpan hanya di HP (penyimpanan privat app)
- Paste link share, lalu cek daftar file beserta ukurannya
- Folder dibaca rekursif, struktur folder tetap dipertahankan di dalam zip
- Unduh semua file langsung ke satu `.zip` (streaming, tanpa file sementara, tanpa kompresi)
- Pilih sendiri nama dan lokasi simpan zip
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
- OkHttp, Kotlin Coroutines, AppCompat

## Catatan

- Memakai endpoint TeraBox tidak resmi, jadi bisa berhenti bekerja kalau TeraBox mengubahnya
- Proyek ini tidak berafiliasi dengan TeraBox
- Gunakan hanya untuk file yang memang boleh kamu akses
