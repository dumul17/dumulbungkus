package app.dumulbungkus.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.400 (password manager, batch 5 capture): parse payload, klasifikasi, pending multi-langkah, dan rem prompt. */
class CaptureClassifyTest {
    private fun entry(origin: String?, username: String, password: String, title: String = "t", notes: String = "") =
        VaultEntry("0123456789abcdef0123456789abcdef", title, origin, username, password, notes, 1L, 2L)

    @Test fun payloadLoginSahDanUsernameDiTrimPasswordTidak() {
        val c = CapturePayload.parse("""{"k":"login","u":"  a@b.c ","p":" rahasia "}""")!!
        assertEquals(CaptureKind.LOGIN, c.kind)
        assertEquals("a@b.c", c.username)
        assertEquals(" rahasia ", c.password)
    }

    @Test fun payloadBaruDanUsernameSaja() {
        assertEquals(CaptureKind.NEW, CapturePayload.parse("""{"k":"new","u":"a","p":"x"}""")!!.kind)
        val u = CapturePayload.parse("""{"k":"user","u":"a@b.c","p":""}""")!!
        assertEquals(CaptureKind.USERNAME_ONLY, u.kind)
        assertEquals("", u.password)
    }

    @Test fun payloadFokusBlurTanpaNilai() {
        assertEquals(CaptureKind.FOCUS, CapturePayload.parse("""{"k":"focus","u":"","p":""}""")!!.kind)
        assertEquals(CaptureKind.BLUR, CapturePayload.parse("""{"k":"blur","u":"","p":""}""")!!.kind)
        // sinyal fokus tidak boleh menyelundupkan nilai
        assertNull(CapturePayload.parse("""{"k":"focus","u":"a","p":""}"""))
        assertNull(CapturePayload.parse("""{"k":"blur","u":"","p":"x"}"""))
    }

    @Test fun payloadEscapeUnicodeDanKutip() {
        val c = CapturePayload.parse("""{"k":"login","u":"a\"b","p":"x\\y\nzé"}""")!!
        assertEquals("a\"b", c.username)
        assertEquals("x\\y\nzé", c.password)
    }

    @Test fun payloadKlaimOriginDitolak() {
        // origin tidak pernah dibaca dari payload; kunci asing = bentuk bukan kiriman skrip kita
        assertNull(CapturePayload.parse("""{"k":"login","u":"a","p":"x","origin":"https://jahat.example"}"""))
    }

    @Test fun payloadRusakDitolak() {
        assertNull(CapturePayload.parse(""))
        assertNull(CapturePayload.parse("bukan json"))
        assertNull(CapturePayload.parse("""{"k":"login","u":"a"}"""))
        assertNull(CapturePayload.parse("""{"k":"login","u":"a","p":"x"}sisa"""))
        assertNull(CapturePayload.parse("""{"k":"login","k":"new","u":"a","p":"x"}""")) // duplikat
        assertNull(CapturePayload.parse("""{"k":"login","u":1,"p":"x"}""")) // bukan string
        assertNull(CapturePayload.parse("""{"k":"aneh","u":"a","p":"x"}"""))
        assertNull(CapturePayload.parse("""{"k":"login","u":"a","p":""}""")) // password kosong bukan login
        assertNull(CapturePayload.parse("""{"k":"user","u":"","p":""}"""))
        assertNull(CapturePayload.parse("""{"k":"user","u":"a","p":"x"}""")) // langkah username tidak membawa password
    }

    @Test fun payloadMelebihiBatasEntriDitolakUtuh() {
        val user = "u".repeat(VaultEntry.MAX_USERNAME + 1)
        val pass = "p".repeat(VaultEntry.MAX_PASSWORD + 1)
        assertNull(CapturePayload.parse("""{"k":"login","u":"$user","p":"x"}"""))
        assertNull(CapturePayload.parse("""{"k":"login","u":"a","p":"$pass"}"""))
        assertNull(CapturePayload.parse("x".repeat(CapturePayload.MAX_MESSAGE + 1)))
        // tepat di batas masih sah
        val okUser = "u".repeat(VaultEntry.MAX_USERNAME)
        val okPass = "p".repeat(VaultEntry.MAX_PASSWORD)
        assertTrue(CapturePayload.parse("""{"k":"login","u":"$okUser","p":"$okPass"}""") != null)
    }

    @Test fun klasifikasiSamaPersisTanpaPrompt() {
        val entries = listOf(entry("https://example.com", "a@b.c", "x"))
        assertTrue(CaptureClassify.classify(entries, "https://example.com", "a@b.c", "x") is CaptureClass.Same)
    }

    @Test fun klasifikasiDuplikatDinilaiDariSemua() {
        val entries = listOf(
            entry("https://example.com", "a@b.c", "lama"),
            entry("https://example.com", "a@b.c", "x"),
        )
        assertTrue(CaptureClassify.classify(entries, "https://example.com", "a@b.c", "x") is CaptureClass.Same)
    }

    @Test fun klasifikasiPasswordBedaJadiPerbarui() {
        val lama = entry("https://example.com", "a@b.c", "lama", title = "Judulku", notes = "catatan")
        val cls = CaptureClassify.classify(listOf(lama), "https://example.com", "a@b.c", "baru")
        assertTrue(cls is CaptureClass.Update)
        assertEquals(lama, (cls as CaptureClass.Update).entry) // judul/catatan/id lama dipertahankan jalur update
    }

