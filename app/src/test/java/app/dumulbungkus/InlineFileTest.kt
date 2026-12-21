package app.dumulbungkus

import app.dumulbungkus.browser.sniff.InlineFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.131: berkas teks inline dan unduhan blob:/data: di browser mini ([InlineFile]). */
class InlineFileTest {
    @Test
    fun halamanTeksDikenaliSebagaiBerkas() {
        assertTrue(InlineFile.isRawText("text/plain"))
        assertTrue(InlineFile.isRawText("text/markdown; charset=utf-8"))
        assertTrue(InlineFile.isRawText("application/json"))
        assertTrue(InlineFile.isRawText("application/vnd.api+json"))
        assertTrue(InlineFile.isRawText("text/csv"))
        assertTrue(InlineFile.isRawText("application/xml"))
    }

    @Test
    fun halamanWebBukanBerkas() {
        assertFalse(InlineFile.isRawText("text/html"))
        assertFalse(InlineFile.isRawText("TEXT/HTML; charset=UTF-8"))
        assertFalse(InlineFile.isRawText("application/xhtml+xml"))
        assertFalse(InlineFile.isRawText("image/png"))
        assertFalse(InlineFile.isRawText("application/pdf"))
        assertFalse(InlineFile.isRawText(""))
        assertFalse(InlineFile.isRawText(null))
    }

    @Test
    fun alamatDataDiuraikan() {
        val b = InlineFile.parseDataUrl("data:text/csv;charset=utf-8;base64,YSxiCjEsMg==")!!
        assertEquals("text/csv", b.mime)
        assertTrue(b.base64)
        assertEquals("YSxiCjEsMg==", b.payload)
        val p = InlineFile.parseDataUrl("data:text/csv;charset=utf-8,a%2Cb%0A1%2C2")!!
        assertFalse(p.base64)
        assertEquals("a,b\n1,2", String(InlineFile.percentBytes(p.payload), Charsets.UTF_8))
        assertEquals("text/plain", InlineFile.parseDataUrl("data:,halo")!!.mime)
        assertNull(InlineFile.parseDataUrl("https://example.com/a.csv"))
        assertNull(InlineFile.parseDataUrl("data:text/csv"))
    }

    @Test
    fun namaBerkasDariDispositionAtauTipe() {
        assertEquals("laporan.csv", InlineFile.nameFor("attachment; filename=\"laporan.csv\"", "text/csv", "unduhan"))
        assertEquals("unduhan.json", InlineFile.nameFor(null, "application/json", "unduhan"))
        assertEquals("unduhan.md", InlineFile.nameFor("", "text/markdown;charset=utf-8", "unduhan"))
        assertEquals("catatan.txt", InlineFile.nameFor("attachment; filename=catatan", "text/plain", "unduhan"))
        assertEquals("unduhan.bin", InlineFile.nameFor(null, "application/octet-stream", "unduhan"))
        assertEquals("unduhan.txt", InlineFile.nameFor(null, "text/x-sesuatu", "unduhan"))
        assertEquals("a_b.json", InlineFile.nameFor("attachment; filename=\"a:b.json\"", null, "unduhan"))
    }
    /** v0.36.132: tombol unduh GitHub membuat Blob tanpa tipe lalu langsung mencabut alamatnya: Blob dicatat, nama dari atribut download. */
    @Test
    fun blobDicatatDanDibacaDariCatatan() {
        assertTrue(InlineFile.HOOK_JS.contains("URL.createObjectURL"))
        assertTrue(InlineFile.HOOK_JS.contains("__dumulBlobs"))
        assertTrue(InlineFile.HOOK_JS.contains("__dumulBlobNames"))
        val js = InlineFile.blobJs("blob:https://github.com/abc", "j1")
        assertTrue(js.contains("__dumulBlobs.get(u)")) // catatan dipakai dulu
        assertTrue(js.contains("fetch(u)")) // cadangan kalau tidak tercatat
        // alamat blob-nya tidak diperiksa di sini: JSONObject.quote adalah stub android.jar di tes JVM (isReturnDefaultValues = true
        // mengembalikan null), jadi hasilnya bukan alamat yang sebenarnya; yang dijaga hanya bentuk skripnya
        assertTrue(js.contains("readAsDataURL"))
    }

