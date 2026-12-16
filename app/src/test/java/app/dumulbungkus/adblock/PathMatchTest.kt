package app.dumulbungkus.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * v0.36.119: [LowPath] + [PathMatcher] menggantikan `substringBefore('?').substringBefore('#').lowercase()`
 * dan contains/endsWith per pola di hot path adblock. Hasilnya tidak boleh beda sedikit pun dari cara lama.
 */
class PathMatchTest {
    /** Cara lama persis, sebagai pembanding. */
    private fun oldLow(url: String): String = url.substringBefore('?').substringBefore('#').lowercase()

    private fun oldMatch(contains: List<String>, tails: List<String>, p: String): Boolean =
        contains.any { p.contains(it) } || tails.any { p.endsWith(it) }

    @Test fun lowPathSamaDenganCaraLama() {
        val corpus = listOf(
            "https://cdn.example.com/a/b.js?v=3", "https://cdn.example.com/a/b.js#frag",
            "https://cdn.example.com/a/b.js#frag?bukan-query", "https://cdn.example.com/a/b.js?x=1#frag",
            "https://CDN.Example.COM/ADS/Banner.JS", "https://x.example.com/", "https://x.example.com",
            "", "?", "#", "?x", "#x", "a?b#c", "a#b?c",
            "https://x.example.com/İSTANBUL.js", // İ mengembang jadi i + titik gabung saat lowercase
            "https://x.example.com/Key.js", // Kelvin menjadi k
            "https://x.example.com/ΣΣΣ.js", "https://x.example.com/ﬀ.js",
            "https://x.example.com/sudah-kecil.js?UPPER=DI-QUERY", "https://x.example.com/a.js#UPPER",
            "https://x.example.com/Ünïcödé/ß.js?x=1",
        )
        for (u in corpus) {
            val v = LowPath.of(u)
            assertEquals(u, oldLow(u), v.text.substring(0, v.end))
        }
        // jalur tanpa alokasi: alamat sudah huruf kecil = string aslinya, end di awal query
        val u = "https://cdn.example.com/a/b.js?v=3"
        val v = LowPath.of(u)
        assertTrue(v.text === u)
        assertEquals(u.indexOf('?'), v.end)
    }

    @Test fun matcherSamaDenganContainsEndsWithLama() {
        val sets = listOf(
            listOf("/bn/alternative/", "/adx/get/", "/solid.gif") to listOf("/analytics/tr", "/matomo.js"),
            listOf("/ads/", "ads", "/ads/banner.js") to listOf("/ads/banner.js", "banner.js", ".js"), // tumpang tindih contains/tail
            listOf("_ads_banner.", "/ads_banner.") to listOf("/pagead.js", "/widget/ads.js"),
            listOf("/a") to listOf("a"), // pola pendek
            listOf("") to emptyList(), // pola kosong: contains("") selalu true
            emptyList<String>() to listOf(""), // tail kosong: endsWith("") selalu true
            emptyList<String>() to emptyList(),
            listOf("/key/") to listOf("/Key.js"), // pola non-ASCII apa adanya (aturan pengguna selalu huruf kecil, tapi matcher tidak boleh beda)
            listOf("/pola-yang-jauh-lebih-panjang-dari-pathnya/") to listOf("/juga-panjang-sekali.js"),
        )
        val texts = listOf(
            "", "/", "/a", "a", "/bn/alternative/x", "/x/bn/alternative/", "/analytics/tr",
            "/analytics/trends", "/x/matomo.js", "/x/matomo.js/extra", "/ads/banner.js",
            "/x/ads/banner.js", "/ads/", "xadsx", "/widget/ads.js", "/widget/ads.js2",
            "/a_ads_banner.png", "/pagead.js", "/key/Key.js", "/Key.js",
        )
        for ((contains, tails) in sets) {
            val m = PathMatcher(contains, tails)
            for (t in texts) {
                assertEquals("$contains/$tails vs $t", oldMatch(contains, tails, t), m.matches(t, t.length))
            }
        }
    }

    @Test fun matcherSamaPadaKorpusAcak() {
        val contains = listOf("/ads/", "/bn/", "banner", ".gif", "/adx/get/", "_ads_")
        val tails = listOf("/tr", ".js", "/matomo.php", "s.js")
        val m = PathMatcher(contains, tails)
        val rnd = Random(42)
        val alphabet = "/adsbner.gifx_phpmtj"
        repeat(4000) {
            val len = rnd.nextInt(0, 40)
            val t = buildString { repeat(len) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
            assertEquals(t, oldMatch(contains, tails, t), m.matches(t, t.length))
            // end di tengah string (query sesudahnya) tidak boleh ikut terbaca
            val cut = if (t.isEmpty()) 0 else rnd.nextInt(0, t.length + 1)
            assertEquals("$t@$cut", oldMatch(contains, tails, t.substring(0, cut)), m.matches(t, cut))
        }
    }

    @Test fun keputusanPathTidakBerubahUntukAlamatUtuh() {
        // gabungan LowPath + matcher, dibandingkan dengan jalur lama penuh (termasuk query/fragment/huruf besar)
        val contains = listOf("/bn/alternative/", "/ads/system/context.js", "_ads_banner.")
        val tails = listOf("/analytics/tr", "/matomo.js", "/widget/ads.js")
        val m = PathMatcher(contains, tails)
        val urls = listOf(
            "https://x.example.com/bn/alternative/pop.js?r=1", "https://x.example.com/BN/ALTERNATIVE/pop.js",
            "https://x.example.com/aman.js?u=/bn/alternative/", "https://x.example.com/aman.js#/matomo.js",
            "https://x.example.com/analytics/tr?tid=1", "https://x.example.com/analytics/trends",
            "https://x.example.com/WIDGET/ADS.JS", "https://x.example.com/a_ads_banner.png?v=2",
            "https://x.example.com/Key/matomo.js", "https://x.example.com/aman.js",
        )
        for (u in urls) {
            val v = LowPath.of(u)
            assertEquals(u, oldMatch(contains, tails, oldLow(u)), m.matches(v.text, v.end))
        }
        assertTrue(m.matches(LowPath.of(urls[0]).text, LowPath.of(urls[0]).end))
        assertFalse(m.matches(LowPath.of(urls[9]).text, LowPath.of(urls[9]).end))
    }
}
