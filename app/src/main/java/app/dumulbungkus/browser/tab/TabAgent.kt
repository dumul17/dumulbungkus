package app.dumulbungkus.browser.tab

import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.page.UaHints
import app.dumulbungkus.browser.page.UserAgents
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.278: agen pengguna per tab (Mode desktop dan pilihan Agen pengguna): rakitan alamat, pemasangan ke WebView, dan dialog
 * pilihnya. Dipindah apa adanya dari [BrowserActivity] (pecah BrowserActivity); tab aktif, WebView, dan penyimpanan tab tetap
 * milik Activity, dibaca lewat lambda. Keputusan murninya tetap [UserAgents].
 */
internal class TabAgent(
    private val activity: AppCompatActivity,
    private val web: () -> WebView,
    private val curTab: () -> BrowserStore.Tab,
    private val onStart: () -> Boolean,
    private val chromeUa: () -> String,
    private val persistTabs: () -> Unit,
) {
    /**
     * Alamat browser tab [t]: pilihan Agen pengguna ([UserAgents], v0.36.20) kalau ada; selain itu [BrowserStore.Tab.desktop] = Chrome Linux
     * (tanpa "Android" dan "Mobile"); selain itu bawaan WebView tanpa "; wv".
     */
    private fun uaFor(t: BrowserStore.Tab): String = UserAgents.compose(chromeUa(), t.ua, t.desktop)

    fun applyAgent(w: WebView, t: BrowserStore.Tab) {
        val wide = t.desktop || (t.ua != 0 && UserAgents.presets.getOrNull(t.ua)?.wide == true)
        w.settings.userAgentString = uaFor(t)
        UaHints.apply(w.settings) // v0.36.372: UA-CH disamakan dengan UA tab ini
        w.settings.useWideViewPort = wide // mati = perilaku bawaan sebelum ada mode desktop
        w.settings.loadWithOverviewMode = wide
    }

    fun toggleDesktop() {
        val t = curTab()
        t.desktop = !t.desktop
        t.ua = 0 // Mode desktop dan pilihan Agen pengguna tidak dipakai bersamaan
        applyAgent(web(), t)
        web().reload()
        persistTabs()
    }

    /** Dialog pilih Agen pengguna untuk tab ini; halaman dimuat ulang kalau berubah. */
    fun showUserAgent() {
        val t = curTab()
        val labels = UserAgents.presets.map { activity.getString(it.labelRes) }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_browser_user_agent))
            .setSingleChoiceItems(labels, t.ua) { d, which ->
                d.dismiss()
                if (which != t.ua) {
                    t.ua = which
                    applyAgent(web(), t)
                    if (!onStart() && web().url != null) web().reload()
                    persistTabs()
                }
            }
            .setNegativeButton(activity.getString(R.string.br_browser_cancel), null)
            .show()
    }
}
