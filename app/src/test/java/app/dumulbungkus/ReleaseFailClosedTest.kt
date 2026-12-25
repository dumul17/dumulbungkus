package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.568: rilis fail-closed (suplemen H1 sweep v565). Tag v* tanpa keystore tidak boleh
 * menerbitkan APK bertanda kunci debug acak, dan izin tulis CI hanya di job release yang
 * tidak memegang secret keystore. Pagar ini membaca workflow + gradle apa adanya; kalau merah
 * karena workflow dirombak, pastikan tiga jaminan itu tetap ada sebelum mengubah pagarnya.
 */
class ReleaseFailClosedTest {
    private fun repo(): File {
        val naik = generateSequence(AkarSumber.akar().absoluteFile) { it.parentFile }.take(10).toList()
        return checkNotNull(naik.firstOrNull { File(it, ".github/workflows/build.yml").isFile }) {
            "build.yml tidak ketemu dari ${AkarSumber.akar()}"
        }
    }

    private fun workflow(): String = File(repo(), ".github/workflows/build.yml").readText()

    @Test fun tagTanpaKeystoreGagalSebelumBuild() {
        val wf = workflow()
        assertTrue("cek tag tanpa KEYSTORE_BASE64 hilang", "Tag rilis tanpa KEYSTORE_BASE64" in wf)
        assertTrue("sandi kosong tidak lagi menggagalkan", "KEYSTORE_PASSWORD kosong" in wf)
        assertTrue("REQUIRE_FIXED tidak dipasang di tag", "DUMULTERA_REQUIRE_FIXED=1" in wf)
        assertTrue("tag masih bisa build debug", "!startsWith(github.ref, 'refs/tags/v')" in wf)
    }

    @Test fun izinTulisHanyaJobReleaseTanpaSecret() {
        val wf = workflow()
        assertEquals("contents: write hanya boleh satu, di job release", 1, Regex("contents: write").findAll(wf).count())
        val build = wf.substringAfter("\n  build:").substringBefore("\n  release:")
        assertTrue("job build tidak lagi izin baca saja", "contents: read" in build)
        assertTrue("job build ikut berizin tulis", "contents: write" !in build)
        val release = wf.substringAfter("\n  release:")
        assertTrue("job release tidak menunggu build", "needs: build" in release)
        assertTrue("job release memegang secret keystore", "secrets.KEYSTORE" !in release)
    }

    @Test fun sidikJariRilisDiPinDiTagDanJobRelease() {
        // v0.36.577 (AB1): kunci valid tapi bukan kunci rilis tidak boleh terbit.
        val wf = workflow()
        assertTrue(
            "--pin harus dipakai langkah sidik jari build dan job release",
            Regex("--pin scripts/sidik-jari-rilis\\.txt").findAll(wf).count() >= 2,
        )
        val release = wf.substringAfter("\n  release:")
        assertTrue("job release tidak mengecek pin", "--pin scripts/sidik-jari-rilis.txt" in release)
        assertTrue("beda pin di push biasa tidak diperingatkan", "::warning::Sidik jari APK release" in wf)
        assertTrue("berkas pin hilang", File(repo(), "scripts/sidik-jari-rilis.txt").isFile)
        val skrip = File(repo(), "scripts/sidik-jari.sh").readText()
        assertTrue("pin belum diisi tidak lagi gagal", "belum diisi sidik jari rilis yang valid" in skrip)
        assertTrue("kunci debug tidak lagi ditolak pin", "APK bertanda kunci debug, pin rilis menolaknya" in skrip)
        assertTrue("sidik jari beda pin tidak lagi gagal", "tidak sama dengan pin rilis" in skrip)
    }

