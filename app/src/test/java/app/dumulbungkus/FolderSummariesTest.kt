package app.dumulbungkus

import app.dumulbungkus.download.FailedFile
import app.dumulbungkus.download.FolderSummaries
import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.media.HlsMark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.212 (Fase 3, murnikan [DownloadFlow], P2): pagar karakterisasi keputusan ringkasan Lanjutkan folder
 * ([FolderSummaries.tally]). Dikunci apa adanya (bukan aturan baru): urutan bukti, ukuran perkiraan, dan veto catatan basi.
 */
class FolderSummariesTest {
    private fun plain(name: String, size: Long) = FailedFile(name, RemoteFile("/$name", name, size, "https://c.example/$name"))
    private fun hls(name: String) = FailedFile(name, RemoteFile("/$name", name, 0L, HlsMark.mark("https://c.example/$name.m3u8"), sizeUnknown = true))

    /** Sumber bukti palsu: semua tidak tahu apa-apa kecuali yang diisi. */
    private class Evidence(
        val there: (String, Long) -> Boolean? = { _, _ -> false },
        val slow: (FailedFile) -> Boolean = { false },
        val stale: (FailedFile) -> Boolean = { false },
        val done: (FailedFile) -> Boolean = { false },
    ) {
        val calls = ArrayList<String>()
        val sizesAsked = HashMap<String, Long>()
        fun run(plan: List<FailedFile>) = FolderSummaries.tally(
            plan,
            there = { n, s -> calls += "there:$n"; sizesAsked[n] = s; there(n, s) },
            alreadyThere = { calls += "lazy:${it.name}"; slow(it) },
            ledgerStale = { calls += "stale:${it.name}"; stale(it) },
            ledgerDone = { calls += "done:${it.name}"; done(it) },
        )
    }

    @Test fun rencanaKosongSemuaNol() {
        val t = Evidence().run(emptyList())
        assertEquals(0, t.total); assertEquals(0, t.done); assertEquals(0L, t.remaining); assertEquals(0, t.fallback)
    }

    @Test fun adaDiFolderDihitungSelesaiDanSisaHanyaYangBelum() {
        val plan = listOf(plain("a", 10), plain("b", 20), plain("c", 30))
        val t = Evidence(there = { n, _ -> n != "b" }).run(plan)
        assertEquals(3, t.total)
        assertEquals(2, t.done)
        assertEquals(20L, t.remaining)
        assertEquals(0, t.fallback)
    }

    @Test fun isiFolderTakTerbacaJatuhKePemeriksaLambatDanDihitung() {
        val plan = listOf(plain("a", 10), plain("b", 20))
        val e = Evidence(there = { _, _ -> null }, slow = { it.name == "a" })
        val t = e.run(plan)
        assertEquals(1, t.done)
        assertEquals(20L, t.remaining)
        assertEquals(2, t.fallback)
    }

    @Test fun pemeriksaLambatTidakDipanggilKalauPembacaMenjawab() {
        val e = Evidence(there = { _, _ -> true })
        e.run(listOf(plain("a", 10)))
        assertTrue(e.calls.none { it.startsWith("lazy:") })
    }

    @Test fun catatanBasiMemvetoTebakanNamaDanUkuran() {
        // ada di folder menurut nama+ukuran, tapi catatan basi: tetap harus diunduh
        val e = Evidence(there = { _, _ -> true }, stale = { true })
        val t = e.run(listOf(plain("a", 10)))
        assertEquals(0, t.done)
        assertEquals(10L, t.remaining)
    }

    @Test fun catatanSelesaiMenghitungSudahAdaMeskiTidakAdaDiFolder() {
        val e = Evidence(there = { _, _ -> false }, done = { true })
        val t = e.run(listOf(plain("a", 10)))
        assertEquals(1, t.done)
        assertEquals(0L, t.remaining)
    }

    @Test fun catatanSelesaiMenyelamatkanYangDiveto() {
        // ada + basi (veto) tapi ledgerDone benar: tetap dianggap ada (rumus: (have && !stale) || done)
        val e = Evidence(there = { _, _ -> true }, stale = { true }, done = { true })
        assertEquals(1, e.run(listOf(plain("a", 10))).done)
    }

    @Test fun ukuranPerkiraanDitanyakanSebagaiNol() {
        val e = Evidence()
        e.run(listOf(hls("v"), plain("a", 77)))
        assertEquals(0L, e.sizesAsked["v"])
        assertEquals(77L, e.sizesAsked["a"])
    }

    @Test fun urutanBuktiDanHubunganSingkatDikunci() {
        // belum ada: ledgerStale tidak ditanya, langsung ledgerDone
        val e1 = Evidence(there = { _, _ -> false })
        e1.run(listOf(plain("a", 1)))
        assertEquals(listOf("there:a", "done:a"), e1.calls)
        // ada dan tidak basi: ledgerDone tidak ditanya
        val e2 = Evidence(there = { _, _ -> true })
        e2.run(listOf(plain("a", 1)))
        assertEquals(listOf("there:a", "stale:a"), e2.calls)
        // ada tapi basi: ledgerDone ditanya
        val e3 = Evidence(there = { _, _ -> true }, stale = { true })
        e3.run(listOf(plain("a", 1)))
        assertEquals(listOf("there:a", "stale:a", "done:a"), e3.calls)
    }
}
