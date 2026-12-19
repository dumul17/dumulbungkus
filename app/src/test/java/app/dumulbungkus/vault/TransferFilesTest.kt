package app.dumulbungkus.vault

import java.io.InputStream
import java.util.TimeZone
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.399 (password manager, batch 4b): bagian murni UI ekspor/impor ([TransferFiles]): nama berkas, baca berkas dengan batas ukuran, kolom yang beda pada bentrokan. */
class TransferFilesTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private val jakarta = TimeZone.getTimeZone("Asia/Jakarta")

    // 2026-12-19 08:05:00 UTC
    private val waktu = 1_797_667_500_000L

    private val id1 = "0123456789abcdef0123456789abcdef"
    private val id2 = "fedcba9876543210fedcba9876543210"

    private fun entry(id: String = id1, title: String = "Bank", origin: String? = "https://bank.example", user: String = "budi", pass: String = "rahasia-satu", notes: String = "") =
        VaultEntry(id, title, origin, user, pass, notes, 1_000L, 2_000L)

    @Test fun namaBerkasMemakaiWaktuDanEkstensiDbvx() {
        assertEquals("dumulbungkus-vault-20261219-0805.dbvx", TransferFiles.fileName(waktu, utc))
        assertEquals("dumulbungkus-vault-20261219-1505.dbvx", TransferFiles.fileName(waktu, jakarta))
    }

    @Test fun namaBerkasTidakMemuatIsiVault() {
        val n = TransferFiles.fileName(waktu, utc)
        assertTrue(n.startsWith("dumulbungkus-vault-"))
        assertTrue(n.endsWith("." + TransferFiles.EXTENSION))
        assertFalse(n.contains(" "))
    }

    @Test fun filterPemilihImporMenerimaSemuaJenis() {
        assertEquals(3, TransferFiles.OPEN_ANY.length)
        assertEquals('*', TransferFiles.OPEN_ANY[0])
        assertEquals('/', TransferFiles.OPEN_ANY[1])
        assertEquals('*', TransferFiles.OPEN_ANY[2])
    }

    @Test fun bacaBerkasDiBawahBatas() {
        val data = ByteArray(1000) { (it % 251).toByte() }
        assertArrayEquals(data, TransferFiles.readLimited(data.inputStream(), 2000))
    }

    @Test fun bacaBerkasTepatDiBatasMasihLolos() {
        val data = ByteArray(20_000) { (it % 7).toByte() }
        assertArrayEquals(data, TransferFiles.readLimited(data.inputStream(), data.size))
    }

    @Test fun bacaBerkasSatuByteDiAtasBatasDitolak() {
        val data = ByteArray(20_001)
        assertNull(TransferFiles.readLimited(data.inputStream(), 20_000))
    }

    @Test fun bacaBerkasKosongMenghasilkanArrayKosong() {
        val r = TransferFiles.readLimited(ByteArray(0).inputStream(), 10)
        assertNotNull(r)
        assertEquals(0, r!!.size)
    }

    @Test fun bacaBerkasBerhentiSetelahLewatBatasTanpaMenghabiskanAliran() {
        val tak = object : InputStream() {
            var dibaca = 0L
            override fun read(): Int {
                dibaca++
                return 0
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                dibaca += len
                return len
            }
        }
        assertNull(TransferFiles.readLimited(tak, 100))
        assertTrue("terlalu banyak dibaca: ${tak.dibaca}", tak.dibaca <= 100 + 8192)
    }

    @Test fun bacaBerkasBatasBawaanSamaDenganBatasBerkasEkspor() {
        val data = ByteArray(VaultExport.MAX_FILE_BYTES + 1)
        assertNull(TransferFiles.readLimited(data.inputStream()))
    }

    private fun konflik(lama: VaultEntry, baru: VaultEntry): VaultMerge.Conflict {
        val c = VaultMerge.plan(listOf(lama), listOf(baru)).conflicts
        assertEquals(1, c.size)
        return c[0]
    }

    @Test fun bedaHanyaKataSandi() {
        assertEquals(listOf(TransferFiles.Diff.Password), TransferFiles.differences(konflik(entry(), entry(pass = "rahasia-dua"))))
    }

    @Test fun bedaBanyakKolomUrutTetap() {
        val lama = entry(notes = "a")
        val baru = entry(title = "Bank Baru", pass = "x-lain", notes = "b")
        assertEquals(
            listOf(TransferFiles.Diff.Title, TransferFiles.Diff.Password, TransferFiles.Diff.Notes),
            TransferFiles.differences(konflik(lama, baru)),
        )
    }

    @Test fun cocokLewatIdBisaBedaSitusDanNama() {
        val lama = entry(id = id2, origin = "https://a.example", user = "siti")
        val baru = entry(id = id2, origin = "https://b.example", user = "ani")
        assertEquals(
            listOf(TransferFiles.Diff.Origin, TransferFiles.Diff.Username),
            TransferFiles.differences(konflik(lama, baru)),
        )
    }

    @Test fun tidakAdaNilaiRahasiaDiHasilBeda() {
        // hanya nama kolom (enum): nilai kata sandi tidak ikut keluar dari fungsi ini
        val d = TransferFiles.differences(konflik(entry(), entry(pass = "rahasia-dua")))
        for (x in d) assertFalse(x.name.contains("rahasia"))
    }
}
