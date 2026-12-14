package app.dumulbungkus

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
        assertEquals("laporan.csv", InlineFile.nameFor("attachment; filename=\"laporan.csv\"", "text/csv"))
        assertEquals("unduhan.json", InlineFile.nameFor(null, "application/json"))
        assertEquals("unduhan.md", InlineFile.nameFor("", "text/markdown;charset=utf-8"))
        assertEquals("catatan.txt", InlineFile.nameFor("attachment; filename=catatan", "text/plain"))
        assertEquals("unduhan.bin", InlineFile.nameFor(null, "application/octet-stream"))
        assertEquals("unduhan.txt", InlineFile.nameFor(null, "text/x-sesuatu"))
        assertEquals("a_b.json", InlineFile.nameFor("attachment; filename=\"a:b.json\"", null))
    }
    /** v0.36.132: tombol unduh GitHub membuat Blob tanpa tipe lalu langsung mencabut alamatnya: Blob dicatat, nama dari atribut download. */
    @Test
    fun blobDicatatDanDibacaDariCatatan() {
        assertTrue(InlineFile.HOOK_JS.contains("URL.createObjectURL"))
        assertTrue(InlineFile.HOOK_JS.contains("__dumulBlobs"))
        assertTrue(InlineFile.HOOK_JS.contains("__dumulBlobNames"))
        val js = InlineFile.blobJs("blob:https://github.com/abc")
        assertTrue(js.contains("__dumulBlobs.get(u)")) // catatan dipakai dulu
        assertTrue(js.contains("fetch(u)")) // cadangan kalau tidak tercatat
        // alamat blob-nya tidak diperiksa di sini: JSONObject.quote adalah stub android.jar di tes JVM (isReturnDefaultValues = true
        // mengembalikan null), jadi hasilnya bukan alamat yang sebenarnya; yang dijaga hanya bentuk skripnya
        assertTrue(js.contains("readAsDataURL"))
    }

    @Test
    fun namaDariAtributDownload() {
        assertEquals("README.md", InlineFile.nameFromAttr("README.md", ""))
        assertEquals("data.csv", InlineFile.nameFromAttr("  data.csv ", "application/octet-stream"))
        assertEquals("catatan.txt", InlineFile.nameFromAttr("catatan", "text/plain"))
        assertEquals("a_b.json", InlineFile.nameFromAttr("a:b.json", null))
        assertNull(InlineFile.nameFromAttr("", "text/plain"))
        assertNull(InlineFile.nameFromAttr(null, "text/plain"))
    }
}
