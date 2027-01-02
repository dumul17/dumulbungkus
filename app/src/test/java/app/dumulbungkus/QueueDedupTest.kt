package app.dumulbungkus

import app.dumulbungkus.download.QueueDedup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.213 (Fase 3, murnikan [DownloadFlow], P3): pagar karakterisasi dedup antrean ([QueueDedup]). Mengunci perilaku
 * `inQueue`/`covers`/`zipDuplicateOf` apa adanya dari sebelum dipisah; uri diwakili String (dibandingkan `==` seperti Uri).
 */
class QueueDedupTest {
    private val same: (String, String) -> Boolean = { a, b -> a.isNotBlank() && b.isNotBlank() && a == b }

    private fun f(
        uri: String,
        link: String = "L",
        toFolder: Boolean = false,
        merge: String? = null,
        keep: Boolean = true,
        paths: Set<String> = setOf("/a", "/b"),
        targets: Set<String> = emptySet(),
    ) = QueueDedup.Flight(toFolder, uri, merge, link, keep, { paths }) { targets }

    private fun inQ(
        q: List<QueueDedup.Flight>,
        uri: String,
        folder: Boolean,
        link: String = "L",
        paths: Set<String>? = null,
        keep: Boolean? = null,
    ) = QueueDedup.inQueue(q, { it }, same, uri, link, folder, paths, keep)

    private fun dup(q: List<QueueDedup.Flight>, paths: Set<String>, link: String = "L", keep: Boolean? = true) =
        QueueDedup.zipDuplicateOf(q, { it }, same, link, paths, keep)

    // ---- inQueue, mode folder ----

    @Test fun folderSamaLinkSamaFolderDuplikat() {
        assertTrue(inQ(listOf(f("F", toFolder = true)), "F", folder = true))
    }

    @Test fun folderBedaAlamatBukanDuplikat() {
        assertFalse(inQ(listOf(f("F1", toFolder = true)), "F2", folder = true))
    }

    @Test fun folderItemZipDenganUriSamaDiabaikan() {
        assertFalse(inQ(listOf(f("F", toFolder = false)), "F", folder = true))
    }

    @Test fun folderLinkBedaBukanDuplikat() {
        assertFalse(inQ(listOf(f("F", link = "X", toFolder = true)), "F", folder = true, link = "L"))
    }

    @Test fun folderLinkKosongTidakPernahDuplikat() {
        assertFalse(inQ(listOf(f("F", link = "", toFolder = true)), "F", folder = true, link = ""))
    }

    @Test fun folderFileBaruTercakupDuplikatTapiFileTambahanBukan() {
        val q = listOf(f("F", toFolder = true, paths = setOf("/a", "/b")))
        assertTrue(inQ(q, "F", folder = true, paths = setOf("/a")))
        assertTrue(inQ(q, "F", folder = true, paths = setOf("/a", "/b")))
        assertFalse(inQ(q, "F", folder = true, paths = setOf("/a", "/c")))
    }

    @Test fun folderPathsNullTidakMembandingkanIsi() {
        assertTrue(inQ(listOf(f("F", toFolder = true, paths = emptySet())), "F", folder = true, paths = null))
    }

    @Test fun folderStrukturBedaBukanDuplikatKecualiKeepNull() {
        val q = listOf(f("F", toFolder = true, keep = true))
        assertFalse(inQ(q, "F", folder = true, keep = false))
        assertTrue(inQ(q, "F", folder = true, keep = true))
        assertTrue(inQ(q, "F", folder = true, keep = null))
    }

    // ---- inQueue, mode zip ----

    @Test fun zipAlamatSamaDuplikat() {
        assertTrue(inQ(listOf(f("Z")), "Z", folder = false))
    }

    @Test fun zipLamaYangSedangDigabungDuplikat() {
        assertTrue(inQ(listOf(f("BARU", merge = "LAMA")), "LAMA", folder = false))
    }

    @Test fun zipAlamatLainBukanDuplikat() {
        assertFalse(inQ(listOf(f("Z1", merge = "M1")), "Z2", folder = false))
    }

