package app.dumulbungkus

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import app.dumulbungkus.storage.SniffHeaders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.612 (sweep v611 M12): hapus cookie membuang salinan cookie di header titipan, hapus riwayat
 * membuang halaman terakhir. Keduanya TIDAK dicampur: hapus riwayat saja tidak boleh membuang header
 * titipan, karena unduhan antre/jeda yang masih membutuhkannya bisa kena 403 padahal user tidak
 * memilih hapus cookie (dialog bawaan mencentang riwayat, cookie tidak).
 */
class SniffHeadersClearTest {
    /** SharedPreferences palsu di memori: perilaku clear diuji sungguhan, bukan cuma teks sumber. */
    private class PrefsPalsu : SharedPreferences {
        val isi = mutableMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = isi.toMutableMap()
        override fun getString(k: String, def: String?): String? = isi[k] as? String ?: def
        override fun getStringSet(k: String, def: MutableSet<String>?): MutableSet<String>? = def
        override fun getInt(k: String, def: Int): Int = def
        override fun getLong(k: String, def: Long): Long = def
        override fun getFloat(k: String, def: Float): Float = def
        override fun getBoolean(k: String, def: Boolean): Boolean = def
        override fun contains(k: String): Boolean = k in isi
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(k: String, v: String?): SharedPreferences.Editor = apply { isi[k] = v }
            override fun putStringSet(k: String, v: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(k: String, v: Int): SharedPreferences.Editor = this
            override fun putLong(k: String, v: Long): SharedPreferences.Editor = this
            override fun putFloat(k: String, v: Float): SharedPreferences.Editor = this
            override fun putBoolean(k: String, v: Boolean): SharedPreferences.Editor = this
            override fun remove(k: String): SharedPreferences.Editor = apply { isi.remove(k) }
            override fun clear(): SharedPreferences.Editor = apply { isi.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
    }

    private fun ctx(prefs: PrefsPalsu): Context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences = prefs
    }

    private fun prefsTerisi() = PrefsPalsu().apply {
        isi["headers"] = """{"https://cdn.example/f.mp4":{"Cookie":"sesi=1","Referer":"https://example/"}}"""
        isi["last_url"] = "https://example/terakhir"
    }

    @Test fun hapusRiwayatHanyaMembuangHalamanTerakhir() {
        val prefs = prefsTerisi()
        SniffHeaders.clearLastPage(ctx(prefs))
        assertFalse("halaman terakhir selamat dari hapus riwayat", "last_url" in prefs.isi)
        assertTrue("header titipan ikut hilang padahal cuma hapus riwayat", "headers" in prefs.isi)
        assertEquals("", SniffHeaders.lastPage(ctx(prefs)))
    }

    @Test fun hapusCookieHanyaMembuangHeaderTitipan() {
        val prefs = prefsTerisi()
        SniffHeaders.clearHeaders(ctx(prefs))
        assertFalse("salinan cookie di header titipan selamat dari hapus cookie", "headers" in prefs.isi)
        assertTrue("halaman terakhir ikut hilang padahal cuma hapus cookie", "last_url" in prefs.isi)
    }

    @Test fun profilPenyamaranDanBiasaTidakTertukar() {
        // v0.36.632: URL sama di dua profil; get hanya membaca profil peminta
        val prefs = PrefsPalsu()
        val url = "https://cdn.example/f.mp4"
        SniffHeaders.clearMemory()
        SniffHeaders.put(ctx(prefs), url, mapOf("Cookie" to "samaran=1"), memoryOnly = true)
        assertEquals("samaran=1", SniffHeaders.get(ctx(prefs), url, memoryOnly = true)["Cookie"])
        // JSONObject android.jar di unit test JVM mengembalikan nilai bawaan, jadi isi persisten
        // tidak bisa dibuktikan di sini; yang dikunci: get biasa tidak membaca memori penyamaran.
        assertTrue(SniffHeaders.get(ctx(prefs), url).isEmpty())
        // put persisten sesudahnya tidak boleh menghapus titipan penyamaran (dulu `mem.remove(k)`)
        SniffHeaders.put(ctx(prefs), url, mapOf("Cookie" to "biasa=1"))
        assertEquals("samaran=1", SniffHeaders.get(ctx(prefs), url, memoryOnly = true)["Cookie"])
        SniffHeaders.clearMemory()
        assertTrue(SniffHeaders.get(ctx(prefs), url, memoryOnly = true).isEmpty())
        val get = badan(src("storage/SniffHeaders.kt"), "fun get(ctx: Context")
        assertTrue("get penyamaran harus hanya memori", "if (memoryOnly) return mem[keyOf(url)]" in get)
        assertFalse("get biasa membaca memori penyamaran", "mem[keyOf(url)]?.let" in get)
    }

    private fun src(jalur: String) = AkarSumber.berkas(jalur).readText()

    /** Badan fungsi dari penanda [awal] sampai kurung tutup sejajar pertama di awal baris. */
    private fun badan(teks: String, awal: String): String {
        val i = teks.indexOf(awal)
        assertTrue("penanda tidak ketemu: $awal", i >= 0)
        val sisa = teks.substring(i)
        val j = sisa.indexOf("\n    }")
        assertTrue("akhir fungsi tidak ketemu: $awal", j >= 0)
        return sisa.substring(0, j)
    }

    @Test fun jalurRiwayatDanCookieTidakDicampur() {
        val riwayat = badan(src("browser/tab/BrowserStore.kt"), "fun clear(ctx: Context)")
        assertTrue("hapus riwayat tidak membuang halaman terakhir", "SniffHeaders.clearLastPage(ctx)" in riwayat)
        assertFalse("hapus riwayat membuang header titipan (unduhan antre bisa 403)", "clearHeaders" in riwayat)
        val titipan = badan(src("browser/tab/BrowserStore.kt"), "fun clearTitipan(ctx: Context, penyamaran: Boolean)")
        assertTrue("penyamaran harus hanya memori", "SniffHeaders.clearMemory()" in titipan)
        assertTrue("tab biasa harus persisten", "SniffHeaders.clearHeaders(ctx)" in titipan)
        assertFalse("hapus cookie membuang halaman terakhir", "clearLastPage" in titipan)
        val modes = src("browser/page/PageModes.kt")
        assertTrue(
            "centang cookie tidak membersihkan titipan",
            "BrowserStore.clearTitipan(activity, inc)" in modes,
        )
    }
}
