package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.121: parser aturan adblock — baris hosts unduhan ([ListParser.parseHostLine]), baris ABPindo
 * ([ListParser.parseAbpHostLine]), baris kosmetik bawaan ([ListParser.parseCssLine]), dan validator aturan
 * pengguna ([AdRules.cleanHost]/[AdRules.cleanPath]/[AdRules.cleanSel]).
 *
 * Yang TIDAK diuji di sini: [AdRules.preview]/impor JSON dan [AdRules.addText] (butuh Context, dan
 * org.json di unit test JVM hanya stub), [AdBlock.hostOf] (Uri stub), serta pencocokan [AdBlock.shouldBlock]
 * (bukan parser; matcher path-nya sudah diuji PathMatchTest/HotPathTest). Pemeriksaan host lebar di
 * level [HostList.valid] sudah diuji HostListTest, di sini hanya lewat parser-nya.
 */
class AdBlockParserTest {

    // ---------- baris hosts (daftar unduhan Peter Lowe + berkas simpanan) ----------

    @Test fun barisHostsKlasikDiambilHostnya() {
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0 ads.example.com"))
        assertEquals("doubleclick.net", ListParser.parseHostLine("127.0.0.1 doubleclick.net"))
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0\tads.example.com")) // tab pemisah
        assertEquals("ads.example.com", ListParser.parseHostLine("  0.0.0.0    ads.example.com  "))
        assertEquals("ads.example.com", ListParser.parseHostLine("ads.example.com")) // host saja (bentuk simpanan app)
        assertEquals("ads.example.com", ListParser.parseHostLine("::1 ads.example.com")) // token pertama IPv6
        assertEquals("ads.example.com", ListParser.parseHostLine("fe80::1%lo0 ads.example.com"))
        assertEquals("ads.example.com", ListParser.parseHostLine("[::1] ads.example.com"))
    }

    @Test fun hostsNormalisasiHurufBesarDanWww() {
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0 ADS.Example.COM"))
        assertEquals("ads.example.com", ListParser.parseHostLine("WWW.ADS.EXAMPLE.COM"))
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0 www.ads.example.com"))
        // www. hanya dibuang sekali: www.www. tetap menyisakan satu www.
        assertEquals("www.ads.example.com", ListParser.parseHostLine("www.www.ads.example.com"))
        assertNull(ListParser.parseHostLine("www.com")) // sesudah www. dibuang tersisa satu label
        assertNull(ListParser.parseHostLine("www.co.id")) // sesudah www. dibuang tersisa akhiran publik
        assertNull(ListParser.parseHostLine("0.0.0.0 www."))
    }

    @Test fun hostsKomentarPagarDanBarisKosongDilewati() {
        assertNull(ListParser.parseHostLine(""))
        assertNull(ListParser.parseHostLine("   "))
        assertNull(ListParser.parseHostLine("# komentar"))
        assertNull(ListParser.parseHostLine("#ads.example.com")) // pagar di depan = komentar, bukan host
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0 ads.example.com # iklan"))
        assertEquals("ads.example.com", ListParser.parseHostLine("ads.example.com#komentar"))
        assertEquals("ads.example.com", ListParser.parseHostLine("0.0.0.0 ads.example.com#komentar"))
        assertNull(ListParser.parseHostLine("ads#x.example.com")) // yang tersisa sebelum # hanya "ads"
        assertEquals("ads.example.com", ListParser.parseHostLine("ads.example.com\r")) // sisa CRLF
    }

