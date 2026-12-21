// Override transitive classpath plugin (AGP 8.13.2 masih menarik versi lama yang
// kena alert Dependabot, semuanya build-only, nol runtime APK). Mekanismenya
// buildscript configurations force di root: terbukti eksperimen lokal mengubah
// resolusi :classpath (buildEnvironment menunjukkan versi lama -> paksa).
// Hapus baris yang versinya sudah dikejar AGP/Kotlin berikutnya; jangan naikkan
// diam-diam tanpa ekspor Dependabot baru. Dicatat 2026-12-21, sisa sesudah 491:
// Netty 41, BouncyCastle 6, protobuf 2, commons-compress 2, Guava/jose4j/jdom2 1+1+1.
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
            force("com.google.protobuf:protobuf-java:4.37.0")
            force("com.google.protobuf:protobuf-java-util:3.25.5")
            force("com.google.protobuf:protobuf-kotlin:3.25.5")
            force("org.apache.commons:commons-compress:1.26.0")
            force("com.google.guava:guava:33.8.0-jre")
            force("org.bitbucket.b_c:jose4j:0.9.6")
            force("org.jdom:jdom2:2.0.6.1")
            force("org.apache.commons:commons-lang3:3.18.0")
        }
    }
}

plugins {
    id("com.android.application") version "8.13.2" apply false
    id("com.android.library") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
