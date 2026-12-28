package app.dumulbungkus

import app.dumulbungkus.browser.tools.PopupBorn
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.437 (popup B): tiap pagar penutupan otomatis tab popup dikunci sebagai satu baris, supaya tidak ada yang bocor ke tab milik user. */
class PopupBornTest {
    private fun close(
        born: Boolean = true,
        redirect: Boolean = true,
        gesture: Boolean = false,
        back: Boolean = false,
        baseEmpty: Boolean = true,
        tabs: Int = 2,
        current: Boolean = true,
        age: Long = 1_000L,
    ) = PopupBorn.shouldClose(born, redirect, gesture, back, baseEmpty, tabs, current, age)

    @Test fun kasusUtamaDitutup() = assertTrue(close())

    @Test fun bukanTabPopupTidakDitutup() = assertFalse(close(born = false))

    @Test fun bukanLompatanServerTidakDitutup() = assertFalse(close(redirect = false))

    @Test fun adaKetukanTidakDitutup() = assertFalse(close(gesture = true))

    @Test fun sudahAdaRiwayatTidakDitutup() {
        assertFalse(close(back = true))
        assertFalse(close(baseEmpty = false))
    }

    @Test fun tabTunggalTidakDitutup() {
        assertFalse(close(tabs = 1))
        assertFalse(close(tabs = 0))
    }

    @Test fun bukanTabAktifTidakDitutup() = assertFalse(close(current = false))

    @Test fun umurDipagari() {
        assertTrue(close(age = 0L))
        assertTrue(close(age = PopupBorn.MAX_AGE_MS))
        assertFalse(close(age = PopupBorn.MAX_AGE_MS + 1))
        assertFalse(close(age = -1L))
    }

    @Test fun umurMaksimumLimaBelasDetik() = assertEquals(15_000L, PopupBorn.MAX_AGE_MS)

    @Test fun pencabutPenanda() {
        assertTrue(PopupBorn.settledBy(isRedirect = false, hasGesture = false)) // navigasi utama bukan lompatan server
        assertTrue(PopupBorn.settledBy(isRedirect = false, hasGesture = true))
        assertTrue(PopupBorn.settledBy(isRedirect = true, hasGesture = true)) // ketukan user
        assertFalse(PopupBorn.settledBy(isRedirect = true, hasGesture = false)) // hop server sah: penanda bertahan
    }

    // ---------- pagar sumber ----------

    private fun teks(vararg jalur: String): String {
        val akar = checkNotNull(AkarSumber.folderOrNull(jalur[0]))
        return File(akar, jalur.drop(1).joinToString("/")).readText()
    }

    @Test fun penandaTidakIkutDisimpan() {
        val store = teks("browser", "tab", "BrowserStore.kt")
        // satu-satunya kemunculan: deklarasi field (dan komentarnya); saveTabs/restoreTabs tidak menyentuhnya
        val kode = store.lines().filterNot { it.trim().startsWith("*") || it.trim().startsWith("/*") || it.trim().startsWith("//") }
        assertEquals(1, kode.count { "popupBornAt" in it })
    }

    @Test fun penandaDipasangSesudahCekPenuh() {
        val ops = teks("browser", "tab", "TabOps.kt")
        val full = ops.indexOf("BrowserStore.tabs.size >= BrowserStore.MAX_TABS")
        val mark = ops.indexOf("it.popupBornAt = SystemClock.elapsedRealtime()")
        assertTrue("cek penuh harus lebih dulu", full in 0 until mark)
        assertEquals(1, Regex("""popupBornAt = SystemClock""").findAll(ops).count())
    }

    @Test fun hanyaJalurPopupMemasangPenanda() {
        val act = teks("browser", "BrowserActivity.kt")
        assertEquals(1, Regex("""popup = true""").findAll(act).count())
        // v0.36.521: jalur popup lewat openPopupTab (snapshot jejak pembuka), penandanya tetap hanya di situ
        assertTrue(act.contains("override fun openTab(url: String, openerKey: Int, incognito: Boolean, gen: Int) = openPopupTab(url, openerKey, incognito, gen)"))
        assertTrue(act.contains("tabOps.newTab(url, fromLink = true, incognito = incognito, popup = true)"))
        // menu tahan-lama dan tombol Buka popup yang ditahan (keputusan eksplisit user) tidak bertanda
        assertTrue(act.contains("openTab = { url, incog -> tabOps.newTab(url, fromLink = true, incognito = incog) }"))
        assertTrue(act.contains("override fun openBlocked(url: String, incognito: Boolean) = tabOps.newTab(url, fromLink = true, incognito = incognito)"))
        assertTrue(act.contains("tabOps.newTab(u, fromLink = true, incognito = lastBlockedPopupIncognito)"))
    }

    @Test fun hanyaBlokYangMenutupDanTahanTidak() {
        val nav = teks("browser", "page", "NavGuard.kt")
        assertEquals(1, Regex("""host\.adHopBlocked\(""").findAll(nav).count())
        val blok = nav.indexOf("\"BLOK\", incognito = host.incognito)")
        val tutup = nav.indexOf("host.adHopBlocked(")
        val tahan = nav.indexOf("NavVerdict.Hasil.TAHAN")
        assertTrue("dipanggil sesudah catatan BLOK", blok in 0 until tutup)
        assertTrue("TAHAN tidak menutup tab", tutup < tahan)
        // pencabut dinilai sebelum BLOK
        assertTrue(nav.indexOf("host.popupSettled(view)") in 0 until nav.indexOf("AdBlock.shouldBlock(u, host.pageHost)"))
    }

    @Test fun penutupanTidakSinkronDiCallbackWebView() {
        val ops = teks("browser", "tab", "TabOps.kt")
        val fn = ops.substring(ops.indexOf("fun closeBornPopup"), ops.indexOf("fun canSwipeTab"))
        assertTrue(fn.indexOf("Handler(Looper.getMainLooper()).post") in 0 until fn.indexOf("closeTab(i, undoable = false)"))
    }

    @Test fun halamanPertamaSelesaiMencabutPenanda() {
        val ev = teks("browser", "page", "PageEvents.kt")
        assertTrue(ev.contains("host.curTab().popupBornAt = 0L"))
    }
}
