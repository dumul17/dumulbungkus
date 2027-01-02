// v0.36.376 (multi-module, batch 7): modul :core = package app.dumulbungkus.core (tipe dan util murni, tidak mengimpor package app lain).
// Sengaja Android library, bukan Kotlin JVM murni: DashMark memakai org.json yang di app datang dari android.jar (modul JVM butuh dependensi
// baru yang bisa bentrok dengan org.json bawaan Android), dan `gradle testDebugUnitTest` di workflow tetap satu perintah untuk semua modul
// (task `test` modul JVM tidak akan terpanggil CI). Tanpa AndroidManifest.xml dan tanpa resource.
plugins {
    id("com.android.library")
}

android {
    namespace = "app.dumulbungkus.core"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    testOptions {
        // sama dengan :app; v0.36.387: test subjek core (4 berkas, 25 test; satu test Pixeldrain yang butuh PixeldrainExtractor tinggal di :app) sekarang tinggal di sini
        unitTests.isReturnDefaultValues = true
    }

    // sama dengan :app: lint tidak ikut assembleRelease
    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // `api`, bukan `implementation`: tipe OkHttp/coroutines muncul di tanda tangan publik core (ExtractScope.withCall(Call), bind(Job?)),
    // jadi konsumen core wajib melihatnya di compile classpath.
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    // v0.36.387: test core pindah ke modul ini (junit saja).
    testImplementation("junit:junit:4.13.2")
}
