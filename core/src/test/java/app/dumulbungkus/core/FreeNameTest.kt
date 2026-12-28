package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.673 (batch refactor 10, O2): karakterisasi nama bebas, beda konteks dikunci apa adanya. */
class FreeNameTest {

    @Test fun numberedDaunTitikAwalBukanEkstensi() {
        assertEquals("05 (2).mp4", FreeName.numbered("05.mp4", 2))
        assertEquals(".hidden (2)", FreeName.numbered(".hidden", 2))
        assertEquals("README (2)", FreeName.numbered("README", 2))
        assertEquals("a (lama).mp4", FreeName.numbered("a.mp4", 1, label = FreeName::labelLama))
        assertEquals("a (lama 2).mp4", FreeName.numbered("a.mp4", 2, label = FreeName::labelLama))
    }

    @Test fun numberedPathBedaKonteks() {
        // PATH_ZIP (ZipNames lama): daun .hidden titiknya ekstensi
        assertEquals("Dir/ (2).hidden", FreeName.numbered("Dir/.hidden", 2, FreeName.Konteks.PATH_ZIP))
        assertEquals(" (2).hidden", FreeName.numbered(".hidden", 2, FreeName.Konteks.PATH_ZIP))
        assertEquals("v1.2/data (2)", FreeName.numbered("v1.2/data", 2, FreeName.Konteks.PATH_ZIP))
        // PATH_LIST (Drive/Pixeldrain/zip lama): daun .hidden bukan ekstensi
        assertEquals("Dir/.hidden (2)", FreeName.numbered("Dir/.hidden", 2, FreeName.Konteks.PATH_LIST))
        assertEquals("a/v (lama).ts", FreeName.numbered("a/v.ts", 1, FreeName.Konteks.PATH_LIST, FreeName::labelLama))
        assertEquals("a/v1.2/data (lama)", FreeName.numbered("a/v1.2/data", 1, FreeName.Konteks.PATH_LIST, FreeName::labelLama))
    }

    @Test fun kandidatUrutanDanMulai() {
        assertEquals(
            listOf("a.mp4", "a (2).mp4", "a (3).mp4"),
            FreeName.kandidat("a.mp4").take(3).toList(),
        )
        assertEquals(
            listOf("a (1).mp4", "a (2).mp4"),
            FreeName.kandidat("a.mp4", mulai = 1, termasukAsli = false).take(2).toList(),
        )
        assertEquals(
            listOf("a (lama).mp4", "a (lama 2).mp4", "a (lama 3).mp4"),
            FreeName.kandidat("a.mp4", mulai = 1, termasukAsli = false, label = FreeName::labelLama).take(3).toList(),
        )
        // batang+ekstensi: batang bertitik dan kosong apa adanya
        assertEquals(
            listOf("a.b.mp4", "a.b (2).mp4"),
            FreeName.kandidatStem("a.b", "mp4").take(2).toList(),
        )
        assertEquals(" (1).zip", FreeName.stemNumbered("", "zip", 1))
    }

    @Test fun bebasCekBerurutanDanBatas() {
        val taken = setOf("a.mp4", "a (2).mp4")
        assertEquals("a (3).mp4", FreeName.bebas(FreeName.kandidat("a.mp4")) { it in taken })
        // batas percobaan: habis = null, pemanggil yang memutuskan gagal/nama terakhir
        assertNull(FreeName.bebas(FreeName.kandidat("a.mp4"), maksCek = 2) { it in taken })
        assertEquals("a (3).mp4", FreeName.bebas(FreeName.kandidat("a.mp4"), maksCek = 3) { it in taken })
        // cek tepat sekali per kandidat, berhenti di yang bebas
        val dicek = ArrayList<String>()
        FreeName.bebas(FreeName.kandidat("a.mp4")) { dicek.add(it); it in taken }
        assertEquals(listOf("a.mp4", "a (2).mp4", "a (3).mp4"), dicek)
    }
}
