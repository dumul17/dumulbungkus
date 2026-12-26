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
        // v0.36.646: ownerOf persisten tanpa alias = alamat sendiri, bukan NPE dari optString stub
        assertEquals(url, SniffHeaders.ownerOf(ctx(prefs), url))
        // put persisten sesudahnya tidak boleh menghapus titipan penyamaran (dulu `mem.remove(k)`)
        SniffHeaders.put(ctx(prefs), url, mapOf("Cookie" to "biasa=1"))
        assertEquals("samaran=1", SniffHeaders.get(ctx(prefs), url, memoryOnly = true)["Cookie"])
        SniffHeaders.clearMemory()
        assertTrue(SniffHeaders.get(ctx(prefs), url, memoryOnly = true).isEmpty())
        // get/ownerOf hanya turunan snapshot atomik; profil dipilih di load(), bukan dibaca silang di sini
        val get = badan(src("storage/SniffHeaders.kt"), "fun get(ctx: Context")
        assertTrue("get harus lewat snapshot atomik", "headersAndOwner(ctx, url, memoryOnly)" in get)
        val load = badan(src("storage/SniffHeaders.kt"), "private fun load(ctx: Context")
        assertTrue("penyamaran harus hanya memori", "if (memoryOnly) return State(mem, memAlias)" in load)
    }

    @Test fun aliasVarianMengikutiMasterTerbaruDanTidakMenggusur() {
        // v0.36.646: 21 varian/rendition satu master = 21 alias, bukan 21 salinan cookie;
        // titipan unduhan lain tidak tergusur dan cookie berotasi langsung terbaca varian.
        val prefs = PrefsPalsu()
        val ctx = ctx(prefs)
        SniffHeaders.clearMemory()
        val master = "https://a.example/master.m3u8"
        SniffHeaders.put(ctx, master, mapOf("Cookie" to "sesi=lama", "Referer" to "https://a.example/tonton"), memoryOnly = true)
        for (i in 0 until 21) SniffHeaders.putAlias(ctx, "https://cdn.other.net/v$i.m3u8", master, memoryOnly = true)
        for (i in 0 until 29) SniffHeaders.put(ctx, "https://lain$i.example/f.mp4", mapOf("Cookie" to "x=$i"), memoryOnly = true)
        assertEquals("sesi=lama", SniffHeaders.get(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true)["Cookie"])
        assertEquals(master, SniffHeaders.ownerOf(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true))
        // cookie master berotasi: alias membaca yang baru, bukan salinan basi
        SniffHeaders.put(ctx, master, mapOf("Cookie" to "sesi=baru"), memoryOnly = true)
        assertEquals("sesi=baru", SniffHeaders.get(ctx, "https://cdn.other.net/v20.m3u8", memoryOnly = true)["Cookie"])
        // master tanpa header lagi: alias dibuang, titipan basi tidak bangkit
        SniffHeaders.putAlias(ctx, "https://cdn.other.net/v0.m3u8", "", memoryOnly = true)
        assertTrue(SniffHeaders.get(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true).isEmpty())
        // put kosong membuang entri basi di alamat itu sendiri
        SniffHeaders.put(ctx, master, emptyMap(), memoryOnly = true)
        assertTrue(SniffHeaders.get(ctx, "https://cdn.other.net/v1.m3u8", memoryOnly = true).isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun aliasKeDiriSendiriTidakMenghapusHeaderMaster() {
        // v0.36.646: putAlias(url, url) dulu menghapus entri header di alamat itu sendiri.
        val prefs = PrefsPalsu()
        val ctx = ctx(prefs)
        SniffHeaders.clearMemory()
        val master = "https://a.example/master.m3u8"
        SniffHeaders.put(ctx, master, mapOf("Cookie" to "sesi=1"), memoryOnly = true)
        SniffHeaders.putAlias(ctx, master, master, memoryOnly = true)
        assertEquals("sesi=1", SniffHeaders.get(ctx, master, memoryOnly = true)["Cookie"])
        assertEquals(master, SniffHeaders.ownerOf(ctx, master, memoryOnly = true))
        SniffHeaders.clearMemory()
    }


    @Test fun aliasTidakDestruktifDanPilihanEksplisitBisaMemindah() {
        // Penutup Medium sweep v646: Cek master lain (spekulatif, semua varian dialiaskan sebelum user memilih)
        // tidak boleh menghapus entri langsung varian antre/jeda atau menimpa alias hidupnya ke pemilik lain.
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val varian = "https://cdn.example/v.m3u8"
        val a = "https://a.example/master.m3u8"
        val b = "https://b.example/master.m3u8"
        val kosong = "https://kosong.example/master.m3u8"
        SniffHeaders.put(ctx, varian, mapOf("Cookie" to "varian=1"), memoryOnly = true)
        SniffHeaders.put(ctx, b, mapOf("Cookie" to "b=1"), memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, b, varian, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, b, varian, memoryOnly = true, force = true)
        assertEquals("entri langsung varian terhapus alias", "varian=1", SniffHeaders.get(ctx, varian, memoryOnly = true)["Cookie"])
        assertEquals(varian, SniffHeaders.ownerOf(ctx, varian, memoryOnly = true))
        // alias hidup ke A tidak ditimpa Cek B spekulatif, dan master tanpa header tidak memutusnya
        val antre = "https://cdn.example/antre.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a=1"), memoryOnly = true)
        SniffHeaders.putAlias(ctx, antre, a, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, b, antre, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, kosong, antre, memoryOnly = true)
        assertEquals("alias antre ditimpa/diputus Cek spekulatif", "a=1", SniffHeaders.get(ctx, antre, memoryOnly = true)["Cookie"])
        // pilihan eksplisit (dialog kualitas) boleh memindah alias, dan master kosong eksplisit memutusnya
        SniffHeaders.rememberAlias(ctx, b, antre, memoryOnly = true, force = true)
        assertEquals("b=1", SniffHeaders.get(ctx, antre, memoryOnly = true)["Cookie"])
        assertEquals(b, SniffHeaders.ownerOf(ctx, antre, memoryOnly = true))
        SniffHeaders.rememberAlias(ctx, kosong, antre, memoryOnly = true, force = true)
        assertTrue("alias lama selamat dari pilihan eksplisit master kosong", SniffHeaders.get(ctx, antre, memoryOnly = true).isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun putKosongMemutusAliasDanTidakBangkitSniffUlang() {
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val a = "https://a.example/master.m3u8"
        val varian = "https://cdn.example/v.m3u8"
        val turunan = "https://cdn.example/turunan.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "lama=1"), memoryOnly = true)
        SniffHeaders.putAlias(ctx, varian, a, memoryOnly = true)
        // alias ke alias diratakan ke pemilik akhir, bukan menggantung satu level
        SniffHeaders.putAlias(ctx, turunan, varian, memoryOnly = true)
        assertEquals(a, SniffHeaders.ownerOf(ctx, turunan, memoryOnly = true))
        assertEquals("lama=1", SniffHeaders.get(ctx, turunan, memoryOnly = true)["Cookie"])
        SniffHeaders.put(ctx, a, emptyMap(), memoryOnly = true)
        assertTrue(SniffHeaders.get(ctx, varian, memoryOnly = true).isEmpty())
        assertTrue(SniffHeaders.get(ctx, turunan, memoryOnly = true).isEmpty())
        // sniff ulang master yang sama dengan akun lain tidak menghidupkan alias lama
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "akun-baru=1"), memoryOnly = true)
        assertTrue("alias lama bangkit ke cookie akun baru", SniffHeaders.get(ctx, varian, memoryOnly = true).isEmpty())
        assertTrue("alias turunan bangkit ke cookie akun baru", SniffHeaders.get(ctx, turunan, memoryOnly = true).isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun siklusDanAliasMenggantungTidakMenghapusAtauBangkit() {
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val a = "https://a.example/master.m3u8"
        val b = "https://b.example/master.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a=1"), memoryOnly = true)
        SniffHeaders.put(ctx, b, mapOf("Cookie" to "b=1"), memoryOnly = true)
        // dua Cek bersamaan A<->B: entri langsung dua-duanya selamat, tidak terbentuk siklus penghapus
        SniffHeaders.rememberAlias(ctx, a, b, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, b, a, memoryOnly = true)
        assertEquals("a=1", SniffHeaders.get(ctx, a, memoryOnly = true)["Cookie"])
        assertEquals("b=1", SniffHeaders.get(ctx, b, memoryOnly = true)["Cookie"])
        // alias ke pemilik tanpa entri langsung ditolak, jadi tidak menggantung dan tidak bangkit belakangan
        val varian = "https://cdn.example/v.m3u8"
        val belum = "https://belum.example/master.m3u8"
        SniffHeaders.putAlias(ctx, varian, belum, memoryOnly = true)
        SniffHeaders.put(ctx, belum, mapOf("Cookie" to "belum=1"), memoryOnly = true)
        assertTrue("alias menggantung bangkit", SniffHeaders.get(ctx, varian, memoryOnly = true).isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun snapshotAtomikDanJalurKembarTidakBacaBerpasangan() {
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val a = "https://a.example/master.m3u8"
        val varian = "https://cdn.example/v.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a=1"), memoryOnly = true)
        SniffHeaders.putAlias(ctx, varian, a, memoryOnly = true)
        val (headers, owner) = SniffHeaders.headersAndOwner(ctx, varian, memoryOnly = true)
        assertEquals("a=1", headers["Cookie"])
        assertEquals(a, owner)
        SniffHeaders.clearMemory()
        // pagar jalur kembar: tidak ada lagi baca get-lalu-ownerOf terpisah di pemanggil mana pun
        val direct = src("extract/DirectExtractor.kt")
        assertFalse("DirectExtractor kembali membaca pemilik terpisah", "ownerFor" in direct)
        assertTrue("DirectExtractor harus memakai snapshot tunggal", "snapshotFor" in direct)
        for (jalur in listOf("extract/Extractor.kt", "browser/sniff/HitDownloads.kt")) {
            val teks = src(jalur)
            assertFalse("$jalur membaca get/ownerOf berpasangan", "SniffHeaders.get(" in teks || "SniffHeaders.ownerOf(" in teks)
            assertTrue("$jalur harus memakai headersAndOwner/rememberAlias", "headersAndOwner" in teks && "rememberAlias" in teks)
        }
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
