package app.dumulbungkus.browser.shell

import android.app.Activity
import android.graphics.Color
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import app.dumulbungkus.R
import com.google.android.material.color.MaterialColors

/**
 * v0.36.261 (pecah BrowserActivity): bilah cari di halaman (muncul dari menu): kolom, hitungan, sebelumnya, berikutnya,
 * tutup. Dipindah apa adanya dari [BrowserActivity]; WebView aktif dibaca lewat [web].
 */
internal class FindBar(
    private val activity: Activity,
    ink: Int,
    private val web: () -> WebView,
    closeButton: (() -> Unit) -> View,
) {
    private val input = EditText(activity).apply {
        setSingleLine()
        hint = activity.getString(R.string.br_menu_find_in_page)
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString().orEmpty()
                if (q.isEmpty()) {
                    web().clearMatches()
                    count.text = ""
                } else {
                    web().findAllAsync(q)
                }
            }
        })
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) {
                web().findNext(true)
                true
            } else {
                false
            }
        }
    }

    private val count: TextView = TextView(activity).apply { setTextColor(ink) }

    val view: LinearLayout = LinearLayout(activity).apply {
        val dp = resources.displayMetrics.density
        fun textButton(label: String, desc: String, onClick: () -> Unit) = TextView(activity).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(ink)
            contentDescription = desc
            setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
            setOnClickListener { onClick() }
        }
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((12 * dp).toInt(), 0, 0, 0)
        setBackgroundColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
        elevation = 8 * dp
        visibility = View.GONE
        addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(this@FindBar.count)
        addView(textButton("\u25B2", activity.getString(R.string.br_find_prev)) { web().findNext(false) })
        addView(textButton("\u25BC", activity.getString(R.string.br_find_next)) { web().findNext(true) })
        addView(closeButton { close() })
    }

    val isOpen: Boolean get() = view.visibility == View.VISIBLE

    fun open() {
        view.visibility = View.VISIBLE
        input.requestFocus()
        input.selectAll()
        input.post { keyboard()?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
        val q = input.text.toString()
        if (q.isNotEmpty()) web().findAllAsync(q)
    }

    fun close() {
        if (!isOpen) return
        web().clearMatches()
        count.text = ""
        view.visibility = View.GONE
        input.clearFocus()
        keyboard()?.hideSoftInputFromWindow(input.windowToken, 0)
    }

    fun showCount(active: Int, total: Int) {
        count.text = if (total == 0) "0" else "${active + 1}/$total"
    }

    private fun keyboard(): InputMethodManager? = activity.getSystemService(InputMethodManager::class.java)
}
