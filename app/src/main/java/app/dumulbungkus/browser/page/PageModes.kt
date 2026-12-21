package app.dumulbungkus.browser.page

import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.shell.BrowserDialogs
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.279: tiga pengaturan halaman dari menu: Mode malam/siang, Hapus data, dan Terjemahkan. Dipindah apa adanya dari
 * [BrowserActivity] (pecah BrowserActivity); WebView, status tab, penerjemah, dan pemasangan mode malam ke WebView
 * ([applyNight]) tetap milik Activity, dibaca lewat lambda.
 */
internal class PageModes(
    private val activity: AppCompatActivity,
    private val web: () -> WebView,
    private val incognito: () -> Boolean,
    private val onStart: () -> Boolean,
    private val translator: PageTranslate,
    private val applyNight: (WebView, Boolean) -> Unit,
) {
    fun toggleTranslate() {
        if (onStart() || web().url.isNullOrEmpty()) {
            BrowserToast.makeText(activity, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        if (!translator.active) {
            translator.start()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Halaman diterjemahkan")
            .setItems(arrayOf("Tampilkan asli", "Terjemahkan konten baru")) { _, which ->
                if (which == 0) translator.restore() else translator.start()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    fun toggleNight() {
        val on = !BrowserStore.nightMode(activity)
        BrowserStore.setNightMode(activity, on)
        applyNight(web(), on)
        web().evaluateJavascript(NightMode.js(on), null) // halaman yang sudah terbuka berubah sekarang juga
        BrowserToast.makeText(activity, if (on) "Mode malam nyala" else "Mode siang", Toast.LENGTH_SHORT).show()
    }

    fun showClearData() = BrowserDialogs.clearData(activity) { clearData(it) }

    /** [c] searah dengan daftar di [BrowserDialogs.clearData]. Cache, penyimpanan web, dan cookie mengikuti profil tab aktif (penyamaran punya profil sendiri). */
    @Suppress("DEPRECATION")
    private fun clearData(c: BooleanArray) {
        val inc = incognito()
        if (c[0]) web().clearCache(true)
        if (c[1]) web().clearFormData()
        if (c[2]) BrowserStore.clear(activity)
        if (c[3]) BrowserStore.closed.clear()
        if (c[4]) Incognito.webStorage(inc).deleteAllData()
        if (c[5]) {
            val cm = Incognito.cookies(inc)
            cm.removeAllCookies(null)
            cm.flush()
        }
        BrowserToast.makeText(activity, "Data dihapus", Toast.LENGTH_SHORT).show()
    }
}
