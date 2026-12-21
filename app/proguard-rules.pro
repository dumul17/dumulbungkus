# Aturan R8 untuk build release. Sengaja sedikit: OkHttp, Coil, Compose, dan AndroidX membawa aturan sendiri.
# Tambah aturan hanya kalau tes release menemukan masalah (lihat mapping.txt untuk membaca stack trace).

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

# Branch youtube-newpipe: aturan minimisasi resmi NewPipeExtractor (Rhino dipakai buat
# menguraikan JavaScript player YouTube; kelasnya dirujuk lewat refleksi/nama).
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }
-dontwarn org.mozilla.javascript.JavaToJSONConverters
# Kelas JVM yang dirujuk Rhino/jsoup tapi tidak ada di Android dan jalurnya tidak
# dipakai extractor di Android (scripting engine, invokedynamic, re2j opsional).
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn com.google.re2j.**
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite {
    <fields>;
}
