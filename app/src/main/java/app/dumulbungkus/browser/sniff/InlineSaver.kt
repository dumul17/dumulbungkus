package app.dumulbungkus.browser.sniff

import android.content.Context
import android.net.Uri
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.browser.tools.BrowserTools
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * v0.36.248: jalur simpan berkas `blob:` dan `data:` dari halaman, dipindah dari [BrowserActivity] tanpa mengubah perilaku
 * (isi fungsinya sama persis; yang berubah hanya cara mengakses Activity, lewat [Host]). Keadaan antrean blob
 * (slot, token, antrean) kini milik kelas ini, bukan Activity.
 *
 * Alur: [saveBlob] mengambil isi blob lewat skrip ([InlineFile.blobJs]) lalu [saveDataUrl] menguraikannya, dan
 * [saveBytes] menulis ke folder simpan.
 */
internal class InlineSaver(private val host: Host) {
    interface Host {
        /** Activity pemilik (dipakai untuk Toast di utas utama). */
        val context: Context

        /** Lingkup latar untuk menguraikan dan menulis berkas. */
        val scope: CoroutineScope

        /** Activity masih hidup (belum finishing dan belum destroyed). */
        fun alive(): Boolean

        /** WebView yang sedang tampil. */
        fun current(): WebView

        /** Folder simpan yang izinnya masih berlaku, atau null. */
        fun folder(): Uri?

        /** Buka pemilih folder; [then] dijalankan kalau user memilih. */
        fun pickFolder(then: () -> Unit)

        fun folderName(uri: Uri): String

        fun runOnUi(block: () -> Unit)
    }

    /**
     * v0.36.152 (audit #4): slot `window.__dumulBlob` di halaman cuma satu, jadi hanya satu unduhan blob boleh berjalan; yang datang
     * selagi ada yang berjalan menunggu di antrean ini dan dimulai begitu yang berjalan selesai. Dulu dua unduhan berdekatan saling
     * menimpa slot: isi atau nama bisa tertukar.
     * v0.36.153 (audit #4, #17): tiap unduhan membawa WebView asalnya dan token sendiri ([InlineFile.blobJs]). Unduhan yang waktunya
     * habis lalu selesai belakangan tidak bisa menimpa isi unduhan berikutnya, dan unduhan yang halaman asalnya sudah ditinggalkan
     * (tab pindah) dibatalkan, bukan dibaca dari halaman tab lain.
     */
    private class BlobJob(val web: WebView, val url: String, val name: String)

    private var blobBusy = false
    private var blobSeq = 0
    private val blobQueue = ArrayDeque<BlobJob>()