    @Test fun klasifikasiUsernameAtauOriginBaru() {
        val entries = listOf(entry("https://example.com", "a@b.c", "x"))
        assertTrue(CaptureClassify.classify(entries, "https://example.com", "lain@b.c", "x") is CaptureClass.New)
        assertTrue(CaptureClassify.classify(entries, "https://lain.example", "a@b.c", "x") is CaptureClass.New)
        // subdomain tidak berbagi entri: origin persis
        assertTrue(CaptureClassify.classify(entries, "https://accounts.example.com", "a@b.c", "x") is CaptureClass.New)
        // username case-sensitive, konsisten VaultMerge
        assertTrue(CaptureClassify.classify(entries, "https://example.com", "A@b.c", "x") is CaptureClass.New)
        // entri tanpa origin tidak pernah cocok
        assertTrue(
            CaptureClassify.classify(listOf(entry(null, "a@b.c", "x")), "https://example.com", "a@b.c", "x") is CaptureClass.New,
        )
    }

    @Test fun judulDariHostOrigin() {
        assertEquals("example.com", CaptureClassify.titleFor("https://example.com"))
        assertEquals("accounts.example.com", CaptureClassify.titleFor("https://accounts.example.com:8443"))
    }

    @Test fun pendingMenempelHanyaTabDanOriginSama() {
        val p = PendingUsernames(ttlMs = 60_000)
        p.put(tabKey = 1L, origin = "https://example.com", username = "a@b.c", now = 1_000)
        assertNull(p.take(2L, "https://example.com", 2_000)) // tab lain
        assertNull(p.take(1L, "https://lain.example", 2_000)) // origin lain tidak boleh menempel
        assertEquals("a@b.c", p.take(1L, "https://example.com", 2_000))
        assertNull(p.take(1L, "https://example.com", 2_000)) // sekali pakai
    }

    @Test fun pendingKedaluwarsaDanBatalPindahOrigin() {
        val p = PendingUsernames(ttlMs = 60_000)
        p.put(1L, "https://example.com", "a@b.c", now = 0)
        assertNull(p.take(1L, "https://example.com", now = 60_001))
        p.put(1L, "https://example.com", "a@b.c", now = 0)
        p.cancelOtherOrigins(1L, keepOrigin = "https://lain.example")
        assertNull(p.take(1L, "https://example.com", now = 1_000))
        p.put(1L, "https://example.com", "a@b.c", now = 0)
        p.cancelOtherOrigins(1L, keepOrigin = "https://example.com") // multi-langkah origin sama: tetap
        assertEquals("a@b.c", p.take(1L, "https://example.com", now = 1_000))
    }

    @Test fun muteSesudahTolakPerOriginUsername() {
        val g = CapturePromptGate(muteMs = 10_000)
        assertFalse(g.isMuted("https://example.com", "a@b.c", now = 0))
        g.mute("https://example.com", "a@b.c", now = 0)
        assertTrue(g.isMuted("https://example.com", "a@b.c", now = 9_999))
        assertFalse(g.isMuted("https://example.com", "lain@b.c", now = 9_999))
        assertFalse(g.isMuted("https://lain.example", "a@b.c", now = 9_999))
        assertFalse(g.isMuted("https://example.com", "a@b.c", now = 10_000)) // kedaluwarsa
    }

    @Test fun batasLajuPromptGlobal() {
        val g = CapturePromptGate(maxPrompts = 3, windowMs = 60_000)
        assertTrue(g.allowPrompt(0))
        assertTrue(g.allowPrompt(1_000))
        assertTrue(g.allowPrompt(2_000))
        assertFalse(g.allowPrompt(3_000)) // spam prompt halaman jahat tertahan
        assertTrue(g.allowPrompt(60_001)) // jendela lewat
        // v0.36.561 M1: canPrompt mengintip tanpa menghitung, jatah habis terbaca sebelum baca entri
        val h = CapturePromptGate(maxPrompts = 2, windowMs = 60_000)
        assertTrue(h.canPrompt(0))
        assertTrue(h.canPrompt(0)) // intip dua kali tidak menghabiskan jatah
        assertTrue(h.allowPrompt(0))
        assertTrue(h.canPrompt(1_000))
        assertTrue(h.allowPrompt(1_000))
        assertFalse(h.canPrompt(2_000))
        assertTrue(h.canPrompt(60_001))
    }

    @Test fun batasKlasifikasiKandidatSame() {
        // v0.36.569 sisa M1: kandidat Same tidak mengonsumsi jatah prompt, rem klasifikasi yang menahan
        val g = CapturePromptGate(maxPrompts = 3, windowMs = 60_000, maxClassify = 2)
        assertTrue(g.allowClassify(0))
        assertTrue(g.allowClassify(1_000))
        assertFalse(g.allowClassify(2_000)) // salin entri berulang tertahan
        assertTrue(g.canPrompt(2_000)) // jatah prompt tidak ikut habis oleh klasifikasi
        assertTrue(g.allowClassify(60_001)) // jendela lewat
    }
}
