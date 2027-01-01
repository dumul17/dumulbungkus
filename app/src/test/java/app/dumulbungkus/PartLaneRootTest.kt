package app.dumulbungkus

import app.dumulbungkus.download.FolderSink
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.804 (M4): pilihan sisa `.part` antara subfolder lane dan root. */
class PartLaneRootTest {
    private fun pilih(vararg bisa: String) = FolderSink.pilihTempat("drive/a.mp4", "a.mp4") { it in bisa }

    @Test fun laneMenangKalauBisaDiteruskan() {
        assertEquals("drive/a.mp4", pilih("drive/a.mp4", "a.mp4"))
        assertEquals("drive/a.mp4", pilih("drive/a.mp4"))
    }

    @Test fun rootDipakaiKalauHanyaDiaYangBisa() = assertEquals("a.mp4", pilih("a.mp4"))

    @Test fun tidakAdaYangBisaTetapDiLane() = assertEquals("drive/a.mp4", pilih())

    @Test fun batalHapusMenyisirDuaSisi() {
        val s = AkarSumber.berkas("download/FolderSink.kt").readText()
        val hapus = s.substring(s.indexOf("fun deletePartials("), s.indexOf("override fun abort()"))
        assertEquals(1, hapus.split("for (sisi in calon(name))").size - 1)
        assertEquals(1, hapus.split("PartIdentity.milikFileIni(identityGet(name), tags[name])").size - 1)
    }
}
