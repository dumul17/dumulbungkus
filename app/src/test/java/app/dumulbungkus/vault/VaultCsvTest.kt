package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.404 (sisipan impor CSV): parser CSV Brave/Chrome — RFC 4180, pemetaan origin, baris rusak dilewati terhitung. */
class VaultCsvTest {
    private var n = 0
    private fun parse(csv: String): VaultCsv.Result? =
        VaultCsv.parse(csv.toByteArray(Charsets.UTF_8), 1_000L) { "%032x".format(++n) }

    @Test fun dasarBraveDenganNote() {
        val r = parse("name,url,username,password,note\nGitHub,https://github.com/login?x=1,dumul,rahasia,catatan\n")!!
        assertEquals(0, r.skipped)
        val e = r.entries.single()
        assertEquals("GitHub", e.title)
        assertEquals("https://github.com", e.origin)
        assertEquals("dumul", e.username)
        assertEquals("rahasia", e.password)
        assertEquals("catatan", e.notes)
        assertEquals(1_000L, e.createdAt)
    }

    @Test fun passwordKomaKutipNewlineSpasiUnicodeUtuh() {
        val r = parse("name,url,username,password\nA,https://a.com,u,\"p,a\"\"s\ns ü \"\n")!!
        assertEquals("p,a\"s\ns ü ", r.entries.single().password)
    }

    @Test fun bomCrlfHeaderAcakTanpaNote() {
        val csv = "\uFEFFpassword,username,url,name\r\nsandi, user ,https://b.com/path,B\r\n"
        val e = parse(csv)!!.entries.single()
        assertEquals("B", e.title)
        assertEquals("user", e.username)
        assertEquals("https://b.com", e.origin)
        assertEquals("", e.notes)
    }

    @Test fun httpAndroidTanpaSkema() {
        val r = parse(
            "name,url,username,password,note\n" +
                "Lama,http://lama.com/login,u1,p1,halo\n" +
                "App,android://com.contoh.app/,u2,p2,\n" +
                "Polos,contoh.com/login,u3,p3,\n",
        )!!
        assertEquals(3, r.entries.size)
        assertNull(r.entries[0].origin)
        assertTrue(r.entries[0].notes.contains("http://lama.com/login"))
        assertTrue(r.entries[0].notes.contains("halo"))
        assertNull(r.entries[1].origin)
        assertTrue(r.entries[1].notes.contains("android://com.contoh.app/"))
        assertEquals("https://contoh.com", r.entries[2].origin)
    }

    @Test fun namaKosongJadiHost() {
        val e = parse("name,url,username,password\n,https://sub.contoh.com/x,u,p\n")!!.entries.single()
        assertEquals("sub.contoh.com", e.title)
    }

    @Test fun barisRusakDilewatiTerhitung() {
        val r = parse(
            "name,url,username,password\n" +
                "Ok,https://a.com,u,p\n" +
                "Kurang,https://a.com,u\n" +
                "Kosong,https://a.com,u,\n" +
                "${"x".repeat(201)},https://a.com,u,p\n" +
                "\n",
        )!!
        assertEquals(1, r.entries.size)
        assertEquals(3, r.skipped)
    }

    @Test fun barisTerakhirTanpaPenutupDilewati() {
        val r = parse("name,url,username,password\nA,https://a.com,u,p1\nB,https://b.com,u,p2")!!
        assertEquals(1, r.entries.size)
        assertEquals(1, r.skipped)
    }

    @Test fun bukanCsvPasswordNull() {
        assertNull(parse("foo,bar\n1,2\n"))
        assertNull(parse(""))
        assertNull(VaultCsv.parse(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41), 0L))
    }

    @Test fun idBaruBerbedaTiapEntri() {
        val r = parse("name,url,username,password\nA,https://a.com,u,p\nB,https://b.com,u,p\n")!!
        assertEquals(2, r.entries.map { it.id }.toSet().size)
        assertTrue(r.entries.all { it.problem() == null })
    }

    @Test fun kutipTakTertutupBarisTerakhirDilewati() {
        val r = parse(
            "name,url,username,password\n" +
                "A,https://a.example,u1,sandi-a\n" +
                "B,https://b.example,u2,\"sandi-terpotong"
        )!!
        assertEquals(1, r.entries.size)
        assertEquals("sandi-a", r.entries[0].password)
        assertEquals(1, r.skipped)
    }

    @Test fun barisIdentikMasukSekali() {
        val r = parse(
            "name,url,username,password\n" +
                "A,https://a.example,u1,sandi-a\n" +
                "A,https://a.example,u1,sandi-a\n" +
                "A,https://a.example,u1,sandi-beda\n"
        )!!
        assertEquals(2, r.entries.size)
        assertEquals(1, r.skipped)
    }

    @Test fun kutipSendirianDiAkhirTidakMembuangBarisBagus() {
        val r = parse("name,url,username,password\nA,https://a.example,u1,sandi-a\n\"")!!
        assertEquals(1, r.entries.size)
        assertEquals(0, r.skipped)
    }
}
