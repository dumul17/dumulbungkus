package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.397 (password manager, batch 3): validasi isian form entri vault ([VaultForm]). */
class VaultFormTest {
    private fun ok(title: String = "Surel", origin: String = "https://mail.example.com", user: String = "dumul", pass: String = "rahasia-panjang", notes: String = ""): VaultForm.Fields {
        val r = VaultForm.validate(title, origin, user, pass, notes)
        assertTrue("harus Ok: $r", r is VaultForm.Result.Ok)
        return (r as VaultForm.Result.Ok).fields
    }

    private fun bad(title: String = "Surel", origin: String = "https://mail.example.com", user: String = "dumul", pass: String = "x", notes: String = ""): VaultForm.Result.Bad {
        val r = VaultForm.validate(title, origin, user, pass, notes)
        assertTrue("harus Bad: $r", r is VaultForm.Result.Bad)
        return r as VaultForm.Result.Bad
    }

    @Test fun judulDanNamaPenggunaDipangkasTapiKataSandiTidak() {
        val f = ok(title = "  Surel  ", user = "  dumul \n", pass = "  spasi-ujung  ")
        assertEquals("Surel", f.title)
        assertEquals("dumul", f.username)
        assertEquals("  spasi-ujung  ", f.password)
    }

    @Test fun judulKosongDitolak() {
        assertEquals(VaultForm.Field.Title, bad(title = "   ").field)
        assertEquals(VaultForm.Field.Title, bad(title = "x".repeat(VaultEntry.MAX_TITLE + 1)).field)
    }

    @Test fun kataSandiKosongDitolakTapiSatuSpasiBoleh() {
        assertEquals(VaultForm.Field.Password, bad(pass = "").field)
        assertEquals(" ", ok(pass = " ").password)
        assertEquals(VaultForm.Field.Password, bad(pass = "x".repeat(VaultEntry.MAX_PASSWORD + 1)).field)
    }

    @Test fun alamatKosongBerartiEntriTanpaSitus() {
        assertNull(ok(origin = "").origin)
        assertNull(ok(origin = "   ").origin)
    }

    @Test fun alamatTanpaSkemaDilengkapiHttpsDanDikanonkan() {
        assertEquals("https://github.com", ok(origin = "github.com").origin)
        assertEquals("https://github.com", ok(origin = "  GitHub.com/login?x=1  ").origin)
        assertEquals("https://example.com:8443", ok(origin = "https://Example.com:8443/a/b").origin)
        assertEquals("https://example.com", ok(origin = "https://example.com:443").origin)
    }

    @Test fun httpDanSkemaLainDitolakBukanDinaikkan() {
        for (o in listOf("http://example.com", "ftp://example.com", "javascript:alert(1)", "https://", "https://[::1]/", "https://user:pw@", "://x")) {
            assertEquals(o, VaultForm.Field.Origin, bad(origin = o).field)
        }
    }

    @Test fun alamatTerlaluPanjangDitolak() {
        assertEquals(VaultForm.Field.Origin, bad(origin = "https://" + "a".repeat(VaultEntry.MAX_ORIGIN) + ".com").field)
    }

    @Test fun batasPanjangNamaPenggunaDanCatatan() {
        assertEquals(VaultForm.Field.Username, bad(user = "u".repeat(VaultEntry.MAX_USERNAME + 1)).field)
        assertEquals(VaultForm.Field.Notes, bad(notes = "n".repeat(VaultEntry.MAX_NOTES + 1)).field)
        ok(notes = "n".repeat(VaultEntry.MAX_NOTES))
    }

    @Test fun hasilOkSelaluLolosPemeriksaanEntriVault() {
        val f = ok(title = "Bank", origin = "bank.example.co.id", user = "a@b.c", pass = "p\"a\\ss\nw\u00e9\u2713", notes = "catatan")
        val e = VaultEntry("0123456789abcdef0123456789abcdef", f.title, f.origin, f.username, f.password, f.notes, 1, 1)
        assertNull(e.problem())
    }
}
