package app.dumultera

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

/**
 * Layar utama: login TeraBox, paste link, cek daftar file, lalu unduh semuanya sebagai satu .zip.
 * UI dibuat lewat kode, jadi nggak perlu mengubah file layout XML.
 */
class MainActivity : AppCompatActivity() {

    private val scope = MainScope()
    private val extractor = TeraBoxExtractor { CookieStore.load(this) }
    private val downloader = ZipDownloader { CookieStore.load(this) }

    private lateinit var status: TextView
    private lateinit var progress: TextView
    private lateinit var output: TextView
    private lateinit var checkButton: Button
    private lateinit var zipButton: Button

    private var lastInfo: ShareInfo? = null
    private var zipJob: Job? = null

    /** Pemilih lokasi simpan: user menentukan nama dan folder file .zip. */
    private val pickZip = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) startZip(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val pad = (16 * resources.displayMetrics.density).toInt()

        status = TextView(this).apply { textSize = 14f }
        val input = EditText(this).apply {
            hint = "Paste link TeraBox"
            setSingleLine()
        }
        val loginButton = Button(this).apply {
            text = "Login TeraBox"
            setOnClickListener {
                val intent = Intent(this@MainActivity, LoginActivity::class.java)
                    .putExtra("url", input.text.toString().trim())
                startActivity(intent)
            }
        }
        checkButton = Button(this).apply { text = "Cek" }
        zipButton = Button(this).apply {
            text = "Download semua (.zip)"
            isEnabled = false
        }
        progress = TextView(this).apply { textSize = 14f }
        output = TextView(this).apply {
            textSize = 14f
            setTextIsSelectable(true)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            fitsSystemWindows = true
            addView(status)
            addView(loginButton)
            addView(input)
            addView(checkButton)
            addView(zipButton)
            addView(progress)
            addView(ScrollView(this@MainActivity).apply { addView(output) })
        }
        setContentView(root)

        checkButton.setOnClickListener {
            val url = input.text.toString().trim()
            if (url.isEmpty()) {
                output.text = "Isi link dulu."
                return@setOnClickListener
            }
            output.text = "Memproses..."
            progress.text = ""
            checkButton.isEnabled = false
            zipButton.isEnabled = false
            lastInfo = null

            scope.launch {
                output.text = try {
                    val info = extractor.getData(url)
                    lastInfo = info
                    zipButton.isEnabled = true
                    buildString {
                        appendLine("Judul: ${info.title}")
                        appendLine("Jumlah file: ${info.files.size}")
                        appendLine("Total: ${formatSize(info.files.sumOf { it.size })}")
                        appendLine()
                        info.files.forEach { f ->
                            appendLine("${f.path}  (${formatSize(f.size)})")
                        }
                    }
                } catch (e: Exception) {
                    "Gagal: ${e.message}"
                }
                checkButton.isEnabled = true
            }
        }

        zipButton.setOnClickListener {
            if (zipJob?.isActive == true) {
                zipJob?.cancel() // tombol berfungsi sebagai "Batal" saat unduhan berjalan
            } else {
                val info = lastInfo ?: return@setOnClickListener
                pickZip.launch(zipFileName(info))
            }
        }
    }

    private fun startZip(uri: Uri) {
        val info = lastInfo ?: return

        zipButton.text = "Batal"
        checkButton.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        zipJob = scope.launch {
            try {
                val failed = withContext(Dispatchers.IO) {
                    val os = contentResolver.openOutputStream(uri)
                        ?: throw IOException("Tidak bisa menulis ke lokasi yang dipilih")
                    downloader.downloadToZip(info, os) { p ->
                        runOnUiThread { progress.text = progressText(p) }
                    }
                }
                progress.text = if (failed.isEmpty()) {
                    "Selesai ✓ ${info.files.size} file masuk ke zip."
                } else {
                    "Selesai, tapi ${failed.size} file gagal (daftarnya ada di _gagal.txt dalam zip)."
                }
            } catch (e: CancellationException) {
                deleteQuietly(uri)
                progress.text = "Dibatalkan. File zip yang belum selesai dihapus."
            } catch (e: Exception) {
                deleteQuietly(uri)
                progress.text = "Gagal: ${e.message}"
            } finally {
                zipButton.text = "Download semua (.zip)"
                checkButton.isEnabled = true
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private fun deleteQuietly(uri: Uri) {
        try {
            DocumentsContract.deleteDocument(contentResolver, uri)
        } catch (_: Exception) {
        }
    }

    private fun progressText(p: ZipProgress): String {
        val pct = if (p.fileTotal > 0) (p.fileBytes * 100 / p.fileTotal).toInt() else 0
        return "Mengunduh ${p.index}/${p.total}\n${p.name}\n" +
            "$pct%  (${formatSize(p.fileBytes)} / ${formatSize(p.fileTotal)})"
    }

    private fun zipFileName(info: ShareInfo): String {
        val base = info.title.trim('/').substringAfterLast('/')
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n]+"), "_")
            .trim()
            .ifEmpty { "terabox" }
        return "$base.zip"
    }

    override fun onResume() {
        super.onResume()
        status.text = if (CookieStore.load(this).isNotEmpty()) {
            "Login: tersimpan"
        } else {
            "Login: belum"
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1L shl 30 -> "%.2f GB".format(bytes / (1L shl 30).toDouble())
        bytes >= 1L shl 20 -> "%.1f MB".format(bytes / (1L shl 20).toDouble())
        bytes >= 1L shl 10 -> "%.0f KB".format(bytes / (1L shl 10).toDouble())
        else -> "$bytes B"
    }
}
