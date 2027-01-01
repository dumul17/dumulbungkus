package app.dumulbungkus.ui

import android.provider.DocumentsContract
import app.dumulbungkus.AkarSumber
import app.dumulbungkus.download.NamaPenyimpanan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.801 (M10): kandidat sorot berurutan. */
class CariTujuanTest {
    private fun dir(id: String, n: String) = Entry(id, n, DocumentsContract.Document.MIME_TYPE_DIR, 0L, 0L, 0)
    private fun file(id: String, n: String) = Entry(id, n, "video/mp4", 1L, 0L, 0)
    private var penyedia = "com.android.externalstorage.documents"
    private fun cari(isi: Map<String, List<Entry>>, vararg nama: String) =
        cariTujuan("r", jalurTujuan("drive", listOf("drive", "Album")), nama.toList(), NamaPenyimpanan(penyedia)) { isi[it] }!!

    @Test fun urutanJalur() {
        assertEquals(
            listOf(listOf("drive", "Album"), listOf("Album"), listOf("drive"), emptyList()),
            jalurTujuan("drive", listOf("drive", "Album")),
        )
        assertEquals(listOf(listOf("a")), jalurTujuan(null, listOf("a")))
    }

    @Test fun fileLamaDiRootSaatLaneBelumAda() {
        assertEquals("f", cari(mapOf("r" to listOf(file("f", "x.mp4"))), "x.mp4").sorot)
    }

    @Test fun datarDiLane() {
        val h = cari(mapOf("r" to listOf(dir("d", "drive")), "d" to listOf(file("f", "x.mp4.part"))), "x.mp4")
        assertEquals("f", h.sorot)
        assertEquals(listOf("d" to "drive"), h.jejak)
    }

    @Test fun tidakKetemuBerhentiDiFolderTerdalamTanpaSorot() {
        val h = cari(mapOf("r" to listOf(dir("d", "drive")), "d" to emptyList()), "x.mp4")
        assertNull(h.sorot)
        assertEquals(listOf("d" to "drive"), h.jejak)
    }

    @Test fun namaCadanganDanAwalanDocId() {
        assertEquals("f", cari(mapOf("r" to listOf(file("f", "asli.zip"))), "sementara.zip", "asli.zip").sorot)
        assertEquals("x.zip", relDiDalam("primary:Download/x.zip", "primary:download", true))
        assertNull(relDiDalam("primary:Download/x.zip", "primary:download", false))
        assertEquals("a/b", relDiDalam("primary:a/b", "primary:", false))
    }

    @Test fun layarMemakaiPencariBerurutan() {
        val s = AkarSumber.berkas("ui/BerkasScreen.kt").readText()
        assertEquals(1, s.lines().count { it.trim() == "cariTujuan(akar, jalurTujuan(tujuan.lane, tujuan.segmen), listOf(tujuan.sorot, tujuan.sorotLain), NamaPenyimpanan(tujuan.tree.authority)) {" })
    }

    // v0.36.803 (M2): beda huruf hanya dianggap sama di penyimpanan bersama
    @Test fun bedaHurufIkutPenyedia() {
        val isi = mapOf("r" to listOf(dir("d", "Drive")), "d" to listOf(file("f", "X.mp4")))
        assertEquals("f", cari(isi, "x.mp4").sorot)
        penyedia = "contoh.peka.huruf"
        assertNull(cari(isi, "x.mp4").sorot)
    }

    @Test fun laneDanChipLewatSatuPintu() {
        val zip = AkarSumber.berkas("download/ZipTargets.kt").readText()
        assertEquals(1, zip.split("NamaPenyimpanan(root.uri.authority).cariFolder(").size - 1)
        val chip = AkarSumber.berkas("download/ShareScan.kt").readText()
        assertEquals(1, chip.split("NamaPenyimpanan(tree.authority).cari(kids.entries.toList(), last)").size - 1)
    }
}
