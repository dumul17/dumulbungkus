package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.296: kunci isi skrip JS adblock sesudah dipindah dari AdBlock ke `AdScripts`. Yang dijaga: penanda yang diganti AdBlock
 * (`__HOSTS__`/`__HP__`/`__TAILS__`/`__CSS__`) tetap ada tepat sekali, penjaga ulang-pasang tiap skrip tetap ada, dan tiap
 * skrip berupa satu fungsi yang langsung dipanggil dengan kurung/kurawal seimbang.
 */
class AdScriptsTest {
    private val all = mapOf(
        "DIAGNET_JS" to AdDiagScripts.DIAGNET_JS,
        "NETFAIL_JS" to AdNetScripts.NETFAIL_JS,
        "FB_APPBAR_JS" to AdFbScripts.FB_APPBAR_JS,
        "COSMETIC_JS" to AdCosmeticScripts.COSMETIC_JS,
        "SWEEP_JS" to AdCosmeticScripts.SWEEP_JS,
        "COLLAPSE_JS" to AdCollapseScripts.COLLAPSE_JS, // v0.36.414
        "FB_BOX_JS" to AdFbScripts.FB_BOX_JS,
        "PUSH_JS" to AdNetScripts.PUSH_JS,
        "DIAG_JS" to AdDiagScripts.DIAG_JS,
        "HIDDEN_LIST_JS" to AdCosmeticScripts.HIDDEN_LIST_JS, // v0.36.432
        "KEEP_FN_JS" to AdCosmeticScripts.KEEP_FN_JS, // v0.36.433
    )

    private fun count(s: String, sub: String) = s.split(sub).size - 1

    @Test fun penandaGantiMasihAdaTepatSekali() {
        assertEquals(1, count(AdNetScripts.NETFAIL_JS, "__HOSTS__"))
        assertEquals(1, count(AdNetScripts.NETFAIL_JS, "__HP__"))
        assertEquals(1, count(AdNetScripts.NETFAIL_JS, "__TAILS__"))
        assertEquals(1, count(AdNetScripts.NETFAIL_JS, "__RULES__")) // v0.36.402
        assertEquals(1, count(AdNetScripts.NETFAIL_JS, "__RPATHS__")) // v0.36.408
        assertEquals(1, count(AdCosmeticScripts.COSMETIC_JS, "__CSS__"))
        assertEquals(1, count(AdCollapseScripts.COLLAPSE_JS, "__SEL__")) // v0.36.414
        assertEquals(1, count(AdCosmeticScripts.COSMETIC_JS, "__SEL__"))
        assertEquals(1, count(AdCosmeticScripts.SWEEP_JS, "__PENANDA__"))
        assertEquals(1, count(AdNetScripts.PUSH_JS, "__TYPING__"))
        assertFalse("__TYPING__" in AdNetScripts.PUSH_JS.replace("__TYPING__", "true")) // v0.36.434: pencatat CSS memakai daftar selektor yang sama
    }

    @Test fun penandaTidakBocorKeSkripLain() {
        for ((n, s) in all) {
            if (n != "NETFAIL_JS") for (k in listOf("__HOSTS__", "__HP__", "__TAILS__", "__RULES__", "__RPATHS__")) assertEquals("$n memuat $k", 0, count(s, k))
            if (n != "COSMETIC_JS") assertEquals("$n memuat __CSS__", 0, count(s, "__CSS__"))
            if (n != "COLLAPSE_JS" && n != "COSMETIC_JS") assertEquals("$n memuat __SEL__", 0, count(s, "__SEL__"))
            if (n != "PUSH_JS") assertEquals("$n memuat __TYPING__", 0, count(s, "__TYPING__"))
            if (n != "SWEEP_JS") assertEquals("$n memuat __PENANDA__", 0, count(s, "__PENANDA__"))
        }
    }

    @Test fun penjagaUlangPasangMasihAda() {
        val guard = mapOf(
            "DIAGNET_JS" to "__dumulDiagNet", "COSMETIC_JS" to "__dumulAdCss", "SWEEP_JS" to "__dumulSweep", "COLLAPSE_JS" to "__dumulCollapse",
            "FB_BOX_JS" to "__dumulFbBox", "FB_APPBAR_JS" to "__dumulFbApp", "PUSH_JS" to "__dumulAdPush",
        )
        for ((n, g) in guard) assertTrue("$n tanpa $g", g in all.getValue(n))
    }

