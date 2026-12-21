package app.dumulbungkus.browser.sniff

import android.app.Activity
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import app.dumulbungkus.browser.tools.BrowserTools
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.SaveName
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * v0.36.263 (pecah BrowserActivity): Simpan halaman, dipindah apa adanya dari [BrowserActivity]. Halaman aktif disimpan jadi
 * satu berkas `.mhtml` (arsip web: teks, gaya, dan gambar jadi satu) di folder simpan (ditanya sekali kalau belum ada, sama
 * seperti unduhan). Bisa dibuka lagi tanpa internet di Chrome dan browser lain.
 */
internal class PageSaver(
    private val activity: Activity,
    private val web: () -> WebView,
    private val onStart: () -> Boolean,
    private val bg: CoroutineScope,
    private val pickFolder: (() -> Unit) -> Unit,
    private val download: (String) -> Unit,
) {
    fun save(skipRaw: Boolean = false) {
        val url = web().url.orEmpty()
        if (onStart() || !url.startsWith("http", ignoreCase = true)) {
            toast(activity.getString(R.string.br_browser_no_page))
            return
        }
        val folder = SaveFolder.current(activity)
        if (folder == null) {
            pickFolder { save() }
            return
        }
        // v0.36.131: halaman yang isinya berkas teks (.md, .json, .txt, ...) diunduh apa adanya lewat antrean, bukan dibungkus .mhtml
        if (!skipRaw) {
            // v0.36.153 (audit #17): jawaban cek jenis isi datang belakangan; kalau tab sudah pindah, jangan menyimpan halaman yang baru
            val w0 = web()
            w0.evaluateJavascript("document.contentType") { raw ->
                if (web() !== w0 || w0.url != url) {
                    toast(activity.getString(R.string.br_pagesave_moved))
                } else if (InlineFile.isRawText(BrowserTools.decodeJsString(raw))) {
                    toast(activity.getString(R.string.br_pagesave_raw_text))
                    download(url)
                } else {
                    save(skipRaw = true)
                }
            }
            return
        }
        // nama dari judul halaman (tanpa karakter terlarang di nama file); kosong = alamat situsnya
        val base = SaveName.of(web().title, PageHost.of(url), activity.getString(R.string.br_pagesave_fallback_name))
        val app = activity.applicationContext
        val tmp = File(activity.cacheDir, "page-${System.nanoTime()}.mhtml")
        BrowserToast.makeText(app, app.getString(R.string.br_pagesave_saving), Toast.LENGTH_SHORT).show()
        web().saveWebArchive(tmp.absolutePath, false) { saved -> // utas utama; saved = null kalau gagal
            if (saved == null) {
                tmp.delete()
                BrowserToast.makeText(app, app.getString(R.string.br_pagesave_fail), Toast.LENGTH_SHORT).show()
                return@saveWebArchive
            }
            bg.launch {
                val name = SaveFolder.writeArchive(app, folder, tmp, base)
                val where = SaveFolder.name(app, folder)
                activity.runOnUiThread {
                    BrowserToast.makeText(
                        app,
                        if (name != null) app.getString(R.string.br_browser_saved_to, name, where) else app.getString(R.string.br_browser_save_folder_fail),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun toast(msg: String) = BrowserToast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
}
