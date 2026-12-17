package app.dumulbungkus.download

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.311: bedah DownloadFlow batch 2. Batal unduhan, urusan antrean, dan penjaga duplikat tinggal di [QueueControl];
 * [DownloadFlow] cuma penerus pintu publiknya. Pagar sumber (gaya [OldZipCleanupTest]).
 */
class QueueControlBoundaryTest {
    private fun code(name: String): List<String> {
        val d = listOf("src/main/java/app/dumulbungkus/download", "app/src/main/java/app/dumulbungkus/download").map { File(it) }.firstOrNull { it.isDirectory }
        return File(checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }, name).readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }
    }

    private val moved = listOf("askCancel", "cancelActive", "removeQueued", "clearQueued", "dropQueued", "inQueue", "inFlight", "flightOf", "isZipDuplicate", "zipDuplicateOf", "toastZipDuplicate", "sweepEmptyZips")

    @Test fun alurTidakMemegangBadanAntreanLagi() {
        val flow = code("DownloadFlow.kt")
        val bad = flow.filter { l -> moved.any { Regex("\\bfun $it\\(").containsMatchIn(l) && "queue." !in l } }
        assertEquals(emptyList<String>(), bad)
        assertEquals(emptyList<String>(), flow.filter { "QueueDedup." in it || "DownloadHub.removeQueued" in it || "DownloadHub.clearQueue" in it || "ACTION_CANCEL" in it })
        assertEquals(emptyList<String>(), flow.filter { "private var swept" in it })
    }

    @Test fun pintuPublikAlurTetapAda() {
        val flow = code("DownloadFlow.kt")
        for (n in listOf("askCancel", "cancelActive", "removeQueued", "clearQueued", "isZipDuplicate", "sweepEmptyZips")) {
            assertTrue("pintu $n hilang", flow.any { Regex("^\\s*fun $n\\(").containsMatchIn(it) && "queue.$n(" in it })
        }
    }

    @Test fun badanAntreanAdaDiQueueControl() {
        val q = code("QueueControl.kt")
        for (n in moved) assertTrue("$n hilang dari QueueControl", q.any { Regex("\\bfun $n\\(").containsMatchIn(it) })
        assertTrue(q.any { "private var swept" in it })
        assertTrue(q.any { "QueueDedup.inQueue(" in it })
        assertTrue(q.any { "QueueDedup.zipDuplicateOf(" in it })
    }
}
