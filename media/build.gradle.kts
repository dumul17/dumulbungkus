// v0.36.383 (multi-module, media): modul :media = package app.dumulbungkus.media (parser HLS/DASH, TS->MP4, ekstrak audio, PlayProxy, ExternalPlay).
// Satu lapis di atas :core: hanya mengimpor package core (DownloadSource, RemoteFile, ExtractScope, HlsPlaylist, HeadProbe, RedirectGuard,
// formatSize, textCapped, BODY_PARSE_MAX), tidak ke package app lain. Android library (bukan JVM murni) karena memakai MediaMuxer/MediaExtractor/
// MediaCodec, Context, Uri, dan org.json dari android.jar. Tanpa AndroidManifest.xml dan resource.
plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.dumulbungkus.media"
    compileSdk = 35

    defaultConfig {
        minSdk = 24
    }

    testOptions {
        // sama dengan :app dan :core; v0.36.385: test subjek media (10 berkas, 111 test) sekarang tinggal di sini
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
    // v0.36.384: `api`, bukan `implementation`: tipe core muncul di tanda tangan publik media (ExternalPlay.resolveAll/launch
    // dan PlayProxy.start/startHls memakai DownloadSource/HeadProbe/HlsPlaylist/ExtractScope, FileKind memakai RemoteFile),
    // jadi konsumen :media wajib melihat :core di compile classpath. OkHttp + coroutines ikut lewat `api` milik :core.
    api(project(":core"))

    // v0.36.385: test media pindah ke modul ini (junit saja; modul library belum punya).
    testImplementation("junit:junit:4.13.2")
}
