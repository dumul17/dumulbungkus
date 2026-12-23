package app.dumulbungkus

import app.dumulbungkus.download.FileCheck
import app.dumulbungkus.download.Integrity
import app.dumulbungkus.download.ZipCheck
import app.dumulbungkus.download.ZipWhy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** v0.36.123: [Integrity] (SHA-256 + CRC32 zip). Data acak sengaja: tidak terkompres, jadi byte yang dibalik pasti memicu CRC beda. */
class IntegrityTest {
    private fun sha(b: ByteArray): String = Integrity.hex(MessageDigest.getInstance("SHA-256").digest(b))

    private fun zipOf(vararg sizes: Int): ByteArray {
        val rnd = Random(7)
        val bo = ByteArrayOutputStream()
        ZipOutputStream(bo).use { z ->
            sizes.forEachIndexed { i, n ->
                z.putNextEntry(ZipEntry("f$i.bin"))
                z.write(rnd.nextBytes(n))
                z.closeEntry()
            }
        }
        return bo.toByteArray()
    }

    private fun periksa(data: ByteArray, isZip: Boolean = true, onBytes: (Long) -> Unit = {}): FileCheck {
        val f = File.createTempFile("integrity", ".zip")
        try {
            f.writeBytes(data)
            return FileChannel.open(f.toPath(), StandardOpenOption.READ).use { Integrity.check(it, isZip, onBytes) }
        } finally {
            f.delete()
        }
    }

    @Test fun zipUtuhOkDanHashCocok() {
        val z = zipOf(50_000, 51_000, 52_000)
        val r = periksa(z)
        assertEquals(z.size.toLong(), r.bytes)
        assertEquals(sha(z), r.sha256)
        val ok = r.zip as ZipCheck.Ok
        assertEquals(3, ok.entries)
    }

    /** v0.36.562 (low7): gerbang "sudah lengkap" tanpa hash — utuh true, korup/terpotong/bukan zip false. */
    @Test fun zipOkHanyaUntukIsiTerbuktiUtuh() {
        fun ok(data: ByteArray): Boolean {
            val f = File.createTempFile("integrity", ".zip")
            try {
                f.writeBytes(data)
                return FileChannel.open(f.toPath(), StandardOpenOption.READ).use { Integrity.zipOk(it) }
            } finally {
                f.delete()
            }
        }
        val z = zipOf(50_000, 51_000)
        assertTrue(ok(z))
        val rusak = z.copyOf()
        rusak[30_000] = (rusak[30_000].toInt() xor 0x55).toByte()
        assertFalse(ok(rusak)) // nama+ukuran central directory tetap cocok, CRC yang membedakan
        assertFalse(ok(z.copyOf(z.size / 2)))
        assertFalse(ok("bukan zip".toByteArray()))
    }

    @Test fun byteRusakDiDalamEntryMenjadiCrcBeda() {
        val z = zipOf(50_000, 51_000, 52_000)
        z[30_000] = (z[30_000].toInt() xor 0x55).toByte() // di dalam data entry pertama
        val r = periksa(z)
        val bad = r.zip as ZipCheck.Bad
        assertEquals(ZipWhy.CRC, bad.why)
        assertEquals("f0.bin", bad.name)
        assertEquals(sha(z), r.sha256) // hash tetap menghitung seluruh berkas walau ada yang rusak
    }

    @Test fun zipTerpotongDiTengahEntry() {
        val z = zipOf(50_000, 51_000, 52_000)
        val cut = z.copyOf(z.size / 2)
        val r = periksa(cut)
        val bad = r.zip as ZipCheck.Bad
        assertEquals(ZipWhy.TRUNCATED, bad.why)
        assertEquals(sha(cut), r.sha256)
    }