    @Test fun zipItemFolderDenganUriSamaDiabaikan() {
        assertFalse(inQ(listOf(f("Z", toFolder = true)), "Z", folder = false))
    }

    /** Cabang zip hanya menilai alamat; link, struktur folder, dan daftar file tidak dipakai (apa adanya). */
    @Test fun zipTidakMelihatLinkKeepAtauPaths() {
        val q = listOf(f("Z", link = "BEDA", keep = false, paths = emptySet()))
        assertTrue(inQ(q, "Z", folder = false, link = "L", paths = setOf("/zzz"), keep = true))
    }

    @Test fun antreanKosongTidakPernahDuplikat() {
        assertFalse(inQ(emptyList(), "Z", folder = false))
        assertFalse(inQ(emptyList(), "F", folder = true))
    }

    // ---- zipDuplicateOf ----

    @Test fun zipDuplikatPathsKosongTidakPernah() {
        assertNull(dup(listOf(f("Z", paths = emptySet())), emptySet()))
    }

    @Test fun zipDuplikatKuncinyaLinkDanFileBukanAlamat() {
        val a = f("Z1")
        assertSame(a, dup(listOf(a), setOf("/a")))
        assertSame(a, dup(listOf(a), setOf("/a", "/b")))
    }

    @Test fun zipFileBedaDenganLinkSamaBukanDuplikat() {
        assertNull(dup(listOf(f("Z1")), setOf("/a", "/c")))
    }

    @Test fun zipLinkBedaBukanDuplikat() {
        assertNull(dup(listOf(f("Z1", link = "X")), setOf("/a"), link = "L"))
    }

    @Test fun zipItemFolderTidakJadiDuplikatZip() {
        assertNull(dup(listOf(f("F", toFolder = true)), setOf("/a")))
    }

    @Test fun zipStrukturFolderBeda() {
        val q = listOf(f("Z1", keep = true))
        assertNull(dup(q, setOf("/a"), keep = false))
        assertSame(q[0], dup(q, setOf("/a"), keep = null))
    }

    @Test fun zipYangDikembalikanItemPertamaMenurutUrutan() {
        val first = f("Z1")
        val second = f("Z2")
        val q = listOf(f("Z0", link = "X"), first, second)
        assertSame(first, dup(q, setOf("/a")))
    }

    /** Himpunan file hanya dihitung bila link dan struktur sudah cocok (hemat untuk share besar). */
    @Test fun daftarFileDihitungMalas() {
        var n = 0
        val beda = QueueDedup.Flight(false, "Z", null, "X", true, { n++; setOf("/a") })
        val struktur = QueueDedup.Flight(false, "Z", null, "L", false, { n++; setOf("/a") })
        assertNull(dup(listOf(beda, struktur), setOf("/a"), keep = true))
        assertEquals(0, n)
        val cocok = QueueDedup.Flight(false, "Z", null, "L", true, { n++; setOf("/a") })
        assertSame(cocok, dup(listOf(cocok), setOf("/a"), keep = true))
        assertEquals(1, n)
        assertTrue(inQ(listOf(QueueDedup.Flight(true, "F", null, "L", true, { n++; setOf("/a") })), "F", folder = true, paths = null))
        assertEquals(1, n)
    }

    // ---- targetClash, kunci folder+nama (v0.36.563, H6) ----

    @Test fun targetSamaFolderSamaLinkBedaBentrok() {
        val q = listOf(f("F", link = "X", toFolder = true, targets = setOf("video.mp4")))
        assertTrue(QueueDedup.targetClash(q, { it }, "F", setOf("video.mp4")))
    }

    @Test fun targetBedaHurufBesarKecilTetapBentrok() {
        val q = listOf(f("F", toFolder = true, targets = setOf("Video.MP4")))
        assertTrue(QueueDedup.targetClash(q, { it }, "F", setOf("video.mp4")))
    }

