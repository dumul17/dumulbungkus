package app.dumulbungkus.vault

import app.dumulbungkus.vault.MasterPolicy.Strength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.397 (password manager, batch 3): syarat dan meter kata sandi utama ([MasterPolicy]). */
class MasterPolicyTest {
    private fun s(t: String) = MasterPolicy.strength(t.toCharArray())

    @Test fun syaratHanyaPanjangMinimalDelapan() {
        assertNotNull(MasterPolicy.problem("1234567".toCharArray()))
        assertNull(MasterPolicy.problem("12345678".toCharArray()))
        assertNull(MasterPolicy.problem("aaaaaaaa".toCharArray())) // meter menilai lemah, tapi syarat tetap panjang saja
    }

    @Test fun terlaluPendek() {
        assertEquals(Strength.TooShort, s(""))
        assertEquals(Strength.TooShort, s("Ab1!Ab1"))
    }

    @Test fun lemahKalauMonotonAtauPendekDanSedikitRagam() {
        assertEquals(Strength.Weak, s("aaaaaaaaaaaaaaaaaaaa"))
        assertEquals(Strength.Weak, s("abababababab"))
        assertEquals(Strength.Weak, s("abcdefgh"))
        assertEquals(Strength.Weak, s("abcdefghij"))
        assertEquals(Strength.Weak, s("abcdefghijk"))
    }

    @Test fun cukupBaikDanKuat() {
        assertEquals(Strength.Good, s("abcdefghij12"))
        assertEquals(Strength.Good, s("abcdefghijk1"))
        assertEquals(Strength.Strong, s("kuda hijau makan"))
        assertEquals(Strength.Strong, s("Abcdefgh1234!x"))
    }

    @Test fun karakterNonLatinDihitungSebagaiKarakter() {
        assertEquals(Strength.Strong, s("\u00e9\u00e8\u00ea\u00eb\u4e2d\u6587\u65e5\u672c\u8a9e\u0430\u0431\u0432\u0433\u0434\u0435\u04361"))
    }
}
