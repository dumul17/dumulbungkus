package app.dumulbungkus.adblock

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** v0.36.302: sumber daftar unduhan dan pembacaan berkas simpanan ([ExtraLists]). */
class ExtraListsTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun sumberDanBatasBawahTerkunci() {
        assertEquals(
            listOf(Triple("Peter Lowe", "adhosts-extra.txt", 500), Triple("ABPindo", "adhosts-abpindo.txt", 300), Triple("EasyList", "adhosts-easylist.txt", 10_000), Triple("EasyPrivacy", "adhosts-easyprivacy.txt", 5_000)),
            ExtraLists.SOURCES.map { Triple(it.name, it.file, it.min) },
        )
        assertEquals("ads.example.com", ExtraLists.SOURCES[0].parse("0.0.0.0 ads.example.com"))
        assertEquals("ads.example.com", ExtraLists.SOURCES[1].parse("||ads.example.com^"))
        assertEquals("ads.example.com", ExtraLists.SOURCES[2].parse("||ads.example.com^"))
        assertEquals("ads.example.com", ExtraLists.SOURCES[3].parse("||ads.example.com^"))
        assertEquals(listOf("Peter Lowe", "ABPindo"), ExtraLists.SOURCES.filter { it.cermin }.map { it.name })
    }

    @Test fun berkasSimpananAbpindoDibacaSebagaiHostBukanBarisAbp() {
        val dir = tmp.newFolder()
        File(dir, "adhosts-extra.txt").writeText("a.example.com\nshared.example.com\n")
        File(dir, "adhosts-abpindo.txt").writeText("b.example.com\nshared.example.com\n")
        assertEquals(setOf("a.example.com", "b.example.com", "shared.example.com"), ExtraLists.read(dir))
    }

    @Test fun resetMenghapusDuaDaftarUnduhanSaja() {
        val dir = tmp.newFolder()
        File(dir, "adhosts-extra.txt").writeText("a.example.com\n")
        File(dir, "adhosts-abpindo.txt").writeText("b.example.com\n")
        File(dir, "adrules.json").writeText("{}")
        ExtraLists.resetFiles(dir)
        assertEquals(emptySet<String>(), ExtraLists.read(dir))
        assertEquals(true, File(dir, "adrules.json").exists())
    }

    @Test fun berkasBelumAdaDilewati() {
        val dir = tmp.newFolder()
        assertEquals(emptySet<String>(), ExtraLists.read(dir))
        File(dir, "adhosts-abpindo.txt").writeText("b.example.com\n")
        assertEquals(setOf("b.example.com"), ExtraLists.read(dir))
    }
}