    @Test fun hostsDomainLebarDanPentingDitolakDariDaftarUnduhan() {
        assertNull(ListParser.parseHostLine("0.0.0.0 com"))
        assertNull(ListParser.parseHostLine("co.id"))
        assertNull(ListParser.parseHostLine("0.0.0.0 co.id"))
        assertNull(ListParser.parseHostLine("github.io"))
        assertNull(ListParser.parseHostLine("blogspot.com"))
        assertNull(ListParser.parseHostLine("s3.amazonaws.com"))
        assertEquals("ads.co.id", ListParser.parseHostLine("ads.co.id")) // domain utuh di bawah akhiran dua label
        assertEquals("iklan.blogspot.com", ListParser.parseHostLine("iklan.blogspot.com")) // penyewa spesifik
        // NEVER: domain penting beserta semua subdomainnya tidak boleh masuk dari daftar unduhan
        assertNull(ListParser.parseHostLine("google.com"))
        assertNull(ListParser.parseHostLine("0.0.0.0 ads.google.com"))
        assertNull(ListParser.parseHostLine("sub.youtube.com"))
        assertNull(ListParser.parseHostLine("x.terabox.com"))
        assertEquals("notgoogle.com", ListParser.parseHostLine("notgoogle.com")) // mirip nama bukan subdomain
        assertEquals("google.com.evil.com", ListParser.parseHostLine("google.com.evil.com"))
        // NEVER_EXACT: hanya induk CDN-nya sendiri yang dibuang, subdomain spesifik tetap dipakai
        assertNull(ListParser.parseHostLine("cloudfront.net"))
        assertEquals("x.cloudfront.net", ListParser.parseHostLine("x.cloudfront.net"))
        assertNull(ListParser.parseHostLine("amazonaws.com"))
        assertEquals("x.s3.amazonaws.com", ListParser.parseHostLine("x.s3.amazonaws.com"))
    }

    @Test fun hostsBarisRusakDitolak() {
        assertNull(ListParser.parseHostLine("localhost"))
        assertNull(ListParser.parseHostLine("0.0.0.0 localhost"))
        assertNull(ListParser.parseHostLine("255.255.255.255 broadcasthost")) // tanpa titik
        assertNull(ListParser.parseHostLine("ads_example.com"))
        assertNull(ListParser.parseHostLine("-ads.example.com"))
        assertNull(ListParser.parseHostLine("ads-.example.com"))
        assertNull(ListParser.parseHostLine("ads..example.com"))
        assertNull(ListParser.parseHostLine(".ads.example.com"))
        assertNull(ListParser.parseHostLine("ads.example.com.")) // titik akhir tidak dinormalisasi di parser ini
        assertNull(ListParser.parseHostLine("0.0.0.0 ads.example.com."))
        assertNull(ListParser.parseHostLine("https://ads.example.com/banner"))
        assertNull(ListParser.parseHostLine("ads.example.com/banner"))
        assertNull(ListParser.parseHostLine("ads.example.com:8080"))
        assertNull(ListParser.parseHostLine("0.0.0.0 ads.example.com:8080"))
        assertNull(ListParser.parseHostLine("! komentar ABP")) // komentar ABP bukan format hosts
        assertNull(ListParser.parseHostLine("[Adblock Plus 2.0]"))
        assertNull(ListParser.parseHostLine("münchen.de")) // non-ASCII harus punycode
        assertNull(ListParser.parseHostLine("0.0.0.0\u00A0ads.example.com")) // NBSP bukan pemisah \s
        // v0.36.122: BOM di awal berkas tidak lagi menggugurkan baris pertama
        assertEquals("ads.example.com", ListParser.parseHostLine("\uFEFFads.example.com"))
        assertEquals("ads.example.com", ListParser.parseHostLine("\uFEFF0.0.0.0 ads.example.com"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("\uFEFF||ads.example.com^"))
    }

    @Test fun hostsTokenPertamaDianggapIpKalauBerawalanDigitAtauBerisiTitikDua() {
        // asumsi format hosts: token pertama yang berawalan digit / berisi ':' adalah IP, host-nya token kedua
        assertEquals("ads.example.com", ListParser.parseHostLine("ads.example.com alias.example.com")) // token ekstra diabaikan
        assertEquals("123ads.example.com", ListParser.parseHostLine("123ads.example.com")) // sendirian tetap host
        // perilaku sekarang: host berawalan digit + token lain membuat token lain yang diambil sebagai host
        assertNull(ListParser.parseHostLine("123ads.example.com catatan"))
        assertEquals("ads2.example.com", ListParser.parseHostLine("123ads.example.com ads2.example.com"))
        assertEquals("ads.example.com", ListParser.parseHostLine("catatan: ads.example.com")) // ':' = dianggap IPv6
    }

    @Test fun hostsIpLiteralLolosSebagaiAturanHost() {
        // perilaku sekarang: IP literal sah sebagai aturan (hanya cocok dengan IP itu persis, dampaknya kecil)
        assertEquals("1.2.3.4", ListParser.parseHostLine("0.0.0.0 1.2.3.4"))
        assertEquals("1.2.3.4", ListParser.parseHostLine("1.2.3.4"))
        assertEquals("127.0.0.1", ListParser.parseHostLine("127.0.0.1"))
        assertEquals("0.0.0.0", ListParser.parseHostLine("0.0.0.0 0.0.0.0"))
        assertNull(ListParser.parseHostLine("::1")) // IPv6 sendirian bukan host
    }

    @Test fun hostsBatasPanjang253() {
        val pas = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com"
        assertEquals(253, pas.length)
        assertEquals(pas, ListParser.parseHostLine("0.0.0.0 $pas"))
        val lewat = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com"
        assertEquals(254, lewat.length)
        assertNull(ListParser.parseHostLine("0.0.0.0 $lewat"))
    }

    // ---------- baris ABP (daftar unduhan ABPindo) ----------

    @Test fun abpAturanPolosDiambilHostnya() {
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("  ||ads.example.com^  "))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||WWW.ADS.EXAMPLE.COM^"))
        assertEquals("www.ads.example.com", ListParser.parseAbpHostLine("||www.www.ads.example.com^"))
        assertEquals("a.b", ListParser.parseAbpHostLine("||a.b^")) // dua label pendek tetap domain utuh
        assertEquals("iklan.blogspot.com", ListParser.parseAbpHostLine("||iklan.blogspot.com^"))
        assertEquals("x.cloudfront.net", ListParser.parseAbpHostLine("||x.cloudfront.net^"))
    }

