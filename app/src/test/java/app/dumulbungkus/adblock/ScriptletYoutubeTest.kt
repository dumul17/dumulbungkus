package app.dumulbungkus.adblock

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.502: saklar opt-in iklan YouTube. Bawaan mati; nyala = aturan terbukti HP hanya youtube.com; aturan manual lama tidak ganda. */
class ScriptletYoutubeTest {
    @Test fun bawaanMatiDanMatiNolAturan() {
        assertFalse(AdPrefs.DEFAULT_YOUTUBE_ADS)
        assertEquals(emptyList<Scriptlets.Rule>(), Scriptlets.youtubeAds(false))
        // mati lagi bersih: gabungan hanya aturan pengguna apa adanya
        val user = Scriptlets.userRules(listOf("youtube.com##+js(set, ytInitialPlayerResponse.playerAds, undefined)"))
        assertEquals(user, Scriptlets.merge(Scriptlets.youtubeAds(false), user))
    }

    @Test fun nyalaSetaraAturanPenggunaTerbuktiHanyaYoutube() {
        val rules = Scriptlets.youtubeAds(true)
        assertEquals(5, rules.size)
        assertTrue(rules.all { it.hosts == listOf("youtube.com") && !it.exception })
        assertEquals(
            listOf(
                "youtube.com##+js(set-constant, ytInitialPlayerResponse.playerAds, undefined)",
                "youtube.com##+js(set-constant, ytInitialPlayerResponse.adPlacements, undefined)",
                "youtube.com##+js(set-constant, ytInitialPlayerResponse.adSlots, undefined)",
                "youtube.com##+js(set-constant, playerResponse.adPlacements, undefined)",
                "youtube.com##+js(json-prune, adPlacements, adSlots, playerAds, playerResponse.adPlacements, " +
                    "playerResponse.playerAds, playerResponse.adSlots, [].playerResponse.adPlacements, " +
                    "[].playerResponse.playerAds, [].playerResponse.adSlots)",
            ),
            rules.map { Scriptlets.line(it) },
        )
        assertFalse("tidak pernah semua situs", Scriptlets.json(rules).contains("\"*\""))
    }

    @Test fun aturanManualLamaTidakDigandakan() {
        // persis keadaan HP sebelum saklar: 4 set-constant + prune dua baris (4 + 2 jalur) tercakup sembilan jalur bawaan
        val user = Scriptlets.userRules(
            listOf(
                "youtube.com##+js(set, ytInitialPlayerResponse.playerAds, undefined)",
                "youtube.com##+js(set, ytInitialPlayerResponse.adPlacements, undefined)",
                "youtube.com##+js(set, ytInitialPlayerResponse.adSlots, undefined)",
                "youtube.com##+js(set, playerResponse.adPlacements, undefined)",
                "youtube.com##+js(json-prune, adPlacements, adSlots, playerAds, playerResponse.adPlacements)",
                "youtube.com##+js(json-prune, playerResponse.playerAds, playerResponse.adSlots)",
            ),
        )
        val merged = Scriptlets.merge(Scriptlets.youtubeAds(true), user)
        assertEquals("hanya lima aturan bawaan, Diagnosa on tidak ganda", 5, merged.size)
    }

    @Test fun aturanPenggunaLainDanPengecualianTetapLewat() {
        val user = Scriptlets.userRules(
            listOf(
                "youtube.com##+js(json-prune, adBreakHeartbeatParams)",
                "lain.net##+js(set, ytInitialPlayerResponse.playerAds, undefined)",
                "youtube.com#@#+js(json-prune)",
                "m.youtube.com##+js(set, ytInitialPlayerResponse.playerAds, undefined)",
            ),
        )
        val merged = Scriptlets.merge(Scriptlets.youtubeAds(true), user)
        // jalur prune di luar sembilan, host lain, dan pengecualian tetap; set subdomain tercakup host bawaan dibuang
        assertEquals(5 + 3, merged.size)
        assertTrue(merged.any { it.exception && it.name == Scriptlets.PRUNE })
        assertTrue(merged.any { it.hosts == listOf("lain.net") })
        assertTrue(merged.any { it.args == listOf("adBreakHeartbeatParams") })
    }

    @Test fun saklarIkutResetDanPanel() {
        val sheet = AkarSumber.berkas("browser/ads/AdblockSheet.kt").readText()
        assertTrue("baris panel", sheet.contains("R.string.br_ad_youtube)"))
        assertTrue("tanda bawaan", sheet.contains("defaultChecked = AdPrefs.DEFAULT_YOUTUBE_ADS"))
        assertTrue(
            "reset ikut pola saklar lain",
            sheet.contains("toggle(activity.getString(R.string.br_ad_youtube_short), AdBlock.youtubeAds, AdPrefs.DEFAULT_YOUTUBE_ADS)"),
        )
        val frames = AkarSumber.berkas("adblock/AdFrames.kt").readText()
        assertTrue("cache skrip membaca saklar", frames.contains("yt !== nfYoutube"))
        assertTrue("rakitan lewat merge", frames.contains("Scriptlets.merge(Scriptlets.adaptive(wd) + Scriptlets.youtubeAds(yt), Scriptlets.userRules(us))"))
    }
}
