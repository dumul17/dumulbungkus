package app.dumulbungkus.browser.page

import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.shell.BrowserDialogs
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tab.TabContext
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.279: tiga pengaturan halaman dari menu: Mode malam/siang, Hapus data, dan Terjemahkan. Dipindah apa adanya dari
 * [BrowserActivity] (pecah BrowserActivity); WebView, status tab, penerjemah, dan pemasangan mode malam ke WebView
 * ([applyNight]) tetap milik Activity, dibaca lewat lambda.
 */
internal class PageModes(
    private val activity: AppCompatActivity,
    private val web: () -> WebView,
    private val context: () -> TabContext,
    private val onStart: () -> Boolean,
    private val translator: PageTranslate,
    private val applyNight: (WebView, Boolean) -> Unit,
) {
    fun toggleTranslate() {
        if (onStart() || web().url.isNullOrEmpty()) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_browser_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        if (!translator.active) {
            translator.start()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_translate_dialog_title))
            .setItems(arrayOf(activity.getString(R.string.br_translate_show_original), activity.getString(R.string.br_translate_new_content))) { _, which ->
                if (which == 0) translator.restore() else translator.start()
            }
            .setNegativeButton(activity.getString(R.string.br_browser_close), null)
            .show()
    }

    fun toggleNight() {
        val on = !BrowserStore.nightMode(activity)
        BrowserStore.setNightMode(activity, on)
        applyNight(web(), on)
        web().evaluateJavascript(NightMode.js(on), null) // halaman yang sudah terbuka berubah sekarang juga
        BrowserToast.makeText(activity, if (on) activity.getString(R.string.br_night_on_toast) else activity.getString(R.string.br_browser_day_mode), Toast.LENGTH_SHORT).show()
    }

    fun showClearData() {
        // v0.36.682: WebView + konteks dibekukan saat dialog dibuka; pindah tab selagi dialog
        // tampil tidak memindahkan penghapusan ke profil tab lain.
        val w = web()
        val inc = context().incognito
        BrowserDialogs.clearData(activity, inc) { clearData(it, w, inc) }
    }

    /** [c] searah dengan daftar di [BrowserDialogs.clearData]. Cache, penyimpanan web, dan cookie mengikuti profil tab asal dialog (penyamaran punya profil sendiri). */
    @Suppress("DEPRECATION")
    private fun clearData(c: BooleanArray, w: WebView, inc: Boolean) {
        if (c[0]) w.clearCache(true)
        if (c[1]) w.clearFormData()
        if (c[2]) BrowserStore.clear(activity)
        if (c[3]) BrowserStore.closed.clear()
        if (c[4]) Incognito.webStorage(inc).deleteAllData()
        if (c[5]) {
            val cm = Incognito.cookies(inc)
            cm.removeAllCookies(null)
            cm.flush()
            BrowserStore.clearTitipan(activity, inc) // v0.36.612: salinan cookie di header titipan tidak boleh selamat
        }
        BrowserToast.makeText(activity, activity.getString(R.string.br_clear_data_done), Toast.LENGTH_SHORT).show()
    }
}
