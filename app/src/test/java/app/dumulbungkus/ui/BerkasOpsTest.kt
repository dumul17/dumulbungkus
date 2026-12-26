package app.dumulbungkus.ui

import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.323: karakterisasi bagian murni operasi Berkas (bedah BerkasScreen batch 3). Yang butuh SAF/Intent tidak ikut. */
class BerkasOpsTest {
    private val dir = DocumentsContract.Document.MIME_TYPE_DIR

    private fun f(name: String, parentPath: String = "", mime: String = "application/octet-stream") =
        Entry("id-$parentPath/$name", name, mime, 1L, 0L, 0).also { it.parentPath = parentPath }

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

    @Test fun shareableEntriesHanyaFileSekaliAnakFolderTetapIkut() {
        val film = d("Film")
        val anak = f("a.mp4", "Film")
        val part = f("b.mp4.part")
        val lain = f("c.jpg")
        // folder dan .part tidak ikut; anak folder yang ikut terpilih tetap dibagikan; duplikat docId sekali
        assertEquals(listOf(anak, lain), shareableEntries(listOf(film, anak, part, lain, anak)))
        assertEquals(emptyList<Entry>(), shareableEntries(listOf(film, part)))
    }

    @Test fun shareableEntriesUrutNamaDeterministikDanBatasDuaRatus() {
        val b = f("b.jpg")
        val a2 = f("A.jpg", "Z")
        val a1 = f("a.jpg", "A")
        val c = f("c.jpg")
        // urutan pilihan acak tidak menentukan urutan kirim; nama sama diurut jalur induk lalu docId
        assertEquals(listOf(a1, a2, b, c), shareableEntries(listOf(c, b, a2, a1)))
        assertEquals(200, MAX_SHARE_FILES)
        // batas ditegakkan shareMany dengan toast, bukan memotong diam-diam di saringan
        assertEquals(201, shareableEntries((1..201).map { f("f$it.jpg") }).size)
    }

    @Test fun commonShareMimeSamaSekeluargaCampuran() {
        assertEquals("image/png", commonShareMime(listOf("image/png", "IMAGE/PNG")))
        assertEquals("image/*", commonShareMime(listOf("image/png", "image/jpeg")))
        assertEquals("text/plain", commonShareMime(listOf("text/plain; charset=utf-8")))
        assertEquals("*/*", commonShareMime(listOf("image/png", "video/mp4")))
        assertEquals("*/*", commonShareMime(listOf("image/png", "")))
        assertEquals("*/*", commonShareMime(listOf("image/png", "*/*")))
        assertEquals("*/*", commonShareMime(listOf("bukan-mime", "image/png")))
        assertEquals("*/*", commonShareMime(emptyList()))
    }

    @Test fun pruneNestedMenjagaFolderAnakYangFolderIndukTakTerpilih() {
        val anak = d("S1", "Film")
        assertEquals(listOf(anak), pruneNested(listOf(anak)))
    }
}
