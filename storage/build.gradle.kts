// v0.36.382 (multi-module, storage): modul :storage = package app.dumulbungkus.storage (pemilik berkas prefs, riwayat, sesi, header titipan, Updater).
// Satu lapis di atas :core: hanya mengimpor package core (Sources, LinkFinder, ShareInfo, BODY_PARSE_MAX, textCapped), tidak ke package app lain.
// Android library (bukan JVM murni) karena memakai Context/SharedPreferences/org.json. Tanpa AndroidManifest.xml dan resource:
// authority FileProvider (`<paket>.updates`) dan update_paths.xml tetap milik :app, Updater hanya memanggil FileProvider.getUriForFile.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dumulbungkus.storage"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    testOptions {
        // sama dengan :app dan :core, disiapkan untuk saat test storage pindah ke sini
        unitTests.isReturnDefaultValues = true
    }

    // sama dengan :app dan :core: lint tidak ikut assembleRelease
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
    // v0.36.384: `api`, bukan `implementation`: tipe core muncul di tanda tangan publik storage (History.add(ShareInfo)),
    // jadi konsumen :storage wajib melihat :core di compile classpath. OkHttp + coroutines ikut lewat `api` milik :core.
    api(project(":core"))
    // FileProvider (Updater.install). Versi sama dengan yang sudah ditarik appcompat/activity di :app.
    implementation("androidx.core:core:1.20.0")
}
