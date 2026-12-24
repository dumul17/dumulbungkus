package app.dumulbungkus.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.109: catatan ukuran potongan di memori berbatas (LRU), tanpa SharedPreferences ([HlsIndex.init] tidak dipanggil). */
class HlsIndexTest {
    @Test fun oldestKeysAreDroppedFromMemory() {
        for (i in 0 until 60) HlsIndex.save("lru-test-$i", longArrayOf(i.toLong(), 7L))
        assertArrayEquals(longArrayOf(59L, 7L), HlsIndex.load("lru-test-59", 2))
        assertArrayEquals(longArrayOf(-1L, -1L), HlsIndex.load("lru-test-0", 2)) // sudah tersingkir
        for (i in 0 until 60) HlsIndex.clear("lru-test-$i")
    }

    private fun unit(url: String, start: Long = -1L, len: Long = -1L) = HlsUnit(url, start, len, null, null)

    /** v0.36.116: kunci memperhitungkan seluruh potongan, bukan hanya yang pertama. */
    @Test fun keyDiffersWhenLaterUnitsDiffer() {
        val a = listOf(unit("https://x/a/1.ts"), unit("https://x/a/2.ts"))
        val b = listOf(unit("https://x/a/1.ts"), unit("https://x/b/2.ts"))
        assertNotEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("v.ts", b))
        assertNotEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("w.ts", a))
        assertNotEquals(
            HlsIndex.keyOf("v.ts", listOf(unit("https://x/m.mp4", 0, 100))),
            HlsIndex.keyOf("v.ts", listOf(unit("https://x/m.mp4", 100, 100))),
        )
    }

    /** Token di query berganti tiap sesi: kunci harus tetap sama supaya Lanjutkan menemukan catatannya. */
    @Test fun keyIgnoresQuery() {
        val a = listOf(unit("https://x/1.ts?token=aaa"), unit("https://x/2.ts?token=aaa"))
        val b = listOf(unit("https://x/1.ts?token=bbb"), unit("https://x/2.ts?token=bbb"))
        assertEquals(HlsIndex.keyOf("v.ts", a), HlsIndex.keyOf("v.ts", b))
    }

    /** v0.36.572: catatan CRC prefix tersimpan terpisah dari ukuran; catatan lama tanpa CRC tetap terbaca. */
    @Test fun prefixCrcRoundTripsAndOldRecordHasNone() {
        HlsIndex.save("crc-test", longArrayOf(100L, -150_001L, -1L))
        assertNull(HlsIndex.loadPrefix("crc-test")) // format lama: belum ada catatan CRC
        HlsIndex.savePrefix("crc-test", HlsIndex.Prefix(1, 100_000L, 3_000_000_000L))
        val got = HlsIndex.loadPrefix("crc-test")!!
        assertEquals(1, got.index)
        assertEquals(100_000L, got.len)
        assertEquals(3_000_000_000L, got.crc)
        assertArrayEquals(longArrayOf(100L, -150_001L, -1L), HlsIndex.load("crc-test", 3)) // ukuran tidak ikut berubah
        HlsIndex.savePrefix("crc-test", null)
        assertNull(HlsIndex.loadPrefix("crc-test"))
        HlsIndex.savePrefix("crc-test", HlsIndex.Prefix(0, 5L, 7L))
        HlsIndex.clear("crc-test")
        assertNull(HlsIndex.loadPrefix("crc-test"))
        assertArrayEquals(longArrayOf(-1L, -1L, -1L), HlsIndex.load("crc-test", 3))
    }

    /**
     * v0.36.580 (H5 sisa): batas byte `.part` yang boleh diteruskan. Ekor sesudah catatan ukuran+CRC
     * dipotong dan diunduh ulang, bukan diteruskan jadi campuran.
     */
    @Test fun verifiedDoneCutsUnverifiedTail() {
        val sizes = longArrayOf(30_000L, 150_000L, -1L)
        // tanpa catatan sama sekali: mulai dari awal
        assertEquals(0L, HlsIndex.verifiedDone(longArrayOf(-1L, -1L, -1L), null, 130_000L))
        // catatan pra-572 (ukuran ada, CRC tidak): potongan batas diunduh ulang dari awalnya
        assertEquals(30_000L, HlsIndex.verifiedDone(sizes, null, 130_000L))
        // provisional negatif bukan ukuran terbukti: sama, batas di awal potongan itu
        assertEquals(30_000L, HlsIndex.verifiedDone(longArrayOf(30_000L, -150_001L, -1L), null, 130_000L))
        // catatan CRC tertinggal dari .part (kill di jendela simpan): hanya sampai prefix terbukti
        assertEquals(80_000L, HlsIndex.verifiedDone(sizes, HlsIndex.Prefix(1, 50_000L, 7L), 181_000L))
        // resume normal ber-CRC: catatan persis di titik lanjut, tidak ada yang dipotong
        assertEquals(130_000L, HlsIndex.verifiedDone(sizes, HlsIndex.Prefix(1, 100_000L, 7L), 130_000L))
        // .part lebih pendek dari catatan CRC: potong ke awal potongan batas, jangan lanjut ke lubang
        assertEquals(30_000L, HlsIndex.verifiedDone(sizes, HlsIndex.Prefix(1, 100_000L, 7L), 90_000L))
        // catatan CRC melebihi ukuran terbukti potongannya: tidak dipercaya
        assertEquals(30_000L, HlsIndex.verifiedDone(sizes, HlsIndex.Prefix(1, 200_000L, 7L), 230_000L))
        // semua potongan tercatat dan .part persis totalnya: utuh; ekor di luar total dipotong
        val all = longArrayOf(30_000L, 150_000L, 5_000L)
        assertEquals(185_000L, HlsIndex.verifiedDone(all, null, 185_000L))
        assertEquals(185_000L, HlsIndex.verifiedDone(all, null, 190_000L))
        // titik lanjut persis di batas potongan berikutnya: tidak ada ekor, tidak dipotong
        assertEquals(30_000L, HlsIndex.verifiedDone(longArrayOf(30_000L, -1L, -1L), null, 30_000L))
        assertEquals(0L, HlsIndex.verifiedDone(sizes, null, 0L))
    }

    /** v0.36.572: bentuk catatan CRC rusak diperlakukan seperti catatan lama (tanpa verifikasi), bukan crash. */
    @Test fun malformedPrefixRecordIsIgnored() {
        assertNull(HlsIndex.parsePrefix(""))
        assertNull(HlsIndex.parsePrefix("1:100"))
        assertNull(HlsIndex.parsePrefix("x:100:7"))
        assertNull(HlsIndex.parsePrefix("-1:100:7"))
        assertNull(HlsIndex.parsePrefix("1:0:7"))
        assertNull(HlsIndex.parsePrefix("1:100:-7"))
        assertNull(HlsIndex.parsePrefix("1:100:4294967296"))
        val ok = HlsIndex.parsePrefix("2:100000:4294967295")!!
        assertEquals(2, ok.index)
        assertEquals(100_000L, ok.len)
        assertEquals(4_294_967_295L, ok.crc)
    }
}
