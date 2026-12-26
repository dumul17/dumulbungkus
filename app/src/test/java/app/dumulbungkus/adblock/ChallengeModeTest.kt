package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.436 (mode tantangan Cloudflare): pembungkus API bawaan (shim Worker, `attachShadow` pemburu) dikenali Turnstile dan bikin loop/centang
 * gagal. Eksekusi JS tidak bisa dibuktikan di JVM (dibuktikan harness node scratch 34 pernyataan + HP); yang dikunci di sini: urutan, penjaga
 * frame, pelepas terdaftar di tiap pembungkus, dan tulisan Diagnosa, supaya refaktor tidak diam-diam menghidupkan lagi pembungkus di frame tantangan.
 */
class ChallengeModeTest {
    private fun count(s: String, sub: String) = s.split(sub).size - 1

    @Test fun penjagaTantanganJalanSebelumPenggagalFetchDanHanyaSekali() {
        val n = AdNetScripts.NETFAIL_JS
        assertTrue(n.startsWith(AdNetScripts.CHALLENGE_JS))
        assertEquals(1, count(n, "if (window.__dumulChal) return;"))
        assertTrue(n.indexOf("__dumulChal = {") < n.indexOf("window.__dumulNetFail = true"))
    }

    @Test fun frameTantanganDikenaliPersisDanSubdomainnya() {
        val c = AdNetScripts.CHALLENGE_JS
        assertTrue(c.contains("""/(^|\.)challenges\.cloudflare\.com$/"""))
        assertTrue(c.contains("C.why = 'frame'"))
        // alamat script/iframe tantangan dicocokkan sebagai awalan penuh (bukan "mengandung"), supaya host tiruan tidak memicu
        assertTrue(c.contains("""/^https?:\/\/challenges\.cloudflare\.com\//i"""))
    }

    @Test fun halamanPenuhDanWidgetTertanamDideteksiSebelumSkripTantanganJalan() {
        val c = AdNetScripts.CHALLENGE_JS
        assertTrue(c.contains("'_cf_chl_opt'"))
        assertTrue(c.contains("C.run('halaman')"))
        assertTrue(c.contains("new MutationObserver"))
        assertTrue(c.contains("C.run('turnstile')"))
        // sesudah diisi, properti kembali jadi data biasa (tidak meninggalkan accessor di halaman tantangan)
        assertTrue(c.contains("value: v, writable: true, configurable: true, enumerable: true"))
    }

    @Test fun tantanganTidakMenyentuhJaringanAtauKosmetik() {
        val c = AdNetScripts.CHALLENGE_JS
        for (bad in listOf("fetch", "XMLHttpRequest", "sendBeacon", "display", "setProperty", "remove(", "attachShadow", "Worker")) {
            assertFalse("CHALLENGE_JS memuat $bad", c.contains(bad))
        }
    }

    @Test fun shimWorkerDilewatiDiFrameTantanganDanDilepasKalauTerdeteksiKemudian() {
        val n = AdNetScripts.NETFAIL_JS
        assertTrue(n.contains("if (window.__dumulWG && !(window.__dumulChal && window.__dumulChal.on) && typeof Worker === 'function'"))
        assertTrue(n.contains("window.__dumulChal.u.push(function () { window.Worker = OW; URL.revokeObjectURL = oRev; });"))
    }

    @Test fun pemburuSpandukDilewatiDiFrameTantanganDanAttachShadowDilepas() {
        val p = AdNetScripts.PUSH_JS
        val guard = p.indexOf("if (window.__dumulChal && window.__dumulChal.on) return;")
        assertTrue("penjaga frame", guard >= 0)
        assertTrue("penjaga sebelum penanda terpasang", guard < p.indexOf("window.__dumulAdPush = true;"))
        assertTrue("penjaga sebelum pembungkus", guard < p.indexOf("Element.prototype.attachShadow = function"))
        assertTrue(p.contains("window.__dumulChal.u.push(function () { Element.prototype.attachShadow = attach; });"))
    }

    // v0.36.516: PUSH_JS juga jalan lewat evaluateJavascript, bisa mendahului NETFAIL_JS: penjaganya harus ikut dibawa sendiri
    @Test fun pemburuMembawaPenjagaTantanganSendiri() {
        val p = AdNetScripts.PUSH_JS
        assertTrue(p.startsWith(AdNetScripts.CHALLENGE_JS))
        assertTrue(p.indexOf("__dumulChal = {") < p.indexOf("Element.prototype.attachShadow = function"))
    }

