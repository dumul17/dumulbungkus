// v0.36.379 (multi-module, script): modul :script = package app.dumulbungkus.script (registry skrip JS + jembatan WebMessageListener).
// Daun di bawah browser/adblock: tidak mengimpor package app lain sama sekali (bahkan :core), jadi satu-satunya dependensi modul ini
// adalah androidx.webkit. Android library (bukan JVM murni) karena memakai android.webkit.WebView. Tanpa AndroidManifest.xml dan resource.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dumulbungkus.script"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    testOptions {
        // sama dengan :app dan :core; v0.36.388: ScriptMatchesTest (6 test) sekarang tinggal di sini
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
    // `api`, bukan `implementation`: WebViewCompat.WebMessageListener muncul di tanda tangan publik ScriptRegistry.installBridge,
    // jadi konsumen (:app) wajib melihatnya di compile classpath. Versi sama dengan :app.
    api("androidx.webkit:webkit:1.12.1")

    // v0.36.388: test script pindah ke modul ini (junit saja).
    testImplementation("junit:junit:4.13.2")
}
