package app.dumultera

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Layar TES sementara: login TeraBox, paste link, tampilkan daftar file hasil parse.
 * UI dibuat lewat kode, jadi nggak perlu mengubah file layout XML.
 */
class MainActivity : AppCompatActivity() {

    private val scope = MainScope()
    private val extractor = TeraBoxExtractor { CookieStore.load(this) }
    private lateinit var status: TextView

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
        val button = Button(this).apply { text = "Cek" }
        val output = TextView(this).apply {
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
            addView(button)
            addView(ScrollView(this@MainActivity).apply { addView(output) })
        }
        setContentView(root)

        button.setOnClickListener {
            val url = input.text.toString().trim()
            if (url.isEmpty()) {
                output.text = "Isi link dulu."
                return@setOnClickListener
            }
            output.text = "Memproses..."
            button.isEnabled = false

            scope.launch {
                output.text = try {
                    val info = extractor.getData(url)
                    buildString {
                        appendLine("Judul: ${info.title}")
                        appendLine("Jumlah file: ${info.files.size}")
                        appendLine()
                        info.files.forEach { f ->
                            appendLine("${f.path}  (${formatSize(f.size)})")
                        }
                    }
                } catch (e: Exception) {
                    "Gagal: ${e.message}"
                }
                button.isEnabled = true
            }
        }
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
