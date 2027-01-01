package app.dumulbungkus.ui

import android.provider.DocumentsContract
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** v0.36.809 (M13): pencarian rekursif membaca tiap folder sekali walau pohonnya bersiklus. */
class BerkasWalkTest {
    private fun dir(id: String) = Entry(id, id, DocumentsContract.Document.MIME_TYPE_DIR, -1L, 0L, 0)
    private fun file(id: String) = Entry(id, id, "video/mp4", 1L, 0L, 0)

    private fun telusur(pohon: Map<String, List<Entry>>, q: String): Triple<List<String>, List<String>, Boolean> {
        val dibaca = ArrayList<String>()
        var hits = emptyList<Entry>()
        val capped = runBlocking {
            walkTree("root", q, { dibaca.add(it); pohon[it].orEmpty() }) { hits = it }
        }
        return Triple(dibaca, hits.map { it.docId }, capped)
    }

    @Test fun siklusBerhentiTanpaHasilDobel() {
        val (dibaca, hits, capped) = telusur(
            mapOf(
                "root" to listOf(dir("a")),
                "a" to listOf(dir("root"), dir("a"), file("x.mp4")),
            ),
            "",
        )
        assertEquals(listOf("root", "a"), dibaca)
        assertEquals(listOf("x.mp4"), hits)
        assertFalse(capped)
    }

    @Test fun folderDiDuaIndukMunculSekali() {
        val (dibaca, hits, _) = telusur(
            mapOf(
                "root" to listOf(dir("seri-a"), dir("seri-b")),
                "seri-a" to listOf(dir("seri-c")),
                "seri-b" to listOf(dir("seri-c")),
            ),
            "seri",
        )
        assertEquals(listOf("root", "seri-a", "seri-b", "seri-c"), dibaca)
        assertEquals(listOf("seri-a", "seri-b", "seri-c"), hits)
    }
}
