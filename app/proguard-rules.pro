# Aturan R8 untuk build release. Sengaja sedikit: OkHttp, Coil, Compose, dan AndroidX membawa aturan sendiri.
# Tambah aturan hanya kalau tes release menemukan masalah (lihat mapping.txt untuk membaca stack trace).

# Jembatan JS di WebFetchActivity dipanggil dari halaman web lewat nama metodenya (window.Android.xxx),
# jadi R8 tidak boleh menghapus atau mengganti nama metode yang diberi @JavascriptInterface.
-keepclassmembers class app.dumulbungkus.WebFetchActivity$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
