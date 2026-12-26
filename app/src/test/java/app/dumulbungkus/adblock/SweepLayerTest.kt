package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.438: sapuan otomatis tidak boleh menyapu lapisan layar penuh yang cuma kosong sesaat. Bukti HP 2026-12-20: `lapisan: div.momentsOverlay`
 * (pemutar shorts xHamster, fixed z1600) ikut tersapu saat masih kerangka loading, dan videonya tidak bisa diputar.
 */
class SweepLayerTest {
    private val js = AdCosmeticScripts.SWEEP_JS

    private fun count(s: String, sub: String) = s.split(sub).size - 1

    @Test fun lapisanHanyaDisembunyikanLewatPenunggu() {
        assertEquals(1, count(js, "hide(cur, 'lapisan')"))
        assertTrue(js.contains("if (layerSettled(cur)) hide(cur, 'lapisan');"))
    }

    @Test fun penungguMenolakDialogDanKontrol() {
        val f = js.substring(js.indexOf("function layerSettled"), js.indexOf("function scan()"))
        assertTrue(f.contains("el.getAttribute('role') === 'dialog'"))
        assertTrue(f.contains("el.getAttribute('aria-modal') === 'true'"))
        assertTrue(f.contains("el.querySelector('svg,button,[role=button],picture')"))
        assertTrue("gagal membaca = tidak disapu", f.contains("catch (e) { return false; }"))
    }

    @Test fun penungguMenuntutDwellDanMenjadwalPindaiUlang() {
        val f = js.substring(js.indexOf("function layerSettled"), js.indexOf("function scan()"))
        assertTrue(f.contains("el.__dumulLy = now; setTimeout(sched, 4100); return false;"))
        assertTrue(f.contains("return now - el.__dumulLy >= 3900;"))
    }

    @Test fun penandaDiresetKetikaLapisanSudahBerisi() {
        assertTrue(js.contains("if (big) cur.__dumulLy = 0;"))
        // reset ada sesudah cabang sapu, jadi hanya berlaku untuk lapisan besar yang TIDAK lolos syarat kosong
        assertTrue(js.indexOf("if (layerSettled(cur))") < js.indexOf("if (big) cur.__dumulLy = 0;"))
    }

    @Test fun penjadwalDidefinisikanSebelumDipakaiDanHanyaSekali() {
        assertEquals(1, count(js, "function sched()"))
        assertTrue(js.indexOf("function sched()") < js.indexOf("function layerSettled"))
    }

    @Test fun skripTetapSeimbangDanTanpaDolar() {
        assertEquals(count(js, "{"), count(js, "}"))
        assertEquals(count(js, "("), count(js, ")"))
        // empat `$` yang sah, semuanya jangkar regex: SKIP, LABEL, titik akhir host di base()
        // (v0.36.627), dan about:blank cangkang iframe (v0.36.627); di luar itu tidak boleh ada
        for (jangkar in listOf("github\\.com)$/;", "ad choices)$/i", "replace(/\\.$/, '')", "/^about:blank(?:[?#].*)?$/i")) {
            assertEquals(jangkar, 1, count(js, jangkar))
        }
        assertEquals("hanya empat jangkar regex", 4, count(js, "$"))
    }

    // v0.36.620: label di dalam kotak yang sudah disapu tidak dinilai lagi (anti merembet
    // ke section induk), dan pengecualian sah dinilai sebelum hide label.
    @Test fun labelTidakMerembetDanPengecualianSahDinilaiDulu() {
        assertTrue(js.contains("if (el.children.length !== 0 || sudahDisapu(el)) continue;"))
        assertEquals(1, count(js, "hide(box, 'label')"))
        assertTrue(js.indexOf("if (labelSah(box, el))") < js.indexOf("hide(box, 'label')"))
        for (f in listOf("function sudahDisapu", "function tautanSeSitus", "function modalSah", "function bannerSah", "function labelSah")) {
            assertEquals(f, 1, count(js, f))
        }
        assertTrue(js.contains("n.tagName === 'HEADER' || n.tagName === 'NAV' || n.tagName === 'DIALOG'"))
        assertTrue(js.contains("role.indexOf(' toolbar ') >= 0"))
        assertTrue(js.contains("&& modalSah(n)) return true;"))
        assertTrue(js.contains("role.indexOf(' banner ') >= 0 && bannerSah(n)"))
    }

    @Test fun panjatanLabelBerhentiSebelumSectionKonten() {
        val stop = js.indexOf("up.querySelector(':scope > h1,:scope > h2')")
        assertTrue(stop >= 0 && stop < js.indexOf("box = up;"))
        assertTrue(js.contains("S.saved.some(function (x) { return up.contains(x[0]); })"))
        // v0.36.631: lintas skrip collapse/CSS/PUSH/FB juga menghentikan panjatan
        assertTrue(js.contains("function flagLain(n)"))
        assertTrue(js.contains("n.__dumulCol === 1 || n.__dumulCss === 1 || n.__dumulHid === 1 || n.__dumulFb === 1"))
        assertTrue(js.contains("memuatSembunyiLain(up)"))
    }

    @Test fun diagnosaMencetakKeadaanSapuan() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue(d.contains("--- sapuan otomatis (SWEEP_JS) ---"))
        assertTrue(d.contains("'__dumulSweep runs=' + sw.runs"))
        assertTrue("sesudah bagian COLLAPSE_JS", d.indexOf("--- runtuh slot dan label iklan (COLLAPSE_JS) ---") < d.indexOf("--- sapuan otomatis (SWEEP_JS) ---"))
    }
}
