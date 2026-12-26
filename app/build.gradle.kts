plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.dumulbungkus"
    compileSdk = 35 // targetSdk sengaja tetap 34 sampai Fase 4 (target 35 memaksa edge-to-edge di Android 15)

    defaultConfig {
        applicationId = "app.dumulbungkus"
        minSdk = 24
        targetSdk = 34
        // hanya bahasa app (Indonesia + Inggris): membuang ribuan string terjemahan milik library
        resourceConfigurations += listOf("id", "en")
        versionCode = 846
        versionName = "0.36.635"
        // AppAuth: skema balasan login Google (harus sama dengan redirect URI klien OAuth: app.dumulbungkus:/oauth2redirect)
        manifestPlaceholders["appAuthRedirectScheme"] = "app.dumulbungkus"
    }

    // Kunci tanda tangan tetap (supaya update tidak perlu uninstall, login tidak hilang).
    // Kuncinya RAHASIA: tidak ada di repo, diambil dari GitHub Secrets lewat variabel lingkungan yang diisi workflow.
    // Tanpa variabel itu (mis. fork atau build lokal) build tetap jalan dengan kunci debug bawaan Android.
    // Nama variabel (DUMULTERA_*) dan alias "dumultera" adalah label internal keystore, BUKAN nama app: sengaja tidak
    // ikut diganti saat rename ke DumulBungkus (alias harus sama dengan isi keystore; salah satu beda = tanda tangan beda).
    val keystorePath: String? = System.getenv("DUMULTERA_KEYSTORE")
    // v0.36.568: rilis fail-closed. Workflow memasang DUMULTERA_REQUIRE_FIXED=1 hanya di tag v*;
    // kalau terpasang, kunci tetap wajib ada dan lengkap, tidak ada fallback kunci debug.
    if (System.getenv("DUMULTERA_REQUIRE_FIXED") == "1") {
        check(!keystorePath.isNullOrEmpty()) { "DUMULTERA_REQUIRE_FIXED=1 tapi DUMULTERA_KEYSTORE kosong: menolak build rilis tanpa kunci tetap" }
        check(file(keystorePath).isFile) { "DUMULTERA_REQUIRE_FIXED=1 tapi berkas keystore tidak ada: $keystorePath" }
        check(!System.getenv("DUMULTERA_PASS").isNullOrEmpty()) { "DUMULTERA_REQUIRE_FIXED=1 tapi DUMULTERA_PASS kosong: menolak build rilis tanpa sandi keystore" }
    }
    signingConfigs {
        if (!keystorePath.isNullOrEmpty()) {
            create("fixed") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("DUMULTERA_PASS")
                keyAlias = "dumultera"
                keyPassword = System.getenv("DUMULTERA_PASS")
            }
        }
    }
    testOptions {
        // kelas android.* (Log, Uri, JSONObject) di tes JVM mengembalikan nilai bawaan, bukan melempar
        unitTests.isReturnDefaultValues = true
    }

    buildTypes {
        getByName("debug") {
            // v0.36.616: debug debuggable tidak pernah bertanda kunci rilis, walau
            // keystore tersedia di CI. Artifact debug publik tidak boleh bisa
            // menimpa instalasi rilis lalu membuka data lewat run-as.
        }
        // release: R8 (kecilkan + obfuscate) dan buang resource yang tidak terpakai. AGP 9 mewajibkan
        // proguard-android-optimize.txt; pass optimasi kode tetap dimatikan -dontoptimize di
        // proguard-rules.pro supaya perilaku/build tidak berubah diam-diam.
        // Debug sengaja tidak memakai kunci ini (v0.36.616), jadi debug tidak bisa menimpa rilis.
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("fixed") ?: signingConfigs.getByName("debug")
        }
    }

    // lint tidak ikut assembleRelease (lintVitalRelease otomatis menambah waktu build di Actions); lint tetap bisa dijalankan manual
    lint {
        checkReleaseBuilds = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Compose (UI baru, berdampingan dengan UI lama). Kompilernya lewat plugin org.jetbrains.kotlin.plugin.compose
    // (versi sama dengan Kotlin), jadi tidak ada lagi composeOptions. Strong skipping menyala bawaan.
    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // v0.36.376 (multi-module, batch 7): package core (tipe + util murni, 25 berkas) pindah ke modul :core. OkHttp/coroutines di bawah
    // sengaja tetap: app memakainya langsung di mana-mana.
    implementation(project(":core"))
    // v0.36.379 (multi-module, script): package script (3 berkas) pindah ke modul :script.
    implementation(project(":script"))
    // v0.36.382 (multi-module, storage): package storage (7 berkas) pindah ke modul :storage.
    implementation(project(":storage"))
    // v0.36.383 (multi-module, media): package media (13 berkas) pindah ke modul :media.
    implementation(project(":media"))
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.0")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil:2.7.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.webkit:webkit:1.12.1")
    // v0.36.11: tarik-ke-bawah untuk muat ulang halaman di browser
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    // v0.36.29: menu browser 2 baris yang bisa digeser (sudah ikut lewat Material, dipasang eksplisit supaya jelas)
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    // login Google untuk Drive privat: OAuth 2.0 + PKCE lewat browser, tanpa Play services (HP tanpa GApps)
    implementation("net.openid:appauth:0.11.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    // tes unit JVM murni (tanpa emulator): gradle testDebugUnitTest
    testImplementation("junit:junit:4.13.2")
}
