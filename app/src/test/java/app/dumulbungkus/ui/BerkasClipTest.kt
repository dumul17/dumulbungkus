package app.dumulbungkus.ui

import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.325: karakterisasi bagian murni papan klip Berkas (bedah BerkasScreen batch 5). Tempel/salin butuh SAF, tidak ikut. */
class BerkasClipTest {
    @Test fun itemFolderDikenaliDariMime() {
        assertTrue(ClipItem("1", "0", "Film", DocumentsContract.Document.MIME_TYPE_DIR).isDir)
        assertFalse(ClipItem("2", "0", "a.mp4", "video/mp4").isDir)
    }

    @Test fun hasilTempelBawaanTanpaItemSelesai() {
        val r = PasteResult(1, 2, 3, false)
        assertEquals(1, r.ok)
        assertEquals(2, r.failed)
        assertEquals(3, r.skipped)
        assertFalse(r.noPermission)
        assertTrue(r.doneIds.isEmpty())
    }

    @Test fun hasilTempelMembawaIdYangSelesai() {
        val r = PasteResult(2, 0, 0, false, setOf("a", "b"))
        assertEquals(setOf("a", "b"), r.doneIds)
    }

    /** v0.36.688: Salin sukses semua keluar dari papan klip (bilah hilang, tempel kedua tidak bisa jalan). */
    @Test fun tempelSalinSuksesSemuaPapanKlipBersih() {
        BerkasClip.set(ClipOp.COPY, "tree", listOf(
            ClipItem("a", "0", "a.mp4", "video/mp4"),
            ClipItem("b", "0", "b.mp4", "video/mp4"),
        ))
        BerkasClip.drop(setOf("a", "b"))
        assertTrue(BerkasClip.items.isEmpty())
        assertEquals("", BerkasClip.treeKey)
    }

    /** v0.36.688: yang gagal/dilewati tetap di papan klip buat dicoba lagi, yang sukses saja yang keluar. */
    @Test fun tempelSebagianGagalMenyisakanYangGagal() {
        BerkasClip.set(ClipOp.COPY, "tree", listOf(
            ClipItem("a", "0", "a.mp4", "video/mp4"),
            ClipItem("b", "0", "b.mp4", "video/mp4"),
            ClipItem("c", "0", "c.mp4", "video/mp4"),
        ))
        BerkasClip.drop(setOf("a", "c"))
        assertEquals(listOf("b"), BerkasClip.items.map { it.docId })
        assertEquals("tree", BerkasClip.treeKey)
        BerkasClip.clear()
    }

    @Test fun jenisOperasiTetap() {
        assertEquals(listOf("COPY", "CUT"), ClipOp.values().map { it.name })
    }

    /** v0.36.768: jalur bawaan hanya untuk nama yang terbukti bebas di tujuan. */
    @Test fun jalurBawaanHanyaUntukNamaBebas() {
        assertTrue(bolehBawaan("foto.jpg", emptySet()))
        assertFalse(bolehBawaan("Foto.jpg", setOf("foto.jpg")))
        assertFalse(bolehBawaan("v.mp4", setOf("v.mp4.part")))
        assertFalse("daftar gagal dibaca", bolehBawaan("foto.jpg", null))
    }

    @Test fun namaTempelBebasDanBentrok() {
        assertEquals("video.mp4", freePasteName("video.mp4", emptySet()))
        assertEquals("video (1).mp4", freePasteName("video.mp4", setOf("video.mp4")))
        assertEquals(
            "video (2).mp4",
            freePasteName("video.mp4", setOf("video.mp4", "video (1).mp4")),
        )
        assertEquals("VIDEO (1).MP4", freePasteName("VIDEO.MP4", setOf("video.mp4")))
        assertEquals("arsip (1)", freePasteName("arsip", setOf("arsip")))
        assertEquals(".hidden (1)", freePasteName(".hidden", setOf(".hidden")))
        assertEquals("a.b (1).mp4", freePasteName("a.b.mp4", setOf("a.b.mp4")))
    }
}
