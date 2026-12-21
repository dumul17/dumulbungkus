package app.dumulbungkus.browser.ads

import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.storage.Prefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.462: panel Privasi, menu browser sendiri (dulu bagian "Privasi" di [AdblockSheet]). Saklar dan efek sampingnya
 * dipindah apa adanya; kunci prefs tidak berubah. Halaman dimuat ulang sekali saat panel ditutup.
 */
internal class PrivacySheet(private val activity: AppCompatActivity, private val page: Page) {

    interface Page {
        val web: WebView
        val pageUrl: String
        val onStart: Boolean
        val incognito: Boolean
    }

    private val web get() = page.web

    fun show() {
        val host = AdBlock.hostOf(page.pageUrl)
        var needReload = false
        // v0.36.466: hanya lima saklar privasi; daftar "Unduhan file tanpa tanya" tidak disentuh
        fun resetPlan(): List<AdblockPanel.Setting> {
            fun toggle(title: String, now: Boolean, def: Boolean, set: (Boolean) -> Unit) =
                AdblockPanel.Setting(title, AdblockPanel.onOff(activity, now), AdblockPanel.onOff(activity, def)) { set(def) }
            return AdblockPanel.resetPlan(
                listOf(
                    // efek samping sama dengan saklar manual
                    toggle(activity.getString(R.string.br_priv_block_3p), Privacy.block3p, Privacy.DEFAULT_BLOCK_3P) {
                        Privacy.setBlock3p(activity, it)
                        Incognito.cookies(page.incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
                    },
                    toggle(activity.getString(R.string.br_priv_optout_short), Privacy.optOut, Privacy.DEFAULT_OPT_OUT) { Privacy.setOptOut(activity, it) },
                    toggle(activity.getString(R.string.br_priv_no_rtc_short), Privacy.noRtc, Privacy.DEFAULT_NO_RTC) { Privacy.setNoRtc(activity, it) },
                    toggle(activity.getString(R.string.br_priv_strip_short), Privacy.stripParams, Privacy.DEFAULT_STRIP_PARAMS) { Privacy.setStripParams(activity, it) },
                    toggle(activity.getString(R.string.br_priv_farble_short), Privacy.farble, Privacy.DEFAULT_FARBLE) { Privacy.setFarble(activity, it) },
                ),
            )
        }
        AdblockPanel.show(
            activity,
            footer = {
                AdblockPanel.Footer(activity.getString(R.string.br_priv_reset_footer), resetPlan().isNotEmpty()) { c ->
                    val plan = resetPlan()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(activity.getString(R.string.br_reset_title))
                        .setMessage(AdblockPanel.resetLines(plan) + activity.getString(R.string.br_priv_reset_note))
                        .setPositiveButton(activity.getString(R.string.br_restore)) { _, _ ->
                            plan.forEach { it.apply() }
                            Privacy.install(web)
                            needReload = true
                            c.refresh()
                        }
                        .setNegativeButton(activity.getString(R.string.br_cancel), null)
                        .show()
                }
            },
            title = activity.getString(R.string.br_privacy),
            icon = R.drawable.ic_lock,
            status = {
                val states = listOf(Privacy.block3p, Privacy.optOut, Privacy.noRtc, Privacy.stripParams, Privacy.farble)
                AdblockPanel.Status(
                    on = Privacy.block3p && Privacy.optOut && Privacy.noRtc && Privacy.stripParams,
                    headline = activity.getString(R.string.br_priv_status, states.count { it }, states.size),
                    sub = host.ifEmpty { activity.getString(R.string.br_no_page) },
                )
            },
            build = {
                // v0.36.82: privasi di luar adblock (cookie pihak ketiga, sinyal opt-out, parameter pelacak, derau sidik jari)
                val privacy = ArrayList<AdblockPanel.Row>()
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_public,
                        title = activity.getString(R.string.br_priv_block_3p),
                        desc = activity.getString(R.string.br_priv_block_3p_desc),
                        checked = Privacy.block3p,
                        defaultChecked = Privacy.DEFAULT_BLOCK_3P,
                    ) { c ->
                        Privacy.setBlock3p(activity, !Privacy.block3p)
                        Incognito.cookies(page.incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = activity.getString(R.string.br_priv_optout),
                        desc = activity.getString(R.string.br_priv_optout_desc),
                        checked = Privacy.optOut,
                        defaultChecked = Privacy.DEFAULT_OPT_OUT,
                    ) { c ->
                        Privacy.setOptOut(activity, !Privacy.optOut)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = activity.getString(R.string.br_priv_no_rtc),
                        desc = activity.getString(R.string.br_priv_no_rtc_desc),
                        checked = Privacy.noRtc,
                        defaultChecked = Privacy.DEFAULT_NO_RTC,
                    ) { c ->
                        Privacy.setNoRtc(activity, !Privacy.noRtc)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_link,
                        title = activity.getString(R.string.br_priv_strip),
                        desc = activity.getString(R.string.br_priv_strip_desc),
                        checked = Privacy.stripParams,
                        defaultChecked = Privacy.DEFAULT_STRIP_PARAMS,
                    ) { c ->
                        Privacy.setStripParams(activity, !Privacy.stripParams)
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_incognito,
                        title = activity.getString(R.string.br_priv_farble),
                        desc = activity.getString(R.string.br_priv_farble_desc),
                        checked = Privacy.farble,
                        defaultChecked = Privacy.DEFAULT_FARBLE,
                    ) { c ->
                        Privacy.setFarble(activity, !Privacy.farble)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                val engine = ArrayList<AdblockPanel.Row>()
                engine.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = activity.getString(R.string.br_priv_dl_trust),
                        desc = activity.getString(R.string.br_priv_dl_trust_desc),
                        value = Prefs.dlTrustCount(activity).toString(),
                    ) { c ->
                        if (Prefs.dlTrustCount(activity) > 0) {
                            Prefs.clearDlTrust(activity)
                            BrowserToast.makeText(activity, activity.getString(R.string.br_priv_dl_cleared), Toast.LENGTH_SHORT).show()
                        }
                        c.refresh()
                    },
                )
                val wv = Privacy.webViewVersion(activity)
                val wvMajor = wv?.substringBefore('.')?.toIntOrNull()
                engine.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_info,
                        title = activity.getString(R.string.br_priv_webview),
                        desc = if (wvMajor != null && wvMajor < 120) {
                            activity.getString(R.string.br_priv_webview_old, wv)
                        } else {
                            activity.getString(R.string.br_priv_webview_desc)
                        },
                        value = wv?.substringBefore('.') ?: "?",
                    ) { c -> c.refresh() },
                )

                listOf(
                    AdblockPanel.Section(activity.getString(R.string.br_privacy), privacy),
                    AdblockPanel.Section(activity.getString(R.string.br_priv_section_engine), engine),
                )
            },
            onDismiss = {
                if (needReload && !page.onStart && web.url != null) web.reload()
            },
        )
    }
}
