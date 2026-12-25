# Aturan R8 untuk build release. Sengaja sedikit: OkHttp, Coil, Compose, dan AndroidX membawa aturan sendiri.
# Tambah aturan hanya kalau tes release menemukan masalah (lihat mapping.txt untuk membaca stack trace).

# v0.36.603: AGP 9 mewajibkan proguard-android-optimize.txt. Optimasi kode sengaja tetap
# dimatikan seperti sebelumnya; menghidupkannya keputusan terpisah sesudah tes release.
-dontoptimize

# v0.36.605: AGP 9.1 me-repackage kelas ke package kosong secara default. -dontoptimize
# tidak mematikannya. Perilaku package dipertahankan seperti 603; menghidupkan repackage
# keputusan terpisah sesudah tes release (stack trace + reflection berbasis package).
-dontrepackage

# Jembatan JS (WebFetchActivity$Bridge, WebGet$Bridge, objek anonim di HeadlessFetch, dan yang akan datang) dipanggil dari halaman
# web lewat nama metodenya (window.Android.xxx, window.dumulGet.xxx), jadi R8 tidak boleh menghapus atau mengganti nama metode
# yang diberi @JavascriptInterface.
# v0.36.176: satu aturan umum yang mengikuti anotasinya, bukan nama kelas. Dulu satu aturan per kelas: kelas yang pindah package
# atau ganti nama membuat aturannya diam-diam tidak cocok lagi (hanya build release yang rusak), dan objek anonim HeadlessFetch
# tidak pernah punya aturan. Yang dijaga hanya metode bertanda itu; kelasnya sendiri tetap boleh diacak (halaman merujuk nama
# objek jembatan di addJavascriptInterface, bukan nama kelas Kotlin-nya).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
