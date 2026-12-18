package app.dumulbungkus.vault

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.36.395 (password manager, batch 2): [PasswordGenerator]. */
class PasswordGeneratorTest {
    private val ambigu = "Il1O0o"

    @Test fun panjangDanSemuaKelasAdaSetiapKali() {
        repeat(300) {
            val p = PasswordGenerator.generate(PasswordGenerator.Options(length = 12))
            assertEquals(12, p.length)
            assertTrue(p.any { it in 'a'..'z' })
            assertTrue(p.any { it in 'A'..'Z' })
            assertTrue(p.any { it in '0'..'9' })
            assertTrue(p.any { !it.isLetterOrDigit() })
            assertTrue(p.none { it in ambigu })
        }
    }

    @Test fun kelasYangDimatikanTidakMuncul() {
        val p = PasswordGenerator.generate(PasswordGenerator.Options(length = 64, upper = false, symbols = false))
        assertTrue(p.all { it in 'a'..'z' || it in '0'..'9' })
        val q = PasswordGenerator.generate(PasswordGenerator.Options(length = 64, lower = false, upper = false, symbols = false, avoidAmbiguous = false))
        assertTrue(q.all { it in '0'..'9' })
    }

    @Test fun tanpaHindariAmbiguBolehMemuatAmbigu() {
        val semua = (1..200).joinToString("") { PasswordGenerator.generate(PasswordGenerator.Options(length = 128, avoidAmbiguous = false)) }
        assertTrue(semua.any { it in ambigu })
    }

    @Test fun opsiTidakSahDitolak() {
        fun tolak(o: PasswordGenerator.Options) {
            try {
                PasswordGenerator.generate(o)
                fail("opsi harus ditolak")
            } catch (e: IllegalArgumentException) {
                assertTrue(e.message.orEmpty().isNotEmpty())
            }
        }
        tolak(PasswordGenerator.Options(lower = false, upper = false, digits = false, symbols = false))
        tolak(PasswordGenerator.Options(length = PasswordGenerator.MIN_LENGTH - 1))
        tolak(PasswordGenerator.Options(length = PasswordGenerator.MAX_LENGTH + 1))
    }

    @Test fun batasPanjangDiterima() {
        assertEquals(PasswordGenerator.MIN_LENGTH, PasswordGenerator.generate(PasswordGenerator.Options(length = PasswordGenerator.MIN_LENGTH)).length)
        assertEquals(PasswordGenerator.MAX_LENGTH, PasswordGenerator.generate(PasswordGenerator.Options(length = PasswordGenerator.MAX_LENGTH)).length)
    }

    @Test fun pemanggilanAcakSelaluDalamBatasDanSeragam() {
        val r = SecureRandom()
        var salah = 0
        val hasil = PasswordGenerator.generate(PasswordGenerator.Options(length = 40)) { b ->
            if (b <= 0) salah++
            r.nextInt(maxOf(b, 1))
        }
        assertEquals(0, salah)
        assertEquals(40, hasil.length)
    }

    @Test fun sumberAcakMenentukanHasilDeterministik() {
        fun gen() = PasswordGenerator.generate(PasswordGenerator.Options(length = 16)) { b -> (b - 1) / 2 }
        assertEquals(gen(), gen())
    }

    @Test fun duaHasilBerbeda() {
        assertFalse(PasswordGenerator.generate() == PasswordGenerator.generate())
    }
}
