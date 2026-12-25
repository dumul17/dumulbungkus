// Override transitive classpath plugin (dulu AGP 8.13.2 menarik versi lama yang
// kena alert Dependabot, semuanya build-only, nol runtime APK). Mekanismenya
// buildscript configurations force di root: terbukti eksperimen lokal mengubah
// resolusi :classpath (buildEnvironment menunjukkan versi lama -> paksa).
// Hapus baris yang versinya sudah dikejar AGP/Kotlin berikutnya; jangan naikkan
// diam-diam tanpa ekspor Dependabot baru. Dicatat 2026-12-21, sisa sesudah 491:
// Netty 41, BouncyCastle 6, protobuf 2, commons-compress 2, Guava/jose4j/jdom2 1+1+1.
// v0.36.603: force dipertahankan apa adanya saat naik AGP 9.0.1; ekspor Dependabot
// baru yang menentukan baris mana yang versinya sudah dikejar AGP.
buildscript {
    configurations.configureEach {
        resolutionStrategy {
            // Netty disamakan semua modul yang ada di classpath AGP supaya tidak skew.
            // 4.1.142.Final (bukan minimum alert 4.1.137): rilis keamanan 2026-12-07, 15 advisory sesudah 137.
            force("io.netty:netty-buffer:4.1.142.Final")
            force("io.netty:netty-codec:4.1.142.Final")
            force("io.netty:netty-codec-http:4.1.142.Final")
            force("io.netty:netty-codec-http2:4.1.142.Final")
            force("io.netty:netty-codec-socks:4.1.142.Final")
            force("io.netty:netty-common:4.1.142.Final")
            force("io.netty:netty-handler:4.1.142.Final")
            force("io.netty:netty-handler-proxy:4.1.142.Final")
            force("io.netty:netty-resolver:4.1.142.Final")
            force("io.netty:netty-transport:4.1.142.Final")
            force("io.netty:netty-transport-native-unix-common:4.1.142.Final")
            // BouncyCastle: verifikasi tanda tangan di build, jangan dismiss.
            force("org.bouncycastle:bcprov-jdk18on:1.86")
            force("org.bouncycastle:bcpkix-jdk18on:1.86")
            force("org.bouncycastle:bcutil-jdk18on:1.86")
            force("com.google.protobuf:protobuf-java:3.25.5")
            force("com.google.protobuf:protobuf-java-util:3.25.5")
            force("com.google.protobuf:protobuf-kotlin:3.25.5")
            force("org.apache.commons:commons-compress:1.26.0")
            force("com.google.guava:guava:33.8.0-jre")
            force("org.bitbucket.b_c:jose4j:0.9.6")
            force("org.jdom:jdom2:2.0.6.1")
            force("org.apache.commons:commons-lang3:3.22.0")
            // v0.36.607: AGP sendiri bisa sudah membawa 4.5.14; jangan turunkan ke 4.5.13.
            force("org.apache.httpcomponents:httpclient:4.5.14")
        }
    }
}

plugins {
    // v0.36.608: tangga keempat: AGP 9.3.3 + Gradle 9.5.0 (minimum resmi AGP 9.3),
    // JDK CI 25. Kotlin 2.5.0 kompatibel penuh (Gradle 8.14-9.8.1, AGP 8.8.2-9.4.1).
    id("com.android.application") version "9.3.3" apply false
    id("com.android.library") version "9.3.3" apply false
    // AGP 9 built-in Kotlin: org.jetbrains.kotlin.android tidak dipakai lagi.
    // Versi Kotlin Gradle Plugin diselaraskan dari plugin Compose 2.5.0 ini.
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}

// v0.36.607: force di buildscript TIDAK menjangkau androidLintTool (classpath Android Lint, konfigurasi
// milik tiap modul Android). Dependency submission ikut melaporkannya, jadi alert httpclient 4.5.6
// (sdklib -> httpmime) dan BouncyCastle lama harus dipaksa di sana juga. Build-only, nol runtime APK.
subprojects {
    configurations.matching { it.name == "androidLintTool" }.configureEach {
        resolutionStrategy {
            force("org.bouncycastle:bcprov-jdk18on:1.86")
            force("org.bouncycastle:bcpkix-jdk18on:1.86")
            force("org.bouncycastle:bcutil-jdk18on:1.86")
            force("org.apache.httpcomponents:httpclient:4.5.14")
            force("org.apache.commons:commons-lang3:3.22.0")
            force("org.bitbucket.b_c:jose4j:0.9.6")
            force("org.jdom:jdom2:2.0.6.1")
        }
    }
}