    @Test fun tantanganYangSudahAdaDiDokumenIkutTerdeteksi() {
        val c = AdNetScripts.CHALLENGE_JS
        val cek = c.indexOf("if (window._cf_chl_opt !== undefined)")
        assertTrue(cek >= 0)
        assertTrue("dicek sebelum accessor dipasang", cek < c.indexOf("Object.defineProperty(window, '_cf_chl_opt'"))
        assertTrue(c.contains("document.querySelectorAll('script[src],iframe[src]')"))
    }

    @Test fun hanyaTigaPembungkusMendaftarkanPelepas() {
        // pembungkus baru (fetch/XHR/beacon, kanvas) sengaja tidak dilepas: bukti HP 2026-12-20 verifikasi lolos dengan mereka menyala.
        // v0.36.447: pagar basi sejak mesin scriptlet (v0.36.442): pelepas ketiga ada di Scriptlets.JS sebagai `C.u.push(unwind)` (C = __dumulChal),
        // dua ejaan dihitung bersama, dan scriptlet WOD wajib ikut lepas di frame tantangan
        val semua = listOf(AdNetScripts.NETFAIL_JS, AdNetScripts.PUSH_JS, AdCosmeticScripts.SWEEP_JS, AdCollapseScripts.COLLAPSE_JS, AdFbScripts.FB_BOX_JS, AdFbScripts.FB_APPBAR_JS, AdCosmeticScripts.COSMETIC_JS, AdDiagScripts.DIAGNET_JS, Scriptlets.JS)
        assertEquals(3, semua.sumOf { count(it, "__dumulChal.u.push(") + count(it, "C.u.push(") })
        assertEquals(1, count(Scriptlets.JS, "C.u.push(unwind)"))
    }

