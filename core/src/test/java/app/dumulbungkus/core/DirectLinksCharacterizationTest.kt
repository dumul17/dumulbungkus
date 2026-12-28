package app.dumulbungkus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Batch refactor 1 (karakterisasi saja): perilaku lama [DirectLinks]/[DirectSource]
 * dikunci apa adanya sebelum batch berikutnya menyentuh jalur Direct.
 * Nol perubahan perilaku produksi di patch ini.
 */
class DirectLinksCharacterizationTest {
    @Test fun looksLikeFileHanyaEkstensiDikenalDiSegmenTerakhir() {
        assertTrue(DirectLinks.looksLikeFile("https://x.test/y/berkas.ZIP?token=1"))
        assertTrue(DirectLinks.looksLikeFile("https://x.test/live.m3u8"))
        assertFalse(DirectLinks.looksLikeFile("https://x.test/halaman.html"))
        assertFalse(DirectLinks.looksLikeFile("https://x.test/berkas.zip/halaman"))
        assertFalse(DirectLinks.looksLikeFile("bukan alamat"))
        assertFalse(DirectLinks.looksLikeFile("ftp://x.test/berkas.zip"))
    }

    @Test fun extForMengabaikanParameterDanHurufBesar() {
        assertEquals("mp4", DirectLinks.extFor("Video/MP4; charset=binary"))
        assertEquals("csv", DirectLinks.extFor(" text/csv "))
        assertEquals("", DirectLinks.extFor("application/octet-stream"))
        assertEquals("", DirectLinks.extFor(""))
    }

    @Test fun filenameFromMengutamakanFilenameBintang() {
        assertEquals(
            "laporan akhir.pdf",
            DirectLinks.filenameFrom("attachment; filename=\"lama.pdf\"; filename*=UTF-8''laporan%20akhir.pdf"),
        )
        assertEquals("a+b.zip", DirectLinks.filenameFrom("attachment; filename*=UTF-8''a+b.zip"))
        assertEquals("biasa.zip", DirectLinks.filenameFrom("attachment; filename=biasa.zip; size=3"))
        assertNull(DirectLinks.filenameFrom("attachment"))
        assertNull(DirectLinks.filenameFrom(null))
    }

    @Test fun cleanNameMembuangPemisahDanTitikAwal() {
        assertEquals("_a_b_c_.mp4", DirectLinks.cleanName("../a/b:c?.mp4"))
        assertEquals("nama", DirectLinks.cleanName("  .nama  "))
        val panjang = DirectLinks.cleanName("x".repeat(200) + ".mp4")
        assertEquals(150, panjang.length)
        assertTrue(panjang.endsWith(".mp4"))
    }

    @Test fun keyOfMembuangFragmentSaja() {
        assertEquals(
            "direct:https://x.test/a.zip?token=1",
            DirectSource.keyOf(" https://x.test/a.zip?token=1#bab2 "),
        )
        assertEquals("direct:bukan alamat", DirectSource.keyOf(" BUKAN ALAMAT "))
        assertTrue(DirectSource.canHandle("https://x.test/halaman"))
        assertFalse(DirectLaneSource("direct2", "Link langsung 2").canHandle("https://x.test/a.zip"))
        assertEquals(
            listOf("direct", "direct2", "direct3", "direct4", "direct5", "direct6"),
            DirectLaneSet.ids,
        )
    }

    // v0.36.680: attachment terbukti dari DownloadListener jadi hasil Cek tanpa probe ulang
    @Test fun attachmentInfoDariListenerTanpaProbe() {
        val info = DirectLinks.attachmentInfo(
            "https://x.test/file.php?id=1",
            "attachment; filename=\"ekspor meta.zip\"",
            "application/zip",
            123_456L,
        )!!
        assertEquals("/ekspor meta.zip", info.title)
        assertEquals(1, info.files.size)
        val f = info.files[0]
        assertEquals("ekspor meta.zip", f.name)
        // ukuran listener tidak dipercaya (bisa terkompres, mesin identity): selalu belum diketahui,
        // diukur dari balasan unduhan asli, walau listener melaporkan 123_456
        assertEquals(0L, f.size)
        assertTrue(f.sizeUnknown)
        assertEquals("https://x.test/file.php?id=1", f.dlink)
        assertEquals("direct", f.source)
    }

    @Test fun attachmentInfoNamaDanUkuranCadangan() {
        // tanpa nama disposition: ujung alamat dipakai apa adanya seperti probe (file.php tetap file.php)
        val php = DirectLinks.attachmentInfo("https://x.test/file.php?id=1", "attachment", "application/zip", -1L)!!
        assertEquals("file.php", php.files[0].name)
        assertEquals(0L, php.files[0].size)
        assertTrue(php.files[0].sizeUnknown)
        // nama tanpa ekstensi dilengkapi dari MIME; ukuran 0 = tidak diketahui, bukan file kosong
        val tanpaExt = DirectLinks.attachmentInfo(
            "https://x.test/unduh", "attachment; filename=\"laporan\"", "application/pdf; charset=binary", 0L,
        )!!
        assertEquals("laporan.pdf", tanpaExt.files[0].name)
        assertTrue(tanpaExt.files[0].sizeUnknown)
        // nama disposition berpath dibersihkan dengan aturan probe yang sama (garis miring jadi garis bawah)
        val berpath = DirectLinks.attachmentInfo(
            "https://x.test/dl", "attachment; filename=\"AC/DC.zip\"", "application/zip", 10L,
        )!!
        assertEquals("AC_DC.zip", berpath.files[0].name)
    }

    @Test fun attachmentInfoMenolakYangBukanAttachmentTerbukti() {
        // bukan attachment / tanpa disposition: pemanggil wajib Cek seperti biasa
        assertNull(DirectLinks.attachmentInfo("https://x.test/a.zip", "inline; filename=\"a.zip\"", "application/zip", 10L))
        // kata attachment di nama file bukan jenis disposition
        assertNull(DirectLinks.attachmentInfo("https://x.test/a.pdf", "inline; filename=\"attachment.pdf\"", "application/pdf", 10L))
        assertNull(DirectLinks.attachmentInfo("https://x.test/a.zip", "attachmentx; filename=\"a.zip\"", "application/zip", 10L))
        assertNull(DirectLinks.attachmentInfo("https://x.test/a.zip", null, "application/zip", 10L))
        // aturan https link langsung tidak dilompati
        assertNull(DirectLinks.attachmentInfo("http://x.test/a.zip", "attachment; filename=\"a.zip\"", "application/zip", 10L))
        assertNull(DirectLinks.attachmentInfo("bukan alamat", "attachment; filename=\"a.zip\"", "application/zip", 10L))
        // playlist HLS tetap lewat Cek (kualitas/segmen), dari alamat, MIME, maupun nama disposition
        assertNull(DirectLinks.attachmentInfo("https://x.test/live.m3u8", "attachment", "application/octet-stream", 10L))
        assertNull(DirectLinks.attachmentInfo("https://x.test/dl", "attachment", "application/vnd.apple.mpegurl", 10L))
        assertNull(DirectLinks.attachmentInfo("https://x.test/dl", "attachment; filename=\"live.m3u8\"", "application/octet-stream", 10L))
        // alamat berpenanda HLS/DASH tetap lewat Cek, bukan file plain
        assertNull(DirectLinks.attachmentInfo("https://x.test/dl#hls", "attachment; filename=\"a.zip\"", "application/zip", 10L))
        assertNull(DirectLinks.attachmentInfo("https://x.test/dl#dash=https://x.test/a.m4s", "attachment; filename=\"a.zip\"", "application/zip", 10L))
    }
}
