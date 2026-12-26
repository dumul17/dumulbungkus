package app.dumulbungkus

import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.download.FolderLedger
import app.dumulbungkus.download.NameClash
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

    @Test fun resumeEstimatedOnlyHlsDashNotPlainUnknown() {
        // v0.36.645: plain chunked tanpa ukuran tidak disambung; HLS/DASH tetap perkiraan sah
        val plain = RemoteFile("/a.zip", "a.zip", 0L, "https://x.example/a.zip", sizeUnknown = true)
        val plainKnown = RemoteFile("/a.zip", "a.zip", 1000L, "https://x.example/a.zip")
        val hls = RemoteFile("/v.ts", "v.ts", 0L, HlsMark.mark("https://x.example/v.m3u8"), sizeUnknown = true)
        val dash = RemoteFile("/v.mp4", "v.mp4", 0L, "https://x.example/v.mp4#dash=%7B%7D", sizeUnknown = true)
        assertFalse(FolderLedger.resumeEstimated(plain))
        assertFalse(FolderLedger.resumeEstimated(plainKnown))
        assertTrue(FolderLedger.resumeEstimated(hls))
        assertTrue(FolderLedger.resumeEstimated(dash))
        // estimated ledger lama tidak berubah: plain-unknown tetap tanpa bukti ukuran
        assertTrue(FolderLedger.estimated(plain))
        assertFalse(FolderLedger.trackable(plain))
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

/** v0.36.161: kebijakan lewati menurut setelan nama bentrok + heuristik identitas yang lebih sempit. */
class FolderLedgerPolicyTest {
    private val NONE = FolderLedger.Proof.NONE
    private val DONE = FolderLedger.Proof.DONE
    private val STALE = FolderLedger.Proof.STALE

    private fun skip(c: NameClash, p: FolderLedger.Proof, target: Boolean = true, taken: Boolean = false, exact: Boolean = false) =
        FolderLedger.skip(c, p, target, { taken }, { exact })

    @Test fun provenDownloadSkipsInRenameAutoAndAsk() {
        for (c in listOf(NameClash.RENAME, NameClash.AUTO, NameClash.ASK, NameClash.SKIP)) assertTrue(c.name, skip(c, DONE, target = false))
    }

    @Test fun overwriteOnlySkipsWhenProvenFileIsAtPlannedName() {
        assertTrue(skip(NameClash.OVERWRITE, DONE, target = true))
        // yang terbukti hanya varian `(2)` dari sesi Ganti nama: permintaan Timpa tidak dibatalkan diam-diam
        assertFalse(skip(NameClash.OVERWRITE, DONE, target = false))
    }

    @Test fun skipModeWinsOverLedgerStaleness() {
        assertTrue(skip(NameClash.SKIP, STALE, taken = true))
        assertTrue(skip(NameClash.SKIP, NONE, taken = true))
        assertFalse(skip(NameClash.SKIP, NONE, taken = false))
    }

    @Test fun staleRecordVetoesSizeGuess() {
        for (c in listOf(NameClash.RENAME, NameClash.AUTO, NameClash.OVERWRITE)) assertFalse(c.name, skip(c, STALE, exact = true))
    }

    @Test fun noRecordKeepsLegacyExactSizeSkipOnly() {
        for (c in listOf(NameClash.RENAME, NameClash.AUTO, NameClash.OVERWRITE)) {
            assertTrue(c.name, skip(c, NONE, exact = true))
            assertFalse(c.name, skip(c, NONE, exact = false))
        }
    }

    @Test fun sameTargetAllowsConversionButNotNumberedVariants() {
        assertTrue(FolderLedger.sameTarget("v.mp4", "v.mp4"))
        assertTrue(FolderLedger.sameTarget("v (720p).ts", "v (720p).mp4"))
        assertTrue(FolderLedger.sameTarget("v.dash", "v.mp4"))
        assertFalse(FolderLedger.sameTarget("v.mp4", "v (2).mp4"))
        assertFalse(FolderLedger.sameTarget("v.ts", "v (2).mp4"))
    }

    @Test fun longIdentifyingParamsAndUuidsAreKept() {
        val long = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"
        val a = FolderLedger.stableLink("direct:https://c.example/dl?file=$long&token=$long")
        assertTrue(a, a.contains("file="))
        assertFalse(a, a.contains("token="))
        val uuid = "123e4567-e89b-12d3-a456-426614174000"
        assertTrue(FolderLedger.stableLink("direct:https://c.example/dl?asset=$uuid").contains(uuid))
        val k1 = FolderLedger.key("t", "direct:https://c.example/dl?file=${long}A", "/x", 1L, true, "x")
        val k2 = FolderLedger.key("t", "direct:https://c.example/dl?file=${long}B", "/x", 1L, true, "x")
        assertNotEquals(k1, k2)
    }

    @Test fun genericShortNamesAreNoLongerVolatile() {
        val a = FolderLedger.stableLink("direct:https://c.example/v.mp4?s=1&e=2&t=3&key=a&hash=b")
        for (n in listOf("s=1", "e=2", "t=3", "key=a", "hash=b")) assertTrue(a, a.contains(n))
    }

    @Test fun azureSasCompanionsDropOnlyWhenSigned() {
        assertEquals("direct:https://b.example/v.mp4", FolderLedger.stableLink("direct:https://b.example/v.mp4?sv=1&se=2&sp=r&sr=b&sig=zzz"))
        val unsigned = FolderLedger.stableLink("direct:https://b.example/v.mp4?sv=1&se=2")
        assertTrue(unsigned, unsigned.contains("se=2"))
    }

    private fun rf(unknown: Boolean, dlink: String = "https://codeload.example/zip/main") =
        RemoteFile(path = "/dumulbungkus-main.zip", name = "dumulbungkus-main.zip", size = 0L, dlink = dlink, sizeUnknown = unknown)

    @Test fun plainFileWithUnknownSizeIsNotTrackable() {
        // zip repo GitHub: tanpa Content-Length, nama dan link tetap sementara isinya berganti
        assertFalse(FolderLedger.trackable(rf(unknown = true)))
    }

    @Test fun knownSizeFileIsTrackable() {
        assertTrue(FolderLedger.trackable(rf(unknown = false).copy(size = 1234L)))
    }

    @Test fun hlsAndDashWithEstimatedSizeStayTrackable() {
        // penanda DASH ditulis manual: DashMark.make memakai org.json, yang tidak ada di classpath unit test
        assertTrue(FolderLedger.trackable(rf(unknown = true, dlink = HlsMark.mark("https://x.example/a.m3u8"))))
        assertTrue(FolderLedger.trackable(rf(unknown = true, dlink = "https://x.example/v.mp4#dash=%7B%7D")))
    }
}