    @Test fun diagnosaMelaporkanKeadaanMode() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue(d.contains("' tantangan=' + (ch ? (ch.on ? 'lepas(' + ch.why + ')' : 'siaga') : 'tidak-terpasang')"))
        // baris lama tetap ada dengan urutan yang sama, tantangan disisipkan di antara attachShadowDibungkus dan allow
        assertTrue(d.indexOf("' attachShadowDibungkus=' + patched") < d.indexOf("' tantangan='"))
        assertTrue(d.indexOf("' tantangan='") < d.indexOf("' allow=' + JSON.stringify"))
    }

    // v0.36.597 (D1): label saja tidak cukup menyembunyikan kotak melayang; gerbangnya hanya di jalur label, jalur typing utuh.
    // Perilaku JS-nya dibuktikan harness DOM lama-vs-baru + gerbang HP; di sini bentuk gerbangnya yang dikunci.
    @Test fun labelSajaTidakCukupDanTypingTidakDiganggu() {
        val p = AdNetScripts.PUSH_JS
        val gerbang = p.indexOf("if (!typ) { var why = badgeWhy(root, t.parentNode);")
        assertTrue("gerbang label ada", gerbang >= 0)
        assertTrue("gerbang sesudah cek pemutar", gerbang > p.indexOf("lewati pemutar"))
        assertTrue("gerbang sebelum sembunyi", gerbang < p.indexOf("hide(root);", gerbang))
        // jalur typing tetap: cukup teks typing + sesuatu yang bisa diketuk, tanpa gerbang isi
        assertTrue(p.contains("if (typ && !clickable(root))"))
        assertEquals(1, count(p, "badgeWhy(root, t.parentNode)"))
    }

    @Test fun headerNavDialogDikecualikanDanIsiIklanWajib() {
        val p = AdNetScripts.PUSH_JS
        assertTrue(p.contains("n.tagName === 'HEADER' || n.tagName === 'NAV' || n.tagName === 'DIALOG'"))
        assertTrue(p.contains("if (!isiIklan(root)) return 'tanpa isi iklan';"))
        assertTrue(p.contains("tag === 'img'"))
        assertTrue("cangkang iframe kosong bukan bukti", p.contains("about:blank(?:[?#].*)?"))
        assertTrue(p.contains("tag === 'a' && el.hasAttribute('href')"))
        // r2: kotak itu sendiri dan shadow root terbuka ikut dinilai
        assertTrue(p.contains("if (!el || budget.n-- <= 0)"))
        assertTrue(p.contains("isiIklan(sh.children[j], budget)"))
        assertTrue("isiIklan berbatas simpul", p.contains("budget = budget || { n: 500 }"))
        // tautan hanya dihitung kalau http(s) dan situsnya lain (base eTLD+1 aproksimasi), bukan host sama/subdomain saudara
        assertTrue(p.contains("base(x.hostname) !== base(location.hostname)"))
        assertTrue(p.contains("return 'tanpa isi iklan';"))
    }

    // v0.36.619 (M9): modal/toolbar sah modern menyatakan diri lewat role/aria-modal, bukan tag.
    @Test fun modalDanToolbarBerperanDikecualikanDariLabel() {
        val p = AdNetScripts.PUSH_JS
        assertTrue(p.contains("role.indexOf(' toolbar ') >= 0 || role.indexOf(' navigation ') >= 0"))
        // r2: dialog/banner/aria-modal tidak bebas hanya karena peran (interstitial iklan
        // memakainya juga); wajib bukti isi modal/landmark sah dan tanpa iframe
        assertTrue(p.contains("role.indexOf(' dialog ') >= 0 || role.indexOf(' alertdialog ') >= 0"))
        assertTrue(p.contains("n.getAttribute('aria-modal')"))
        assertTrue(p.contains("&& modalSah(n)) return 'header/nav/dialog sah';"))
        assertTrue(p.contains("role.indexOf(' banner ') >= 0 && bannerSah(n)"))
        assertTrue(p.contains("if (n.querySelector('iframe')) return false;"))
        // wadah kendali tanpa peran: banyak tombol + tautan se-situs bukan kotak iklan;
        // input hidden dan href="#" bukan bukti kendali
        assertTrue(p.contains("input:not([type=\"hidden\" i])"))
        assertTrue(p.contains("if (!href || href.charAt(0) === '#') continue;"))
        assertTrue(p.contains("if (ctl >= 3 && tautanSeSitus(root) >= 2) return 'wadah kendali sah';"))
        // kotak iklan biasa tetap kena: isi iklan tanpa kendali se-situs berujung '' (disembunyikan)
        assertTrue(p.indexOf("if (!isiIklan(root)) return 'tanpa isi iklan';") < p.indexOf("wadah kendali sah"))
    }

    @Test fun daftarAkhiranSitusCerminAdFrames() {
        val p = AdNetScripts.PUSH_JS
        fun daftar(nama: String): List<String> {
            val m = Regex("""var $nama = \[([^\]]*)\]""").find(p) ?: error("$nama tidak ketemu di PUSH_JS")
            return Regex("""'([^']*)'""").findAll(m.groupValues[1]).map { it.groupValues[1] }.toList()
        }
        assertEquals(AdFrames.NF_SLD, daftar("SLD"))
        assertEquals(AdFrames.NF_SLD_ID, daftar("SLD_ID"))
        assertEquals(BlockPolicy.platforms().sorted(), daftar("PLAT").sorted())
    }

    // v0.36.627 batch Low adblock: jaring PUSH melambat lalu berhenti, tenant platform di semua base JS,
    // Sapukan tidak memakai cangkang iframe kosong, saved collapse berbatas tanpa membuang Undo terhubung.
    @Test fun batchLowAdblock627() {
        val p = AdNetScripts.PUSH_JS
        assertFalse("interval 3 detik selamanya", p.contains("setInterval(function () { if (!document.hidden) sched(); }, 3000)"))
        assertTrue(p.contains("ticks < 20 ? 3000 : 15000"))
        assertTrue(p.contains("ticks >= 40"))
        assertTrue("rute SPA menghidupkan jaring", p.contains("__dumulCapReset"))
        for (js in listOf(p, AdCollapseScripts.COLLAPSE_JS, AdCosmeticScripts.SWEEP_JS)) {
            assertTrue("PLAT tenant", js.contains("'github.io'") && js.contains("'blogspot.com'"))
        }
        assertTrue(AdCosmeticScripts.SWEEP_JS.contains("cangkang iframe kosong bukan bukti label iklan"))
        val c = AdCollapseScripts.COLLAPSE_JS
        assertTrue(c.contains("S.saved.length >= 512"))
        assertTrue(c.contains("a[0].isConnected"))
        assertTrue("penuh terhubung berhenti, bukan buang Undo", c.contains("if (S.saved.length >= 512) return false;"))
    }

    @Test fun penandaGantiTetapSekaliDanKurungSeimbang() {
        val n = AdNetScripts.NETFAIL_JS
        assertEquals(1, count(n, "__HOSTS__"))
        assertEquals(count(n, "{"), count(n, "}"))
        assertEquals(count(n, "("), count(n, ")"))
        assertEquals(count(AdNetScripts.CHALLENGE_JS, "{"), count(AdNetScripts.CHALLENGE_JS, "}"))
    }
}
