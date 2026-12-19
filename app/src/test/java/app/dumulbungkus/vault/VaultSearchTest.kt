package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.397 (password manager, batch 3): urutan dan pencarian daftar entri ([VaultSearch]). */
class VaultSearchTest {
    private var n = 0
    private fun e(title: String, user: String = "", origin: String? = null, pass: String = "p", notes: String = "", updated: Long = 1) =
        VaultEntry("%032x".format(++n), title, origin, user, pass, notes, 1, updated)

    private val bank = e("bank utama", "dumul", "https://bank.example.com", "kunci-bank-123", "pin 4455")
    private val surel = e("Surel", "dumul@mail.test", "https://mail.example.com")
    private val aplikasi = e("Aplikasi lokal", "dumul", null)
    private val semua = listOf(bank, surel, aplikasi)

    @Test fun urutJudulTanpaMemandangBesarKecil() {
        assertEquals(listOf("Aplikasi lokal", "bank utama", "Surel"), VaultSearch.sorted(semua).map { it.title })
    }

    @Test fun judulSamaYangBaruDiubahDuluLaluIdMenentukan() {
        val a = e("Sama", updated = 5)
        val b = e("Sama", updated = 9)
        val c = e("sama", updated = 9)
        assertEquals(listOf(b.id, c.id, a.id), VaultSearch.sorted(listOf(a, b, c)).map { it.id })
    }

    @Test fun kueriKosongMengembalikanSemuaTerurut() {
        assertEquals(3, VaultSearch.filter(semua, "   ").size)
    }

    @Test fun cocokJudulNamaPenggunaDanAlamat() {
        assertEquals(listOf(bank.id), VaultSearch.filter(semua, "BANK").map { it.id })
        assertEquals(listOf(surel.id), VaultSearch.filter(semua, "mail.test").map { it.id })
        assertEquals(listOf(surel.id), VaultSearch.filter(semua, "mail.example").map { it.id })
    }

    @Test fun semuaKataHarusCocok() {
        assertEquals(listOf(bank.id), VaultSearch.filter(semua, "dumul bank").map { it.id })
        assertEquals(emptyList<String>(), VaultSearch.filter(semua, "dumul zzz").map { it.id })
    }

    @Test fun kataSandiDanCatatanTidakDicari() {
        assertEquals(emptyList<String>(), VaultSearch.filter(semua, "kunci-bank").map { it.id })
        assertEquals(emptyList<String>(), VaultSearch.filter(semua, "4455").map { it.id })
    }

    @Test fun tampilanAlamat() {
        assertEquals("bank.example.com", VaultSearch.display("https://bank.example.com"))
        assertEquals("example.com:8443", VaultSearch.display("https://example.com:8443"))
        assertEquals("", VaultSearch.display(null))
    }
}
