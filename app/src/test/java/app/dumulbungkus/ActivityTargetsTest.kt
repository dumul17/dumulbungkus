package app.dumulbungkus

import app.dumulbungkus.core.ActivityTargets
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.377: [ActivityTargets] memegang nama kelas Activity sebagai string (supaya package tidak saling mengimpor demi Intent), jadi
 * kecocokannya dengan kelas asli dan AndroidManifest dikunci di sini dari teks sumber (tanpa memuat kelas Android). Kalau merah setelah
 * memindah/mengganti nama Activity: ubah konstanta di `core/ActivityTargets.kt`, kalau tidak, tombol/notifikasi crash saat runtime.
 */
class ActivityTargetsTest {
    private fun namaKelas(jalur: String, kelas: String): String {
        val teks = AkarSumber.berkas(jalur).readText()
        val paket = Regex("^package (\\S+)", RegexOption.MULTILINE).find(teks)
        assertTrue("$jalur: baris package tidak ada", paket != null)
        assertTrue("$jalur: kelas $kelas tidak ada", Regex("\\bclass $kelas\\b").containsMatchIn(teks))
        return paket!!.groupValues[1] + "." + kelas
    }

    private fun manifest(): String {
        val f = AkarSumber.akarSemua().map { File(it, "../../../AndroidManifest.xml") }.firstOrNull { it.isFile }
        return checkNotNull(f) { "AndroidManifest.xml :app tidak ketemu" }.readText()
    }

    @Test fun namaKelasCocokDenganSumber() {
        assertEquals(namaKelas("ui/ComposeHostActivity.kt", "ComposeHostActivity"), ActivityTargets.COMPOSE_HOST)
        assertEquals(namaKelas("browser/BrowserActivity.kt", "BrowserActivity"), ActivityTargets.BROWSER)
        assertEquals(namaKelas("ui/VaultActivity.kt", "VaultActivity"), ActivityTargets.VAULT)
    }

    @Test fun manifestMendeklarasikanKeduaTujuan() {
        val m = manifest()
        for (nama in listOf(ActivityTargets.COMPOSE_HOST, ActivityTargets.BROWSER, ActivityTargets.VAULT)) {
            val pendek = nama.removePrefix("app.dumulbungkus")
            assertTrue("$nama belum ada di manifest", "android:name=\"$pendek\"" in m)
        }
    }

    @Test fun kunciExtraTidakBerubah() {
        assertEquals(listOf("open_queue", "ask_cancel", "cancel_item"), listOf(ActivityTargets.EXTRA_OPEN_QUEUE, ActivityTargets.EXTRA_ASK_CANCEL, ActivityTargets.EXTRA_CANCEL_ITEM))
    }
}