    @Test fun abpOpsiYangDiizinkan() {
        // hanya opsi yang tidak mengubah arti "blokir host ini" yang diterima
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$third-party"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$3p"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$popup"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$third-party,popup"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$popup,third-party"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$THIRD-PARTY"))
        assertEquals("ads.example.com", ListParser.parseAbpHostLine("||ads.example.com^\$third-party, popup"))
    }

    @Test fun abpOpsiLainDitolak() {
        // jenis permintaan / syarat situs tidak bisa diwakili blokir-per-host: aturannya dilewati, bukan dilonggarkan
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$script"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$image"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$first-party"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$~third-party"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$third-party,script"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$domain=example.com"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$third-party,domain=example.com"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$third-party,"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$,third-party"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^\$\$third-party"))
    }

    @Test fun abpPengecualianKosmetikDanKomentarDilewati() {
        assertNull(ListParser.parseAbpHostLine("@@||ads.example.com^")) // pengecualian tidak boleh jadi blokir
        assertNull(ListParser.parseAbpHostLine("@@||ads.example.com^\$third-party"))
        assertNull(ListParser.parseAbpHostLine("example.com##.ad")) // kosmetik bukan urusan parser host
        assertNull(ListParser.parseAbpHostLine("##.ad"))
        assertNull(ListParser.parseAbpHostLine("#@#.ad"))
        assertNull(ListParser.parseAbpHostLine("! Title: ABPindo"))
        assertNull(ListParser.parseAbpHostLine("! Checksum: abc"))
        assertNull(ListParser.parseAbpHostLine("[Adblock Plus 2.0]"))
        assertNull(ListParser.parseAbpHostLine("ads.example.com")) // host polos bukan aturan ABP
        assertNull(ListParser.parseAbpHostLine("|http://ads.example.com/"))
    }

    @Test fun abpBerpathAtauTanpaCaretDilewati() {
        assertNull(ListParser.parseAbpHostLine("||ads.example.com")) // tanpa ^: dilewati konservatif
        assertNull(ListParser.parseAbpHostLine("||ads.example.com\$third-party"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com/"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^/banner.js")) // aturan path, bukan host
        assertNull(ListParser.parseAbpHostLine("||ads.example.com/banner^"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^foo"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com^^"))
    }

    @Test fun abpWildcardDanHostRusakDitolak() {
        assertNull(ListParser.parseAbpHostLine("||*.ads.example.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads.*.example.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com*^"))
        assertNull(ListParser.parseAbpHostLine("||-ads.example.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads-.example.com^")) // lolos regex ABP, gugur di HostList
        assertNull(ListParser.parseAbpHostLine("||ads..example.com^"))
        assertNull(ListParser.parseAbpHostLine("||.ads.example.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads.example.com.^")) // titik akhir ditolak
        assertNull(ListParser.parseAbpHostLine("||ads_example.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads .example.com^"))
        assertNull(ListParser.parseAbpHostLine("|| ads.example.com^"))
        assertNull(ListParser.parseAbpHostLine("||com^"))
        assertNull(ListParser.parseAbpHostLine("||^"))
        assertNull(ListParser.parseAbpHostLine("||a^"))
    }

    @Test fun abpDomainLebarDanPentingDitolak() {
        assertNull(ListParser.parseAbpHostLine("||co.id^"))
        assertNull(ListParser.parseAbpHostLine("||www.co.id^"))
        assertNull(ListParser.parseAbpHostLine("||github.io^"))
        assertNull(ListParser.parseAbpHostLine("||blogspot.com^"))
        assertNull(ListParser.parseAbpHostLine("||google.com^"))
        assertNull(ListParser.parseAbpHostLine("||ads.google.com^\$third-party"))
        assertNull(ListParser.parseAbpHostLine("||cloudfront.net^"))
        assertEquals("ads.co.id", ListParser.parseAbpHostLine("||ads.co.id^"))
    }

    // ---------- baris kosmetik bawaan (res/raw/adcss.txt) ----------

    @Test fun kosmetikGlobalDanPerSitus() {
        assertEquals(emptyList<String>() to "ins.adsbygoogle", ListParser.parseCssLine("##ins.adsbygoogle"))
        assertEquals(emptyList<String>() to "[id^=\"google_ads_iframe\"]", ListParser.parseCssLine("##[id^=\"google_ads_iframe\"]"))
        assertEquals(listOf("example.com") to ".ad-banner", ListParser.parseCssLine("example.com##.ad-banner"))
        assertEquals(listOf("a.com", "b.com") to ".ad", ListParser.parseCssLine("a.com,b.com##.ad"))
        // domain dinormalisasi (kecil, tanpa www.), selektor mempertahankan huruf besar/kecilnya
        assertEquals(listOf("example.com", "b.com") to ".AdBanner", ListParser.parseCssLine("WWW.Example.COM, b.com ## .AdBanner "))
        assertEquals(emptyList<String>() to "div#ad-slot", ListParser.parseCssLine("##div#ad-slot"))
        assertEquals(listOf("example.com") to "div#x, .y", ListParser.parseCssLine("example.com##div#x, .y"))
    }

    @Test fun kosmetikKomentarDanBukanAturanDilewati() {
        assertNull(ListParser.parseCssLine(""))
        assertNull(ListParser.parseCssLine("   "))
        assertNull(ListParser.parseCssLine("! komentar"))
        assertNull(ListParser.parseCssLine("!##.ad")) // awalan ! selalu komentar
        assertNull(ListParser.parseCssLine(".ad-banner")) // tanpa ##
        assertNull(ListParser.parseCssLine("example.com#.ad")) // pagar tunggal bukan kosmetik
        assertNull(ListParser.parseCssLine("example.com#@#.ad")) // pengecualian kosmetik tidak didukung
        assertNull(ListParser.parseCssLine("example.com##")) // selektor kosong
        assertNull(ListParser.parseCssLine("##   "))
        assertNull(ListParser.parseCssLine("##.ad{color:red}")) // kurung kurawal = bukan selektor polos
        assertNull(ListParser.parseCssLine("##.ad}"))
        assertNull(ListParser.parseCssLine("##{display:none}"))
    }

    @Test fun kosmetikButuhSkripDilewati() {
        assertNull(ListParser.parseCssLine("##.ad:has-text(Iklan)"))
        assertNull(ListParser.parseCssLine("##div:xpath(//div)"))
        assertNull(ListParser.parseCssLine("##.ad:-abp-contains(x)"))
        assertNull(ListParser.parseCssLine("##.ad:matches-css(color: red)"))
        assertNull(ListParser.parseCssLine("##.ad:style(color: red)"))
        assertNull(ListParser.parseCssLine("##.ad:remove()"))
        assertNull(ListParser.parseCssLine("##.ad:contains(Iklan)"))
        // :has/:not CSS biasa tetap boleh (bukan :has-text)
        assertEquals(emptyList<String>() to "div:has(> .ad)", ListParser.parseCssLine("##div:has(> .ad)"))
        assertEquals(emptyList<String>() to "div:not(.ad)", ListParser.parseCssLine("##div:not(.ad)"))
    }

    @Test fun kosmetikDomainTidakDivalidasi() {
        // perilaku sekarang: berkas bawaan tepercaya, domain tidak diperiksa bentuknya — yang aneh hanya tidak pernah cocok.
        // Catatan: "*##" di jalur adcss BUKAN global (beda aturan pengguna di AdRules.addText), melainkan situs "*".
        assertEquals(listOf("*") to ".ad", ListParser.parseCssLine("*##.ad"))
        assertEquals(listOf("~example.com") to ".ad", ListParser.parseCssLine("~example.com##.ad")) // negasi ABP tak dikenal
        assertEquals(listOf("example.com", "~sub.example.com") to ".ad", ListParser.parseCssLine("example.com,~sub.example.com##.ad"))
        assertEquals(listOf("example.com.") to ".ad", ListParser.parseCssLine("example.com.##.ad")) // titik akhir dipertahankan
        assertEquals(emptyList<String>() to ".ad", ListParser.parseCssLine(",,##.ad")) // semua domain kosong = global
        assertEquals(listOf("example.com") to ".ad", ListParser.parseCssLine("example.com,##.ad"))
        assertEquals(listOf("a.com", "a.com") to ".ad", ListParser.parseCssLine("a.com,a.com##.ad")) // duplikat dipertahankan
    }

    // v0.36.508: baris baru adcss.txt asli — umum/template global, berita terikat domainnya, tanpa nth-child, tanpa duplikat.
    // tribunnews.com (bukan m.tribunnews.com): aturan situs cocok juga subdomainnya, id-nya khas banner/anchor iklan.
    @Test fun css508UmumGlobalBeritaPerSitusTanpaNthChild() {
        val berkas = File(AkarSumber.akar().parentFile.parentFile.parentFile, "res/raw/adcss.txt")
        val aturan = berkas.readLines().mapNotNull { ListParser.parseCssLine(it) }
        val global = aturan.filter { it.first.isEmpty() }.map { it.second }
        for (sel in listOf(
            ".box-ads", ".ads-slot", "ins.adsbytrafficjunky", ".adsRemoveButtonWrapper", ".ad-tabSplit",
            ".happy-header-mobile", ".happy-footer-mobile", ".happy-under-player", ".happy-under-player-mobile",
        )) {
            assertEquals("$sel harus global tepat sekali", 1, global.count { it == sel })
        }
        for ((domain, sel) in listOf(
            "tribunnews.com" to "#tapp-banner", "tribunnews.com" to "#anchorads",
            "kompas.com" to ".premium_div",
            "cnnindonesia.com" to "#div-gpt-static_detail", "cnnindonesia.com" to ".footer_banner",
        )) {
            assertEquals("$sel harus terikat $domain tepat sekali", 1, aturan.count { it == listOf(domain) to sel })
            assertFalse("$sel tidak boleh global", sel in global)
        }
        val baru = setOf(
            ".box-ads", ".ads-slot", "ins.adsbytrafficjunky", ".adsRemoveButtonWrapper", ".ad-tabSplit",
            ".happy-header-mobile", ".happy-footer-mobile", ".happy-under-player", ".happy-under-player-mobile",
            "#tapp-banner", "#anchorads", ".premium_div", "#div-gpt-static_detail", ".footer_banner",
        )
        assertTrue("baris 508 nol nth-child", aturan.none { it.second in baru && "nth-child" in it.second })
    }

    // ---------- validator aturan pengguna (AdRules) ----------

    @Test fun cleanHostNormalisasi() {
        assertEquals("ads.example.com", AdRules.cleanHost(" ADS.Example.COM "))
        assertEquals("ads.example.com", AdRules.cleanHost("www.ads.example.com"))
        assertEquals("ads.example.com", AdRules.cleanHost("WWW.ADS.EXAMPLE.COM"))
        assertEquals("www.ads.example.com", AdRules.cleanHost("www.www.ads.example.com"))
        assertEquals("xn--80ak6aa92e.com", AdRules.cleanHost("xn--80ak6aa92e.com"))
        assertEquals("123ads.example.com", AdRules.cleanHost("123ads.example.com"))
    }

    @Test fun cleanHostMenolakRusakDanPenting() {
        assertNull(AdRules.cleanHost(""))
        assertNull(AdRules.cleanHost("   "))
        assertNull(AdRules.cleanHost("localhost"))
        assertNull(AdRules.cleanHost("com"))
        assertNull(AdRules.cleanHost("ads_example.com"))
        assertNull(AdRules.cleanHost("-ads.com"))
        assertNull(AdRules.cleanHost("ads-.com"))
        assertNull(AdRules.cleanHost("ads..com"))
        assertNull(AdRules.cleanHost(".ads.com"))
        assertNull(AdRules.cleanHost("ads.com.")) // titik akhir ditolak (beda hostOf yang membuangnya)
        assertNull(AdRules.cleanHost("https://ads.com/x")) // pemanggil yang memotong skema, bukan cleanHost
        assertNull(AdRules.cleanHost("ads.com:8080"))
        assertNull(AdRules.cleanHost("ads.com/path"))
        assertNull(AdRules.cleanHost("www.com"))
        assertNull(AdRules.cleanHost("www."))
        // host penting tetap tidak bisa diblokir aturan pengguna
        assertNull(AdRules.cleanHost("google.com"))
        assertNull(AdRules.cleanHost("ads.google.com"))
        assertNull(AdRules.cleanHost("cloudfront.net"))
        assertEquals("x.cloudfront.net", AdRules.cleanHost("x.cloudfront.net"))
    }

    @Test fun cleanHostDomainLebarPenggunaTetapLolos() {
        // keputusan desain (lihat HostList): aturan buatan pengguna tidak lewat pemeriksa lebar,
        // jadi co.id/github.io yang diketik sendiri memang memblokir semua subdomainnya.
        // Jalur impor adrules.json juga lewat cleanHost yang sama.
        assertEquals("co.id", AdRules.cleanHost("co.id"))
        assertEquals("github.io", AdRules.cleanHost("github.io"))
        assertEquals("blogspot.com", AdRules.cleanHost("blogspot.com"))
        assertNull(AdRules.cleanHost("id")) // satu label tetap ditolak regex
    }

    @Test fun imporMenolakHostLebarDanMenghitungnya() {
        // v0.36.122: berkas impor (adrules.json) tidak boleh memblokir semua subdomain co.id / github.io; yang dilewati dihitung
        val raw = listOf("co.id", "ads.example.com", "github.io", "www.ads2.example.com", "rusak_", "co.id")
        val (ok, skipped) = AdRules.screenHosts(raw, strict = true)
        assertEquals(listOf("ads.example.com", "ads2.example.com"), ok.toList())
        assertEquals(3, skipped) // co.id dua kali + github.io; "rusak_" ditolak cleanHost dan tidak dihitung
        // jalur longgar (isi yang app tulis sendiri): host lebar yang diketik pengguna tetap dipertahankan
        val (lama, nol) = AdRules.screenHosts(raw, strict = false)
        assertEquals(listOf("co.id", "ads.example.com", "github.io", "ads2.example.com"), lama.toList())
        assertEquals(0, nol)
    }

    @Test fun cleanHostBatasPanjang100() {
        val pas = "a".repeat(96) + ".com"
        assertEquals(100, pas.length)
        assertEquals(pas, AdRules.cleanHost(pas))
        assertNull(AdRules.cleanHost("a".repeat(97) + ".com"))
        // label >63 lolos di jalur pengguna (regex tidak membatasinya); aturan semacam itu hanya tidak pernah cocok
        assertEquals("a".repeat(64) + ".com", AdRules.cleanHost("a".repeat(64) + ".com"))
    }

    @Test fun cleanPathNormalisasiDanBatas() {
        assertEquals("/bn/alternative/", AdRules.cleanPath(" /BN/Alternative/ "))
        assertEquals("/ads/x", AdRules.cleanPath("/ads/x")) // batas bawah 6
        assertNull(AdRules.cleanPath("/ads/")) // 5: terlalu pendek, terlalu umum
        assertNull(AdRules.cleanPath("/"))
        assertNull(AdRules.cleanPath(""))
        assertEquals("/" + "a".repeat(79), AdRules.cleanPath("/" + "a".repeat(79))) // batas atas 80
        assertNull(AdRules.cleanPath("/" + "a".repeat(80)))
        assertNull(AdRules.cleanPath("ads/banner")) // harus diawali /
        assertNull(AdRules.cleanPath("/ads banner/x"))
        assertNull(AdRules.cleanPath("/ads\tbanner"))
        assertNull(AdRules.cleanPath("/ads?x=1")) // query tidak ikut dicocokkan
        assertNull(AdRules.cleanPath("/ads#frag"))
        assertEquals("//ads/", AdRules.cleanPath("//ads/")) // perilaku sekarang: garis miring ganda lolos
        assertEquals("/../ads", AdRules.cleanPath("/../ads"))
    }

    @Test fun cleanSelNormalisasiDanPenolakan() {
        assertEquals(".AdBanner", AdRules.cleanSel(" .AdBanner ")) // huruf selektor dipertahankan
        assertEquals("iframe[src*=\"doubleclick.net\"]", AdRules.cleanSel("iframe[src*=\"doubleclick.net\"]"))
        assertEquals("div > .ad, .banner", AdRules.cleanSel("div > .ad, .banner"))
        assertNull(AdRules.cleanSel(""))
        assertNull(AdRules.cleanSel("   "))
        assertNull(AdRules.cleanSel(".ad{color:red}"))
        assertNull(AdRules.cleanSel(".ad}"))
        assertNull(AdRules.cleanSel(".ad;color:red"))
        assertNull(AdRules.cleanSel("@media .ad"))
        assertNull(AdRules.cleanSel(".ad\n.banner"))
        assertNull(AdRules.cleanSel(".ad\r.banner"))
        assertEquals("a".repeat(300), AdRules.cleanSel("a".repeat(300))) // batas atas 300
        assertNull(AdRules.cleanSel("a".repeat(301)))
        // perilaku sekarang: selektor prosedural ABP lolos di jalur pengguna (beda adcss bawaan yang menyaringnya);
        // di CSS hasil gabungan aturan itu tidak sah dan dibuang browser, selektor lain tetap jalan.
        assertEquals(".ad:has-text(Iklan)", AdRules.cleanSel(".ad:has-text(Iklan)"))
        assertEquals("*", AdRules.cleanSel("*")) // pilihan pengguna sendiri
        assertEquals("body", AdRules.cleanSel("body"))
    }

    // ---------- penyaring host penting ----------

    @Test fun isNeverMembedakanIndukCdnDanSubdomainnya() {
        assertTrue(AdBlock.isNever("google.com"))
        assertTrue(AdBlock.isNever("ads.google.com"))
        assertTrue(AdBlock.isNever("terabox.com"))
        assertTrue(AdBlock.isNever("x.terabox.com"))
        assertTrue(AdBlock.isNever("cloudfront.net"))
        assertFalse(AdBlock.isNever("x.cloudfront.net")) // induk CDN: hanya dirinya
        assertTrue(AdBlock.isNever("amazonaws.com"))
        assertFalse(AdBlock.isNever("s3.amazonaws.com"))
        assertFalse(AdBlock.isNever("notgoogle.com"))
        assertFalse(AdBlock.isNever("google.com.evil.com"))
        assertFalse(AdBlock.isNever("example.com"))
        assertFalse(AdBlock.isNever(""))
        // perilaku sekarang: isNever tidak menormalisasi — pemanggil (parser/cleanHost) sudah menurunkan huruf & membuang www.
        assertFalse(AdBlock.isNever("GOOGLE.COM"))
        assertFalse(AdBlock.isNever("google.com."))
    }

    @Test fun jalurNavigasiTidakMemakaiIndukCdn() {
        // beda yang disengaja: isNever memuat induk CDN, jalur tahan-pengalihan (isNeverDomain) tidak
        assertTrue(ListParser.isNever("cloudfront.net"))
        assertFalse(ListParser.isNeverDomain("cloudfront.net"))
        assertFalse(ListParser.isNeverDomain("x.cloudfront.net"))
        assertTrue(ListParser.isNeverDomain("google.com"))
        assertTrue(ListParser.isNeverDomain("ads.google.com"))
    }
}
