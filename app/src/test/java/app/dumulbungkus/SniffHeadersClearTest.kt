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
        // v0.36.632: URL sama di dua profil; snapshot hanya membaca profil peminta
        val prefs = PrefsPalsu()
        val url = "https://cdn.example/f.mp4"
        SniffHeaders.clearMemory()
        SniffHeaders.put(ctx(prefs), url, mapOf("Cookie" to "samaran=1"), memoryOnly = true)
        assertEquals("samaran=1", SniffHeaders.snapshot(ctx(prefs), url, memoryOnly = true).headers["Cookie"])
        // yang dikunci: snapshot biasa tidak membaca memori penyamaran.
        assertTrue(SniffHeaders.snapshot(ctx(prefs), url).headers.isEmpty())
        // v0.36.646: pemilik persisten tanpa alias = alamat sendiri, bukan NPE dari optString stub
        assertEquals(url, SniffHeaders.snapshot(ctx(prefs), url).owner)
        // put persisten sesudahnya tidak boleh menghapus titipan penyamaran (dulu `mem.remove(k)`)
        SniffHeaders.put(ctx(prefs), url, mapOf("Cookie" to "biasa=1"))
        assertEquals("samaran=1", SniffHeaders.snapshot(ctx(prefs), url, memoryOnly = true).headers["Cookie"])
        SniffHeaders.clearMemory()
        assertTrue(SniffHeaders.snapshot(ctx(prefs), url, memoryOnly = true).headers.isEmpty())
        // batch refactor 6: satu pintu baca snapshot; get/ownerOf/putAlias lama dihapus
        val sniff = src("storage/SniffHeaders.kt")
        assertFalse("pintu baca lama lahir lagi", "fun get(ctx: Context" in sniff || "fun ownerOf(" in sniff || "fun putAlias(" in sniff)
        assertTrue("snapshot harus ada", "fun snapshot(ctx: Context" in sniff)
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
        for (i in 0 until 21) SniffHeaders.rememberAlias(ctx, master, "https://cdn.other.net/v$i.m3u8", memoryOnly = true)
        for (i in 0 until 29) SniffHeaders.put(ctx, "https://lain$i.example/f.mp4", mapOf("Cookie" to "x=$i"), memoryOnly = true)
        assertEquals("sesi=lama", SniffHeaders.snapshot(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true).headers["Cookie"])
        assertEquals(master, SniffHeaders.snapshot(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true).owner)
        // cookie master berotasi: alias membaca yang baru, bukan salinan basi
        SniffHeaders.put(ctx, master, mapOf("Cookie" to "sesi=baru"), memoryOnly = true)
        assertEquals("sesi=baru", SniffHeaders.snapshot(ctx, "https://cdn.other.net/v20.m3u8", memoryOnly = true).headers["Cookie"])
        // master tanpa header lagi: alias dibuang, titipan basi tidak bangkit
        SniffHeaders.forgetAlias(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true)
        assertTrue(SniffHeaders.snapshot(ctx, "https://cdn.other.net/v0.m3u8", memoryOnly = true).headers.isEmpty())
        // put kosong membuang entri basi di alamat itu sendiri
        SniffHeaders.put(ctx, master, emptyMap(), memoryOnly = true)
        assertTrue(SniffHeaders.snapshot(ctx, "https://cdn.other.net/v1.m3u8", memoryOnly = true).headers.isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun aliasKeDiriSendiriTidakMenghapusHeaderMaster() {
        // v0.36.646: alias ke diri sendiri dulu menghapus entri header di alamat itu sendiri.
        val prefs = PrefsPalsu()
        val ctx = ctx(prefs)
        SniffHeaders.clearMemory()
        val master = "https://a.example/master.m3u8"
        SniffHeaders.put(ctx, master, mapOf("Cookie" to "sesi=1"), memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, master, master, memoryOnly = true)
        assertEquals("sesi=1", SniffHeaders.snapshot(ctx, master, memoryOnly = true).headers["Cookie"])
        assertEquals(master, SniffHeaders.snapshot(ctx, master, memoryOnly = true).owner)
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
        assertEquals("entri langsung varian terhapus alias", "varian=1", SniffHeaders.snapshot(ctx, varian, memoryOnly = true).headers["Cookie"])
        assertEquals(varian, SniffHeaders.snapshot(ctx, varian, memoryOnly = true).owner)
        // alias hidup ke A tidak ditimpa Cek B spekulatif, dan master tanpa header tidak memutusnya
        val antre = "https://cdn.example/antre.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a=1"), memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, a, antre, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, b, antre, memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, kosong, antre, memoryOnly = true)
        assertEquals("alias antre ditimpa/diputus Cek spekulatif", "a=1", SniffHeaders.snapshot(ctx, antre, memoryOnly = true).headers["Cookie"])
        // pilihan eksplisit (dialog kualitas) boleh memindah alias, dan master kosong eksplisit memutusnya
        SniffHeaders.rememberAlias(ctx, b, antre, memoryOnly = true, force = true)
        assertEquals("b=1", SniffHeaders.snapshot(ctx, antre, memoryOnly = true).headers["Cookie"])
        assertEquals(b, SniffHeaders.snapshot(ctx, antre, memoryOnly = true).owner)
        SniffHeaders.rememberAlias(ctx, kosong, antre, memoryOnly = true, force = true)
        assertTrue("alias lama selamat dari pilihan eksplisit master kosong", SniffHeaders.snapshot(ctx, antre, memoryOnly = true).headers.isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun putKosongMemutusAliasDanTidakBangkitSniffUlang() {
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val a = "https://a.example/master.m3u8"
        val varian = "https://cdn.example/v.m3u8"
        val turunan = "https://cdn.example/turunan.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "lama=1"), memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, a, varian, memoryOnly = true)
        // alias ke alias diratakan ke pemilik akhir, bukan menggantung satu level
        SniffHeaders.rememberAlias(ctx, varian, turunan, memoryOnly = true)
        assertEquals(a, SniffHeaders.snapshot(ctx, turunan, memoryOnly = true).owner)
        assertEquals("lama=1", SniffHeaders.snapshot(ctx, turunan, memoryOnly = true).headers["Cookie"])
        SniffHeaders.put(ctx, a, emptyMap(), memoryOnly = true)
        assertTrue(SniffHeaders.snapshot(ctx, varian, memoryOnly = true).headers.isEmpty())
        assertTrue(SniffHeaders.snapshot(ctx, turunan, memoryOnly = true).headers.isEmpty())
        // sniff ulang master yang sama dengan akun lain tidak menghidupkan alias lama
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "akun-baru=1"), memoryOnly = true)
        assertTrue("alias lama bangkit ke cookie akun baru", SniffHeaders.snapshot(ctx, varian, memoryOnly = true).headers.isEmpty())
        assertTrue("alias turunan bangkit ke cookie akun baru", SniffHeaders.snapshot(ctx, turunan, memoryOnly = true).headers.isEmpty())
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
        assertEquals("a=1", SniffHeaders.snapshot(ctx, a, memoryOnly = true).headers["Cookie"])
        assertEquals("b=1", SniffHeaders.snapshot(ctx, b, memoryOnly = true).headers["Cookie"])
        // alias ke pemilik tanpa entri langsung ditolak, jadi tidak menggantung dan tidak bangkit belakangan
        val varian = "https://cdn.example/v.m3u8"
        val belum = "https://belum.example/master.m3u8"
        SniffHeaders.rememberAlias(ctx, belum, varian, memoryOnly = true)
        SniffHeaders.put(ctx, belum, mapOf("Cookie" to "belum=1"), memoryOnly = true)
        assertTrue("alias menggantung bangkit", SniffHeaders.snapshot(ctx, varian, memoryOnly = true).headers.isEmpty())
        SniffHeaders.clearMemory()
    }

    @Test fun snapshotAtomikDanJalurKembarTidakBacaBerpasangan() {
        val ctx = ctx(PrefsPalsu())
        SniffHeaders.clearMemory()
        val a = "https://a.example/master.m3u8"
        val varian = "https://cdn.example/v.m3u8"
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a=1"), memoryOnly = true)
        SniffHeaders.rememberAlias(ctx, a, varian, memoryOnly = true)
        val snap = SniffHeaders.snapshot(ctx, varian, memoryOnly = true)
        val headers = snap.headers
        val owner = snap.owner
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
            assertTrue("$jalur harus memakai snapshot/rememberAlias", "SniffHeaders.snapshot(" in teks && "rememberAlias" in teks)
        }
    }

    @Test fun aliasWarisanMenggantungTidakBangkitKeAkunBaru() {
        // Penutup Medium sweep v648: state warisan (646/JSON rusak) tidak bisa dibuat lewat API publik 648,
        // jadi disuntikkan langsung ke peta memori; jalur persisten melewati purge yang sama di load().
        val ctx = ctx(PrefsPalsu())
        val m = "https://a.example/master.m3u8"
        val v = "https://cdn.example/v.m3u8"
        val w = "https://cdn.example/w.m3u8"
        // menggantung V->M (M hilang): sniff ulang M akun lain tidak menghidupkan V
        suntikWarisan(emptyMap(), mapOf(v to m))
        SniffHeaders.put(ctx, m, mapOf("Cookie" to "akun-baru=1"), memoryOnly = true)
        assertTrue("alias menggantung bangkit ke akun baru", SniffHeaders.snapshot(ctx, v, memoryOnly = true).headers.isEmpty())
        assertEquals("akun-baru=1", SniffHeaders.snapshot(ctx, m, memoryOnly = true).headers["Cookie"])
        // siklus warisan A<->B tanpa entri: put A tidak menghidupkan B
        val a = "https://a.example/a.m3u8"
        val b = "https://b.example/b.m3u8"
        suntikWarisan(emptyMap(), mapOf(a to b, b to a))
        SniffHeaders.put(ctx, a, mapOf("Cookie" to "a-baru=1"), memoryOnly = true)
        assertTrue("siklus warisan bangkit", SniffHeaders.snapshot(ctx, b, memoryOnly = true).headers.isEmpty())
        // rantai warisan W->V->M diratakan ke M: V dapat entri sendiri tidak merebut W,
        // dan rotasi cookie pemilik langsung M tetap terbaca W (harga sadar 646 dipertahankan)
        suntikWarisan(mapOf(m to mapOf("Cookie" to "m=lama")), mapOf(v to m, w to v))
        assertEquals(m, SniffHeaders.snapshot(ctx, w, memoryOnly = true).owner)
        SniffHeaders.put(ctx, v, mapOf("Cookie" to "v=sendiri"), memoryOnly = true)
        assertEquals("perantara merebut turunan pemilik akhir", "m=lama", SniffHeaders.snapshot(ctx, w, memoryOnly = true).headers["Cookie"])
        SniffHeaders.put(ctx, m, mapOf("Cookie" to "m=rotasi"), memoryOnly = true)
        assertEquals("m=rotasi", SniffHeaders.snapshot(ctx, w, memoryOnly = true).headers["Cookie"])
        // alias redundan di alamat berentri langsung dibuang saat load, bukan disimpan untuk bangkit
        suntikWarisan(
            mapOf(a to mapOf("Cookie" to "a=1"), b to mapOf("Cookie" to "b=1")),
            mapOf(a to b),
        )
        assertEquals("a=1", SniffHeaders.snapshot(ctx, a, memoryOnly = true).headers["Cookie"])
        assertFalse("alias redundan selamat dari purge", a in aliasMemori())
        // cap alias: dependan alias tertua yang tergusur tidak ditinggal menggantung
        val aliases = LinkedHashMap<String, String>()
        aliases[v] = m
        aliases[w] = v
        for (i in 0 until 298) aliases["https://cdn.example/x$i.m3u8"] = m
        suntikWarisan(mapOf(m to mapOf("Cookie" to "m=1")), aliases)
        SniffHeaders.rememberAlias(ctx, m, "https://cdn.example/baru.m3u8", memoryOnly = true)
        assertTrue("alias tertua tidak tergusur cap", SniffHeaders.snapshot(ctx, v, memoryOnly = true).headers.isEmpty())
        assertEquals("dependan alias tergusur ikut hilang/menggantung", "m=1", SniffHeaders.snapshot(ctx, w, memoryOnly = true).headers["Cookie"])
        assertEquals("m=1", SniffHeaders.snapshot(ctx, "https://cdn.example/baru.m3u8", memoryOnly = true).headers["Cookie"])
        SniffHeaders.clearMemory()
        // pagar jalur persisten: purge dipanggil load() kedua profil (JSON rusak = header kosong, alias ikut dibuang)
        val load = badan(src("storage/SniffHeaders.kt"), "private fun load(ctx: Context")
        assertEquals("purge harus di kedua cabang load", 2, load.split("purgeAliases(it)").size - 1)
    }

    @Test fun aliasWarisanPersistenTidakBangkitKeAkunBaru() {
        // Jalur persisten sungguhan (org.json asli di unit test): alias menggantung warisan di
        // SharedPreferences dibuang purge saat load, sniff ulang pemiliknya akun lain tidak menghidupkan V.
        val prefs = PrefsPalsu()
        val m = "https://a.example/master.m3u8"
        val v = "https://cdn.example/v.m3u8"
        prefs.isi["headers"] = "{}"
        prefs.isi["aliases"] = """{"$v":"$m"}"""
        // batch refactor 6: purge warisan ditulis balik saat load, bukan menunggu tulisan berikut
        assertTrue(SniffHeaders.snapshot(ctx(prefs), v).headers.isEmpty())
        assertFalse("purge tidak ditulis balik", v in (prefs.isi["aliases"] as String))
        SniffHeaders.put(ctx(prefs), m, mapOf("Cookie" to "akun-baru=1"))
        assertTrue("alias persisten menggantung bangkit", SniffHeaders.snapshot(ctx(prefs), v).headers.isEmpty())
        assertEquals("akun-baru=1", SniffHeaders.snapshot(ctx(prefs), m).headers["Cookie"])
        assertFalse("alias menggantung masih tersimpan", v in (prefs.isi["aliases"] as String))
        // JSON header rusak + alias utuh: alias ikut dibuang, bukan bangkit saat pemilik di-put
        prefs.isi["headers"] = "{rusak"
        prefs.isi["aliases"] = """{"$v":"$m"}"""
        SniffHeaders.put(ctx(prefs), m, mapOf("Cookie" to "akun-lain=1"))
        assertTrue("alias JSON rusak bangkit", SniffHeaders.snapshot(ctx(prefs), v).headers.isEmpty())
        // alias hidup persisten tetap jalan: V->M sah terbaca dan mengikuti rotasi M
        prefs.isi["headers"] = """{"$m":{"Cookie":"m=lama"}}"""
        prefs.isi["aliases"] = """{"$v":"$m"}"""
        assertEquals("m=lama", SniffHeaders.snapshot(ctx(prefs), v).headers["Cookie"])
        assertEquals(m, SniffHeaders.snapshot(ctx(prefs), v).owner)
        SniffHeaders.put(ctx(prefs), m, mapOf("Cookie" to "m=rotasi"))
        assertEquals("m=rotasi", SniffHeaders.snapshot(ctx(prefs), v).headers["Cookie"])
    }

    @Suppress("UNCHECKED_CAST")
    private fun petaMemori(nama: String): MutableMap<String, Any?> {
        val f = SniffHeaders::class.java.getDeclaredField(nama)
        f.isAccessible = true
        return f.get(SniffHeaders) as MutableMap<String, Any?>
    }

    private fun aliasMemori(): Map<String, Any?> = petaMemori("memAlias")

    private fun suntikWarisan(headers: Map<String, Map<String, String>>, aliases: Map<String, String>) {
        SniffHeaders.clearMemory()
        petaMemori("mem").putAll(headers)
        petaMemori("memAlias").putAll(aliases)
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
