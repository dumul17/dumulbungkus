package app.dumulbungkus.vault

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.36.395 (password manager, batch 2): [VaultCodec] dan [VaultEntry]: round-trip, batas panjang, input jahat tidak pernah crash selain [VaultFormatException]. */
class VaultCodecTest {
    private fun id(n: Int) = "%032x".format(n)

    private fun e(
        n: Int = 1,
        title: String = "Bank",
        origin: String? = "https://bank.example",
        user: String = "budi",
        pass: String = "rahasia-1",
        notes: String = "",
    ) = VaultEntry(id(n), title, origin, user, pass, notes, 1_700_000_000_000L + n, 1_700_000_100_000L + n)

    private fun gagal(b: ByteArray): VaultFormatException {
        try {
            VaultCodec.decode(b)
        } catch (x: VaultFormatException) {
            return x
        }
        fail("seharusnya VaultFormatException")
        throw IllegalStateException()
    }

    @Test fun roundTripBanyakEntriTermasukUnicodeDanTanpaOrigin() {
        val daftar = listOf(
            e(1),
            e(2, title = "Toko \u00e9\u2713 \uD83D\uDD11", origin = null, user = "", pass = "p\"a\\ss\nbaris\u0000nol", notes = "catatan\nmulti baris \u00fc"),
            e(3, origin = "https://sub.example.com:8443"),
        )
        assertEquals(daftar, VaultCodec.decode(VaultCodec.encode(daftar)))
    }

    @Test fun daftarKosongRoundTrip() {
        assertEquals(emptyList<VaultEntry>(), VaultCodec.decode(VaultCodec.encode(emptyList())))
    }

    @Test fun potonganDimanaPunDitolakBersih() {
        val b = VaultCodec.encode(listOf(e(1), e(2, origin = null)))
        for (n in 0 until b.size) gagal(b.copyOf(n))
    }

    @Test fun sisaByteDiUjungDitolak() {
        gagal(VaultCodec.encode(listOf(e(1))) + byteArrayOf(0))
    }

    private fun mentah(tulis: DataOutputStream.() -> Unit): ByteArray {
        val bos = ByteArrayOutputStream()
        DataOutputStream(bos).apply(tulis).flush()
        return bos.toByteArray()
    }

    @Test fun skemaDanJumlahTidakWajarDitolak() {
        gagal(mentah { writeByte(9); writeInt(0) })
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(-1) })
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(VaultCodec.MAX_ENTRIES + 1) })
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(Int.MAX_VALUE) })
    }

    @Test fun panjangStringRaksasaDitolakSebelumAlokasi() {
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(1); writeInt(Int.MAX_VALUE) })
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(1); writeInt(-5) })
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(1); writeInt(1_000_000) })
        // panjang masuk batas tapi melebihi sisa data
        gagal(mentah { writeByte(VaultCodec.SCHEMA); writeInt(1); writeInt(32); write(ByteArray(10)) })
    }

    @Test fun utf8TidakSahDitolak() {
        val b = mentah {
            writeByte(VaultCodec.SCHEMA); writeInt(1)
            writeInt(32); write(ByteArray(32) { '0'.code.toByte() }) // id
            writeInt(2); write(byteArrayOf(0xC3.toByte(), 0x28)) // judul: urutan UTF-8 rusak
        }
        gagal(b)
    }

    @Test fun penandaOriginTidakSahDitolak() {
        val b = mentah {
            writeByte(VaultCodec.SCHEMA); writeInt(1)
            writeInt(32); write(ByteArray(32) { '0'.code.toByte() })
            writeInt(1); write('x'.code)
            writeByte(7)
        }
        gagal(b)
    }

    @Test fun idGandaDitolak() {
        val b = VaultCodec.encode(listOf(e(1), e(1, title = "Lain")))
        assertTrue(gagal(b).message.orEmpty().contains("ganda"))
    }

    @Test fun entriTidakSahDariBerkasDitolak() {
        // encode tidak memvalidasi isi (itu tugas Vault); decode wajib menolak entri yang tidak sah
        gagal(VaultCodec.encode(listOf(e(1, origin = "http://bank.example"))))
        gagal(VaultCodec.encode(listOf(e(1, title = " "))))
        gagal(VaultCodec.encode(listOf(e(1, pass = ""))))
        gagal(VaultCodec.encode(listOf(VaultEntry("bukan-hex", "x", null, "u", "p", "", 0, 0))))
    }

    @Test fun encodeMenolakTerlaluBanyakEntri() {
        try {
            VaultCodec.encode(List(VaultCodec.MAX_ENTRIES + 1) { e(it + 1) })
            fail("harus ditolak")
        } catch (x: IllegalArgumentException) {
            assertTrue(x.message.orEmpty().isNotEmpty())
        }
    }

    @Test fun limaRibuEntriMasihRoundTrip() {
        val daftar = List(VaultCodec.MAX_ENTRIES) { e(it + 1, title = "T$it") }
        assertEquals(daftar, VaultCodec.decode(VaultCodec.encode(daftar)))
    }

    // --- VaultEntry.problem ---

    @Test fun entriSahTidakAdaMasalah() {
        assertNull(e().problem())
        assertNull(e(origin = null).problem())
    }

    @Test fun batasPanjangPerBidangPersis() {
        assertNull(e(title = "a".repeat(VaultEntry.MAX_TITLE)).problem())
        assertTrue(e(title = "a".repeat(VaultEntry.MAX_TITLE + 1)).problem() != null)
        assertNull(e(user = "u".repeat(VaultEntry.MAX_USERNAME)).problem())
        assertTrue(e(user = "u".repeat(VaultEntry.MAX_USERNAME + 1)).problem() != null)
        assertNull(e(pass = "p".repeat(VaultEntry.MAX_PASSWORD)).problem())
        assertTrue(e(pass = "p".repeat(VaultEntry.MAX_PASSWORD + 1)).problem() != null)
        assertNull(e(notes = "n".repeat(VaultEntry.MAX_NOTES)).problem())
        assertTrue(e(notes = "n".repeat(VaultEntry.MAX_NOTES + 1)).problem() != null)
    }

    @Test fun originHarusKanonikHttps() {
        assertTrue(e(origin = "http://bank.example").problem() != null)
        assertTrue(e(origin = "https://Bank.Example").problem() != null) // bukan bentuk kanonik
        assertTrue(e(origin = "https://bank.example/login").problem() != null)
        assertTrue(e(origin = "bank.example").problem() != null)
        assertNull(e(origin = "https://bank.example:8443").problem())
    }
}