    /** Ambil isi blob dari halaman [w] ([InlineFile.blobJs]), tunggu sampai siap (diperiksa tiap 250 md, paling lama 20 detik), lalu simpan. */
    fun saveBlob(w: WebView, url: String, name: String) {
        if (blobBusy) {
            blobQueue.addLast(BlobJob(w, url, name))
            BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_busy), Toast.LENGTH_SHORT).show()
            return
        }
        if (w !== host.current()) { // tab sudah pindah: blob ini milik halaman yang tidak lagi tampil
            BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_page_moved_blob), Toast.LENGTH_LONG).show()
            nextBlob()
            return
        }
        blobBusy = true
        val token = "j${++blobSeq}"
        BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_fetching), Toast.LENGTH_SHORT).show()
        w.evaluateJavascript(InlineFile.blobJs(url, token), null)
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var tries = 0
        var finished = false
        // Selesai (berhasil, gagal, atau kehabisan waktu): kosongkan slot dan token, lalu mulai unduhan blob berikutnya kalau ada
        fun clear() {
            if (finished) return
            finished = true
            runCatching { w.evaluateJavascript(InlineFile.CLEAR_JS, null) }
            blobBusy = false
            nextBlob()
        }
        fun poll() {
            if (finished) return
            if (!host.alive()) {
                finished = true
                blobBusy = false
                blobQueue.clear()
                return
            }
            if (w !== host.current()) { // pindah tab selagi menunggu: jangan baca slot WebView yang sudah bukan yang tampil
                clear()
                BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_page_moved), Toast.LENGTH_LONG).show()
                return
            }
            w.evaluateJavascript("(function(){var v=window.__dumulBlob;return typeof v==='string'?v:''})()") { raw ->
                if (finished) return@evaluateJavascript
                val v = BrowserTools.decodeJsString(raw).orEmpty()
                when {
                    v.isEmpty() -> {
                        if (++tries < 80) {
                            h.postDelayed({ poll() }, 250)
                        } else {
                            clear()
                            BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_not_ready), Toast.LENGTH_LONG).show()
                        }
                    }
                    v.startsWith("BIG:") -> {
                        clear()
                        BrowserToast.makeText(
                            host.context,
                            host.context.getString(R.string.br_inline_too_big, InlineFile.BLOB_MAX_BYTES / (1024 * 1024)),
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    v.startsWith("ERR:") -> {
                        clear()
                        BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_fetch_fail, v.removePrefix("ERR:").take(80)), Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        // v0.36.132: nama dari atribut download tautannya (dicatat HOOK_JS) mengalahkan nama tebakan "unduhan.xxx"
                        w.evaluateJavascript("(function(){var n=window.__dumulBlobName;return typeof n==='string'?n:''})()") { rawName ->
                            clear()
                            val mimeOfData = InlineFile.parseDataUrl(v)?.mime
                            val better = InlineFile.nameFromAttr(BrowserTools.decodeJsString(rawName), mimeOfData, host.context.getString(R.string.br_inline_fallback_name))
                            saveDataUrl(v, if (name.startsWith(host.context.getString(R.string.br_inline_fallback_name)) && better != null) better else name)
                        }
                    }
                }
            }
        }
        h.postDelayed({ poll() }, 150)
    }

    /** Mulai unduhan blob berikutnya di antrean (kalau ada); yang halaman asalnya sudah ditinggalkan dibatalkan oleh [saveBlob]. */
    private fun nextBlob() {
        blobQueue.removeFirstOrNull()?.let { saveBlob(it.web, it.url, it.name) }
    }

    /** Uraikan alamat `data:` lalu tulis isinya ke folder simpan lewat [saveBytes]. */
    fun saveDataUrl(url: String, name: String) {
        val d = InlineFile.parseDataUrl(url)
        if (d == null) {
            BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_data_unreadable), Toast.LENGTH_SHORT).show()
            return
        }
        if (InlineFile.dataTooBig(d)) {
            BrowserToast.makeText(host.context, host.context.getString(R.string.br_inline_data_too_big, InlineFile.BLOB_MAX_BYTES / (1024 * 1024)), Toast.LENGTH_LONG).show()
            return
        }
        host.scope.launch {
            val bytes = try {
                if (d.base64) android.util.Base64.decode(d.payload, android.util.Base64.DEFAULT) else InlineFile.percentBytes(d.payload)
            } catch (_: Exception) {
                null
            }
            if (bytes == null) {
                host.runOnUi { BrowserToast.makeText(host.context.applicationContext, host.context.applicationContext.getString(R.string.br_inline_content_unreadable), Toast.LENGTH_SHORT).show() }
            } else {
                saveBytes(name, bytes)
            }
        }
    }

    /** Tulis [bytes] ke folder simpan (ditanya sekali kalau belum ada). Nama yang sudah ada diberi " (2)", " (3)". Dipanggil dari utas mana saja. */
    private fun saveBytes(name: String, bytes: ByteArray) {
        host.runOnUi {
            val folder = host.folder()
            if (folder == null) {
                host.pickFolder { saveBytes(name, bytes) }
                return@runOnUi
            }
            val app = host.context.applicationContext
            host.scope.launch {
                val saved = try {
                    val root = DocumentFile.fromTreeUri(app, folder) ?: throw IOException("folder tidak bisa dibuka")
                    val base = name.substringBeforeLast('.', name)
                    val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                    var n = name
                    var i = 2
                    while (root.findFile(n) != null) n = "$base (${i++})$ext"
                    val doc = root.createFile("application/octet-stream", n) ?: throw IOException("berkas tidak bisa dibuat")
                    val out = app.contentResolver.openOutputStream(doc.uri) ?: throw IOException("berkas tidak bisa ditulis")
                    out.use { it.write(bytes) }
                    val actual = doc.name ?: n
                    SafFinal.announce(app, doc.uri, root.uri, actual) // v0.36.583: simpan browser final diumumkan
                    actual
                } catch (_: Exception) {
                    null
                }
                val where = host.folderName(folder)
                host.runOnUi {
                    BrowserToast.makeText(
                        app,
                        if (saved != null) app.getString(R.string.br_browser_saved_to, saved, where) else app.getString(R.string.br_browser_save_folder_fail),
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }
}
