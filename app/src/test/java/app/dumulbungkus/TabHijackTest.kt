package app.dumulbungkus

import app.dumulbungkus.browser.tools.TabHijack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.520: bajak tab asal sesudah popup TAB (popunder) ditahan sempit; ketukan user dan pagar konteks tetap lolos. */
class TabHijackTest {
    private fun hostOf(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase().removePrefix("www.")

    private fun sameSite(a: String, b: String): Boolean =
        a.split('.').takeLast(2) == b.split('.').takeLast(2)

    private fun held(
        t: TabHijack,
        url: String = "https://go.gasipedibexide.com/smarpup/abc",
        key: Int = 1,
        gesture: Boolean = false,
        enabled: Boolean = true,
        nowMs: Long = 13_000,
        allowed: Set<String> = emptySet(),
        never: Set<String> = emptySet(),
        trusted: Set<String> = emptySet(),
        share: Boolean = false,
    ): Boolean = t.held(
        key, url, gesture, enabled, nowMs, ::hostOf, ::sameSite,
        { it in allowed }, { it in never }, { it in trusted }, { share },
    )

    private fun sesudahPopup(): TabHijack = TabHijack().also { it.notePopupTab(1, "eporner.com", 10_000) }

    @Test fun bajakanLapanganDitahan() {
        // popup TAB ke video satu situs, 3 detik kemudian tab asal lompat ke redirector lintas situs tanpa gestur
        assertTrue(held(sesudahPopup()))
    }

    @Test fun ketukanUserBerikutnyaLolos() {
        assertFalse(held(sesudahPopup(), gesture = true))
    }

    @Test fun satuSitusLolos() {
        assertFalse(held(sesudahPopup(), url = "https://www.eporner.com/video-lain/"))
        assertFalse(held(sesudahPopup(), url = "https://cdn.eporner.com/x"))
    }

    @Test fun jendelaSepuluhDetikBatasInklusif() {
        val t = sesudahPopup()
        assertTrue(held(t, nowMs = 10_000 + TabHijack.WINDOW_MS))
        assertFalse(held(t, nowMs = 10_000 + TabHijack.WINDOW_MS + 1))
        // entri kedaluwarsa dibuang: jam yang sama tidak menahan lagi
        assertFalse(held(t, nowMs = 10_000 + TabHijack.WINDOW_MS))
    }

    @Test fun tabLainDanTanpaPopupLolos() {
        assertFalse(held(sesudahPopup(), key = 2))
        assertFalse(held(TabHijack()))
    }

    @Test fun saklarMatiLolos() {
        assertFalse(held(sesudahPopup(), enabled = false))
    }

    @Test fun pagarKonteksLolos() {
        assertFalse(held(sesudahPopup(), allowed = setOf("eporner.com")))
        assertFalse(held(sesudahPopup(), allowed = setOf("go.gasipedibexide.com")))
        assertFalse(held(sesudahPopup(), never = setOf("go.gasipedibexide.com")))
        assertFalse(held(sesudahPopup(), trusted = setOf("go.gasipedibexide.com")))
        assertFalse(held(sesudahPopup(), trusted = setOf("eporner.com")))
        assertFalse(held(sesudahPopup(), share = true))
    }

    @Test fun jamMundurLolosDanPopupBerikutnyaMemperbarui() {
        val t = sesudahPopup()
        assertFalse(held(t, nowMs = 9_000))
        t.notePopupTab(1, "eporner.com", 50_000)
        assertTrue(held(t, nowMs = 50_000 + TabHijack.WINDOW_MS))
    }

    @Test fun attachTanpaCatatanNoOp() {
        // gerbang 520 tertutup (tidak ada catatan): jejak tidak ditempel, popup normal tidak berubah
        val t = TabHijack()
        assertFalse(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        assertEquals(null, t.peekWarisan(1))
        // catatan ada tapi tab tujuan belum lahir (tab penuh): belum ada warisan
        val t2 = sesudahPopup()
        assertEquals(null, t2.peekWarisan(1))
    }

    @Test fun peekWarisanTidakMengonsumsiForgetMenghapus() {
        val t = sesudahPopup()
        val jejak = listOf("https://eporner.com/", "https://www.eporner.com/video-a/")
        assertTrue(t.attachDestination(1, 2, jejak))
        assertEquals(2, t.peekWarisan(1)?.destKey)
        assertEquals(jejak, t.peekWarisan(1)?.trail)
        // peek tidak mengonsumsi: pengawasan tetap menahan kalau penutupan batal
        assertTrue(held(t))
        t.forget(1)
        assertEquals(null, t.peekWarisan(1))
        assertFalse(held(t))
    }

    @Test fun popupBerikutnyaMenghapusWarisanLama() {
        val t = sesudahPopup()
        assertTrue(t.attachDestination(1, 2, listOf("https://eporner.com/")))
        t.notePopupTab(1, "eporner.com", 50_000)
        assertEquals(null, t.peekWarisan(1))
    }

    @Test fun bolehTutupPagarSempit() {
        assertTrue(TabHijack.bolehTutup(2, true, true, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(1, true, true, samaTab = false, samaPenyamaran = true)) // tab terakhir
        assertFalse(TabHijack.bolehTutup(2, false, true, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(2, true, false, samaTab = false, samaPenyamaran = true))
        assertFalse(TabHijack.bolehTutup(2, true, true, samaTab = true, samaPenyamaran = true)) // tab penuh: tujuan = asal
        assertFalse(TabHijack.bolehTutup(2, true, true, samaTab = false, samaPenyamaran = false)) // jejak tidak menyeberang mode
    }

    @Test fun gabungJejakUrutanSaringDanPotong() {
        val jejak = listOf("https://a.example/", "https://a.example/", "data:text/html,x", "https://b.example/")
        val tujuan = listOf("https://b.example/", "https://c.example/")
        // jejak pembuka dulu, kembaran berurutan dan non-http dibuang
        assertEquals(
            listOf("https://a.example/", "https://b.example/", "https://c.example/"),
            TabHijack.gabungJejak(jejak, tujuan, 30),
        )
        // potong dari depan: halaman pembuka (ujung jejak) dan daftar tujuan terbaru yang bertahan
        assertEquals(
            listOf("https://b.example/", "https://c.example/"),
            TabHijack.gabungJejak(jejak, tujuan, 2),
        )
    }

    @Test fun gabungJejakKosongDanMaxNol() {
        assertEquals(listOf("https://c.example/"), TabHijack.gabungJejak(emptyList(), listOf("https://c.example/"), 30))
        assertEquals(emptyList<String>(), TabHijack.gabungJejak(listOf("https://a.example/"), emptyList(), 0))
        assertEquals("BAJAK-TUTUP", TabHijack.CLOSE_LABEL)
    }

    @Test fun hostPembukaKosongTidakDicatatDanLabelTetap() {
        val t = TabHijack()
        t.notePopupTab(1, "", 10_000)
        assertFalse(held(t))
        assertEquals("TAHAN-BAJAK", TabHijack.LABEL)
        assertEquals(10_000L, TabHijack.WINDOW_MS)
    }
}
