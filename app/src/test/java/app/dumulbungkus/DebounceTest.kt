package app.dumulbungkus

import app.dumulbungkus.browser.tools.Debounce
import app.dumulbungkus.browser.tools.PopupWrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v0.36.444: tata bahasa perantara pelacak yang boleh dilompati ([Debounce.candidate]) dan nama parameter di [PopupWrap.pairs].
 * Pagar konteks (ketukan pada tautan, GET, saklar, izin situs, beda situs, vonis iklan) ada di NavGuard dan dikunci NavGuardTest.
 */
class DebounceTest {
    private fun c(u: String) = Debounce.candidate(u)

    // ---------- perantara yang harus dilompati ----------

    @Test fun googleUrlLolos() {
        assertEquals("https://example.com/a?b=1", c("https://www.google.com/url?sa=t&url=https%3A%2F%2Fexample.com%2Fa%3Fb%3D1&ust=1"))
        assertEquals("https://example.org/x", c("https://www.google.com/url?q=https://example.org/x&sa=U"))
    }

    @Test fun facebookDanInstagramLolos() {
        assertEquals("https://example.com/", c("https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2F&h=AT0abc"))
        assertEquals("https://example.com/", c("https://l.instagram.com/?u=https%3A%2F%2Fexample.com%2F&e=ATx"))
    }

    @Test fun duckduckgoYoutubeVkLolos() {
        assertEquals("https://example.com/x", c("https://duckduckgo.com/l/?uddg=https%3A%2F%2Fexample.com%2Fx&rut=abc"))
        assertEquals("https://example.com/", c("https://www.youtube.com/redirect?event=video_description&redir_token=QUFF&q=https%3A%2F%2Fexample.com%2F&v=abc"))
        assertEquals("https://example.com/", c("https://vk.com/away.php?to=https%3A%2F%2Fexample.com%2F&cc_key="))
    }

    @Test fun namaBesarKecilDanFragmenDiabaikan() {
        assertEquals("https://a.com/", c("https://x.id/go?URL=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/go#url=https://a.com/"))
        assertEquals("https://a.com/", c("https://x.id/go?url=https%3A%2F%2Fa.com%2F#bagian"))
    }

    @Test fun plusDiTujuanTetapPlus() {
        assertEquals("https://a.com/c++d", c("https://x.id/go?url=https://a.com/c++d"))
        // perilaku 435 tidak berubah: inner tetap membaca plus sebagai spasi
        assertEquals(listOf("https://a.com/c  d"), PopupWrap.inner("https://x.id/go?url=https://a.com/c++d"))
    }

    // ---------- yang harus batal ----------

    @Test fun namaAuthMembatalkanWalauAdaKandidatSah() {
        for (n in listOf("redirect_uri", "continue", "next", "return_to", "return_url", "cancel_url", "success_url", "callback", "relaystate", "samlrequest", "samlresponse", "code")) {
            assertNull(n, c("https://x.id/go?url=https%3A%2F%2Fa.com%2F&$n=https%3A%2F%2Fb.com%2Fcb"))
            assertNull(n, c("https://x.id/go?url=https%3A%2F%2Fa.com%2F&$n=%2Fhalaman"))
        }
        assertNull(c("https://x.id/go?url=https%3A%2F%2Fa.com&state=1&client_id=2"))
        assertEquals("https://a.com", c("https://x.id/go?url=https%3A%2F%2Fa.com&state=1")) // state saja bukan tanda auth
    }

    @Test fun duaKandidatBernamaBatal() {
        assertNull(c("https://x.id/go?url=https%3A%2F%2Fa.com&u=https%3A%2F%2Fb.com"))
        assertNull(c("https://x.id/go?url=https%3A%2F%2Fa.com&url=https%3A%2F%2Fb.com"))
        assertEquals("https://a.com", c("https://x.id/go?r=abc&url=https%3A%2F%2Fa.com")) // nama sah bernilai bukan alamat tidak dihitung
    }

    @Test fun namaDiLuarDaftarBatal() {
        assertNull(c("https://x.id/go?site=https%3A%2F%2Fa.com"))
        assertNull(c("https://x.id/go?redir_token=https%3A%2F%2Fa.com"))
    }

