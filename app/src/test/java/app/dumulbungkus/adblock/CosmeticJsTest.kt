package app.dumulbungkus.adblock

import app.dumulbungkus.adblock.AdScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdScripts.PUSH_JS
import app.dumulbungkus.adblock.AdScripts.SWEEP_JS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * v0.36.301: gerbang dan cache [CosmeticJs.build]. Jalur dengan selektor tidak diuji di sini (org.json di unit test JVM
 * hanya stub), jadi aturan palsunya selalu kosong dan daftar bawaan tidak dimuat.
 */
class CosmeticJsTest {
    private class Fake(
        override var enabled: Boolean = true,
        override var cosmetic: Boolean = true,
        override var sweep: Boolean = false,
        var allowed: Boolean = false,
        var share: Boolean = false,
        var host: String = "a.example",
    ) : CosmeticJs.Env {
        var rules: Any = Any()
        var cssReads = 0
        override fun hostOf(url: String) = host
        override fun isAllowed(host: String) = allowed
        override fun isShare(url: String) = share
        override fun ruleSnapshot() = rules
        override fun ruleCss(host: String): List<String> {
            cssReads++
            return emptyList()
        }
    }

    private val url = "https://a.example/x"
    private val hunters = PUSH_JS + FB_BOX_JS + FB_APPBAR_JS

    @Test fun nullKalauMatiBukanWebDiizinkanAtauShare() {
        assertNull(CosmeticJs.build(url, Fake(enabled = false, sweep = true)))
        assertNull(CosmeticJs.build("about:blank", Fake(sweep = true)))
        assertNull(CosmeticJs.build(url, Fake(host = "")))
        assertNull(CosmeticJs.build(url, Fake(allowed = true, sweep = true)))
        assertNull(CosmeticJs.build(url, Fake(share = true, sweep = true)))
    }

    @Test fun cssMatiHanyaMenyisakanPenyapu() {
        assertNull(CosmeticJs.build(url, Fake(cosmetic = false)))
        assertEquals(SWEEP_JS, CosmeticJs.build(url, Fake(cosmetic = false, sweep = true)))
    }

    @Test fun tanpaSelektorPemburuTetapJalan() {
        assertEquals(hunters, CosmeticJs.build(url, Fake()))
        assertEquals(hunters + SWEEP_JS, CosmeticJs.build(url, Fake(sweep = true)))
    }

    @Test fun hasilDipakaiUlangSampaiAturanBerganti() {
        val env = Fake(host = "cache.example")
        val first = CosmeticJs.build(url, env)
        assertSame(first, CosmeticJs.build(url, env))
        assertEquals(1, env.cssReads)
        env.rules = Any()
        CosmeticJs.build(url, env)
        assertEquals(2, env.cssReads)
    }
}
