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

    @Test fun hasilTempelBawaanTanpaItemPindah() {
        val r = PasteResult(1, 2, 3, false)
        assertEquals(1, r.ok)
        assertEquals(2, r.failed)
        assertEquals(3, r.skipped)
        assertFalse(r.noPermission)
        assertTrue(r.movedIds.isEmpty())
    }

    @Test fun hasilTempelMembawaIdYangPindah() {
        val r = PasteResult(2, 0, 0, false, setOf("a", "b"))
        assertEquals(setOf("a", "b"), r.movedIds)
    }

    @Test fun jenisOperasiTetap() {
        assertEquals(listOf("COPY", "CUT"), ClipOp.values().map { it.name })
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
