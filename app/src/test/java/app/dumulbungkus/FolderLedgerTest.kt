package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.159 (audit #3): catatan permanen "sudah diunduh ke folder ini" menggantikan tebakan dari ukuran. */
class FolderLedgerTest {
    private class MemStore : FolderLedger.Store {
        val m = LinkedHashMap<String, String>()
        override fun get(key: String) = m[key]
        override fun put(key: String, value: String) { m[key] = value }
        override fun remove(key: String) { m.remove(key) }
        override fun all(): Map<String, String> = LinkedHashMap(m)
    }

    private fun key(path: String = "/a.mp4", size: Long = 1000L, est: Boolean = false, name: String = "a.mp4", link: String = "k1", tree: String = "content://tree/1") =
        FolderLedger.key(tree, link, path, size, est, name)

    @Test fun sameSizeWithoutRecordIsNotDone() {
        // ukuran kebetulan sama + `a (2).mp4` di folder, tapi tidak ada catatan: tidak dilewati
        val st = MemStore()
        assertFalse(FolderLedger.done(st, key()) { leaf -> if (leaf == "a (2).mp4") 1000L else null })
    }

    @Test fun recordedAndPresentIsDone() {
        val st = MemStore()
        FolderLedger.record(st, key(), FolderLedger.Entry("a (2).mp4", 1000L, 1L))
        assertTrue(FolderLedger.done(st, key()) { if (it == "a (2).mp4") 1000L else null })
    }

    @Test fun staleRecordWithMissingOrChangedFileIsNotDone() {
        val st = MemStore()
        FolderLedger.record(st, key(), FolderLedger.Entry("a.mp4", 1000L, 1L))
        assertFalse(FolderLedger.done(st, key()) { null }) // dihapus user
        assertFalse(FolderLedger.done(st, key()) { 999L }) // diganti file lain
    }

    @Test fun estimatedSizeKeyIgnoresSizeSoHlsRedownloadMatches() {
        // HLS: perkiraan ukuran bergeser antar Cek, tapi identitasnya sama; file akhir (setelah jadi MP4) dicatat apa adanya
        val k1 = key(path = "/v (720p).ts", size = 5_000_000L, est = true, name = "v (720p).ts")
        val k2 = key(path = "/v (720p).ts", size = 5_100_000L, est = true, name = "v (720p).ts")
        assertEquals(k1, k2)
        val st = MemStore()
        FolderLedger.record(st, k1, FolderLedger.Entry("v (720p).mp4", 4_800_000L, 1L))
        assertTrue(FolderLedger.done(st, k2) { if (it == "v (720p).mp4") 4_800_000L else null })
    }

    @Test fun differentFilesQualitiesLinksAndFoldersDoNotClaimEachOther() {
        val base = key()
        assertNotEquals(base, key(path = "/b.mp4"))
        assertNotEquals(base, key(size = 1001L)) // ukuran pasti beda = file sumber lain
        assertNotEquals(base, key(path = "/a (1080p).ts", est = true))
        assertNotEquals(base, key(link = "k2"))
        assertNotEquals(base, key(tree = "content://tree/2"))
        assertNotEquals(base, key(name = "sub/a.mp4"))
    }

    @Test fun keyHoldsNoRawLinkOrFolder() {
        val k = key(link = "SECRETTOKEN", tree = "content://secret/tree")
        assertEquals(64, k.length)
        assertFalse(k.contains("SECRET", ignoreCase = true))
        assertTrue(k.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test fun pruneKeepsNewestAndDropsCorrupt() {
        val st = MemStore()
        st.put("bad", "bukan-catatan")
        for (i in 1..FolderLedger.MAX_ENTRIES) st.put("k$i", FolderLedger.encode(FolderLedger.Entry("f$i", 10L, i.toLong())))
        FolderLedger.record(st, "baru", FolderLedger.Entry("n", 10L, 9_999L))
        assertEquals(FolderLedger.MAX_ENTRIES, st.m.size)
        assertNull(st.m["bad"]) // rusak dibuang dulu
        assertFalse(st.m.containsKey("k1")) // tertua ikut keluar
        assertTrue(st.m.containsKey("baru"))
    }

    @Test fun encodeDecodeRoundTripAndRejectsGarbage() {
        val e = FolderLedger.decode(FolderLedger.encode(FolderLedger.Entry("a | b (2).mp4", 42L, 7L)))!!
        assertEquals("a | b (2).mp4", e.leaf)
        assertEquals(42L, e.size)
        assertNull(FolderLedger.decode(null))
        assertNull(FolderLedger.decode("x|y|z"))
        assertNull(FolderLedger.decode("0|1|a")) // ukuran 0 bukan bukti
    }

    @Test fun retargetAfterConversionReplacesEntry() {
        val st = MemStore()
        val k = key(est = true, name = "v.ts", path = "/v.ts")
        FolderLedger.record(st, k, FolderLedger.Entry("v.ts", 9000L, 1L))
        FolderLedger.record(st, k, FolderLedger.Entry("v.mp4", 8000L, 2L)) // .ts jadi .mp4
        assertFalse(FolderLedger.done(st, k) { if (it == "v.ts") 9000L else null })
        assertTrue(FolderLedger.done(st, k) { if (it == "v.mp4") 8000L else null })
        FolderLedger.forget(st, k)
        assertFalse(FolderLedger.done(st, k) { 8000L })
    }
}

/** v0.36.159 (putaran 6, #1): identitas catatan untuk link langsung dan DASH. */
class FolderLedgerIdentityTest {
    private fun k(link: String, variant: String = "", size: Long = 1000L, est: Boolean = false) =
        FolderLedger.key("tree", link, "/v.mp4", size, est, "v.mp4", variant)

    @Test fun rotatingSignedTokenDoesNotChangeIdentity() {
        val a = "direct:https://cdn.example/files/v.mp4?id=42&token=AAAAAAAAAAAAAAAAAAAAAAAAAAAA&expires=1700000000"
        val b = "direct:https://cdn.example/files/v.mp4?expires=1800000000&token=BBBBBBBBBBBBBBBBBBBBBBBBBBBB&id=42"
        assertEquals(k(a), k(b))
    }

    @Test fun awsAndGoogleStyleSignaturesAreDropped() {
        val a = "direct:https://b.example/v.mp4?X-Amz-Signature=abc&X-Amz-Date=1&X-Goog-Expires=9"
        val b = "direct:https://b.example/v.mp4?X-Amz-Signature=xyz&X-Amz-Date=2&X-Goog-Expires=8"
        assertEquals(k(a), k(b))
        assertEquals("direct:https://b.example/v.mp4", FolderLedger.stableLink(a))
    }

    @Test fun identifyingParamsStayAndDistinguishFiles() {
        val a = "direct:https://cdn.example/dl.php?id=1&sig=AAAA"
        val b = "direct:https://cdn.example/dl.php?id=2&sig=AAAA"
        assertNotEquals(k(a), k(b))
        assertNotEquals(k("direct:https://cdn.example/a.mp4"), k("direct:https://other.example/a.mp4"))
    }

    @Test fun otherSourceKeysAreUntouched() {
        assertEquals("abc123", FolderLedger.stableLink("abc123"))
        assertEquals("drive:FILEID", FolderLedger.stableLink("drive:FILEID"))
    }

    @Test fun variantSeparatesResultsOfOnePath() {
        // (parse DASH butuh org.json, stub di tes JVM; di sini yang diuji: pembeda ikut menentukan kunci, dan HLS/biasa dibedakan)
        assertNotEquals(k("x", "dash+a", est = true), k("x", "dash-a", est = true))
        val hls = RemoteFile("/v", "v", 0L, HlsMark.mark("https://c.example/v.m3u8"), sizeUnknown = true)
        val plain = RemoteFile("/v", "v", 10L, "https://c.example/v.mp4")
        assertEquals("hls", FolderLedger.variant(hls))
        assertEquals("", FolderLedger.variant(plain))
    }
}
