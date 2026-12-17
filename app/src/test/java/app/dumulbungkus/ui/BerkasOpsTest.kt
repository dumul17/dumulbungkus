package app.dumulbungkus.ui

import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.323: karakterisasi bagian murni operasi Berkas (bedah BerkasScreen batch 3). Yang butuh SAF/Intent tidak ikut. */
class BerkasOpsTest {
    private val dir = DocumentsContract.Document.MIME_TYPE_DIR

    private fun f(name: String, parentPath: String = "") =
        Entry("id-$parentPath/$name", name, "application/octet-stream", 1L, 0L, 0).also { it.parentPath = parentPath }

    private fun d(name: String, parentPath: String = "") =
        Entry("id-$parentPath/$name", name, dir, -1L, 0L, 0).also { it.parentPath = parentPath }

    @Test fun underMengenaiIsiFolderDiTingkatMana() {
        val film = d("Film")
        assertTrue(under(f("a.mp4", "Film"), film))
        assertTrue(under(f("b.mp4", "Film / Season 1"), film))
        assertFalse(under(f("c.mp4", ""), film))
    }

    @Test fun underTidakTertipuAwalanNamaMirip() {
        val film = d("Film")
        assertFalse(under(f("a.mp4", "Film Lama"), film))
        assertFalse(under(f("a.mp4", "Filmx / Sub"), film))
    }

    @Test fun underUntukFolderBersarangMemakaiJalurPenuh() {
        val sub = d("Season 1", "Film")
        assertTrue(under(f("a.mp4", "Film / Season 1"), sub))
        assertFalse(under(f("a.mp4", "Film"), sub))
    }

    @Test fun pruneNestedTanpaFolderMengembalikanSemua() {
        val sel = listOf(f("a"), f("b"))
        assertEquals(sel, pruneNested(sel))
    }

    @Test fun pruneNestedMembuangAnakDariFolderYangIkutTerpilih() {
        val film = d("Film")
        val anak = f("a.mp4", "Film")
        val cucu = f("b.mp4", "Film / S1")
        val lain = f("c.mp4", "Musik")
        val out = pruneNested(listOf(film, anak, cucu, lain))
        assertEquals(listOf(film, lain), out)
    }

    @Test fun pruneNestedMenjagaFolderAnakYangFolderIndukTakTerpilih() {
        val anak = d("S1", "Film")
        assertEquals(listOf(anak), pruneNested(listOf(anak)))
    }
}
