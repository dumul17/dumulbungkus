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

    @Test fun gradleMenolakRilisTanpaKunciTetap() {
        val gradle = File(repo(), "app/build.gradle.kts").readText()
        assertTrue("cek REQUIRE_FIXED hilang dari gradle", "DUMULTERA_REQUIRE_FIXED" in gradle)
        assertTrue("penolakan kunci kosong hilang", "menolak build rilis tanpa kunci tetap" in gradle)
        assertTrue("penolakan sandi kosong hilang", "menolak build rilis tanpa sandi keystore" in gradle)
    }
}
