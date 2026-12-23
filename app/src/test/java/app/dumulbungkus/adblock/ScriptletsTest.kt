package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.442: mesin scriptlet kecil. Perilaku JS dibuktikan harness node di luar repo; di sini model aturan, rakitan, dan syarat mode tantangan dikunci. */
class ScriptletsTest {
    private fun count(s: String, k: String) = Regex(Regex.escape(k)).findAll(s).count()

    @Test fun adaptifTanpaSitusBertandaNolAturan() {
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.adaptive(emptyList()))
        assertEquals("[]", Scriptlets.json(Scriptlets.adaptive(emptySet())))
        // kosong dan "*" tidak pernah jadi host; aturan wildcard tidak mungkin lahir dari tanda
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.adaptive(listOf("", "*")))
    }

    @Test fun adaptifSitusBertandaSatuAturanWindowOpenDefuserHostTerurut() {
        val rules = Scriptlets.adaptive(setOf("sfile.mobi", "araplhn.org", "sfile.mobi"))
        assertEquals(1, rules.size)
        val r = rules[0]
        assertEquals(listOf("araplhn.org", "sfile.mobi"), r.hosts)
        assertEquals("window-open-defuser", r.name)
        assertTrue(r.args.isEmpty())
        assertFalse(r.exception)
        assertEquals("[{\"h\":[\"araplhn.org\",\"sfile.mobi\"],\"n\":\"window-open-defuser\",\"a\":[],\"x\":0}]", Scriptlets.json(rules))
        assertFalse("tidak ada wildcard", Scriptlets.json(rules).contains("\"*\""))
    }

    @Test fun tidakAdaLagiAturanBawaanUntukSemuaSitus() {
        val src = AkarSumber.berkas("adblock/Scriptlets.kt").readText()
        assertFalse(src.contains("val BUILTIN"))
        assertFalse(src.contains("Rule(listOf(\"*\"), WOD"))
    }

    @Test fun barisSahDiurai() {
        val a = checkNotNull(Scriptlets.parse("sfile.mobi,WWW.lain.net##+js(wod)"))
        assertEquals(listOf("sfile.mobi", "lain.net"), a.hosts)
        assertEquals("window-open-defuser", a.name)
        assertFalse(a.exception)
        val b = checkNotNull(Scriptlets.parse("##+js(aopr, adsBy.push)"))
        assertEquals(listOf("*"), b.hosts)
        assertEquals("abort-on-property-read", b.name)
        assertEquals(listOf("adsBy.push"), b.args)
        val c = checkNotNull(Scriptlets.parse("a.com##+js(set, 'adBlockDetected', \"false\")"))
        assertEquals(listOf("adBlockDetected", "false"), c.args)
        val d = checkNotNull(Scriptlets.parse("a.com#@#+js(window-open-defuser)"))
        assertTrue(d.exception)
    }

    @Test fun barisTidakSahDitolak() {
        for (bad in listOf("", "a.com##.iklan", "a.com##+js()", "a.com##+js(tidak-ada)", "a.com##+js(aopr)", "a.com##+js(set, x)", "a.com##+js(wod, x)",
            "bukan host##+js(wod)", "a.com##+js(aopr, ${"x".repeat(201)})", "a.com##+js(wod")) {
            assertNull(bad, Scriptlets.parse(bad))
        }
    }

    @Test fun jsonAturanDariPenggunaDiloloskan() {
        val r = checkNotNull(Scriptlets.parse("a.com##+js(set, q, \"x\")"))
        assertTrue(Scriptlets.json(listOf(r)).contains("\"a\":[\"q\",\"x\"]"))
    }

    @Test fun mesinJsAmanDiStringMentahDanPenandaTunggal() {
        val js = Scriptlets.JS
        assertFalse("tanda dolar tidak boleh ada di string mentah Kotlin", js.contains('$'))
        assertFalse(js.contains("\"\"\""))
        assertEquals(1, count(js, "__SLET__"))
    }

    // syarat mode tantangan Cloudflare: membungkus API bawaan terdeteksi, jadi harus ikut lepas seperti Worker dan attachShadow
    @Test fun scriptletIkutModeTantangan() {
        val js = Scriptlets.JS
        for (k in listOf("window.__dumulChal", "if (C && C.on) { S.skip = 'tantangan'; return; }", "if (C) C.u.push(unwind)", "window.open = oo")) {
            assertTrue("tanpa $k", k in js)
        }
        assertTrue("cek tantangan sebelum pemasangan apa pun", js.indexOf("C.on") < js.indexOf("window.open = W"))
        assertTrue("izin situs dicek sebelum pemasangan", js.indexOf("__dumulAdAllow") < js.indexOf("window.open = W"))
    }

    @Test fun perakitMenempelMesinSesudahPenggantianDanTanpaPenandaSisa() {
        val wod = Scriptlets.json(Scriptlets.adaptive(listOf("sfile.mobi")))
        val js = AdFrames.assembleNetFail("[]", "[]", "[[],[]]", AdFrames.jsonList(listOf("/__SLET__/x")), wod)
        assertEquals("mesin dipasang tepat sekali", 1, count(js, "window.__dumulSlet = {"))
        assertTrue(js.contains("\"n\":\"window-open-defuser\""))
        assertEquals("teks pengguna menyerupai penanda tidak diganti", 1, count(js, "/__SLET__/x"))
        assertFalse(AdNetScripts.NETFAIL_JS.contains("__dumulSlet"))
        assertTrue("shim tantangan (NETFAIL_JS) tetap lebih awal dari mesin", js.indexOf("window.__dumulChal = {") < js.indexOf("window.__dumulSlet = {"))
    }

    @Test fun perakitBawaanTanpaSitusBertandaTidakMembawaWod() {
        val js = AdFrames.assembleNetFail("[]", "[]", "[[],[]]", "[]")
        assertEquals("mesin tetap dipasang", 1, count(js, "window.__dumulSlet = {"))
        assertFalse(js.contains("\"n\":\"window-open-defuser\""))
        assertTrue("daftar aturan kosong ditanam", js.contains("var R = [];"))
    }

    // situs bersih: mesin jalan, tidak menemukan aturan aktif, mencatat alasannya, lalu return SEBELUM window.open disentuh
    @Test fun situsBersihMencatatSkipAdaptifSebelumPembungkus() {
        val js = Scriptlets.JS
        val skip = js.indexOf("if (!act.length) { S.skip = 'adaptif'; return; }")
        assertTrue("catatan skip adaptif hilang", skip >= 0)
        assertTrue("return sebelum window.open dibungkus", skip < js.indexOf("window.open = W"))
        assertTrue("sesudah izin dan tantangan (yang lebih dulu menang)", js.indexOf("S.skip = 'izin'") < skip && js.indexOf("S.skip = 'tantangan'") < skip)
    }

    @Test fun diagnosaMenampilkanBarisScriptlet() {
        assertTrue(AdDiagScripts.DIAG_JS.contains("'scriptlet=' + (sl ? JSON.stringify({on: sl.on, skip: sl.skip, defused: sl.defused"))
    }

    // v0.36.452: cacat dorman 1, jalur menembus Object.prototype. Dua lapis: parse (aturan tidak lahir) dan path() JS (aturan dari sumber mana pun).
    @Test fun parseMenolakSegmenPrototipeDiPosisiMana() {
        for (bad in listOf("__proto__.x", "a.__proto__.x", "a.__proto__", "constructor.x", "a.constructor.prototype.y", "a.b.constructor", "prototype", "a.prototype.b")) {
            assertNull("aopr $bad", Scriptlets.parse("a.com##+js(aopr, $bad)"))
            assertNull("set $bad", Scriptlets.parse("a.com##+js(set, $bad, true)"))
            assertNull("alias $bad", Scriptlets.parse("a.com##+js(abort-on-property-read, $bad)"))
        }
    }

    @Test fun parseMenolakJalurBentukRusakDanMenerimaBatasSah() {
        for (bad in listOf("a..b", ".a", "a.", "1a", "a.2b", "a-b", "a b", "a.b-c", "a.b.c.d.e.f.g", "x".repeat(61), "a.${"x".repeat(61)}")) {
            assertNull("aopr $bad", Scriptlets.parse("a.com##+js(aopr, $bad)"))
        }
        assertEquals(listOf("a.b.c.d.e.f"), Scriptlets.parse("a.com##+js(aopr, a.b.c.d.e.f)")?.args)
        assertEquals(listOf("x".repeat(60)), Scriptlets.parse("a.com##+js(aopr, ${"x".repeat(60)})")?.args)
        // mirip tetapi sah: nama yang hanya mengandung kata terlarang sebagai bagian
        assertEquals(listOf("my_constructor.prototypes.__proto"), Scriptlets.parse("a.com##+js(aopr, my_constructor.prototypes.__proto)")?.args)
        assertTrue(Scriptlets.validPath("_x.a1"))
    }

    @Test fun pengecualianTidakDiperiksaJalurnya() {
        // #@# hanya mematikan scriptlet bernama sama di situs itu; argumennya tidak pernah dipasang
        assertTrue(Scriptlets.parse("a.com#@#+js(aopr, a.__proto__.x)")?.exception == true)
        assertTrue(Scriptlets.parse("a.com#@#+js(aopr)")?.exception == true)
    }

    @Test fun jsMemuatDaftarTerlarangYangSamaDenganKotlin() {
        val js = Scriptlets.JS
        val daftar = "|" + Scriptlets.FORBIDDEN_SEGMENTS.joinToString("|") + "|"
        assertEquals(listOf("__proto__", "constructor", "prototype"), Scriptlets.FORBIDDEN_SEGMENTS)
        assertTrue("JS dan Kotlin harus memuat daftar terlarang yang sama", "var BAD = '$daftar';" in js)
        assertTrue("segmen dicek lewat string, bukan kunci objek", "BAD.indexOf('|' + p[q] + '|') >= 0" in js)
        assertFalse("tidak boleh jadi literal objek berkunci __proto__", js.contains("'__proto__':") || js.contains("__proto__:"))
        // pemeriksaan ada di dalam path(), sebelum aopr/setc memakai hasilnya
        assertTrue(js.indexOf("var BAD =") < js.indexOf("var aopr = "))
        assertTrue(js.indexOf("var BAD =") < js.indexOf("var setc = "))
    }

    // v0.36.453: cacat dorman 2 (induk primitif ditimpa undefined) dan kejujuran pemasangan. Perilakunya dibuktikan harness node di luar repo; di sini sumbernya dikunci.
    @Test fun walkMembacaNilaiIndukSebelumPenunggu() {
        val js = Scriptlets.JS
        assertFalse("penunggu tidak boleh lagi mulai dari undefined", js.contains("var val;"))
        assertTrue(js.contains("var w = { val: cur, touched: false"))
        // v0.36.497: bentuknya blok, bukan satu baris; accessor halaman tetap tidak diganti,
        // anak hanya dipasang di dalam objek yang accessor itu kembalikan, primitif menyerah
        assertTrue("pemegang nilai polos tidak boleh mengganti accessor halaman", js.contains("if (d && (d.get || d.set)) {\n        if (isObj(cur)) return walk(cur, parts, n + 1, mk);\n        return false;\n      }"))
        assertTrue("induk read-only tetap read-only selama menunggu", js.contains("ro: !!d && d.writable === false"))
        // nilai induk dibaca sebelum properti induk dipasangi apa pun
        assertTrue(js.indexOf("var cur = root[key];") < js.indexOf("w.get = function () { return w.val; };"))
    }

    @Test fun pelepasanMemulangkanAtributAsliBukanDeskriptorPolos() {
        val js = Scriptlets.JS
        assertTrue(js.contains("if (!w.d && !w.touched) delete root[key];"))
        assertTrue(js.contains("writable: w.d ? w.d.writable : true, configurable: w.d ? w.d.configurable : true, enumerable: w.d ? w.d.enumerable : true"))
        assertFalse("deskriptor data polos tanpa memeriksa aslinya sudah diganti", js.contains("{ value: val, writable: true, configurable: true, enumerable: true }"))
    }

    @Test fun pemasangJujurDanTidakMenumpukSesudahDilepas() {
        val js = Scriptlets.JS
        assertEquals("aopr dan set-constant mengembalikan hasil walk", 2, count(js, "return walk(window, p, 0, function () {"))
        assertTrue("ujung/induk non-configurable = tidak terpasang", js.contains("if (d && d.configurable === false) return false;"))
        assertTrue(js.contains("if (dead) return false;"))
        assertTrue("unwind menandai mati", js.contains("dead = true;"))
        assertTrue("objek sama tidak dipasangi dua kali", js.contains("if (sub.done) { if (sub.done.has(v)) return; sub.done.add(v); }"))
        // S.on hanya diisi kalau scriptlet melapor berhasil
        assertTrue(js.contains("try { if (f(act[i].a || [])) S.on.push(act[i].n); } catch (e) {}"))
        assertTrue("dead dideklarasi sebelum unwind dipakai", js.indexOf("var dead = false;") < js.indexOf("var unwind = function"))
    }

    // v0.36.497: aturan bersaudara di bawah induk yang belum ada semuanya terpasang lewat penunggu bersama.
    // Perilaku JS dibuktikan harness node lawan Scriptlets.JS asli; di sini mekanismenya dikunci dari sumber.
    @Test fun penungguIndukBersamaUntukAturanBersaudara() {
        val js = Scriptlets.JS
        assertTrue("registri penunggu per objek", js.contains("var waiters = typeof WeakMap === 'function' ? new WeakMap() : null;"))
        assertTrue("saudara dikenali dari get penunggu sendiri, bukan sekadar accessor", js.contains("if (w0 && d && d.get === w0.get) {"))
        assertTrue("saudara menumpang, bukan menyerah", js.contains("w0.subs.push(sub);"))
        assertTrue("penunggu lama yang diganti halaman tidak ditumpangi", js.contains("if (w0) delete byKey[key];"))
        assertTrue("semua pelanggan diberi tahu saat induk diisi", js.contains("for (var si = 0; si < subs.length; si++) subs[si].notify(w, v);"))
        assertTrue("accessor halaman tetap tidak diganti", js.contains("if (d && (d.get || d.set)) {"))
        assertTrue("registri dibersihkan saat dilepas", js.contains("if (b2 && b2[key] === w) delete b2[key];"))
        // penunggu bersama dideklarasikan sebelum walk memakainya, dan tidak ada aturan YouTube bawaan yang ikut lahir
        assertTrue(js.indexOf("var waiters =") < js.indexOf("var walk = function"))
        assertFalse(js.contains("ytInitialPlayerResponse"))
    }
}
