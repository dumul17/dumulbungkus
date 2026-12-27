package app.dumulbungkus.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.659: nama part normal/privat tidak boleh alias; warisan lama tetap dikenali. */
class PartNamesTest {
    @Test fun partPrivatTidakAliasPartNormal() {
        assertEquals("a.part", PartNames.partName("a"))
        assertEquals("a.ppart", PartNames.partName("a", private = true))
        assertEquals("a.p.part", PartNames.partName("a.p"))
        assertTrue(PartNames.partName("a", private = true) != PartNames.partName("a.p"))
        // Tidak ada nama final yang part normalnya sama dengan part privat nama lain.
        for (name in listOf("a", "a.p", "a.part", "a.ppart", "x (lama).mp4", ".hidden")) {
            assertFalse(PartNames.partName(name, private = true).endsWith(PartNames.PART))
        }
    }

    @Test fun kenaliSemuaBentukPart() {
        assertTrue(PartNames.isPart("a.mp4.part"))
        assertTrue(PartNames.isPart("a.mp4.ppart"))
        assertTrue(PartNames.isPart("a.mp4.p.part"))
        assertTrue(PartNames.isPart("A.MP4.PPART"))
        assertFalse(PartNames.isPart("a.mp4"))
        assertFalse(PartNames.isPart("a.part.bak"))
        assertTrue(PartNames.isPrivatePart("a.mp4.ppart"))
        // Penomoran penyedia berkas menaruh angka sebelum ekstensi terakhir.
        assertTrue(PartNames.isPrivatePart("a.mp4 (1).ppart"))
        assertFalse(PartNames.isPrivatePart("a.mp4.p.part"))
    }

    @Test fun namaFinalDariPart() {
        assertEquals("a.mp4", PartNames.baseName("a.mp4.part"))
        assertEquals("a.mp4", PartNames.baseName("a.mp4.ppart"))
        assertEquals("a.p", PartNames.baseName("a.p.part"))
        assertEquals("a.p.part.mp4", PartNames.baseName("a.p.part.mp4.ppart"))
        assertEquals(listOf("a.p", "a"), PartNames.baseCandidates("a.p.part"))
        assertEquals(listOf("a.mp4"), PartNames.baseCandidates("a.mp4.ppart"))
    }

    @Test fun karantinaWarisanDanSaringNamaFinal() {
        // v0.36.662: bentuk warisan ambigu dan daun rencana yang part-nya begitu
        assertTrue(PartNames.isLegacyAmbiguous("a.p.part"))
        assertTrue(PartNames.isLegacyAmbiguous("A.P.PART"))
        assertFalse(PartNames.isLegacyAmbiguous("a.mp4.part"))
        assertFalse(PartNames.isLegacyAmbiguous("a.ppart"))
        assertTrue(PartNames.planLegacyAmbiguous("a.p"))
        assertTrue(PartNames.planLegacyAmbiguous("a.P"))
        assertFalse(PartNames.planLegacyAmbiguous("a.mp4"))
        assertFalse(PartNames.planLegacyAmbiguous("ap"))
        // nama final berbentuk sisa disaring, nama sah tidak disentuh
        assertEquals("x.ppart (berkas)", PartNames.safeFinalLeaf("x.ppart"))
        assertEquals("x.part (berkas)", PartNames.safeFinalLeaf("x.part"))
        assertEquals("x.p.part (berkas)", PartNames.safeFinalLeaf("x.p.part"))
        assertEquals("x.mp4", PartNames.safeFinalLeaf("x.mp4"))
        assertEquals("x.p", PartNames.safeFinalLeaf("x.p"))
        assertFalse(PartNames.isPart(PartNames.safeFinalLeaf("x.ppart")))
    }

    @Test fun namaCadanganMemesanSemuaSuffix() {
        assertEquals(
            listOf("a.mp4.part", "a.mp4.ppart", "a.mp4.p.part"),
            PartNames.reservedNames("a.mp4"),
        )
    }
}