    /**
     * v0.36.596: pagar regresi pin Action (susulan 595). Setiap `uses:` di workflow wajib
     * menunjuk commit SHA 40 hex + komentar versi (`# v7.0.1`) supaya Dependabot tetap bisa
     * mengusulkan update. Fail-closed: baris `uses:` yang bentuknya tidak dikenali ikut
     * dianggap pelanggaran. Yang lolos hanya pin lengkap dan Action lokal `./...`; baris
     * komentar penuh dilewati. Murni dari teks supaya matriksnya bisa dites tanpa berkas.
     */
    private fun pelanggaranPin(teks: String): List<String> {
        val adaUses = Regex("""(?:^\s*(?:-\s*)?|[{,]\s*)["']?uses["']?\s*:""")
        val pin = Regex("""^\s*(?:-\s*)?uses:\s*(["']?)[^\s"'#@]+@[0-9a-fA-F]{40}\1\s+#\s*v\d+(?:\.\d+){0,2}\s*$""")
        val lokal = Regex("""^\s*(?:-\s*)?uses:\s*(["']?)\./[^\s"'#]*\1\s*(?:#.*)?$""")
        return teks.lineSequence()
            .filterNot { it.trimStart().startsWith("#") }
            .filter { adaUses.containsMatchIn(it) }
            .filterNot { pin.matches(it) || lokal.matches(it) }
            .map { it.trim() }
            .toList()
    }

    @Test fun semuaActionWorkflowDiPinShaDanVersi() {
        val folder = File(repo(), ".github/workflows")
        val berkas = folder.listFiles().orEmpty()
            .filter { it.isFile && (it.extension == "yml" || it.extension == "yaml") }
            .sortedBy { it.name }
        assertTrue("workflow tidak ketemu", berkas.isNotEmpty())
        var totalUses = 0
        for (f in berkas) {
            val teks = f.readText()
            totalUses += Regex("""(?m)^\s*(?:-\s*)?uses:""").findAll(teks).count()
            assertEquals(
                "Action belum di-pin SHA+komentar versi di ${f.name}",
                emptyList<String>(),
                pelanggaranPin(teks),
            )
        }
        assertTrue("tidak ada uses: yang terpindai, pagarnya kosong", totalUses > 0)
    }

    @Test fun pagarPinMenolakTagBranchDanShaTanpaVersi() {
        val sha = "3d3c42e5aac5ba805825da76410c181273ba90b1"
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@v7").size)
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@main").size)
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@3d3c42e # v7.0.1").size)
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@$sha").size)
        assertEquals(1, pelanggaranPin("      - uses: \"actions/checkout@v7\"").size)
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@v7 # stabil").size)
        assertEquals(1, pelanggaranPin("      - uses: actions/checkout@main # v7.0.1 sementara").size)
        assertEquals(1, pelanggaranPin("      - { uses: actions/checkout@v7 }").size)
        assertEquals(1, pelanggaranPin("      - uses : actions/checkout@v7").size)
        assertEquals(1, pelanggaranPin("      - uses: docker://alpine:3").size)
        assertEquals(0, pelanggaranPin("      - uses: actions/checkout@$sha # v7.0.1").size)
        assertEquals(0, pelanggaranPin("      # contoh: uses: actions/checkout@v7").size)
        assertEquals(0, pelanggaranPin("      - uses: ./.github/actions/lokal").size)
    }