    @Test
    fun namaDariAtributDownload() {
        assertEquals("README.md", InlineFile.nameFromAttr("README.md", "", "unduhan"))
        assertEquals("data.csv", InlineFile.nameFromAttr("  data.csv ", "application/octet-stream", "unduhan"))
        assertEquals("catatan.txt", InlineFile.nameFromAttr("catatan", "text/plain", "unduhan"))
        assertEquals("a_b.json", InlineFile.nameFromAttr("a:b.json", null, "unduhan"))
        assertNull(InlineFile.nameFromAttr("", "text/plain", "unduhan"))
        assertNull(InlineFile.nameFromAttr(null, "text/plain", "unduhan"))
    }

    @Test
    fun persenKodeBinerTidakRusak() {
        // v0.36.152 (audit #4): dulu lewat String UTF-8, %FF%FE jadi karakter pengganti
        assertArrayEquals(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0x41), InlineFile.percentBytes("%FF%FE%00A"))
        assertArrayEquals(byteArrayOf(0xE2.toByte(), 0x82.toByte(), 0xAC.toByte()), InlineFile.percentBytes("%E2%82%AC"))
        assertArrayEquals("a+b".toByteArray(), InlineFile.percentBytes("a+b")) // plus tetap plus
        assertArrayEquals("100%".toByteArray(), InlineFile.percentBytes("100%")) // % tanpa dua heksa = huruf biasa
        assertArrayEquals("50%zz".toByteArray(), InlineFile.percentBytes("50%zz"))
        assertArrayEquals(byteArrayOf(0xC3.toByte(), 0xA9.toByte()), InlineFile.percentBytes("\u00e9")) // non-ASCII apa adanya = UTF-8
        assertArrayEquals(byteArrayOf(0xF0.toByte(), 0x9F.toByte(), 0x98.toByte(), 0x80.toByte()), InlineFile.percentBytes("\uD83D\uDE00"))
    }

    @Test
    fun dataDibatasiSepertiBlob() {
        val max = InlineFile.BLOB_MAX_BYTES
        val b64Ok = InlineFile.DataUrl("application/octet-stream", true, "A".repeat((max / 3 * 4).toInt()))
        val b64Big = InlineFile.DataUrl("application/octet-stream", true, "A".repeat((max / 3 * 4).toInt() + 8))
        assertFalse(InlineFile.dataTooBig(b64Ok))
        assertTrue(InlineFile.dataTooBig(b64Big))
        assertFalse(InlineFile.dataTooBig(InlineFile.DataUrl("text/plain", false, "x".repeat(max.toInt()))))
        assertTrue(InlineFile.dataTooBig(InlineFile.DataUrl("text/plain", false, "x".repeat(max.toInt() + 1))))
    }

    /** v0.36.167 (audit #5): ukuran persen-kode dihitung dari byte hasil dekode, bukan jumlah huruf. */
    @Test
    fun percentLengthSamaDenganPanjangPercentBytes() {
        val contoh = listOf(
            "", "abc", "%FF%FE%00A", "%E2%82%AC", "a+b", "100%", "50%zz", "%4", "%41", "x%4",
            "\u00e9", "\u20AC", "\uD83D\uDE00", "\uD83D", "\uDE00x", "a%41\u00e9\uD83D\uDE00%zz%",
        )
        for (s in contoh) assertEquals("untuk '$s'", InlineFile.percentBytes(s).size.toLong(), InlineFile.percentLength(s))
    }

    @Test
    fun dataPersenKodeDihitungDariByteBukanHuruf() {
        val max = InlineFile.BLOB_MAX_BYTES
        // setengah batas dalam byte, tapi 3 huruf per byte: jumlah huruf melewati batas, byte aslinya tidak (dulu ditolak)
        val sah = InlineFile.DataUrl("text/plain", false, "%41".repeat((max / 2).toInt()))
        assertFalse(InlineFile.dataTooBig(sah))
        // tepat di batas dan satu byte lewat, lewat persen-kode
        assertFalse(InlineFile.dataTooBig(InlineFile.DataUrl("text/plain", false, "%41".repeat(max.toInt()))))
        assertTrue(InlineFile.dataTooBig(InlineFile.DataUrl("text/plain", false, "%41".repeat(max.toInt() + 1))))
        // non-ASCII mentah: 3 byte per huruf, jumlah hurufnya di bawah batas tapi byte aslinya melewati (dulu lolos)
        val euro = InlineFile.DataUrl("text/plain", false, "\u20AC".repeat((max / 3).toInt() + 1))
        assertTrue(InlineFile.dataTooBig(euro))
        assertFalse(InlineFile.dataTooBig(InlineFile.DataUrl("text/plain", false, "\u20AC".repeat((max / 3).toInt()))))
    }

    /** v0.36.153 (audit #4): unduhan blob yang ditinggalkan (waktu habis) lalu selesai belakangan tidak boleh menimpa slot unduhan berikutnya. */
    @Test
    fun blobHanyaMenulisSlotKalauTokenMasihMilikNya() {
        val js = InlineFile.blobJs("blob:https://github.com/abc", "j7")
        assertTrue(js.contains("window.__dumulBlobTok=t")) // token dicatat di awal
        assertTrue(js.contains("function ok(){return window.__dumulBlobTok===t}"))
        // semua jalur yang menulis slot lewat penjaga token: selesai baca, gagal baca, gagal ambil, dan sebelum cek ukuran
        assertTrue(js.contains("if(!ok())return;"))
        assertTrue(js.contains("fr.onload=function(){if(ok())window.__dumulBlob=String(fr.result)}"))
        assertTrue(js.contains("fr.onerror=function(){if(ok())window.__dumulBlob='ERR:baca'}"))
        assertTrue(js.contains(".catch(function(e){if(ok())window.__dumulBlob='ERR:'+e})"))
        // penulisan "BIG:" tidak boleh lolos tanpa penjaga: harus sesudah `if(!ok())return;`
        assertTrue(js.indexOf("if(!ok())return;") in 0 until js.indexOf("'BIG:'"))
        // pemanggil mengosongkan slot dan token saat selesai
        assertTrue(InlineFile.CLEAR_JS.contains("delete window.__dumulBlob"))
        assertTrue(InlineFile.CLEAR_JS.contains("window.__dumulBlobTok=''"))
    }

    /** v0.36.153 (audit #14): catatan Blob tidak ditahan selamanya sesudah dicabut, dan peta nama dibatasi di kedua jalurnya. */
    @Test
    fun catatanBlobDilepasSesudahDicabut() {
        val h = InlineFile.HOOK_JS
        assertTrue(h.contains("URL.revokeObjectURL=function"))
        assertTrue(h.contains("M.delete(k);N.delete(k)},${InlineFile.REVOKE_KEEP_MS})"))
        // dicabut tidak langsung dibuang: pendengar unduhan datang sesudah klik, antrean juga menunggu giliran
        assertTrue(InlineFile.REVOKE_KEEP_MS >= 60_000L)
        // batas peta nama berlaku di jalur click() dan di pendengar klik dokumen
        assertEquals(2, Regex("cap\\(N,${InlineFile.BLOB_KEEP * 4}\\)").findAll(h).count())
        assertTrue(h.contains("cap(M,${InlineFile.BLOB_KEEP})"))
    }

    /** v0.36.153 (audit #14): aliran SSE bukan berkas yang diunduh apa adanya. */
    @Test
    fun aliranEventBukanBerkas() {
        assertFalse(InlineFile.isRawText("text/event-stream"))
        assertFalse(InlineFile.isRawText("text/event-stream; charset=utf-8"))
        assertTrue(InlineFile.isRawText("text/plain")) // yang lain tetap berkas
    }
}
