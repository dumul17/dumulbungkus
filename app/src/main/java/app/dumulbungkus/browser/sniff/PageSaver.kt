package app.dumulbungkus.browser.sniff

import android.app.Activity
import android.webkit.WebView
import android.widget.Toast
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
            toast("Belum ada halaman")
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
                    toast("Halaman sudah pindah, simpan dibatalkan")
                } else if (InlineFile.isRawText(BrowserTools.decodeJsString(raw))) {
                    toast("Ini berkas teks: diunduh apa adanya")
                    download(url)
                } else {
                    save(skipRaw = true)
                }
            }
            return
        }
        // nama dari judul halaman (tanpa karakter terlarang di nama file); kosong = alamat situsnya
        val base = SaveName.of(web().title, PageHost.of(url))
        val app = activity.applicationContext
        val tmp = File(activity.cacheDir, "page-${System.nanoTime()}.mhtml")
        BrowserToast.makeText(app, "Menyimpan halaman\u2026", Toast.LENGTH_SHORT).show()
        web().saveWebArchive(tmp.absolutePath, false) { saved -> // utas utama; saved = null kalau gagal
            if (saved == null) {
                tmp.delete()
                BrowserToast.makeText(app, "Gagal menyimpan halaman", Toast.LENGTH_SHORT).show()
                return@saveWebArchive
            }
            bg.launch {
                val name = SaveFolder.writeArchive(app, folder, tmp, base)
                val where = SaveFolder.name(app, folder)
                activity.runOnUiThread {
                    BrowserToast.makeText(
                        app,
                        if (name != null) "Tersimpan: $name ($where)" else "Gagal menyimpan ke folder simpan",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun toast(msg: String) = BrowserToast.makeText(activity, msg, Toast.LENGTH_SHORT).show()
}
