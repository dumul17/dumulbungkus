package app.dumulbungkus.browser.page

import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.BrowserTools

/**
 * v0.36.276: aksi kecil atas halaman aktif: tandai bookmark, tambah pintasan Beranda, lihat sumber HTML. Dipindah apa adanya
 * dari [BrowserActivity] (pecah BrowserActivity); WebView dan status penyamaran tab tetap milik Activity, dibaca lewat lambda.
 */
internal class PageActions(
    private val activity: AppCompatActivity,
    private val web: () -> WebView,
    private val context: () -> TabContext,
) {
    /** v0.36.29: sumber HTML halaman aktif ([BrowserTools.showSource]); DOM dipakai kalau pengambilan ulang gagal. */
    fun showSource() {
        val url = web().url.orEmpty()
        if (url.isEmpty()) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_browser_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        BrowserTools.showSource(activity, url, web().settings.userAgentString.orEmpty(), context().incognito) { cb ->
            web().evaluateJavascript("document.documentElement.outerHTML") { cb(BrowserTools.decodeJsString(it)) }
        }
    }

    fun toggleBookmark() {
        val u = web().url?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (u == null) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_bookmark_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        val now = BrowserStore.toggleBookmark(activity, u, web().title)
        BrowserToast.makeText(activity, if (now) activity.getString(R.string.br_bookmark_added) else activity.getString(R.string.br_bookmark_removed), Toast.LENGTH_SHORT).show()
    }

    fun addShortcut() {
        val u = web().url?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (u == null) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_shortcut_no_page), Toast.LENGTH_SHORT).show()
            return
        }
        val ok = BrowserStore.addShortcut(activity, u, web().title)
        BrowserToast.makeText(
            activity,
            if (ok) activity.getString(R.string.br_shortcut_added) else activity.getString(R.string.br_shortcut_full, BrowserStore.MAX_SC),
            Toast.LENGTH_SHORT,
        ).show()
    }
}
