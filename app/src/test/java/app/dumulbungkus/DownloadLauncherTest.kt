package app.dumulbungkus

import app.dumulbungkus.download.DownloadLauncher
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.185 (Fase 2b): [DownloadLauncher], satu pintu masuk antrean unduhan. */
class DownloadLauncherTest {
    @Test fun busyLaneQueuesWithWaitingCount() {
        val o = DownloadLauncher.outcomeOf(laneBusy = true, waiting = 3)
        assertTrue(o is DownloadLauncher.Outcome.Queued)
        assertEquals(3, (o as DownloadLauncher.Outcome.Queued).waiting)
    }

    @Test fun freeLaneStartsRightAway() {
        assertTrue(DownloadLauncher.outcomeOf(laneBusy = false, waiting = 0) is DownloadLauncher.Outcome.Started)
    }

    private fun srcDir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    /** Jumlah panggilan [call] per berkas di `src/main` (baris komentar tidak dihitung), sama seperti RegistryRatchetTest. */
    private fun counts(call: String): Map<String, Int> {
        val re = Regex(Regex.escape(call) + "\\s*\\(")
        val out = sortedMapOf<String, Int>()
        srcDir().walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
            var n = 0
            f.forEachLine { line ->
                val t = line.trim()
                if (!(t.startsWith("*") || t.startsWith("//") || t.startsWith("/*"))) n += re.findAll(line).count()
            }
            if (n > 0) out[f.name] = n
        }
        return out
    }

    /** Masuk antrean hanya lewat [DownloadLauncher]: kalau merah, pakai `DownloadLauncher.submit`, jangan enqueue sendiri. */
    @Test fun enqueueHanyaDiLauncher() {
        assertEquals(mapOf("DownloadLauncher.kt" to 1), counts("DownloadHub.enqueue"))
    }

    /** Menyalakan DownloadService untuk unduhan baru juga hanya dari [DownloadLauncher]. */
    @Test fun startServiceUnduhanHanyaDiLauncher() {
        assertEquals(mapOf("DownloadLauncher.kt" to 1), counts("ContextCompat.startForegroundService"))
    }

    /** Pesanan unduhan dirakit hanya di [DownloadLauncher] dan alur Beranda ([DownloadFlow]); browser cuma mengirim [DownloadLauncher.FolderRequest]. */
    @Test fun pendingDownloadTidakDibuatBrowser() {
        assertEquals(
            mapOf("DownloadFlow.kt" to 1, "DownloadHub.kt" to 1, "DownloadLauncher.kt" to 1),
            counts("PendingDownload"),
        )
    }
}
