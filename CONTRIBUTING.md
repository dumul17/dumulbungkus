# Berkontribusi ke Bungkus

Terima kasih sudah mau membantu. Kamu tidak harus bisa coding: laporan bug yang jelas dan hasil uji di HP yang berbeda juga sangat berguna.

## Tanpa coding

- **Laporkan bug** lewat [Issues](https://github.com/dumul17/dumulbungkus/issues/new/choose). Sebutkan versi app (Lainnya → Tentang), tipe HP dan versi Android, sumber link (TeraBox, Drive, link langsung, HLS), langkah yang kamu lakukan, dan pesan error beserta detail teknis di bawahnya
- **Usul fitur** lewat Issues juga. Ceritakan masalah yang mau diselesaikan, bukan hanya solusinya
- **Uji versi beta**: nyalakan saklar beta di Lainnya → Pembaruan, lalu kabari kalau ada yang rusak
- **Perbaiki dokumentasi**: salah ketik, langkah yang membingungkan, atau terjemahan

**Penting:** jangan pernah menempel link share pribadi, cookie, token, atau kata sandi di issue. Sensor dulu bagian yang sensitif.

## Dengan kode

1. Fork repo ini, buat cabang baru dari `main`
2. Ubah, lalu pastikan bisa dibangun: `./gradlew assembleDebug` (butuh JDK 17 dan Android SDK; lihat [docs/PENGEMBANGAN.md](docs/PENGEMBANGAN.md)). Build di fork juga jalan lewat GitHub Actions, hanya saja ditandatangani kunci debug acak
3. Buka Pull Request kecil yang fokus pada satu hal, dan jelaskan apa yang berubah serta kenapa. Sertakan cara kamu mengetesnya

Pedoman singkat:

- Kotlin dan Jetpack Compose; teks yang tampil ke pengguna ada di `strings.xml` (bahasa Indonesia), jangan ditulis langsung di kode
- Komentar kode memakai bahasa Indonesia seperti kode yang sudah ada
- Ikon diambil dari repo resmi [google/material-design-icons](https://github.com/google/material-design-icons), bukan digambar ulang dari ingatan
- Jaga app tetap ringan: ukuran APK kecil dan hemat RAM (target HP berRAM 2 GB). Dependensi baru perlu alasan yang jelas
- Jangan commit keystore, kata sandi, atau rahasia apa pun. `.gitignore` sudah menyaring `*.jks` dan `*.keystore`
- Tidak perlu menaikkan `versionName` di PR; versi diatur saat rilis

Dengan mengirim kontribusi, kamu setuju kodenya dilisensikan di bawah [GPL-3.0](LICENSE) seperti proyek ini.

## Pertanyaan

Tanya cepat bisa lewat Telegram [@dumul17](https://t.me/dumul17).