    @Test fun toolchainGradleAgpKotlinTetapSepasang() {
        // v0.36.611: tangga Gradle terakhir: Gradle 9.8.1 + AGP 9.4.1 + JDK CI 25,
        // kompatibel penuh dengan Kotlin 2.5.0. Menaikkan salah satunya sendirian
        // harus memerahkan pagar ini supaya pasangan barunya dicek dulu, bukan diam-diam.
        val akar = repo()
        val wrapper = File(akar, "gradle/wrapper/gradle-wrapper.properties").readText()
        assertTrue("Gradle wrapper berubah dari 9.8.1", "gradle-9.8.1-bin.zip" in wrapper)
        assertTrue(
            "checksum distribusi Gradle 9.8.1 hilang/berubah",
            "distributionSha256Sum=dce76f55f8e251a3a1f130eb120f30b3d271de2b76c9b0729d316b5a1b6dc01f" in wrapper,
        )
        val root = File(akar, "build.gradle.kts").readText()
        assertEquals(
            "AGP application+library harus sama-sama 9.4.1",
            2,
            Regex("""version "9\.4\.1"""").findAll(root).count(),
        )
        assertTrue(
            "plugin Compose 2.5.0 penyejajar versi KGP hilang",
            """id("org.jetbrains.kotlin.plugin.compose") version "2.5.0""" in root,
        )
        // AGP 9 built-in Kotlin: plugin Kotlin Android lama tidak boleh balik,
        // di root maupun modul mana pun.
        for (modul in listOf(".", "app", "core", "script", "storage", "media")) {
            val berkas = File(akar, "$modul/build.gradle.kts").readText()
            assertTrue(
                "org.jetbrains.kotlin.android balik di $modul",
                """id("org.jetbrains.kotlin.android")""" !in berkas,
            )
        }
        // JDK CI 25 di kedua workflow (bertahap 17 ke 21 ke 25; bytecode tetap 17).
        for (nama in listOf("build.yml", "dependency-submission.yml")) {
            val wf = File(akar, ".github/workflows/$nama").readText()
            assertTrue("JDK CI bukan 25 di $nama", "java-version: 25" in wf)
        }
        // AGP 9 menghapus proguard-android.txt; optimasi tetap mati sadar.
        val app = File(akar, "app/build.gradle.kts").readText()
        assertTrue("file R8 bukan -optimize", "proguard-android-optimize.txt" in app)
        assertTrue(
            "file R8 lama balik",
            """getDefaultProguardFile("proguard-android.txt")""" !in app,
        )
        val aturan = File(akar, "app/proguard-rules.pro").readText()
        assertTrue("-dontoptimize hilang, optimasi R8 nyala diam-diam", "\n-dontoptimize" in aturan)
        // AGP 9.1: repackage ke package kosong default; -dontoptimize tidak mematikannya.
        assertTrue("-dontrepackage hilang, R8 me-repackage diam-diam", "\n-dontrepackage" in aturan)
        assertTrue("-repackageclasses balik, lawan -dontrepackage", "-repackageclasses" !in aturan)
        // v0.36.607: force Dependabot classpath tidak boleh turun diam-diam.
        // bcprov 1.86 di atas patched 1.85, commons-lang3 3.22.0 dari PR #21,
        // httpclient 4.5.14 (patched minimum alert 4.5.13; jangan turunkan bawaan AGP).
        // Dua blok force terpisah: salinan di satu blok tidak boleh menutupi
        // hilangnya force yang sama di blok lain (celah pagar 607).
        val buildscript = root.substringBefore("\nplugins {")
        for (paksa in listOf(
            "org.bouncycastle:bcprov-jdk18on:1.86",
            "org.bouncycastle:bcpkix-jdk18on:1.86",
            "org.bouncycastle:bcutil-jdk18on:1.86",
            "org.apache.commons:commons-lang3:3.22.0",
            "org.apache.httpcomponents:httpclient:4.5.14",
        )) {
            assertTrue("force $paksa di buildscript hilang/turun", "force(\"$paksa\")" in buildscript)
        }
        // buildscript tidak menjangkau androidLintTool: ketujuh force lint dijaga.
        val lintTool = root.substringAfter("it.name == \"androidLintTool\"", "")
        for (paksa in listOf(
            "org.bouncycastle:bcprov-jdk18on:1.86",
            "org.bouncycastle:bcpkix-jdk18on:1.86",
            "org.bouncycastle:bcutil-jdk18on:1.86",
            "org.apache.httpcomponents:httpclient:4.5.14",
            "org.apache.commons:commons-lang3:3.22.0",
            "org.bitbucket.b_c:jose4j:0.9.6",
            "org.jdom:jdom2:2.0.6.1",
        )) {
            assertTrue("force $paksa di androidLintTool hilang", "force(\"$paksa\")" in lintTool)
        }
    }

    @Test fun gradleMenolakRilisTanpaKunciTetap() {
        val gradle = File(repo(), "app/build.gradle.kts").readText()
        assertTrue("cek REQUIRE_FIXED hilang dari gradle", "DUMULTERA_REQUIRE_FIXED" in gradle)
        assertTrue("penolakan kunci kosong hilang", "menolak build rilis tanpa kunci tetap" in gradle)
        assertTrue("penolakan sandi kosong hilang", "menolak build rilis tanpa sandi keystore" in gradle)
    }
}
