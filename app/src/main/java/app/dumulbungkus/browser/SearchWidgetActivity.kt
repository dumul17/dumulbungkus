package app.dumulbungkus.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserGlass
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.storage.TemaStore

/**
 * v0.36.96: kotak ketik kecil yang dibuka ketukan widget [SearchWidget]. Layar transparan dengan satu kolom di atas, keyboard langsung
 * terbuka. Enter: teks diubah jadi alamat seperti kolom alamat browser ([resolve]) lalu dikirim ke [BrowserActivity] lewat
 * [BrowserActivity.EXTRA_URL]; ketuk di luar kolom menutupnya.
 */
class SearchWidgetActivity : Activity() {
    private lateinit var box: EditText
    private var focused = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TemaStore.muat(this) // v0.36.476: layar pertama proses; kapsul kaca membaca palet aktif
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        box = EditText(this).apply {
            hint = getString(R.string.widget_search_hint)
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            setSingleLine(true)
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = null
            setPadding(px(20), px(14), px(20), px(14))
            setOnEditorActionListener { _, action, event ->
                if (action == EditorInfo.IME_ACTION_SEARCH ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    submit()
                    true
                } else {
                    false
                }
            }
        }
        val card = FrameLayout(this).apply {
            isClickable = true // ketukan di kartu tidak ikut menutup layar
            elevation = 8 * dp
            background = BrowserGlass.pill(dp, 28f) // v0.36.473: kaca hijau yang sama dengan bar browser
            addView(box, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(0x66000000)
            setPadding(px(16), px(56), px(16), 0)
            setOnClickListener { close() }
            addView(card, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP))
        }
        setContentView(root)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || focused) return
        focused = true
        box.requestFocus()
        getSystemService(InputMethodManager::class.java)?.showSoftInput(box, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun submit() {
        val t = box.text.toString().trim()
        if (t.isEmpty()) return
        startActivity(
            Intent(this, BrowserActivity::class.java)
                .putExtra(BrowserActivity.EXTRA_URL, resolve(this, t))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), // browser yang masih hidup dipakai ulang ([BrowserActivity.onNewIntent])
        )
        close()
    }

    private fun close() {
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    companion object {
        /** Sama dengan `go()` di [BrowserActivity]: sudah berskema dipakai apa adanya, mirip domain ditambah https://, selain itu dicari. */
        fun resolve(ctx: Context, input: String): String {
            val t = input.trim()
            return when {
                t.startsWith("http://", true) || t.startsWith("https://", true) -> t
                !t.contains(' ') && t.contains('.') -> "https://$t"
                else -> BrowserStore.searchUrl(ctx, t)
            }
        }
    }
}
