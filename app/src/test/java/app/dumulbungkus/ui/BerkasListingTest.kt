package app.dumulbungkus.ui

import android.provider.DocumentsContract
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.322: karakterisasi penataan daftar tab Berkas (bedah BerkasScreen batch 2). `listDir`/`searchTree` butuh SAF, tidak ikut. */
class BerkasListingTest {
    private val dir = DocumentsContract.Document.MIME_TYPE_DIR

    private fun f(name: String, size: Long = 1L, modified: Long = 0L, mime: String = "application/octet-stream") =
        Entry("id-$name", name, mime, size, modified, 0)

    private fun d(name: String) = Entry("id-$name", name, dir, -1L, 0L, 0)

    private fun names(l: List<Entry>) = l.map { it.name }

    @Test fun batasPencarianTetap() {
        assertEquals(2, MIN_SEARCH)
    }

    @Test fun angkaDiurutSebagaiAngka() {
        val out = arrange(listOf(f("ep10"), f("ep2"), f("Ep1")), Cat.Semua, Sort.Nama, false, "")
        assertEquals(listOf("Ep1", "ep2", "ep10"), names(out))
    }

    @Test fun nomorBerdigitBanyakDibandingkanLewatPanjang() {
        val out = arrange(listOf(f("a100"), f("a99"), f("a9")), Cat.Semua, Sort.Nama, false, "")
        assertEquals(listOf("a9", "a99", "a100"), names(out))
    }

    @Test fun folderSelaluDiAtasWalauMenurun() {
        val list = listOf(f("a"), d("z"), f("b"), d("y"))
        assertEquals(listOf("y", "z", "a", "b"), names(arrange(list, Cat.Semua, Sort.Nama, false, "")))
        assertEquals(listOf("z", "y", "b", "a"), names(arrange(list, Cat.Semua, Sort.Nama, true, "")))
    }

    @Test fun ukuranDanTanggalMengikutArah() {
        val list = listOf(f("a", size = 30, modified = 1), f("b", size = 10, modified = 3), f("c", size = 20, modified = 2))
        assertEquals(listOf("b", "c", "a"), names(arrange(list, Cat.Semua, Sort.Ukuran, false, "")))
        assertEquals(listOf("a", "c", "b"), names(arrange(list, Cat.Semua, Sort.Ukuran, true, "")))
        assertEquals(listOf("a", "c", "b"), names(arrange(list, Cat.Semua, Sort.Tanggal, false, "")))
        assertEquals(listOf("b", "c", "a"), names(arrange(list, Cat.Semua, Sort.Tanggal, true, "")))
    }

    /** Seri pada kunci utama diputus nama naik, tidak ikut dibalik oleh Menurun. */
    @Test fun seriDiputusNamaNaikBahkanSaatMenurun() {
        val list = listOf(f("b", size = 5), f("a", size = 5), f("c", size = 9))
        assertEquals(listOf("c", "a", "b"), names(arrange(list, Cat.Semua, Sort.Ukuran, true, "")))
    }

    @Test fun kategoriMenyaringFileTapiFolderLolos() {
        val list = listOf(f("a.mp4"), f("b.mp3"), f("c.pdf"), d("sub"))
        assertEquals(listOf("sub", "a.mp4"), names(arrange(list, Cat.Video, Sort.Nama, false, "")))
        assertEquals(listOf("sub", "b.mp3"), names(arrange(list, Cat.Audio, Sort.Nama, false, "")))
    }

    @Test fun kataCariDipangkasDanTakPeduliHuruf() {
        val list = listOf(f("Film.MKV"), f("lagu.mp3"), d("Film Lama"))
        assertEquals(listOf("Film Lama", "Film.MKV"), names(arrange(list, Cat.Semua, Sort.Nama, false, "  fILM ")))
        assertEquals(3, arrange(list, Cat.Semua, Sort.Nama, false, "   ").size)
    }
}