    @Test fun targetSamaSubfolderBedaTidakBentrok() {
        val q = listOf(f("F", toFolder = true, targets = setOf("a/video.mp4")))
        assertFalse(QueueDedup.targetClash(q, { it }, "F", setOf("b/video.mp4")))
        assertFalse(QueueDedup.targetClash(q, { it }, "F", setOf("video.mp4")))
    }

    @Test fun targetFolderBedaAtauItemZipTidakBentrok() {
        val q = listOf(f("F1", toFolder = true, targets = setOf("video.mp4")), f("F", toFolder = false, targets = setOf("video.mp4")))
        assertFalse(QueueDedup.targetClash(q, { it }, "F", setOf("video.mp4")))
        assertFalse(QueueDedup.targetClash(q, { it }, "F2", setOf("video.mp4")))
    }

    @Test fun targetKosongTidakPernahBentrok() {
        val q = listOf(f("F", toFolder = true, targets = setOf("video.mp4")))
        assertFalse(QueueDedup.targetClash(q, { it }, "F", emptySet()))
    }

    // ---- v0.36.575 (M13): kunci folder fisik dari representasi tree URI ----

    @Test fun treeKeyFolderSamaRepresentasiBedaSatuKunci() {
        val auth = "com.android.externalstorage.documents"
        val a = QueueDedup.treeKey(auth, listOf("tree", "primary:Download"), "fallback-a")
        val b = QueueDedup.treeKey(
            auth, listOf("tree", "primary:Download", "document", "primary:Download"), "fallback-b",
        )
        assertEquals(a, b)
        val lain = QueueDedup.treeKey(auth, listOf("tree", "primary:Movies"), "fallback-c")
        assertFalse(a == lain)
    }

    @Test fun treeKeyAliasFolderFisikSatuKunci() {
        // v0.36.586 (M13): case, home:, dan raw: menunjuk folder fisik yang sama
        val auth = "com.android.externalstorage.documents"
        val a = QueueDedup.treeKey(auth, listOf("tree", "primary:Download/Bungkus"), "x")
        assertEquals(a, QueueDedup.treeKey(auth, listOf("tree", "primary:download/bungkus"), "y"))
        assertEquals(a, QueueDedup.treeKey(auth, listOf("tree", "raw:/storage/emulated/0/Download/Bungkus"), "z"))
        val docs = QueueDedup.treeKey(auth, listOf("tree", "primary:Documents/Film"), "x")
        assertEquals(docs, QueueDedup.treeKey(auth, listOf("tree", "home:Film"), "y"))
        val sd = QueueDedup.treeKey(auth, listOf("tree", "1234-5678:Download"), "x")
        assertEquals(sd, QueueDedup.treeKey(auth, listOf("tree", "raw:/storage/1234-5678/Download"), "y"))
        assertFalse(a == docs)
    }

    @Test fun treeKeyBukanTreePakaiFallback() {
        assertEquals("uri-asli", QueueDedup.treeKey("auth", listOf("document", "primary:x"), "uri-asli"))
        assertEquals("uri-asli", QueueDedup.treeKey(null, emptyList(), "uri-asli"))
    }

    @Test fun zipSamaAtauZipLamaSamaBentrok() {
        val q = listOf(QueueDedup.Flight(false, "baruA", "lama", "l", true, { emptySet() }))
        assertTrue(QueueDedup.zipClash(q, { it }, "baruB", "lama"))
        assertTrue(QueueDedup.zipClash(q, { it }, "baruA", null))
        assertTrue(QueueDedup.zipClash(q, { it }, "lama", null))
        assertFalse(QueueDedup.zipClash(q, { it }, "baruB", "lain"))
        assertFalse(QueueDedup.zipClash(q, { it }, "baruB", null))
    }

    @Test fun kunciDokumenSamaUntukUriTreeDanTunggal() {
        val a = "com.android.externalstorage.documents"
        assertTrue(
            QueueDedup.docKey(a, listOf("document", "primary:Download/x.zip"), "f1") ==
                QueueDedup.docKey(a, listOf("tree", "primary:Download", "document", "primary:Download/x.zip"), "f2"),
        )
        assertTrue(QueueDedup.docKey(a, listOf("lain"), "f3") == "f3")
    }
}
