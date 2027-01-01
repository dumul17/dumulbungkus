package app.dumulbungkus

import app.dumulbungkus.download.JadiPertama
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.800 (M8+M9): yang disorot = file pertama yang jadi, dengan nama aktualnya. */
class JadiPertamaTest {
    @Test fun namaAktualDanUbahMp4() {
        val j = JadiPertama()
        assertNull(j.path)
        j.catat("Album/x.ts", "x (2).ts")
        j.ganti("x (2).ts", "x.mp4")
        assertEquals("Album/x.mp4", j.path)
    }

    @Test fun fileKeduaTidakMenggeser() {
        val j = JadiPertama()
        j.catat("A/x.ts", "x.ts")
        j.catat("B/x.ts", "x.ts")
        j.ganti("x.ts", "x (2).mp4")
        assertEquals("A/x.ts", j.path)
        j.reset()
        assertNull(j.path)
    }

    @Test fun tersambungKeSinkRemuxDanRiwayat() {
        val svc = AkarSumber.berkas("download/DownloadService.kt").readText()
        assertEquals(1, svc.lines().count { it.trim() == "sink.onJadi = p.jadi::catat" })
        assertEquals(1, svc.lines().count { it.trim() == "remux.onRenamed = p.jadi::ganti" })
        assertEquals(1, svc.lines().count { it.trim() == "destPath = sorot," })
        val sink = AkarSumber.berkas("download/FolderSink.kt").readText()
        assertEquals(1, sink.lines().count { it.trim() == "onJadi(curName, actual) // v0.36.800 (M8+M9)" })
        val remux = AkarSumber.berkas("download/FolderRemux.kt").readText()
        assertEquals(4, remux.lines().count { "onRenamed(" in it })
    }
}
