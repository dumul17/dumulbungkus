# Checklist manual browser mini (pagar naik kelas)

Unit test JVM tidak membuktikan perilaku skrip di halaman. Daftar ini yang menjaganya. Dipakai selama refactor Fase 1 sampai 5
(lihat rencana naik kelas).

## Cara pakai

1. **Baseline dulu**: jalankan seluruh daftar sekali di build yang belum disentuh patch berikutnya dan isi kolom *Baseline*.
   Isi dengan satu dari: `lolos`, `sudah bermasalah` (rusak sebelum refactor, tulis gejalanya), `tidak bisa diuji` (tulis alasannya).
2. Sesudah tiap patch yang menyentuh skrip JS, jembatan, unduhan, atau penyimpanan: jalankan butir yang relevan dan isi kolom
   *Setelah*. Bandingkan dengan baseline: `lolos` lalu gagal = regresi; `sudah bermasalah` lalu tetap = bukan salah patch.
3. Patch yang menyentuh jembatan JS (`@JavascriptInterface`) atau aturan R8: uji dengan APK **release**, bukan debug (bagian bawah).
4. Catat versi di judul tiap putaran (mis. `v0.36.175`).

## Browser

| Butir | Baseline | Setelah | Catatan |
|---|---|---|---|
| m.youtube.com: tidak layar hitam | | | |
| m.youtube.com: audio langsung bunyi tanpa "Tap to unmute" | | | |
| m.youtube.com: iklan mengikuti setelan adblock | | | |
| Facebook: buka link ke tab baru, balik ke tab Facebook, tidak putih kosong | | | |
| Pornhub dengan iklan diizinkan: video jalan (preroll lalu `master.m3u8`) | | | |
| "Tandai iklan" masih bekerja | | | |
| Blokir dari Log jaringan masih bekerja | | | |
| Bar bawah custom dan pindah tab tidak merebut fokus kolom URL | | | |
| Terjemahan halaman | | | |
| Mode malam (nyala, mati, ganti tab) | | | |
| Pinch zoom | | | |
| Tab penyamaran | | | |
| Setelan privasi: ubah opt-out dan derau sidik jari, buka halaman baru, perilaku mengikuti setelan | | | |
| Unduh dari Temuan media dari halaman browser | | | |
| Widget cari: sesudah `upd`, ketukan membuka kotak cari (tanpa hapus-pasang) | | | |

## Unduhan (Fase 2 dan 3)

| Butir | Baseline | Setelah | Catatan |
|---|---|---|---|
| Satu unduhan link kecil: Cek, antre, jalan, selesai | | | |
| Zip di disk utuh dan terbuka (`unzip -t`) | | | |
| Dua item antre berurutan: yang kedua menunggu giliran | | | |
| File besar: Jeda, Lanjutkan, dan Batal (Terus mengunduh, Hapus progres) | | | |

## Jembatan JS di APK release (aturan 6)

Satu pemanggilan tiap jembatan yang tersentuh patch. Lihat juga `seeds.txt` dan `mapping.txt` dari artifact `dumulbungkus-mapping`.

| Jembatan | Cara memicu | Baseline | Setelah |
|---|---|---|---|
| `Android.onResult` (HeadlessFetch) | Cek link TeraBox, daftar file muncul | | |
| `Android` (WebFetchActivity) | Jendela login/ambil tautan, hasil masuk | | |
| `dumulGet` (WebGet) | Permintaan yang dijawab 403 lalu jatuh ke WebView tersembunyi (mis. thumbnail Temuan media) | | |