    @Test fun semuaEntryUtuhTapiPenutupHilang() {
        val z = zipOf(50_000, 51_000, 52_000)
        // offset central directory tercatat di EOCD (22 byte terakhir, tanpa komentar), 4 byte little-endian di +16
        val at = z.size - 22 + 16
        val cenOff = (z[at].toInt() and 0xFF) or ((z[at + 1].toInt() and 0xFF) shl 8) or
            ((z[at + 2].toInt() and 0xFF) shl 16) or ((z[at + 3].toInt() and 0xFF) shl 24)
        val cut = z.copyOf(cenOff)
        val r = periksa(cut)
        val bad = r.zip as ZipCheck.Bad
        assertEquals(ZipWhy.NO_END, bad.why)
        assertEquals(3, bad.entries)
    }

    @Test fun namaEntryKembarTidakDinilaiJumlahBeda() {
        // ZipOutputStream menolak nama kembar, jadi nama entry kedua ditimpa di berkas jadi (panjang sama; CRC tidak terpengaruh)
        val z = zipOf(50_000, 51_000)
        val dari = "f1.bin".toByteArray()
        val ke = "f0.bin".toByteArray()
        var n = 0
        for (i in 0..z.size - dari.size) {
            if (dari.indices.all { z[i + it] == dari[it] }) {
                for (k in ke.indices) z[i + k] = ke[k]
                n++
            }
        }
        assertEquals(2, n) // header lokal + central directory
        val r = periksa(z)
        val ok = r.zip as ZipCheck.Ok // dulu: Bad COUNT "1/2", karena peta nama hanya menyimpan satu f0.bin
        assertEquals(2, ok.entries)
    }

    @Test fun bukanZip() {
        val junk = Random(3).nextBytes(10_000)
        val r = periksa(junk)
        assertEquals(ZipWhy.NOT_ZIP, (r.zip as ZipCheck.Bad).why)
        assertEquals(sha(junk), r.sha256)
    }

    @Test fun berkasBiasaHanyaHash() {
        val data = Random(5).nextBytes(123_457)
        val viaChannel = periksa(data, isZip = false)
        assertNull(viaChannel.zip)
        assertEquals(sha(data), viaChannel.sha256)
        val viaStream = Integrity.hashOnly(ByteArrayInputStream(data))
        assertNull(viaStream.zip)
        assertEquals(sha(data), viaStream.sha256)
        assertEquals(data.size.toLong(), viaStream.bytes)
    }

    @Test fun berkasKosong() {
        val r = Integrity.hashOnly(ByteArrayInputStream(ByteArray(0)))
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", r.sha256)
        assertEquals(0L, r.bytes)
    }

    @Test fun progresNaikSampaiUkuranBerkas() {
        val z = zipOf(80_000, 80_000)
        var last = 0L
        var mundur = false
        periksa(z) { n ->
            if (n < last) mundur = true
            last = n
        }
        assertFalse(mundur)
        assertEquals(z.size.toLong(), last)
    }

    @Test fun pembatalanDariPemanggilMenghentikanBacaan() {
        val z = zipOf(80_000, 80_000)
        var thrown = false
        try {
            periksa(z) { n -> if (n > 1_000) throw IllegalStateException("batal") }
        } catch (x: IllegalStateException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    @Test fun bandingkanHashTempelan() {
        val h = sha("halo".toByteArray())
        assertTrue(Integrity.sameHash(h, h))
        assertTrue(Integrity.sameHash(h, h.uppercase()))
        assertTrue(Integrity.sameHash(h, "  sha256:" + h + "\n"))
        assertTrue(Integrity.sameHash(h, h.chunked(2).joinToString(":"))) // gaya openssl
        assertFalse(Integrity.sameHash(h, h.dropLast(1) + (if (h.last() == '0') "1" else "0")))
        assertTrue(Integrity.looksLikeSha256(h))
        assertFalse(Integrity.looksLikeSha256(h.dropLast(1)))
        assertFalse(Integrity.looksLikeSha256("zz" + h.drop(2)))
        assertNotNull(h)
    }
}