    @Test fun segmenAuthPembayaranBagikanBatal() {
        assertNull(c("https://www.facebook.com/dialog/oauth?url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/login/go?url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/login.php?url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/oauth2/authorize?url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/checkout/pay?url=https%3A%2F%2Fa.com%2F"))
        // u=/url=/q= di sini berarti "yang dibagikan/diterjemahkan/dicari", bukan tujuan lompatan
        assertNull(c("https://www.facebook.com/sharer/sharer.php?u=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://twitter.com/intent/tweet?url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://translate.google.com/translate?sl=auto&tl=id&u=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://www.google.com/search?q=https%3A%2F%2Fa.com"))
    }

    @Test fun hostLayananLoginBayarBatalSubdomainIkut() {
        assertNull(c("https://accounts.google.com/x?url=https%3A%2F%2Fa.com"))
        assertNull(c("https://www.paypal.com/cgi-bin/webscr?url=https%3A%2F%2Fa.com"))
        assertNull(c("https://checkout.stripe.com/x?url=https%3A%2F%2Fa.com"))
        assertNull(c("https://gist.github.com/x?url=https%3A%2F%2Fa.com"))
        assertEquals("https://a.com", c("https://paypal.com.evil.id/x?url=https%3A%2F%2Fa.com")) // bukan subdomain paypal.com
    }

    @Test fun dienkodeDuaLapisAtauBukanHttpBatal() {
        assertNull(c("https://x.id/go?url=https%253A%252F%252Fa.com%252F"))
        assertNull(c("https://x.id/go?url=ftp%3A%2F%2Fa.com%2Fx"))
        assertNull(c("https://x.id/go?url=javascript%3Aalert(1)"))
        assertNull(c("https://x.id/go?url=https%3A%2F%2F"))
        assertNull(c("https://x.id/go?url="))
    }

    @Test fun persenRusakTidakMelempar() {
        assertNull(c("https://x.id/go?url=https%3A%2F%2Fa.com%2%"))
        assertEquals("https://a.com/", c("https://x.id/go?x=%zz&url=https%3A%2F%2Fa.com%2F"))
        assertNull(c("https://x.id/go?%zz=1&redirect_uri=%2"))
    }

    @Test fun bukanAlamatWebAtauTanpaQueryBatal() {
        assertNull(c("intent://x.id/go?url=https%3A%2F%2Fa.com"))
        assertNull(c("javascript:alert(1)"))
        assertNull(c("https://x.id/go"))
        assertNull(c("https://x.id/go?"))
        assertNull(c(""))
    }

    @Test fun tujuanTerlaluPanjangBatal() {
        assertNull(c("https://x.id/go?url=https://a.com/" + "x".repeat(5000)))
        assertEquals("https://a.com/" + "x".repeat(100), c("https://x.id/go?url=https://a.com/" + "x".repeat(100)))
    }

    // ---------- PopupWrap.pairs (nama parameter) dan karakterisasi inner (435) ----------

    @Test fun pairsMemberiNamaHurufKecil() {
        assertEquals(
            listOf("url" to "https://a.com/x?y=1", "to" to "http://b.org/"),
            PopupWrap.pairs("https://x.id/p?id=7&URL=https%3A%2F%2Fa.com%2Fx%3Fy%3D1&n=ok&To=http%3A%2F%2Fb.org%2F#f"),
        )
        assertEquals(emptyList<Pair<String, String>>(), PopupWrap.pairs("https://x.id/p"))
    }

    @Test fun innerSamaDenganNilaiPairs() {
        val urls = listOf(
            "https://missav.ws/pop?url=https%3A%2F%2Fgo.myavlive.com%2Feasy%3FcampaignId%3Dff0b%26userId%3D0501",
            "https://situs.id/pop?x=%zz&u=https%3A%2F%2Fb.com%2F",
            "https://situs.id/pop?a=https://1.com&b=https://2.com&c=https://3.com&d=https://4.com&e=https://5.com",
            "https://situs.id/pop?url=https%253A%252F%252Fiklan.net%252F",
            "https://situs.id/pop?url=https%3A%2F%2Fiklan.net%2%",
        )
        for (u in urls) assertEquals(u, PopupWrap.pairs(u).map { it.second }, PopupWrap.inner(u))
        assertEquals(4, PopupWrap.inner(urls[2]).size) // batas MAX tetap
    }
}
