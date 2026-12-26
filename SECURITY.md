# Keamanan

## Melaporkan celah

Kalau kamu menemukan celah keamanan (misalnya cookie atau token login yang bisa bocor, atau cadangan terenkripsi yang bisa dibuka tanpa kata sandi), **jangan membukanya sebagai issue publik**.

- Pakai **Report a vulnerability** di tab **Security** repo ini (laporan privat), atau
- Hubungi lewat Telegram [@dumul17](https://t.me/dumul17) dan minta saluran privat

Sertakan versi app, langkah untuk mengulangnya, dan dampak yang kamu lihat. Laporan ditanggapi sebisa mungkin; ini proyek yang dikerjakan satu orang, jadi mohon sabar.

## Versi yang didukung

Hanya rilis terbaru yang mendapat perbaikan.

## Gambaran singkat

- Cookie TeraBox dan cookie login Google browser mini disimpan di penyimpanan privat app dan tidak ikut backup sistem Android (`allowBackup=false`)
- Cadangan buatan pengguna mengenkripsi login dengan AES-256-GCM, kunci dari kata sandi lewat PBKDF2
- Tidak ada server milik pengembang, analitik, atau pelacak. Lihat [PRIVACY.md](PRIVACY.md)
