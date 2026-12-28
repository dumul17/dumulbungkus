package app.dumulbungkus

import app.dumulbungkus.browser.tools.BarDefaults
import app.dumulbungkus.browser.tools.FbTrackBook
import app.dumulbungkus.browser.tools.HitBook
import app.dumulbungkus.browser.tools.RequestHeaders
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.browser.tools.TabRange
import app.dumulbungkus.browser.tab.FbTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.265: batas geser tab, bawaan bar, daftar trek FB, batas temuan, dan rakitan header dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class BrowserBookkeepingTest {
    // ---------- TabRange ----------
    @Test fun geserDiTengahBolehDuaArah() {
        assertTrue(TabRange.canMove(1, 3, -1))
        assertTrue(TabRange.canMove(1, 3, 1))
    }

    @Test fun geserDiUjungTidakBerputar() {
        assertFalse(TabRange.canMove(0, 3, -1))
        assertFalse(TabRange.canMove(2, 3, 1))
    }

    @Test fun satuTabAtauKosongTidakBisaGeser() {
        assertFalse(TabRange.canMove(0, 1, 1))
        assertFalse(TabRange.canMove(0, 1, -1))
        assertFalse(TabRange.canMove(0, 0, 1))
    }

    // ---------- BarDefaults ----------
    @Test fun bawaanBarHanyaKembaliDanMajuYangTampil() {
        assertEquals(listOf("tab", "menu"), BarDefaults.hidden(listOf("kembali", "maju", "tab", "menu")))
    }

    @Test fun idBaruTersembunyiDanUrutanDijaga() {
        assertEquals(listOf("b", "a", "c"), BarDefaults.hidden(listOf("b", "maju", "a", "kembali", "c")))
        assertEquals(emptyList<String>(), BarDefaults.hidden(emptyList()))
    }

    // ---------- FbTrackBook ----------
    @Test fun trekBaruDapatUrutanBerlanjut() {
        val l = ArrayList<FbTrack>()
        assertEquals(1, FbTrackBook.offer(l, "u1", "k1", false, "720p", 10)!!.seq)
        assertEquals(2, FbTrackBook.offer(l, "u2", "k2", true, "audio", 10)!!.seq)
        assertEquals(listOf("k1", "k2"), l.map { it.key })
    }

    @Test fun kunciKembarDitolakTanpaMengubahDaftar() {
        val l = ArrayList<FbTrack>()
        FbTrackBook.offer(l, "u1", "k1", false, "720p", 10)
        assertNull(FbTrackBook.offer(l, "u1-lain", "k1", true, "lain", 10))
        assertEquals(1, l.size)
        assertEquals("u1", l[0].url)
    }

    @Test fun yangTertuaDibuangDanUrutanTetapBerlanjut() {
        val l = ArrayList<FbTrack>()
        for (i in 1..3) FbTrackBook.offer(l, "u$i", "k$i", false, "l", 2)
        assertEquals(listOf("k2", "k3"), l.map { it.key })
        assertEquals(4, FbTrackBook.offer(l, "u4", "k4", false, "l", 2)!!.seq)
        assertEquals(listOf("k3", "k4"), l.map { it.key })
    }

    @Test fun kunciYangSudahTerbuangBolehMasukLagi() {
        val l = ArrayList<FbTrack>()
        for (i in 1..3) FbTrackBook.offer(l, "u$i", "k$i", false, "l", 2)
        assertNotNull(FbTrackBook.offer(l, "u1", "k1", false, "l", 2))
    }

    // ---------- HitBook ----------
    private fun hit(i: Int) = SniffHit("url$i", SniffKind.VIDEO, "", "key$i", i)

    private fun book(n: Int): LinkedHashMap<String, SniffHit> {
        val m = LinkedHashMap<String, SniffHit>()
        for (i in 1..n) m["key$i"] = hit(i)
        return m
    }

    @Test fun temuanDiBawahBatasTidakDisentuh() {
        val hits = book(3)
        val posted = hashSetOf("url1", "key1")
        HitBook.trim(hits, posted, 3, 600)
        assertEquals(listOf("key1", "key2", "key3"), hits.keys.toList())
        assertEquals(setOf("url1", "key1"), posted)
    }

    @Test fun temuanTertuaDibuangBesertaAlamatDanKunciPosting() {
        val hits = book(4)
        val posted = hashSetOf("url1", "key1", "url2", "key2", "url3", "url4")
        HitBook.trim(hits, posted, 2, 600)
        assertEquals(listOf("key3", "key4"), hits.keys.toList())
        assertEquals(setOf("url3", "url4"), posted)
    }

    @Test fun postingMelebihiBatasDikosongkanTepatDiAtasBatas() {
        val sama = hashSetOf("a", "b", "c")
        HitBook.trim(book(1), sama, 5, 3)
        assertEquals(3, sama.size)
        val lebih = hashSetOf("a", "b", "c", "d")
        HitBook.trim(book(1), lebih, 5, 3)
        assertTrue(lebih.isEmpty())
    }

    // ---------- RequestHeaders ----------
    @Test fun urutanKunciUaRefererCookie() {
        val h = RequestHeaders.compose("UA", "https://ref/", "https://page/", emptyMap(), "a=b")
        assertEquals(listOf("User-Agent", "Referer", "Cookie"), h.keys.toList())
        assertEquals("https://ref/", h["Referer"])
        assertEquals("a=b", h["Cookie"])
    }

    @Test fun refererKosongMemakaiHalamanDanKeduanyaKosongTanpaReferer() {
        assertEquals("https://page/", RequestHeaders.compose("UA", "", "https://page/", emptyMap(), null)["Referer"])
        assertFalse(RequestHeaders.compose("UA", "", "", emptyMap(), null).containsKey("Referer"))
    }

    @Test fun headerFrameMenimpaRefererDiTempatnyaDanMenambahOrigin() {
        val frame = linkedMapOf("Referer" to "https://player/", "Origin" to "https://player")
        val h = RequestHeaders.compose("UA", "https://page/", "https://page/", frame, "a=b")
        assertEquals(listOf("User-Agent", "Referer", "Origin", "Cookie"), h.keys.toList())
        assertEquals("https://player/", h["Referer"])
    }

    @Test fun cookieKosongAtauNullTidakDikirim() {
        assertFalse(RequestHeaders.compose("UA", "r", "p", emptyMap(), null).containsKey("Cookie"))
        assertFalse(RequestHeaders.compose("UA", "r", "p", emptyMap(), "").containsKey("Cookie"))
    }

    // v0.36.685: isi tiap sumber utuh (duplikat nama dalam satu string tidak dirapikan,
    // urutan path spesifik browser dijaga), asal hanya menambah nama yang belum ada,
    // __Host- asal dilewati, nilai ber-"=" utuh
    @Test fun cookieGabunganTujuanMenangAsalMelengkapi() {
        assertEquals(
            "sesi=lama; sesi=tujuan; lain=asal; token=a=b=c",
            RequestHeaders.cookieGabungan(listOf("sesi=lama; sesi=tujuan", "sesi=asal; lain=asal; token=a=b=c")),
        )
        assertEquals("sesi=asal", RequestHeaders.cookieGabungan(listOf(null, "", "sesi=asal")))
        assertEquals(
            "sesi=tujuan",
            RequestHeaders.cookieGabungan(listOf("sesi=tujuan", "__Host-sesi=asal; sesi=asal")),
        )
        assertEquals(
            "__Host-sesi=tujuan",
            RequestHeaders.cookieGabungan(listOf("__Host-sesi=tujuan", "__Host-sesi=asal")),
        )
        assertNull(RequestHeaders.cookieGabungan(listOf(null, "", "tanpa-sama-dengan")))
    }

    // v0.36.685: asal hanya boleh sesama situs dan tidak turun HTTPS ke HTTP
    @Test fun cookieAsalHanyaSesamaSitusTanpaDowngrade() {
        val sesama: (String, String) -> Boolean = { a, b -> (a == "meta.com" || a.endsWith(".meta.com")) && (b == "meta.com" || b.endsWith(".meta.com")) }
        assertTrue(RequestHeaders.cookieAsalBoleh(
            "https://bigzipfiles.accountscenter.meta.com/file.zip",
            "https://accountscenter.meta.com/download",
            sesama,
        ))
        assertFalse(RequestHeaders.cookieAsalBoleh(
            "https://bigzipfiles.accountscenter.meta.com/file.zip",
            "https://situs-lain.example/download",
            sesama,
        ))
        assertFalse(RequestHeaders.cookieAsalBoleh(
            "http://bigzipfiles.accountscenter.meta.com/file.zip",
            "https://accountscenter.meta.com/download",
            sesama,
        ))
        assertFalse(RequestHeaders.cookieAsalBoleh("https://meta.com/file.zip", "", sesama))
        assertFalse(RequestHeaders.cookieAsalBoleh("", "https://accountscenter.meta.com/", sesama))
    }
}
