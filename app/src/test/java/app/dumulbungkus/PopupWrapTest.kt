package app.dumulbungkus

import app.dumulbungkus.browser.sniff.PopupAuth
import app.dumulbungkus.browser.tools.PopupVerdict
import app.dumulbungkus.browser.tools.PopupWrap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.435: popup perantara satu situs (`/pop?url=<tujuan>`): tujuan terbungkus dibongkar satu lapis dan dinilai mesin yang sama. */
class PopupWrapTest {
    private val missav = "https://missav.ws/pop?url=https%3A%2F%2Fgo.myavlive.com%2Feasy%3FcampaignId%3Dff0b%26userId%3D0501"

    @Test fun tujuanTerbungkusDibukaSatuLapis() {
        assertEquals(listOf("https://go.myavlive.com/easy?campaignId=ff0b&userId=0501"), PopupWrap.inner(missav))
        assertEquals(
            listOf("https://tsyndicate.com/api/v1/direct/c65c?7"),
            PopupWrap.inner("https://missav.ws/pop?url=https%3A%2F%2Ftsyndicate.com%2Fapi%2Fv1%2Fdirect%2Fc65c%3F7"),
        )
    }

    @Test fun nilaiTanpaUrlUtuhDiabaikan() {
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop"))
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?id=7&lang=en&next=%2Fhalaman"))
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url="))
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url=https%3A%2F%2F"))
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url=ftp%3A%2F%2Fa.com%2Fx"))
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url=javascript%3Aalert(1)"))
    }

    @Test fun hanyaSatuLapisKalauDienkodeDuaKali() {
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url=https%253A%252F%252Fiklan.net%252F"))
    }

    @Test fun persenRusakTidakMelempar() {
        assertEquals(emptyList<String>(), PopupWrap.inner("https://situs.id/pop?url=https%3A%2F%2Fiklan.net%2%"))
        assertEquals(listOf("https://b.com/"), PopupWrap.inner("https://situs.id/pop?x=%zz&u=https%3A%2F%2Fb.com%2F"))
    }

    @Test fun nilaiMentahTanpaEnkodeJugaTerbacaDanFragmenDiabaikan() {
        assertEquals(listOf("https://iklan.net/a"), PopupWrap.inner("http://situs.id/out?to=https://iklan.net/a#https://lain.com/"))
        assertEquals(listOf("http://iklan.net/a"), PopupWrap.inner("http://situs.id/out?to=http%3A%2F%2Fiklan.net%2Fa"))
    }

    @Test fun beberapaNilaiUrutKemunculanDanBatasEmpat() {
        val q = (1..6).joinToString("&") { "u$it=https%3A%2F%2Fh$it.com%2F" }
        assertEquals((1..4).map { "https://h$it.com/" }, PopupWrap.inner("https://situs.id/p?$q"))
    }

    @Test fun tautanSungguhanDanPerantaraLainSitusTidakDibongkar() {
        assertEquals(emptyList<String>(), PopupWrap.targets(missav, onLink = true, wrapperSameSite = true))
        assertEquals(emptyList<String>(), PopupWrap.targets(missav, onLink = false, wrapperSameSite = false))
        assertEquals(1, PopupWrap.targets(missav, onLink = false, wrapperSameSite = true).size)
    }

    // ---------- komposisi dengan PopupVerdict, sama dengan rangkaian di PopupWindows.take ----------
    private val adHosts = setOf("go.myavlive.com", "tsyndicate.com")
    private val same = { a: String, b: String -> a == b }
    private fun host(u: String) = u.substringAfter("://").substringBefore('/').substringBefore('?')

    private fun verdict(url: String, page: String, onLink: Boolean, adblockOn: Boolean = true, allowed: Boolean = false): PopupVerdict {
        val wrapped = PopupWrap.targets(url, onLink, page.isNotEmpty() && host(url) == page)
        val ad = host(url) in adHosts || wrapped.any { host(it) in adHosts }
        val ok = { u: String -> PopupAuth.allows(host(u), page, same) }
        return PopupVerdict.of(ad, adblockOn, onLink, { allowed }, { ok(url) && wrapped.all { ok(it) } })
    }

    @Test fun perantaraMissavKeHostIklanDibuangBukanTab() {
        assertEquals(PopupVerdict.AD, verdict(missav, "missav.ws", onLink = false))
    }

    @Test fun perantaraSatuSitusKeTujuanLainBukanIklanDitahanDenganSpanduk() {
        assertEquals(PopupVerdict.SCRIPT, verdict("https://missav.ws/pop?url=https%3A%2F%2Fbaru.example%2F", "missav.ws", onLink = false))
    }

    @Test fun perantaraKeSitusSendiriDanLayananLoginTetapTab() {
        assertEquals(PopupVerdict.TAB, verdict("https://missav.ws/pop?url=https%3A%2F%2Fmissav.ws%2Fen%2Fx", "missav.ws", onLink = false))
        assertEquals(PopupVerdict.TAB, verdict("https://missav.ws/auth?next=https%3A%2F%2Faccounts.google.com%2Fo", "missav.ws", onLink = false))
    }

    @Test fun perantaraTanpaQueryUrlTidakBerubah() {
        assertEquals(PopupVerdict.TAB, verdict("https://missav.ws/en/fns-100", "missav.ws", onLink = false))
    }

    @Test fun tautanSungguhanKeTujuanTerbungkusTidakDisentuh() {
        assertEquals(PopupVerdict.AD, verdict("https://go.myavlive.com/easy", "missav.ws", onLink = true))
        assertEquals(PopupVerdict.TAB, verdict(missav, "missav.ws", onLink = true))
    }

    @Test fun layananLoginDenganRedirectLintasSitusTidakDibongkar() {
        val login = "https://accounts.google.com/o/oauth2/auth?redirect_uri=https%3A%2F%2Fapi.lain.example%2Fcb"
        assertEquals(PopupVerdict.TAB, verdict(login, "situs.id", onLink = false))
    }

    @Test fun situsDiizinkanAtauAdblockMatiTujuanBukanIklanTetapTab() {
        val u = "https://missav.ws/pop?url=https%3A%2F%2Fbaru.example%2F"
        assertEquals(PopupVerdict.TAB, verdict(u, "missav.ws", onLink = false, allowed = true))
        assertEquals(PopupVerdict.TAB, verdict(u, "missav.ws", onLink = false, adblockOn = false))
        assertTrue(PopupWrap.inner(u).isNotEmpty())
    }
}