    // v0.36.341: Diagnosa harus mencetak transform elemen melayang + keadaan banner/moved spanduk FB,
    // supaya kegagalan settle() bisa dibedakan dari laporan HP tanpa menebak.
    @Test fun diagMencetakTransformDanBanner() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("transform elemen melayang", "transform=' + p2.transform" in d)
        assertTrue("keadaan __dumulFbApp", "__dumulFbApp" in d)
        assertTrue("tinggi banner", "banner h=" in d)
        assertTrue("banner tidak tercatat", "banner=null" in d)
        assertTrue("geseran moved", "moved=" in d)
    }

    // v0.36.512-513: promo rumah mode bayangan; v0.36.514 dipromosikan ke collapse syarat sempit. Diagnosa tetap hanya membaca.
    @Test fun diagMencatatPromoRumahTanpaMenyembunyikan() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("judul bagian", "--- promo rumah (collapse syarat sempit) ---" in d)
        assertTrue("di depan", d.indexOf("--- promo rumah") < d.indexOf("--- teks typing/join me ---"))
        val fn = d.substringAfter("function promoDiag()").substringBefore("walk(document.documentElement);")
        assertTrue("calon sempit", "len <= 240 && act > 0 && (pos === 'sticky' || pos === 'fixed') && !art && med === 0" in fn)
        assertTrue("batas per calon", "done.length < 4" in fn && "a.length < 4" !in fn) // v0.36.513
        assertTrue("posisi kotak terakhir dicek", "var last = pos ? null : cs(box);" in fn) // v0.36.513
        for (k in listOf(".style", "setProperty", "setAttribute", ".remove(")) assertTrue("mengubah halaman: $k", k !in fn)
    }

    // v0.36.518: dinding anti-adblock mode bayangan. Diagnosa mencatat calon sempit (fixed besar + frasa matikan
    // adblock + ada aksi) tanpa menyembunyikan apa pun; collapse belum disentuh.
    @Test fun diagMencatatDindingAntiAdblockTanpaMenyembunyikan() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("judul bagian", "--- dinding anti-adblock (bayangan, belum disembunyikan) ---" in d)
        assertTrue("sesudah promo", d.indexOf("--- promo rumah") < d.indexOf("--- dinding anti-adblock"))
        assertTrue("di depan typing", d.indexOf("--- dinding anti-adblock") < d.indexOf("--- teks typing/join me ---"))
        val fn = d.substringAfter("function dindingDiag()").substringBefore("function promoDiag()")
        assertTrue("frasa matikan", "matikan|nonaktifkan" in fn && "adblocking" in fn)
        assertTrue("calon sempit", "pos === 'fixed' && besar && act > 0 && t.length <= 800" in fn)
        assertTrue("besar layar", "r.width >= innerWidth * 0.5 && r.height >= innerHeight * 0.3" in fn)
        assertTrue("batas per calon", "done.length < 4" in fn)
        for (k in listOf(".style", "setProperty", "setAttribute", ".remove(", ".click(")) assertTrue("mengubah halaman: $k", k !in fn)
        assertTrue("collapse belum disentuh", "dindingDiag" !in AdCollapseScripts.COLLAPSE_JS && "DINDING" !in AdCollapseScripts.COLLAPSE_JS)
    }

    // v0.36.557: morfem kelas/id mode bayangan (bedah general_hide ABPindo). Diagnosa mencatat would-hit
    // iklan/ads/advert + posisi/slot, banner polos + carousel/hero sebagai lawan, risiko generichide;
    // nol mutasi dan collapse belum disentuh, promosi menunggu data mode tes.
    @Test fun diagMencatatMorfemKelasIdTanpaMenyembunyikan() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("judul bagian", "--- morfem kelas/id (bayangan 557, belum disembunyikan) ---" in d)
        assertTrue("sesudah ruang kosong", d.indexOf("--- ruang kosong atas") < d.indexOf("--- morfem kelas/id"))
        assertTrue("di depan typing", d.indexOf("--- morfem kelas/id") < d.indexOf("--- teks typing/join me ---"))
        val fn = d.substringAfter("function morfemDiag()").substringBefore("walk(document.documentElement);")
        assertTrue("inti morfem", "iklan: 1, ads: 1, advert: 1" in fn)
        assertTrue("posisi morfem", "atas: 1, bawah: 1" in fn && "parallax: 1" in fn)
        assertTrue("lawan carousel/hero", "hero: 1, carousel: 1" in fn && "banner-polos" in fn)
        assertTrue("risiko generichide", "teks-panjang" in fn && "media-banyak" in fn && "artikel" in fn)
        assertTrue("calon sempit", "kuat && !risiko.length && (pos.length || slot.length || ukuran || bentuk)" in fn)
        assertTrue("batas pindai", "q < 20000" in fn && "kuat ? nKuat >= 12 : nLemah >= 4" in fn)
        assertTrue("hanya calon berukuran menelan anak", "if (calon === 'ya' && !kempes) done.push(el);" in fn && fn.split("done.push(").size == 2)
        assertTrue("potongan dilaporkan", "TERPOTONG" in fn)
        for (k in listOf(".style", "setProperty", "setAttribute", ".remove(", ".click(")) assertTrue("mengubah halaman: $k", k !in fn)
        assertTrue("collapse belum disentuh", "morfemDiag" !in AdCollapseScripts.COLLAPSE_JS)
    }

    // v0.36.559: kunci gulir mode bayangan (bedah :style overflow ABPindo). Diagnosa mencatat kunci
    // html/body + overlay bukti dinding/age-gate/paywall menutup tengah; modal/menu/login/cookie/
    // header/popup kecil lawan; overlay sembunyi empat bentuk bukan bukti. Nol mutasi, collapse utuh.
    @Test fun diagMencatatKunciGulirTanpaMenetralisasi() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("judul bagian", "--- kunci gulir (bayangan 559, belum dinetralisasi) ---" in d)
        assertTrue("sesudah morfem", d.indexOf("--- morfem kelas/id") < d.indexOf("--- kunci gulir"))
        assertTrue("di depan typing", d.indexOf("--- kunci gulir") < d.indexOf("--- teks typing/join me ---"))
        val fn = d.substringAfter("function gulirDiag()").substringBefore("walk(document.documentElement);")
        assertTrue("kunci overflow", "k.ov === 'hidden' || k.ov === 'clip'" in fn && "bodyFixed" in fn && "tinggiKunci" in fn)
        assertTrue("bukti dinding", "verifikasi (usia|umur)" in fn && "paywall" in fn && "bukti-dinding" in fn)
        assertTrue("calon sempit", "terkunci && tampil && besar && tengah && jenis === 'bukti-dinding' && !risiko.length" in fn)
        assertTrue("lawan sah", "'modal-sah'" in fn && "'menu'" in fn && "'login'" in fn && "'cookie'" in fn && "'header'" in fn)
        assertTrue("sembunyi empat bentuk", "'sudah-runtuh'" in fn && "'css-none'" in fn && "'ukuran-nol'" in fn && "__dumulCol" in fn)
        assertTrue("why", "'kunci+overlay-bukti'" in fn && "'tidak-terkunci'" in fn && "'kunci-tanpa-overlay'" in fn)
        assertTrue("batas pindai", "q < 20000" in fn && "TERPOTONG" in fn)
        assertTrue("jatah bukti terpisah", "utama ? nBukti >= 8 : nLain >= 8" in fn)
        assertTrue("hanya calon menelan anak", "if (calon === 'ya') catat.push(el);" in fn && fn.split("catat.push(").size == 2)
        assertTrue("fixed stylesheet terbaca", "st.position === 'fixed' && besar" in fn)
        assertTrue("salah tangkap ditahan", "st.opacity === '0'" in fn && "t.length > 800" in fn)
        for (k in listOf(".style", "setProperty", "setAttribute", ".remove(", ".click(")) assertTrue("mengubah halaman: $k", k !in fn)
        assertTrue("collapse belum disentuh", "gulirDiag" !in AdCollapseScripts.COLLAPSE_JS)
    }

    // v0.36.514: promosi promo rumah ke collapse. Perilaku JS dibuktikan harness DOM scratch + HP; di sini dikunci syarat sempitnya:
    // sticky/fixed, pendek, ada aksi, luar artikel, tanpa media/formulir, kept menang, revive + undo ikut.
    @Test fun collapsePromoRumahSyaratSempit() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function promoOk(box)").substringBefore("function sideLabels(el)")
        assertTrue("sticky/fixed saja", "pos !== 'sticky' && pos !== 'fixed'" in fn)
        assertTrue("di luar artikel", "box.closest('article')" in fn)
        assertTrue("pendek + frasa", "t.length > 240 || !PROMO.test(t)" in fn)
        assertTrue("tanpa media/formulir", "PROMOMEDIA" in fn && "img,picture,video,audio,iframe" in s)
        assertTrue("ada aksi", "a[href],button,[role=button]" in fn)
        assertTrue("kept menang", "promoKept(box)" in fn && "__dumulKept" in s.substringAfter("function promoKept(box)").substringBefore("function promoOk(box)"))
        assertTrue("masuk scan", "scanPromo();" in s)
        assertTrue("revive promo", "promoOk(S.rbox[w])" in s)
        assertTrue("undo promo", "S.rbox = []" in s)
        assertTrue("log promo", "hide(box, 'promo')" in s)
    }

    // v0.36.539: slot Detik kosong berlabel + teks perabot scroll/close saja boleh runtuh; frasa persis, kept menang,
    // revive tidak menghidupkan lagi hanya karena teks perabot, kotak ads-slot kosong dua pindai.
    @Test fun collapseSlotPerabotDetikSyaratSempit() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("frasa perabot persis", "scroll to continue( with content)?|close ads?" in s)
        assertTrue("adOnly menerima perabot", "!furniture(t)" in s)
        assertTrue("liveText mengabaikan perabot", "!furniture(v)" in s)
        assertTrue("parallax lewat pagar tinggi", "rc.height > vh * 1.5" in s)
        val fn = s.substringAfter("function scanAdsSlot(vw, vh)").substringBefore("function sideLabels(el)")
        assertTrue("kelas ads-slot", "__SLOT__" in fn)
        assertTrue("di luar artikel", "el.closest('article')" in fn)
        assertTrue("isi dinilai pseudoWalk", "pseudoWalk(el)" in fn && "r.txt > 60" in fn)
        assertTrue("dua pindai", "__dumulPend2" in fn)
        assertTrue("kept menang", "promoKept(el)" in fn)
        assertTrue("masuk scan + pbox", "scanAdsSlot(window.innerWidth" in s && "S.pbox.push(el)" in fn)
    }

    // v0.36.540: sisa Detik sesudah 539 (parallax berlabel tampil lagi) + cangkang Sindo (warp-ads-paralax "close").
    // Revive lbox memakai kriteria hide yang sama (adOnly), label tampil dinilai ulang, shellUp dipanggil dari
    // jalur slot biasa dan label, pagar artikel + kept di cangkang. Perilaku dibuktikan harness DOM 14/14.
    @Test fun collapseCangkangSindoDanReviveDetik() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("revive lbox kriteria adOnly", "var live = !adOnly(b).ok;" in s && "liveText(b) > 0" !in s)
        assertTrue("label tampil dinilai ulang", "he.__dumulLab = 0;" in s)
        assertTrue("shellUp dari slot biasa", "if (col) shellUp(el);" in s)
        assertTrue("shellUp dari label", "S.lbox.push(box); he.__dumulLab = 1; shellUp(box);" in s)
        val fn = s.substringAfter("function shellUp(el)").substringBefore("function scanPseudo(vw, vh)")
        assertTrue("cangkang luar artikel", "p.closest('article')" in fn)
        assertTrue("kept menang di cangkang", "promoKept(p)" in fn)
        assertTrue("wajib slot + teks pendek", "pseudoWalk(p)" in fn && "r.txt > 60" in fn)
    }

    // v0.36.542: sisa sesudah 540 di HP: label parallax Detik dalam di list-content tidak terjangkau cap
    // 8000 simpul teks, dan cangkang Sindo tidak dinilai karena slot dalamnya runtuh lewat wrap/CSS
    // (el sendiri bukan __dumulCol). Perabot "close" polos + tombol close ikut diterima.
    @Test fun collapseSisaDetikSindoSesudah540() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("cap label lebih jauh, kandidat dibatasi", "n < 40000 && cand < 80" in s)
        assertTrue("shellUp juga untuk slot CSS/wrap tersembunyi", "getComputedStyle(el).display === 'none'" in s && "if (col) shellUp(el);" in s)
        assertTrue("perabot close polos", "close ads?|close|tutup iklan|tutup" in s)
        assertTrue("tombol close polos", "/^(close|tutup|close ad|tutup iklan)" in s)
    }

    // v0.36.544: label parallax Detik tampil ok=true slot=true lbox=0 sesudah 542; label di kotak
    // tersembunyi dilewati sebelum cap kandidat, penghitung pindai tampil di Diagnosa.
    @Test fun collapseLabelTersembunyiTidakMakanCap() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function scanLabels(vw, vh)").substringBefore("function collapseUp(el)")
        assertTrue("leluhur tersembunyi dilewati", "hiddenAnc(he)" in fn && "skip++; continue;" in fn)
        assertTrue("dilewati sebelum kandidat", fn.indexOf("hiddenAnc(he)") < fn.indexOf("cand++; labelBox"))
        assertTrue("penghitung pindai", "S.lab = { n: n, seen: seen, cand: cand, skip: skip" in fn)
        assertTrue("penghitung di Diagnosa", "lab[n=' + c.lab.n" in AdDiagScripts.DIAG_JS)
    }

    // v0.36.546: parallax Okezone tanpa label (WA0002 collapse=12, label teks=0): frasa Indonesia
    // "Scroll kebawah untuk membaca artikel" jadi perabot + pemicu, kotak wajib slot+perabot saja.
    @Test fun collapseParallaxScrollIndonesiaOkezone() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("frasa Indonesia persis", "(scroll|gulir) ke ?bawah untuk (membaca|melanjutkan)" in s)
        val fn = s.substringAfter("function scanScroll(vw, vh)").substringBefore("function scanFrames(vw, vh)")
        assertTrue("pemicu frasa scroll saja", "furniture(tr)" in fn && "/scroll|gulir/i.test(tr)" in fn)
        assertTrue("di luar artikel", "he.closest('article')" in fn)
        assertTrue("isi slot+perabot saja", "pseudoWalk(cur)" in fn && "r.slot && r.txt <= 60" in fn)
        assertTrue("saudara sebelum bilah", "bar.previousElementSibling" in fn)
        assertTrue("ukuran parallax", "rc.width < vw * 0.5" in fn && "rc.height < 80" in fn && "rc.height > vh * 1.5" in fn)
        assertTrue("dua pindai + kept", "__dumulPend3" in fn && "promoKept(target)" in fn)
        assertTrue("masuk scan + pbox", "scanScroll(window.innerWidth" in s && "S.pbox.push(target)" in fn)
        assertTrue("log parallax-scroll", "hide(target, 'parallax-scroll')" in fn)
    }

    // v0.36.547: gerbang HP 543-546: label Detik berpadding tidak terhitung seen dan bilah Okezone
    // tidak jadi kandidat karena cap panjang mentah sebelum trim; banner Missav + iframe bokepking
    // ditolak tanpa sebab tercatat. Trim dulu baru cap, Diagnosa mencatat why, nol vonis baru lain.
    @Test fun collapsePemicuTeksTrimDuluDanDiagnosaWhy() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val lab = s.substringAfter("function scanLabels(vw, vh)").substringBefore("function collapseUp(el)")
        assertTrue("label trim sebelum cap", "v.length > 512" in lab && "tr.length > 24" in lab && "v.length > 24" !in lab)
        val scr = s.substringAfter("function scanScroll(vw, vh)").substringBefore("function scanFrames(vw, vh)")
        assertTrue("scroll normalisasi sebelum cap", "v.length > 512" in scr && "tr.length > 60" in scr && "v.length > 60" !in scr)
        assertTrue("penghitung scroll", "S.scr = { n: n, seen: seen, cand: cand, skip: skip, why: why }" in scr)
        assertTrue("penghitung scroll di Diagnosa", "scr[n=' + c.scr.n" in AdDiagScripts.DIAG_JS)
        assertTrue("why banner isi", "function bannerContentWhy(el)" in s && "'media/formulir '" in s && "'tautan lintas '" in s)
        assertTrue("why banner geometri/leluhur", "function bannerWhy(el, vw, vh)" in s && "'leluhur artikel/nav/header/footer'" in s)
        assertTrue("syarat banner tidak berubah", "function bannerContentOk(el) { return !bannerContentWhy(el); }" in s && "function bannerOk(el, vw, vh) { return !bannerWhy(el, vw, vh); }" in s)
        assertTrue("why banner di Diagnosa", "'banner tolak: '" in AdDiagScripts.DIAG_JS && "S.ban = ban;" in s)
        assertTrue("ringkasan iframe blank host+path saja", "function blankWhy(f)" in s && "a.hostname" in s && "a.pathname.slice(0, 60)" in s && "a.search" !in s)
        assertTrue("why iframe di Diagnosa", "'iframe blank tolak: '" in AdDiagScripts.DIAG_JS && "S.frm = frm;" in s)
    }

    // v0.36.548: syarat dua pindai (label-CSS/ads-slot/parallax-scroll/melayang) menjadwalkan pindai
    // keduanya sendiri, kandidat yang muncul telat di halaman diam tidak menggantung; Diagnosa
    // mencatat kotak di 1/3 atas layar (tag/id/kelas + ukuran + vonis pseudoWalk, tanpa teks/tautan).
    @Test fun collapsePindaiKeduaDijadwalkanDanDiagnosaKotakKosong() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("again satu timer saja", "var againTimer = 0;" in s && "if (againTimer) return;" in s)
        assertTrue("pend label-CSS dijadwalkan", "el.__dumulPend = S.runs; again();" in s)
        assertTrue("pend ads-slot dijadwalkan", "el.__dumulPend2 = S.runs || 1; again();" in s)
        assertTrue("pend parallax-scroll dijadwalkan", "target.__dumulPend3 = S.runs || 1; why = 'menunggu pindai kedua'; again();" in s)
        assertTrue("pend melayang dijadwalkan", "el.__dumulFp = S.runs || 1; again();" in s)
        assertTrue("tetap dibatasi plafon pindai", "S.runs >= S.cap" in s && "cap: 30" in s)
        assertTrue("kotak kosong di Diagnosa", "window.__dumulBlankWhy = function" in s && "kotak di 1/3 atas layar" in AdDiagScripts.DIAG_JS)
        assertTrue("blankWhy tanpa teks/tautan", "elementFromPoint" in s && !Regex("""r\.tx\b""").containsMatchIn(s.substringAfter("window.__dumulBlankWhy").substringBefore("var timer = 0, last = 0;")))
    }


    // v0.36.549: bayangan ruang kosong atas (bedah ABPindo rc/:style). Rekam otomatis 2/6/12 dtk koordinat
    // dokumen, konten bermakna bukan LABEL/furniture dan bukan fixed, penyebab leluhur+saudara, kelas dikenal
    // label pembanding saja; gapMeasure sendiri nol mutasi, tindakan owl gaze 551 di owlConsider.
    @Test fun bayanganRuangKosongAtas() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function gapMeasure(tag)").substringBefore("var timer = 0, last = 0;")
        assertTrue("rekam 2/6/12 dtk", "[2000, 6000, 12000].forEach" in s && "gapMeasure((ms / 1000) + 's')" in s)
        assertTrue("koordinat dokumen", "var sy = window.scrollY" in fn && "r.top + sy" in fn)
        assertTrue("perabot bukan konten", "LABEL.test(t) || furniture(t)" in fn && "perabotDiCelah" in fn)
        assertTrue("fixed dilewati", "gapFixed(he)" in fn && "position === 'fixed'" in s)
        assertTrue("penyebab leluhur+saudara", "cs.paddingTop" in fn && "cs.marginTop" in fn && "previousElementSibling" in fn && "saudara=[" in fn)
        assertTrue("kelas dikenal label saja", "content-wrap|wrap-all|t480|hasBillboard" in fn && "(label saja)" in fn)
        assertTrue("calon tidak memakai kelas dikenal", "var calon = gap >= 180" in fn && "known" !in fn.substringAfter("var calon").substringBefore(";"))
        assertTrue("nol mutasi", "hide(" !in fn && "setProperty" !in fn && "classList" !in fn)
        assertTrue("luar layar dan transparan bukan konten", "r.right > 0 && r.left <" in s && "cs.opacity === '0'" in s)
        assertTrue("telusur sampai body", "depth < 30" in fn && "n === document.body" in fn)
        assertTrue("di Diagnosa", "ruang kosong atas (owl gaze 551" in AdDiagScripts.DIAG_JS && "function gapDiag()" in AdDiagScripts.DIAG_JS)
    }

    // v0.36.550: probe saudara ruang kosong mencatat semua saudara tinggi >= 80px sebelum konten pertama,
    // termasuk slot CLOSE AD + SCROLL sekaligus; teks isi tidak dicetak, cuma token perabot + kelas teks.
    @Test fun probeSaudaraRuangKosong() {
        val s = AdCollapseScripts.COLLAPSE_JS
        // v0.36.551: fungsi owl gaze duduk di antara probe dan gapMeasure; pagar probe dibatasi ke wilayahnya
        val fn = s.substringAfter("function gapMeasure(tag)").substringBefore("var timer = 0, last = 0;")
        val probe = s.substringAfter("function gapSiblingText(sib)").substringBefore("function owlContains(")
        assertTrue("semua saudara tinggi", "sr.height < 80" in fn && "previousElementSibling" in fn && "saudaraDicek >= 500" in fn && "batas-periksa" in fn)
        assertTrue("8 tertinggi urut topDok", "b.h - a.h" in fn && "slice(0, 8)" in fn && "saudaraLebih" in fn && " lagi" in fn && "saudaraLihat" !in fn)
        assertTrue("token perabot gabungan", "close-ad" in probe && "scroll-continue" in probe && "campuran" in probe && "perabot" in probe)
        assertTrue("teks lewati script rapikan dulu", "SCRIPT|STYLE|NOSCRIPT|TEMPLATE" in probe && "pieces.join" in probe && "slice(0, 2000)" in probe && "textContent" !in probe)
        assertTrue("format saudara", "saudara=[" in fn && "topDok=" in fn && "describe(sib)" in fn)
        assertTrue("probe nol mutasi", "hide(" !in probe && "setProperty" !in probe && "classList" !in probe)
    }

    // v0.36.551: promosi owl gaze + revisi pengaman. Celah menetap dua rekaman + bukti iklan yang
    // menempel pada elemen penyebab -> saudara diruntuhkan dulu, ukur ulang, properti dinetralisasi
    // hanya bila menjelaskan >= separuh celah sisa dan menyisakan ruang header; tanpa cabut kelas/domain.
    @Test fun owlGazePromosiRuangKosong() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function owlConsider(").substringBefore("function gapMeasure(tag)")
        assertTrue("dua rekaman menetap", "S.owlSeenN < 2" in fn && "menunggu-rekaman-kedua" in fn && "S.owlSeen = ''" in fn)
        assertTrue("rekaman ulang terjadwal", "function owlAgain()" in s && "owlAgain(); return ' owl-gaze=menunggu-rekaman-kedua'" in fn && "S.owlAgainN >= 6" in s && "S.gap.length >= 8" in s)
        assertTrue("bukti menempel penyebab", "owlEvidence(props[j], best, perabotEls, sibs, props)" in fn && "di dalam elemen penyebab atau tepat di sebelahnya" in s && "owlContains(p.el, e)" in s && "slot di atas hero" in s)
        assertTrue("saudara dulu ukur ulang", fn.indexOf("hide(cand[b].el") < fn.indexOf("sum >= sisa * 0.5") && "best.getBoundingClientRect().top" in fn)
        assertTrue("separuh celah sisa tidak dilewati saudara", "sum >= sisa * 0.5" in fn && "cand.length > 0 || sum" !in fn && "gap >= 180" in fn && "vh * 0.2" in fn)
        assertTrue("ruang header disisakan", "function owlReserve(vh)" in s && "cs.position !== 'fixed' && cs.position !== 'sticky'" in s && "var allowed = sisa - reserve" in fn && "ruang-header" in fn)
        assertTrue("netralisasi target bukan nol membabi buta", "setProperty(p.prop, target + 'px', 'important')" in s && "eligible[a].val - red" in fn && "classList" !in fn && "removeAttribute('class')" !in s)
        assertTrue("saudara perabot syarat sempit", "x.h < 180" in s && "liveText(el) > 60" in s && "closest('article')" in s && "promoKept(el)" in s)
        assertTrue("kept/pulih menang properti", "if (promoKept(p.el) || pulihAtas(p.el)) return false" in s)
        assertTrue("observer atribut style", "attributeFilter: ['style']" in s && "function owlObserve(el)" in s && "owlObserve(p.el)" in s && "owlObserve(cand[b].el)" in fn)
        assertTrue("awasi pasang lagi", "function owlWatch()" in s && "owlWatch(); } catch" in s && "owl-gaze-pasang-lagi" in s && "a[4] + 'px'" in s)
        assertTrue("pasang lagi maks 3 lalu menyerah", "el.__dumulOwlN > 3" in s && "function owlRetry(el, what)" in s && "owl-gaze-menyerah" in s && "pasang-lagi=3" in s && "__dumulOwlMo.disconnect()" in s && "S.owlGive" in s)
        assertTrue("header jauh tetap terbaca cap aman", "document.elementFromPoint" in s && "header,nav,[role=\"banner\"]" in s && "i < 3000" in s && "j < 200" in s)
        assertTrue("diagnosa semua rekaman sampai 8", "c.gap.slice(0, 8)" in AdDiagScripts.DIAG_JS && "c.gap.slice(0, 3)" !in AdDiagScripts.DIAG_JS && "c.owlGive" in AdDiagScripts.DIAG_JS)
        assertTrue("risiko hero bawah slot sadar undo", "hero sah tepat di bawah slot" in s && "jalannya Undo" in s) // susulan2 551: urutan kata di JS, bukan KDoc
        assertTrue("undo pulihkan properti", "Undo memulihkan properti owl gaze" in s && "S.owl = []" in s && "S.gbox = []" in s && "S.owlObs[d].disconnect()" in s)
        assertTrue("revive saudara jadi konten", "saudara owl gaze jadi konten nyata" in s)
        assertTrue("kelas dikenal tetap label saja", "known" !in fn)
    }

    // v0.36.558: bukti top owl gaze (Sindo mode tes gap 493 top=480 perabot=0 owl-gaze=tidak):
    // slot runtuh ber-morfem kuat di dalam leluhur ber-top atau saudara tepat sebelumnya jadi bukti,
    // margin/padding tidak ikut jalur ini; Diagnosa mencatat why owl tidak bertindak.
    @Test fun owlGazeBuktiTopDanWhy() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function owlConsider(").substringBefore("function gapMeasure(tag)")
        assertTrue("bukti top masuk evidence", "owlTopEvidence(p, best)" in s && "function owlTopEvidence(p, best)" in s)
        assertTrue("hanya properti top bukan body", "p.prop !== 'top' || p.el === document.body" in s)
        assertTrue("saudara tepat sebelumnya", "roots.push(p.el.previousElementSibling)" in s && "d < 2000" in s)
        assertTrue("slot harus sudah runtuh", "n.__dumulCol" in s && "getComputedStyle(e).display === 'none'" in s && "slot hidup belum bukti" in s)
        assertTrue("wajib nama parallax, footer/bawah ditolak", "/paral+ax/.test(nama)" in s && "!/footer|bottom|bawah/.test(nama)" in s && "if (!owlParalaxSlot(e)) continue;" in s)
        assertTrue("morfem kuat token habis lawan ditolak", "function owlMorfemKuat(el)" in s && "hero|carousel|slider" in s && "idmuvi|gmr|ktz" in s && "closest('article')" in s)
        assertTrue("why diagnosa", "why=tanpa-bukti" !in fn && "'tanpa-bukti'" in fn && "'properti-kurang-separuh'" in fn && "'celah-kecil'" in fn && "'tanpa-sebab'" in fn && "owl-gaze=tidak why=" in fn)
        assertTrue("separuh dan ruang header tetap", "sum >= sisa * 0.5" in fn && "var allowed = sisa - reserve" in fn)
    }

    // v0.36.543: sisa Missav tanpa label/selektor (collapse disembunyikan=0): iframe ukuran baku /smartpop/ lintas situs,
    // iframe ukuran baku about:blank kosong/berisi iframe iklan saja, banner fixed sudut bawah tanpa teks satu tautan
    // lintas situs. Menetap >= 3,9 dtk dua pindai, kept menang, revive/Undo ikut; widget hidup tidak disentuh.
    @Test fun collapseSisaMissavTanpaLabel() {
        val s = AdCollapseScripts.COLLAPSE_JS
        val fn = s.substringAfter("function scanFrames(vw, vh)").substringBefore("function sideLabels(el)")
        assertTrue("ukuran baku iklan", "adSize(Math.round(rc.width), Math.round(rc.height))" in fn && "[300,250]" in s && "[300,100]" in s)
        assertTrue("smartpop lintas situs saja", "path.indexOf('/smartpop/') >= 0 && adFrame(f)" in s)
        assertTrue("blank kosong/iframe iklan saja", "blankSlot(f) ? 'iframe-kosong'" in s && "querySelector('a[href],img,picture,video,audio" in s)
        assertTrue("nama pemutar/widget menolak", "KEEP.test(nm) || FSAFE.test(nm)" in s)
        assertTrue("menetap 3,9 dtk", "Date.now() - el[at] >= 3900" in s && "settled(el, '__dumulFrameAt'" in fn && "settled(cur, '__dumulBannerAt'" in fn)
        assertTrue("kept menang iframe", "promoKept(el)" in fn && "promoKept(par)" in fn)
        assertTrue("banner fixed sudut bawah", "pos !== 'fixed'" in fn && "vh - r.bottom > 60" in fn && "r.height > 170" in fn)
        assertTrue("banner tepat satu tautan lintas, tanpa teks", "cross !== 1" in fn && "liveText(el)" in fn && "KEEP.test(href)" in fn)
        assertTrue("banner tanpa formulir/media", "form,input,textarea,select,video,audio,iframe" in fn)
        assertTrue("masuk scan", "scanFrames(window.innerWidth" in s && "scanBanner(window.innerWidth" in s)
        assertTrue("revive iframe + banner", "!frameSlotWhy(pb)" in s && "!bannerContentOk(fb)" in s)
        assertTrue("log tiga pemicu", "hide(el, why)" in fn && "'banner-melayang'" in fn && "'iframe-smartpop'" in s)
    }

    // v0.36.345: bar "Bergabung grup" disembunyikan hanya kalau teks/aria-label-nya persis ajakan gabung;
    // kandidat geometri lain tetap digeser. Pagar sumber: pola JOIN + penanda dbg + cetakan Diagnosa bar tersembunyi.
    @Test fun fbAppBarMenyembunyikanBarGabung() {
        val s = AdFbScripts.FB_APPBAR_JS
        assertTrue("pola ajakan gabung", "(bergabung|gabung)( ke)? grup" in s)
        assertTrue("varian Inggris", "join( this)? group" in s)
        assertTrue("bar disembunyikan", "sembunyi-gabung" in s)
        assertTrue("bukan gabung tetap digeser", "geser-bukan-gabung" in s)
        assertTrue("diagnosa bar tersembunyi", "barGabungTersembunyi=" in AdDiagScripts.DIAG_JS)
    }

    @Test fun tiapSkripSatuFungsiLangsungDipanggil() {
        for ((n, s) in all) {
            val t = s.trim()
            assertTrue("$n tidak diawali (function", t.startsWith("(function"))
            assertTrue("$n tidak ditutup })()", t.endsWith("})();") || t.endsWith("})()"))
            assertEquals("$n kurung kurawal", count(t, "{"), count(t, "}"))
        }
    }

    // v0.36.414 (adblock adaptif 4): sweep-lite + runtuhkan slot. Eksekusi JS tidak bisa dibuktikan di JVM (dibuktikan lewat harness DOM
    // scratch + HP); yang dikunci di sini: daftar kecuali sama dengan penyapu, murni display:none, tanpa hapus elemen, batas pindai.
    @Test fun runtuhSlotMemakaiDaftarKecualiYangSamaDenganPenyapu() {
        fun skip(js: String): String {
            val a = js.indexOf("var SKIP = ")
            assertTrue("tanpa var SKIP", a >= 0)
            return js.substring(a, js.indexOf(";", a))
        }
        assertEquals(skip(AdCosmeticScripts.SWEEP_JS), skip(AdCollapseScripts.COLLAPSE_JS))
    }

    @Test fun runtuhSlotHanyaMenyembunyikanTidakMenghapus() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue(s.contains("setProperty('display', 'none', 'important')"))
        for (bad in listOf(".remove()", "removeChild", "innerHTML", "outerHTML", "replaceWith", "insertBefore", "appendChild")) {
            assertTrue("memuat $bad", !s.contains(bad))
        }
        assertTrue("bisa diurungkan", s.contains("window.__dumulCollapseUndo = function"))
        assertTrue("hanya frame teratas", s.contains("window.top !== window"))
        assertTrue("batas pindai", s.contains("S.runs >= S.cap") && s.contains("cap: 30"))
        assertTrue("pembungkus berisi dikembalikan", s.contains("function revive()"))
    }

    @Test fun runtuhSlotMelewatiTagStrukturDanMedia() {
        val s = AdCollapseScripts.COLLAPSE_JS
        for (tag in listOf("MAIN", "ARTICLE", "NAV", "FORM", "TABLE", "VIDEO", "CANVAS")) assertTrue("STRUCT tanpa $tag", s.contains(tag))
        assertTrue(s.contains("video,audio,object,embed,input,select,textarea,form,canvas"))
    }

    // v0.36.415: label "Advertisement"/"Iklan" jadi pemicu runtuh slot. Perilaku JS dibuktikan harness DOM scratch + HP; di sini yang dikunci:
    // daftar KEEP sama dengan penyapu, pembatas (simpul teks, tinggi kotak, iframe satu situs), dan penjaga isi nyata.
    @Test fun runtuhSlotDaftarKeepSamaDenganPenyapu() {
        fun keep(js: String): String {
            val a = js.indexOf("var KEEP = ")
            assertTrue("tanpa var KEEP", a >= 0)
            return js.substring(a, js.indexOf(";", a))
        }
        assertEquals(keep(AdCosmeticScripts.SWEEP_JS), keep(AdCollapseScripts.COLLAPSE_JS))
    }

    @Test fun labelJadiPemicuDenganPembatasDanPenjaga() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue(s.contains("createTreeWalker(document.body, 4, null)"))
        assertTrue(s.contains("function adOnly(root)"))
        assertTrue(s.contains("function labelBox("))
        assertTrue("batas simpul teks", s.contains("n < 40000") && s.contains("cand < 80"))
        assertTrue("kotak setinggi layar dilewati", s.contains("vh * 0.9"))
        assertTrue("iframe satu situs dan pemutar tidak disentuh", s.contains("base(sh) === base(host) || KEEP.test(src)"))
        assertTrue("dikembalikan kalau ada teks nyata", s.contains("LABWORDS"))
        assertTrue("dikembalikan kalau isi jadi media/formulir/konten (adOnly menolak, v0.36.540)", s.contains("var live = !adOnly(b).ok;"))
        for (tag in listOf("INPUT", "TEXTAREA", "BUTTON")) assertTrue("STRUCT2 tanpa $tag", s.contains(tag))
    }

    // v0.36.417: label buatan CSS (::before/::after) jadi pemicu. Perilaku JS dibuktikan harness jsdom scratch + HP; di sini yang dikunci:
    // kandidat sempit, wajib ada slot, teks pendek saja, tautan/gambar/prosa menolak, dua pindai, dan revive bila terisi.
    @Test fun labelCssJadiPemicuDenganKandidatSempitDanDuaPindai() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue(s.contains("function scanPseudo("))
        assertTrue("kandidat sempit, bukan semua div", s.contains("__PSQ__"))
        assertTrue("batas kandidat", s.contains("Math.min(list.length, 120)"))
        assertTrue("label dibaca dari ::before/::after", s.contains("'::after' : '::before'"))
        assertTrue("wajib ada slot", s.contains("!r.slot"))
        assertTrue("teks pendek saja", s.contains("r.txt > 60") && !s.contains("textContent || '').replace(LABWORDS"))
        assertTrue("prosa dan tautan ditolak", s.contains("var PROSE = ") && s.contains("/^https?:/i.test(c.getAttribute('href')"))
        assertTrue("dua pindai sebelum menyembunyikan", s.contains("el.__dumulPend >= S.runs"))
        assertTrue("pembungkus ikut runtuh", s.contains("S.pbox.push(el); collapseUp(el)"))
        assertTrue("dikembalikan kalau terisi", s.contains("S.pbox = kp;") && s.contains("naturalWidth > 40"))
        assertTrue("iframe pihak ketiga tidak menghidupkan lagi (anti kedip)", s.contains("if (!adFrame(fr[f])) plive = true;") && !s.contains("iframe[src]:not"))
        assertTrue("diurungkan lewat Undo", s.contains("S.pbox = []; S.rbox = []; S.gbox = []") && s.contains("S.log = []")) // v0.36.514 rbox + v0.36.551 gbox/owl di baris Undo yang sama, S.log baris berikutnya
        assertTrue("Diagnosa memuat pbox", AdDiagScripts.DIAG_JS.contains("' pbox=' + (c.pbox || []).length"))
    }

    // v0.36.519: kotak .adsinfo berlabel CSS "Ad" berisi iframe srcdoc kosong runtuh lewat jalur label-CSS;
    // srcdoc terisi menolak + menghidupkan lagi, pengecualian pengguna menang, dua pindai tetap.
    @Test fun slotSrcdocKosongBerlabelAdRuntuhSempit() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("kandidat kelas persis adsinfo", s.contains("__PSQ__"))
        assertTrue("srcdoc kosong dinilai dari dokumennya", s.contains("function srcdocKosong(f)") && s.contains("f.hasAttribute('srcdoc')") && s.contains("d.body.querySelector('a[href],img"))
        assertTrue("srcdoc terisi menolak", s.contains("st.why = 'srcdoc terisi'"))
        assertTrue("srcdoc kemudian terisi menghidupkan lagi", s.contains("if (!srcdocKosong(fr[f]) && !pb.__dumulHidup) plive = true;"))
        assertTrue("pengecualian pengguna menang", s.contains("if (promoKept(el)) continue;"))
        assertTrue("dua pindai tetap", s.contains("el.__dumulPend >= S.runs"))
    }

    // v0.36.522: slot iklan HIDUP berlabel "Ad" (kotak adsinfo, satu iframe srcdoc berisi kreatif) ikut runtuh sempit;
    // kandidat lain tetap menolak srcdoc terisi, formulir/tombol di dalam menolak, ukuran slot saja, revive bila berubah.
    @Test fun slotHidupBerlabelAdRuntuhSempit() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("hidup hanya kotak adsinfo persis", s.contains("function adsInfo(el)") && s.contains("pseudoWalk(el, adsInfo(el))") && s.contains("hidup && !st.hidup && srcdocHidup(c)"))
        assertTrue("kreatif di dalam, formulir/tombol menolak", s.contains("function srcdocHidup(f)") && s.contains("d.body.querySelector('form,input,select,textarea,button')") && s.contains("a[href^=\"http\"],img,picture,video"))
        assertTrue("teks dalam pendek", s.contains("return txt <= 300;"))
        assertTrue("ukuran slot saja", s.contains("rc.width > 760 || rc.height > 620"))
        assertTrue("ditandai hidup dan dinilai ulang saat revive", s.contains("el.__dumulHidup = 1") && s.contains("var rr = pseudoWalk(pb, true)"))
        assertTrue("Diagnosa mencatat hidup", s.contains("hidup=1"))
    }

    // v0.36.416: Diagnosa menjelaskan kenapa label iklan tidak diruntuhkan (keadaan sesi, rantai kotak, label buatan CSS)
    @Test fun diagnosaMemuatBagianRuntuhSlot() {
        val d = AdDiagScripts.DIAG_JS
        assertTrue("judul bagian", "--- runtuh slot dan label iklan (COLLAPSE_JS) ---" in d)
        assertTrue("keadaan sesi", "__dumulCollapse runs=" in d)
        assertTrue("alasan per kotak", "__dumulCollapseWhy" in d)
        assertTrue("label buatan CSS", "'::before'" in d && "'::after'" in d)
        assertTrue("kait alasan ada di skrip runtuh slot", "window.__dumulCollapseWhy = function" in AdCollapseScripts.COLLAPSE_JS)
    }

    // v0.36.419: Diagnosa menjelaskan kenapa kotak berlabel CSS tidak diruntuhkan (alasan tolak, hitungan pindai, sketsa isi)
    @Test fun diagnosaMemuatSebabKotakLabelCss() {
        val c = AdCollapseScripts.COLLAPSE_JS
        assertTrue("kait sebab ada di skrip runtuh slot", c.contains("window.__dumulPseudoWhy = function"))
        assertTrue("alasan tolak dicatat", c.contains("st.why = 'tautan http'") && c.contains("st.why = 'gambar besar'"))
        assertTrue("teks tampil tanpa isi script (revive lbox/pbox)", c.contains("function liveText(") && c.contains("INERT.test(pe.tagName)") && c.contains("liveText(pb) > 60") && c.contains("var live = !adOnly(b).ok;"))
        assertTrue("cache non-label kedaluwarsa", c.contains("S.runs - el.__dumulNoPs < 3"))
        val d = AdDiagScripts.DIAG_JS
        assertTrue("Diagnosa memanggil kait", d.contains("window.__dumulPseudoWhy(pel[z])"))
    }

    // v0.36.420: iframe kreatif dari subdomain iklan satu situs dihitung slot; subdomain biasa, pemutar, dan login tetap aman
    @Test fun adFrameMengenaliSubdomainIklanSatuSitus() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("label subdomain iklan", s.contains("var ADSUB = /^(ad|ads[a-z0-9-]*|adx[a-z0-9-]*|adv[a-z0-9-]*|iklan[a-z0-9-]*)"))
        assertTrue("harus subdomain satu situs, bukan KEEP", s.contains("sh && ADSUB.test(sh) && sh !== base(sh) && base(sh) === base(host) && !KEEP.test(src)"))
        assertTrue("aturan lama tetap", s.contains("if (!sh || base(sh) === base(host) || KEEP.test(src)) return false;"))
    }

    // v0.36.421: cangkang luar pushdown (overlay, header iklan, tombol tutup) ikut runtuh lewat pseudoWalk dan masuk pbox, bukan wraps
    @Test fun cangkangLuarSlotRuntuhDanTidakKedip() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("fungsi cangkang", s.contains("function shellUp(el)"))
        assertTrue("dipanggil sesudah collapseUp", s.contains("collapseUp(el); shellUp(el);"))
        assertTrue("dinilai pseudoWalk, wajib ada slot, teks pendek", s.contains("var r = pseudoWalk(p);") && s.contains("r.txt > 60) break;"))
        assertTrue("masuk pbox, bukan wraps (revive wraps memakai emptyShell)", s.contains("hide(p, 'cangkang')) break;\n      S.pbox.push(p);"))
        assertTrue("batas naik dan akar dilewati", s.contains("n < 2 && p !== document.body"))
    }

    // v0.36.422: widget melayang di sudut berisi media pihak ketiga (cam live) diruntuhkan dari BENTUK + ISI. Perilaku JS dibuktikan harness
    // Chromium scratch (widget fixed 300x100 z2000000 lolos; header situs, banner cookie, kofi 1 gambar, mini-player satu situs, chat iframe,
    // widget berformulir tetap aman); di sini yang dikunci: syarat bentuk, bukti isi, penolak, dua pindai, revive, Undo, Diagnosa.
    @Test fun widgetMelayangDiruntuhkanDariBentukDanIsi() {
        val s = AdCollapseScripts.COLLAPSE_JS
        assertTrue("fungsi pindai + alasan", s.contains("function scanFloat(vw, vh)") && s.contains("function floatWhy(el, vw, vh)"))
        assertTrue("dipanggil tiap pindai", s.contains("scanFloat(window.innerWidth || 1, window.innerHeight || 1)"))
        assertTrue("wajib fixed/sticky + z tinggi + sudut", s.contains("pos === 'fixed' || pos === 'sticky'") && s.contains("!(z >= 1000)") && s.contains("'bukan sudut'"))
        assertTrue("kecil saja", s.contains("r.width * r.height > 0.4 * vw * vh"))
        assertTrue("bukti pihak ketiga dan video", s.contains("cs < 1 || cs + vid < 2"))
        assertTrue("media/tautan satu situs, iframe aman, formulir menolak", s.contains("'gambar situs ini'") && s.contains("'tautan situs ini'") && s.contains("'iframe aman'") && s.contains("return 'tag ' + tg"))
        assertTrue("nama chat/cookie/pemutar aman", s.contains("var FSAFE = ") && s.contains("FSAFE.test("))
        assertTrue("teks panjang menolak", s.contains("liveText(el) > 120"))
        assertTrue("dua pindai sebelum menyembunyikan", s.contains("el.__dumulFp >= S.runs") && s.contains("hide(el, 'melayang')"))
        assertTrue("masuk fbox, dikembalikan kalau terisi, diurungkan Undo", s.contains("S.fbox.push(el)") && s.contains("liveText(fb) > 160") && s.contains("S.fbox = []; S.pbox = []"))
        assertTrue("batas pindai", s.contains("seen < 400") && s.contains("d < 3"))
        val d = AdDiagScripts.DIAG_JS
        assertTrue("Diagnosa memuat fbox dan alasan", d.contains("' fbox=' + (c.fbox || []).length") && d.contains("' melayang=' + (n.__dumulFw || 'lolos')"))
    }

    // v0.36.422: Tandai iklan memilih induk melayang (bukan anak tanpa alamat/selektor unik) dan menulis kelas berhash sebagai [class*="nama--"]
    @Test fun tandaiIklanMemilihWidgetMelayangDanSelektorStabil() {
        val j = AdRules.pickAtJs(0.5, 0.5)
        assertTrue("induk melayang", j.contains("function floatRoot(e)") && j.contains("var t = floatRoot(e) || up(e)"))
        assertTrue("bukan layar penuh", j.contains("r.width * r.height <= 0.5 * vw * vh && r.width < vw * 0.95"))
        assertTrue("selektor stabil dulu, lalu persis", j.contains("sel(t, true) || sel(t, false)") && j.contains("function ctok(c, stable)"))
        assertTrue("penanda koordinat tetap terganti", !j.contains("__FX__") && !j.contains("__FY__"))
    }

    // v0.36.506: selektor tanpa jangkar id/kelas tidak pernah disimpan
    @Test fun tandaiIklanWajibJangkarIdAtauKelas() {
        val j = AdRules.pickAtJs(0.5, 0.5)
        assertTrue("naik terus sampai ada jangkar", j.contains("(n < 5 || (!anchored && n < 8))"))
        assertTrue("unik saja tidak cukup", j.contains("if (anchored && uniq(parts.join('>'))) break;"))
        assertTrue("hasil tanpa jangkar dibuang", j.contains("return anchored && uniq(out) ? out : '';"))
    }

    // v0.36.432 (UI Aturan iklan saya, patch A): daftar "Disembunyikan di halaman ini" membaca `saved` tiap skrip penyembunyi dan
    // mengembalikan satu elemen beserta leluhur yang ikut disembunyikan. Skrip pemilik TIDAK diubah: pagar ini menjaga flag-nya.
    @Test fun daftarDisembunyikanMembacaTigaSumberDanMengembalikanDenganFlagDua() {
        val s = AdCosmeticScripts.HIDDEN_LIST_JS
        for (k in listOf("'__dumulCssHidden', '__dumulCss'", "'__dumulSweep', '__dumulSw'", "'__dumulCollapse', '__dumulCol'", "'__dumulFbBox', '__dumulFb'", "'__dumulPushHidden', '__dumulHid'")) assertTrue("tanpa $k", k in s)
        assertFalse("spanduk FB sengaja tidak masuk", "__dumulFbApp" in s)
        assertEquals("flag 2 semua skrip: truthy (hide() menolak) tapi bukan === 1 (isSlot runtuh tidak menganggapnya slot)", 1, count(s, "el.__dumulCss = 2; el.__dumulSw = 2; el.__dumulCol = 2; el.__dumulFb = 2; el.__dumulHid = 2;"))
        assertTrue("leluhur ikut dikembalikan", "p = p.parentElement" in s && "n += undo1(items[j])" in s)
        for (k in listOf("'wraps', 'lbox', 'pbox', 'fbox', 'rbox', 'gbox'", "o.nl--", "o.n--", "o.seen.delete(el)", "window.__dumulHiddenRestore = function (i)", "JSON.stringify(out)")) assertTrue("tanpa $k", k in s)
        assertFalse("`$` di raw string Kotlin = templat", s.contains("$"))
        for ((n, js) in all) if (n != "HIDDEN_LIST_JS") assertFalse("$n memuat __dumulHiddenRestore", "__dumulHiddenRestore" in js)
    }

    @Test fun fasadDisembunyikanDanUrungkanSemuaMenunjukSkripYangBenar() {
        assertEquals(AdCosmeticScripts.HIDDEN_LIST_JS, AdBlock.hiddenListJs())
        assertEquals("window.__dumulHiddenRestore?window.__dumulHiddenRestore(7):0", AdBlock.hiddenRestoreJs(7))
        val u = AdBlock.hiddenUndoAllJs()
        for (k in listOf("__dumulSweepUndo", "__dumulCollapseUndo", "__dumulFbBoxUndo", "__dumulCssUndo", "__dumulPushUndo")) assertTrue("tanpa $k", k in u)
    }

    // v0.36.433 (UI Aturan iklan saya, patch B): pengecualian situs permanen. Penjaga dipanggil di awal hide() TIGA skrip penyembunyi
    // (penyapu, runtuh slot, kotak FB) dan tidak di skrip lain; kunci elemen memakai fungsi yang sama persis di daftar dan di penjaga.
    @Test fun penjagaPengecualianDiSkripPenyembunyiSaja() {
        val gate = "window.__dumulKept && window.__dumulKept(el)"
        for (n in listOf("SWEEP_JS", "COLLAPSE_JS", "FB_BOX_JS", "FB_APPBAR_JS", "COSMETIC_JS", "PUSH_JS")) assertEquals("$n: penjaga di hide()", 1, count(all.getValue(n), gate))
        for ((n, js) in all) if (n !in listOf("SWEEP_JS", "COLLAPSE_JS", "FB_BOX_JS", "FB_APPBAR_JS", "COSMETIC_JS", "PUSH_JS")) assertEquals("$n memuat penjaga", 0, count(js, gate))
        assertEquals("flag pemilik dan pulih lintas skrip tetap menolak lebih dulu", 1, count(AdCosmeticScripts.SWEEP_JS, "if (!el || el.__dumulSw || pulihDalam(el) || sudahDisapu(el) || el === document.body"))
    }

    @Test fun kunciElemenSamaDiDaftarDanDiPenjaga() {
        assertTrue(AdCosmeticScripts.KEEP_KEY_JS in AdCosmeticScripts.HIDDEN_LIST_JS)
        assertTrue(AdCosmeticScripts.KEEP_KEY_JS in AdCosmeticScripts.KEEP_FN_JS)
        assertEquals("kunci hanya dihitung di satu tempat", 1, count(AdCosmeticScripts.KEEP_KEY_JS, "function keyOf(el)"))
        val f = AdCosmeticScripts.KEEP_FN_JS
        for (k in listOf("window.__dumulKept = function (el)", "if (window.__dumulKept) return;", "Object.prototype.hasOwnProperty.call(m, d)", "if (d.indexOf('.') < 0) break;")) assertTrue("tanpa $k", k in f)
        assertTrue("kunci kosong untuk elemen tanpa id/kelas", "/[#.]/.test(sig(el)) ? keyOf(el) : ''" in AdCosmeticScripts.HIDDEN_LIST_JS)
    }

    @Test fun awalanPengecualianHanyaAdaKalauAdaPengecualian() {
        val allow = "[\"a.example\"]"
        val none = AdFrames.buildFrameEntries("NET;", allow, true, true, true, true)
        for (x in none) assertFalse(x.name, x.js.contains("__dumulKeep"))
        val keep = "{\"a.example\":[\"div#x.y<body\"]}"
        val e = AdFrames.buildFrameEntries("NET;", allow, true, true, true, true, false, false, keep)
        val pre = "window.__dumulAdAllow=$allow;window.__dumulKeep=$keep;"
        for (x in e) {
            if (x.name == "adblock-diagnet") assertFalse(x.js.contains("__dumulKeep")) else {
                assertTrue(x.name, x.js.startsWith(pre))
                assertTrue(x.name, AdCosmeticScripts.KEEP_FN_JS in x.js)
            }
        }
        assertFalse("isi entri lain tetap sama", e[0].sameContent(none[0]))
    }
    // v0.36.434 (UI Aturan iklan saya, patch C): yang disembunyikan aturan CSS tercatat, bisa dikembalikan (revert !important
    // menimpa lembar gaya), dan pengecualian permanen langsung mengembalikannya tanpa dicatat.
    @Test fun pencatatCssMencatatMengembalikanDanMenghormatiPengecualian() {
        val c = AdCosmeticScripts.COSMETIC_JS
        for (k in listOf("window.__dumulCssHidden", "getComputedStyle(el).display !== 'none'", "el.__dumulCss = 1", "window.__dumulCssUndo", "'revert', 'important'")) assertTrue("tanpa $k", k in c)
        assertTrue("pengecualian dicek sebelum dicatat", c.indexOf("__dumulKept(el)") < c.indexOf("S.saved.push"))
        val s = AdCosmeticScripts.HIDDEN_LIST_JS
        assertTrue("sumber CSS di daftar", "['CSS', '__dumulCssHidden', '__dumulCss']" in s)
        assertTrue("kembalikan CSS pakai revert", "it.srcs[s2].flag === '__dumulCss'" in s && "'revert', 'important'" in s)
        assertTrue("elemen dua sumber dikembalikan dari keduanya", "items[at].srcs.push" in s)
    }

    // v0.36.631: collapseUp tidak menelan kept; PUSH mencatat saved, kept menang, Undo flag 2.
    @Test fun collapseUpKeptDanPushBisaDiurungkan() {
        assertTrue(AdCollapseScripts.COLLAPSE_JS.contains("while (p && n < 3 && emptyShell(p) && !promoKept(p))"))
        val p = AdNetScripts.PUSH_JS
        for (k in listOf("window.__dumulPushHidden", "function pushKept(el)", "el.__dumulHid = 1", "PH.saved.push", "window.__dumulPushUndo", "a[0].__dumulHid = 2")) assertTrue("tanpa $k", k in p)
        assertTrue("kept dicek sebelum dicatat", p.indexOf("pushKept(el)") < p.indexOf("PH.saved.push"))
        // v0.36.635: flag pulih semua skrip + badge frame anak melapor + restore propagasi
        assertTrue("pulih lintas skrip PUSH", "function pulih(el)" in p && "el.__dumulSw === 2" in p && "el.__dumulCol === 2" in p)
        assertTrue("badge frame anak melapor", "if (hide(root) && !isTop && !typ)" in p && "__dumulAd: 1" in p)
        assertTrue("restore dari induk", "__dumulAdRestore" in p && "e.source === parent" in p)
        assertTrue("frame berisi konten tidak dilaporkan", "function cumaIklan(root)" in p && "if (utuh)" in p)
        assertTrue("frame tengah bersarang digerbang cumaIklan", "var utuhTengah = !isTop && cumaIklan(kotak)" in p && "(hide(kotak) || kotak.__dumulHid === 1) && utuhTengah" in p)
        assertTrue("r4: isi di luar kotak dicek", "function adaIsiLain(root)" in p && "return !adaIsiLain(root)" in p)
        assertTrue("r4: kotak pulih yang ditutup situs tidak dipaksa tampil", "el.style.getPropertyValue('display') !== 'none' && getComputedStyle(el).display === 'none'" in AdCosmeticScripts.COSMETIC_JS)
        val h = AdCosmeticScripts.HIDDEN_LIST_JS
        assertTrue("restore menyetel semua flag", "el.__dumulCss = 2; el.__dumulSw = 2; el.__dumulCol = 2; el.__dumulFb = 2; el.__dumulHid = 2;" in h)
        assertTrue("restore iframe propagasi", "__dumulAdRestore: 1" in h)
        assertTrue("collapse pulihDalam", "function pulihDalam(el)" in AdCollapseScripts.COLLAPSE_JS)
        assertTrue("sweep pulihDalam", "function pulihDalam(el)" in AdCosmeticScripts.SWEEP_JS)
        assertTrue("fb pulihDalam", "function pulihDalam(el)" in AdFbScripts.FB_BOX_JS)
        // v0.36.638: owlWatch/revive/undo1 + spanduk FB menghormati pulih (termasuk leluhur)
        val col = AdCollapseScripts.COLLAPSE_JS
        assertTrue("owlWatch gbox pulih keluar", "if (pulihSekitar(gb))" in col && "S.gbox.splice(j, 1)" in col)
        assertTrue("owlWatch properti pulih kembali", "if (pulihSekitar(a[0]))" in col && "S.owl.splice(i, 1)" in col)
        assertTrue("revive gbox pulih dilewati", "if (pulihSekitar(gb)) continue" in col)
        assertTrue("undo1 bersihkan gbox/rbox/owl", "'rbox', 'gbox'" in h && "o.owl.splice(k, 1)" in h)
        val fb = AdFbScripts.FB_APPBAR_JS
        assertTrue("spanduk FB pulih/kept aman", "function aman(el)" in fb && "aman(el) || el === document.body" in fb && "el.__dumulFbApp || aman(el)" in fb)
    }

    // v0.36.578 (M5): cap pindai habis di SPA berumur panjang; rute baru menambah plafon lewat
    // __dumulCapReset tanpa menolkan runs (penanda dua-pindai collapse menyimpan nomor runs) dan
    // tanpa menghidupkan skrip yang sudah di-Undo (S.off).
    @Test fun capPindaiSpaDitambahTanpaMenolkanRuns() {
        val scripts = listOf(
            "kosmetik" to (AdCosmeticScripts.COSMETIC_JS to 30),
            "sapuan" to (AdCosmeticScripts.SWEEP_JS to 40),
            "collapse" to (AdCollapseScripts.COLLAPSE_JS to 30),
            "fb" to (AdFbScripts.FB_BOX_JS to 300),
        )
        for ((nama, pair) in scripts) {
            val (s, cap) = pair
            assertTrue("$nama plafon awal", "cap: $cap" in s)
            assertTrue("$nama sched memakai plafon", "S.runs >= S.cap" in s)
            assertTrue("$nama penambah terdaftar", "__dumulCapReset" in s && "S.cap = S.runs + $cap" in s)
            assertTrue("$nama undo tidak dihidupkan", "if (S.off) return;" in s.substringAfter("__dumulCapReset"))
            assertTrue("$nama runs tidak dinolkan", "S.runs = 0" !in s)
        }
        val reset = AdCosmeticScripts.SPA_CAP_RESET_JS
        assertTrue("reset memanggil semua penambah", "__dumulCapReset" in reset && "r[i]()" in reset)
        assertTrue("satu penambah gagal tidak menghentikan sisanya", "try{r[i]()}catch(e){}" in reset)
    }
}
