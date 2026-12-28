package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.36.675 (batch refactor 12): vonis validator potongan HLS dikunci apa
 * adanya, termasuk beda urutan sekuensial vs paralel yang disengaja.
 */
class UnitValidatorTest {

    @Test fun provisionalDariCatatanMentah() {
        assertEquals(-1L, UnitValidator.provisionalDari(-1L))
        assertEquals(-1L, UnitValidator.provisionalDari(0L))
        assertEquals(-1L, UnitValidator.provisionalDari(300L))
        assertEquals(1L, UnitValidator.provisionalDari(-2L)) // -ukuran-1: ukuran 0 tidak terbedakan dari tidak ada
        assertEquals(299L, UnitValidator.provisionalDari(-300L))
    }

    @Test fun cekTerpilihCatatanLaluEkor() {
        val rec = UnitValidator.CekCrc(2, 100L, 11L)
        val tail = UnitValidator.CekCrc(2, 150L, 22L)
        assertEquals(listOf(rec, tail), UnitValidator.cekTerpilih(2, 150L, rec, tail))
        // ekor tidak lebih panjang dari catatan persisten: sudah tercakup
        assertEquals(listOf(rec), UnitValidator.cekTerpilih(2, 150L, rec, UnitValidator.CekCrc(2, 100L, 33L)))
        // catatan lebih panjang dari byte tertulis tidak dipakai, ekor tetap bisa
        assertEquals(listOf(tail), UnitValidator.cekTerpilih(2, 150L, UnitValidator.CekCrc(2, 200L, 11L), tail))
        // indeks lain / already nol: tidak ada titik cek
        assertEquals(emptyList<UnitValidator.CekCrc>(), UnitValidator.cekTerpilih(3, 150L, rec, tail))
        assertEquals(emptyList<UnitValidator.CekCrc>(), UnitValidator.cekTerpilih(2, 0L, rec, tail))
    }

    @Test fun deklarasiSebelumTulis() {
        // menyusut di bawah byte tertulis vs berubah ukuran di atasnya
        assertEquals(
            UnitValidator.Vonis.Menyusut(200L, 150L),
            UnitValidator.deklarasi(200L, 300L, 150L, terenkripsi = false),
        )
        assertEquals(
            UnitValidator.Vonis.BerubahUkuran(300L, 250L, 200L),
            UnitValidator.deklarasi(200L, 300L, 250L, terenkripsi = false),
        )
        assertNull(UnitValidator.deklarasi(200L, 300L, 300L, terenkripsi = false))
        assertNull(UnitValidator.deklarasi(200L, 300L, 0L, terenkripsi = false)) // deklarasi tak positif tidak dinilai
        assertNull(UnitValidator.deklarasi(200L, 300L, -1L, terenkripsi = false))
        assertNull(UnitValidator.deklarasi(0L, 300L, 150L, terenkripsi = false))
        assertNull(UnitValidator.deklarasi(200L, -1L, 150L, terenkripsi = false))
        assertNull(UnitValidator.deklarasi(200L, 300L, 150L, terenkripsi = true))
    }

    @Test fun aliranMelewatiCatatan() {
        assertEquals(
            UnitValidator.Vonis.LebihPanjang(300L),
            UnitValidator.aliran(100L, 300L, 250L, 301L),
        )
        assertEquals(
            UnitValidator.Vonis.LewatProvisional(250L),
            UnitValidator.aliran(100L, -1L, 250L, 251L),
        )
        assertNull(UnitValidator.aliran(0L, 300L, 250L, 400L)) // belum ada byte tertulis: bukan versi lain
        assertNull(UnitValidator.aliran(100L, 300L, 250L, 250L))
    }

    @Test fun akhirSekuensialUrutanLama() {
        fun akhir(
            already: Long = 200L, writtenBefore: Long = 200L, known: Long = -1L,
            prov: Long = -1L, rec: Long? = null, tail: Long? = null, total: Long,
        ) = UnitValidator.akhir(UnitValidator.Konteks.SEKUENSIAL, already, writtenBefore, known, prov, rec, tail, total)

        // catatan CRC lebih panjang dari isi sekarang = menyusut walau already mencakup potongan berikut
        assertEquals(UnitValidator.Vonis.Menyusut(200L, 90L), akhir(rec = 100L, total = 90L))
        assertEquals(UnitValidator.Vonis.Menyusut(200L, 120L), akhir(rec = 100L, tail = 150L, total = 120L))
        // tanpa catatan ukuran, already bisa mencakup potongan berikut: pendek diterima
        assertNull(akhir(total = 150L))
        // provisional tanpa catatan persisten: pendek dari already ditolak
        assertEquals(UnitValidator.Vonis.Menyusut(200L, 150L), akhir(prov = 300L, total = 150L))
        // catatan persisten ada: cek already dilewati (sudah dinilai lawan catatan)
        assertNull(akhir(prov = 300L, rec = 100L, total = 150L))
        // ukuran terbukti: writtenBefore jadi pembanding menyusut, selain itu berubah ukuran
        assertEquals(UnitValidator.Vonis.Menyusut(250L, 240L), akhir(writtenBefore = 250L, known = 300L, total = 240L))
        assertEquals(
            UnitValidator.Vonis.BerubahUkuran(300L, 280L, 250L),
            akhir(writtenBefore = 250L, known = 300L, total = 280L),
        )
        assertNull(akhir(known = 300L, total = 300L))
    }

    @Test fun akhirParalelUrutanLama() {
        fun akhir(
            already: Long = 200L, writtenBefore: Long = 200L, known: Long = -1L,
            prov: Long = -1L, rec: Long? = null, total: Long,
        ) = UnitValidator.akhir(UnitValidator.Konteks.PARALEL, already, writtenBefore, known, prov, rec, null, total)

        // provisional menyusut hanya tanpa catatan persisten
        assertEquals(UnitValidator.Vonis.Menyusut(200L, 150L), akhir(prov = 300L, total = 150L))
        assertNull(akhir(prov = 300L, rec = 100L, total = 150L))
        // provisional terlampaui dinilai sebelum ukuran terbukti (yang memang tidak ada bersamaan)
        assertEquals(
            UnitValidator.Vonis.BerubahUkuran(300L, 350L, 200L),
            akhir(prov = 300L, total = 350L),
        )
        assertEquals(UnitValidator.Vonis.Menyusut(250L, 240L), akhir(writtenBefore = 250L, known = 300L, total = 240L))
        assertEquals(
            UnitValidator.Vonis.BerubahUkuran(300L, 280L, 250L),
            akhir(writtenBefore = 250L, known = 300L, total = 280L),
        )
        assertNull(akhir(known = 300L, total = 300L))
        assertNull(akhir(total = 150L)) // tanpa catatan apa pun chunk pendek diterima apa adanya
    }

    @Test fun crcTitikCek() {
        assertEquals(UnitValidator.Vonis.Menyusut(200L, 90L), UnitValidator.crc(200L, 100L, 90L, cocok = true))
        assertEquals(UnitValidator.Vonis.BerubahIsi, UnitValidator.crc(200L, 100L, 100L, cocok = false))
        assertNull(UnitValidator.crc(200L, 100L, 100L, cocok = true))
    }
}
