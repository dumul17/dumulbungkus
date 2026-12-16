package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.121: parser aturan adblock — baris hosts unduhan ([AdBlock.parseHostLine]), baris ABPindo
 * ([AdBlock.parseAbpHostLine]), baris kosmetik bawaan ([AdBlock.parseCssLine]), dan validator aturan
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
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0 ads.example.com"))
        assertEquals("doubleclick.net", AdBlock.parseHostLine("127.0.0.1 doubleclick.net"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0\tads.example.com")) // tab pemisah
        assertEquals("ads.example.com", AdBlock.parseHostLine("  0.0.0.0    ads.example.com  "))
        assertEquals("ads.example.com", AdBlock.parseHostLine("ads.example.com")) // host saja (bentuk simpanan app)
        assertEquals("ads.example.com", AdBlock.parseHostLine("::1 ads.example.com")) // token pertama IPv6
        assertEquals("ads.example.com", AdBlock.parseHostLine("fe80::1%lo0 ads.example.com"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("[::1] ads.example.com"))
    }

    @Test fun hostsNormalisasiHurufBesarDanWww() {
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0 ADS.Example.COM"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("WWW.ADS.EXAMPLE.COM"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0 www.ads.example.com"))
        // www. hanya dibuang sekali: www.www. tetap menyisakan satu www.
        assertEquals("www.ads.example.com", AdBlock.parseHostLine("www.www.ads.example.com"))
        assertNull(AdBlock.parseHostLine("www.com")) // sesudah www. dibuang tersisa satu label
        assertNull(AdBlock.parseHostLine("www.co.id")) // sesudah www. dibuang tersisa akhiran publik
        assertNull(AdBlock.parseHostLine("0.0.0.0 www."))
    }

    @Test fun hostsKomentarPagarDanBarisKosongDilewati() {
        assertNull(AdBlock.parseHostLine(""))
        assertNull(AdBlock.parseHostLine("   "))
        assertNull(AdBlock.parseHostLine("# komentar"))
        assertNull(AdBlock.parseHostLine("#ads.example.com")) // pagar di depan = komentar, bukan host
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0 ads.example.com # iklan"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("ads.example.com#komentar"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("0.0.0.0 ads.example.com#komentar"))
        assertNull(AdBlock.parseHostLine("ads#x.example.com")) // yang tersisa sebelum # hanya "ads"
        assertEquals("ads.example.com", AdBlock.parseHostLine("ads.example.com\r")) // sisa CRLF
    }

    @Test fun hostsDomainLebarDanPentingDitolakDariDaftarUnduhan() {
        assertNull(AdBlock.parseHostLine("0.0.0.0 com"))
        assertNull(AdBlock.parseHostLine("co.id"))
        assertNull(AdBlock.parseHostLine("0.0.0.0 co.id"))
        assertNull(AdBlock.parseHostLine("github.io"))
        assertNull(AdBlock.parseHostLine("blogspot.com"))
        assertNull(AdBlock.parseHostLine("s3.amazonaws.com"))
        assertEquals("ads.co.id", AdBlock.parseHostLine("ads.co.id")) // domain utuh di bawah akhiran dua label
        assertEquals("iklan.blogspot.com", AdBlock.parseHostLine("iklan.blogspot.com")) // penyewa spesifik
        // NEVER: domain penting beserta semua subdomainnya tidak boleh masuk dari daftar unduhan
        assertNull(AdBlock.parseHostLine("google.com"))
        assertNull(AdBlock.parseHostLine("0.0.0.0 ads.google.com"))
        assertNull(AdBlock.parseHostLine("sub.youtube.com"))
        assertNull(AdBlock.parseHostLine("x.terabox.com"))
        assertEquals("notgoogle.com", AdBlock.parseHostLine("notgoogle.com")) // mirip nama bukan subdomain
        assertEquals("google.com.evil.com", AdBlock.parseHostLine("google.com.evil.com"))
        // NEVER_EXACT: hanya induk CDN-nya sendiri yang dibuang, subdomain spesifik tetap dipakai
        assertNull(AdBlock.parseHostLine("cloudfront.net"))
        assertEquals("x.cloudfront.net", AdBlock.parseHostLine("x.cloudfront.net"))
        assertNull(AdBlock.parseHostLine("amazonaws.com"))
        assertEquals("x.s3.amazonaws.com", AdBlock.parseHostLine("x.s3.amazonaws.com"))
    }

    @Test fun hostsBarisRusakDitolak() {
        assertNull(AdBlock.parseHostLine("localhost"))
        assertNull(AdBlock.parseHostLine("0.0.0.0 localhost"))
        assertNull(AdBlock.parseHostLine("255.255.255.255 broadcasthost")) // tanpa titik
        assertNull(AdBlock.parseHostLine("ads_example.com"))
        assertNull(AdBlock.parseHostLine("-ads.example.com"))
        assertNull(AdBlock.parseHostLine("ads-.example.com"))
        assertNull(AdBlock.parseHostLine("ads..example.com"))
        assertNull(AdBlock.parseHostLine(".ads.example.com"))
        assertNull(AdBlock.parseHostLine("ads.example.com.")) // titik akhir tidak dinormalisasi di parser ini
        assertNull(AdBlock.parseHostLine("0.0.0.0 ads.example.com."))
        assertNull(AdBlock.parseHostLine("https://ads.example.com/banner"))
        assertNull(AdBlock.parseHostLine("ads.example.com/banner"))
        assertNull(AdBlock.parseHostLine("ads.example.com:8080"))
        assertNull(AdBlock.parseHostLine("0.0.0.0 ads.example.com:8080"))
        assertNull(AdBlock.parseHostLine("! komentar ABP")) // komentar ABP bukan format hosts
        assertNull(AdBlock.parseHostLine("[Adblock Plus 2.0]"))
        assertNull(AdBlock.parseHostLine("münchen.de")) // non-ASCII harus punycode
        assertNull(AdBlock.parseHostLine("0.0.0.0\u00A0ads.example.com")) // NBSP bukan pemisah \s
        // v0.36.122: BOM di awal berkas tidak lagi menggugurkan baris pertama
        assertEquals("ads.example.com", AdBlock.parseHostLine("\uFEFFads.example.com"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("\uFEFF0.0.0.0 ads.example.com"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("\uFEFF||ads.example.com^"))
    }

    @Test fun hostsTokenPertamaDianggapIpKalauBerawalanDigitAtauBerisiTitikDua() {
        // asumsi format hosts: token pertama yang berawalan digit / berisi ':' adalah IP, host-nya token kedua
        assertEquals("ads.example.com", AdBlock.parseHostLine("ads.example.com alias.example.com")) // token ekstra diabaikan
        assertEquals("123ads.example.com", AdBlock.parseHostLine("123ads.example.com")) // sendirian tetap host
        // perilaku sekarang: host berawalan digit + token lain membuat token lain yang diambil sebagai host
        assertNull(AdBlock.parseHostLine("123ads.example.com catatan"))
        assertEquals("ads2.example.com", AdBlock.parseHostLine("123ads.example.com ads2.example.com"))
        assertEquals("ads.example.com", AdBlock.parseHostLine("catatan: ads.example.com")) // ':' = dianggap IPv6
    }

    @Test fun hostsIpLiteralLolosSebagaiAturanHost() {
        // perilaku sekarang: IP literal sah sebagai aturan (hanya cocok dengan IP itu persis, dampaknya kecil)
        assertEquals("1.2.3.4", AdBlock.parseHostLine("0.0.0.0 1.2.3.4"))
        assertEquals("1.2.3.4", AdBlock.parseHostLine("1.2.3.4"))
        assertEquals("127.0.0.1", AdBlock.parseHostLine("127.0.0.1"))
        assertEquals("0.0.0.0", AdBlock.parseHostLine("0.0.0.0 0.0.0.0"))
        assertNull(AdBlock.parseHostLine("::1")) // IPv6 sendirian bukan host
    }

    @Test fun hostsBatasPanjang253() {
        val pas = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(57) + ".com"
        assertEquals(253, pas.length)
        assertEquals(pas, AdBlock.parseHostLine("0.0.0.0 $pas"))
        val lewat = "a".repeat(63) + "." + "b".repeat(63) + "." + "c".repeat(63) + "." + "d".repeat(58) + ".com"
        assertEquals(254, lewat.length)
        assertNull(AdBlock.parseHostLine("0.0.0.0 $lewat"))
    }

    // ---------- baris ABP (daftar unduhan ABPindo) ----------

    @Test fun abpAturanPolosDiambilHostnya() {
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("  ||ads.example.com^  "))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||WWW.ADS.EXAMPLE.COM^"))
        assertEquals("www.ads.example.com", AdBlock.parseAbpHostLine("||www.www.ads.example.com^"))
        assertEquals("a.b", AdBlock.parseAbpHostLine("||a.b^")) // dua label pendek tetap domain utuh
        assertEquals("iklan.blogspot.com", AdBlock.parseAbpHostLine("||iklan.blogspot.com^"))
        assertEquals("x.cloudfront.net", AdBlock.parseAbpHostLine("||x.cloudfront.net^"))
    }

    @Test fun abpOpsiYangDiizinkan() {
        // hanya opsi yang tidak mengubah arti "blokir host ini" yang diterima
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$third-party"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$3p"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$popup"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$third-party,popup"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$popup,third-party"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$THIRD-PARTY"))
        assertEquals("ads.example.com", AdBlock.parseAbpHostLine("||ads.example.com^\$third-party, popup"))
    }

    @Test fun abpOpsiLainDitolak() {
        // jenis permintaan / syarat situs tidak bisa diwakili blokir-per-host: aturannya dilewati, bukan dilonggarkan
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$script"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$image"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$first-party"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$~third-party"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$third-party,script"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$domain=example.com"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$third-party,domain=example.com"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$third-party,"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$,third-party"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^\$\$third-party"))
    }

    @Test fun abpPengecualianKosmetikDanKomentarDilewati() {
        assertNull(AdBlock.parseAbpHostLine("@@||ads.example.com^")) // pengecualian tidak boleh jadi blokir
        assertNull(AdBlock.parseAbpHostLine("@@||ads.example.com^\$third-party"))
        assertNull(AdBlock.parseAbpHostLine("example.com##.ad")) // kosmetik bukan urusan parser host
        assertNull(AdBlock.parseAbpHostLine("##.ad"))
        assertNull(AdBlock.parseAbpHostLine("#@#.ad"))
        assertNull(AdBlock.parseAbpHostLine("! Title: ABPindo"))
        assertNull(AdBlock.parseAbpHostLine("! Checksum: abc"))
        assertNull(AdBlock.parseAbpHostLine("[Adblock Plus 2.0]"))
        assertNull(AdBlock.parseAbpHostLine("ads.example.com")) // host polos bukan aturan ABP
        assertNull(AdBlock.parseAbpHostLine("|http://ads.example.com/"))
    }

    @Test fun abpBerpathAtauTanpaCaretDilewati() {
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com")) // tanpa ^: dilewati konservatif
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com\$third-party"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com/"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^/banner.js")) // aturan path, bukan host
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com/banner^"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^foo"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com^^"))
    }

    @Test fun abpWildcardDanHostRusakDitolak() {
        assertNull(AdBlock.parseAbpHostLine("||*.ads.example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads.*.example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com*^"))
        assertNull(AdBlock.parseAbpHostLine("||-ads.example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads-.example.com^")) // lolos regex ABP, gugur di HostList
        assertNull(AdBlock.parseAbpHostLine("||ads..example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||.ads.example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads.example.com.^")) // titik akhir ditolak
        assertNull(AdBlock.parseAbpHostLine("||ads_example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads .example.com^"))
        assertNull(AdBlock.parseAbpHostLine("|| ads.example.com^"))
        assertNull(AdBlock.parseAbpHostLine("||com^"))
        assertNull(AdBlock.parseAbpHostLine("||^"))
        assertNull(AdBlock.parseAbpHostLine("||a^"))
    }

    @Test fun abpDomainLebarDanPentingDitolak() {
        assertNull(AdBlock.parseAbpHostLine("||co.id^"))
        assertNull(AdBlock.parseAbpHostLine("||www.co.id^"))
        assertNull(AdBlock.parseAbpHostLine("||github.io^"))
        assertNull(AdBlock.parseAbpHostLine("||blogspot.com^"))
        assertNull(AdBlock.parseAbpHostLine("||google.com^"))
        assertNull(AdBlock.parseAbpHostLine("||ads.google.com^\$third-party"))
        assertNull(AdBlock.parseAbpHostLine("||cloudfront.net^"))
        assertEquals("ads.co.id", AdBlock.parseAbpHostLine("||ads.co.id^"))
    }

    // ---------- baris kosmetik bawaan (res/raw/adcss.txt) ----------

    @Test fun kosmetikGlobalDanPerSitus() {
        assertEquals(emptyList<String>() to "ins.adsbygoogle", AdBlock.parseCssLine("##ins.adsbygoogle"))
        assertEquals(emptyList<String>() to "[id^=\"google_ads_iframe\"]", AdBlock.parseCssLine("##[id^=\"google_ads_iframe\"]"))
        assertEquals(listOf("example.com") to ".ad-banner", AdBlock.parseCssLine("example.com##.ad-banner"))
        assertEquals(listOf("a.com", "b.com") to ".ad", AdBlock.parseCssLine("a.com,b.com##.ad"))
        // domain dinormalisasi (kecil, tanpa www.), selektor mempertahankan huruf besar/kecilnya
        assertEquals(listOf("example.com", "b.com") to ".AdBanner", AdBlock.parseCssLine("WWW.Example.COM, b.com ## .AdBanner "))
        assertEquals(emptyList<String>() to "div#ad-slot", AdBlock.parseCssLine("##div#ad-slot"))
        assertEquals(listOf("example.com") to "div#x, .y", AdBlock.parseCssLine("example.com##div#x, .y"))
    }

    @Test fun kosmetikKomentarDanBukanAturanDilewati() {
        assertNull(AdBlock.parseCssLine(""))
        assertNull(AdBlock.parseCssLine("   "))
        assertNull(AdBlock.parseCssLine("! komentar"))
        assertNull(AdBlock.parseCssLine("!##.ad")) // awalan ! selalu komentar
        assertNull(AdBlock.parseCssLine(".ad-banner")) // tanpa ##
        assertNull(AdBlock.parseCssLine("example.com#.ad")) // pagar tunggal bukan kosmetik
        assertNull(AdBlock.parseCssLine("example.com#@#.ad")) // pengecualian kosmetik tidak didukung
        assertNull(AdBlock.parseCssLine("example.com##")) // selektor kosong
        assertNull(AdBlock.parseCssLine("##   "))
        assertNull(AdBlock.parseCssLine("##.ad{color:red}")) // kurung kurawal = bukan selektor polos
        assertNull(AdBlock.parseCssLine("##.ad}"))
        assertNull(AdBlock.parseCssLine("##{display:none}"))
    }

    @Test fun kosmetikButuhSkripDilewati() {
        assertNull(AdBlock.parseCssLine("##.ad:has-text(Iklan)"))
        assertNull(AdBlock.parseCssLine("##div:xpath(//div)"))
        assertNull(AdBlock.parseCssLine("##.ad:-abp-contains(x)"))
        assertNull(AdBlock.parseCssLine("##.ad:matches-css(color: red)"))
        assertNull(AdBlock.parseCssLine("##.ad:style(color: red)"))
        assertNull(AdBlock.parseCssLine("##.ad:remove()"))
        assertNull(AdBlock.parseCssLine("##.ad:contains(Iklan)"))
        // :has/:not CSS biasa tetap boleh (bukan :has-text)
        assertEquals(emptyList<String>() to "div:has(> .ad)", AdBlock.parseCssLine("##div:has(> .ad)"))
        assertEquals(emptyList<String>() to "div:not(.ad)", AdBlock.parseCssLine("##div:not(.ad)"))
    }

    @Test fun kosmetikDomainTidakDivalidasi() {
        // perilaku sekarang: berkas bawaan tepercaya, domain tidak diperiksa bentuknya — yang aneh hanya tidak pernah cocok.
        // Catatan: "*##" di jalur adcss BUKAN global (beda aturan pengguna di AdRules.addText), melainkan situs "*".
        assertEquals(listOf("*") to ".ad", AdBlock.parseCssLine("*##.ad"))
        assertEquals(listOf("~example.com") to ".ad", AdBlock.parseCssLine("~example.com##.ad")) // negasi ABP tak dikenal
        assertEquals(listOf("example.com", "~sub.example.com") to ".ad", AdBlock.parseCssLine("example.com,~sub.example.com##.ad"))
        assertEquals(listOf("example.com.") to ".ad", AdBlock.parseCssLine("example.com.##.ad")) // titik akhir dipertahankan
        assertEquals(emptyList<String>() to ".ad", AdBlock.parseCssLine(",,##.ad")) // semua domain kosong = global
        assertEquals(listOf("example.com") to ".ad", AdBlock.parseCssLine("example.com,##.ad"))
        assertEquals(listOf("a.com", "a.com") to ".ad", AdBlock.parseCssLine("a.com,a.com##.ad")) // duplikat dipertahankan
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
}
