package app.dumulbungkus.browser.shell

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import com.google.android.material.color.MaterialColors

/**
 * v0.36.79: daftar saran alamat di atas bar bawah, tampil selagi mengetik di kolom alamat [urlBox].
 * v0.36.262 (pecah BrowserActivity): dipindah apa adanya dari [BrowserActivity].
 */
internal class SuggestPanel(
    private val activity: Activity,
    private val urlBox: EditText,
    private val pageUrl: () -> String,
    private val availableHeight: () -> Int,
    private val onGo: (String) -> Unit,
) {
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    val view: ScrollView = ScrollView(activity).apply {
        val dp = resources.displayMetrics.density
        visibility = View.GONE
        isVerticalScrollBarEnabled = false
        elevation = 8 * dp
        background = GradientDrawable().apply {
            val r = 16 * dp
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            setColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurface, Color.BLACK))
        }
        addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    fun hide() {
        view.visibility = View.GONE
    }

    /**
     * Tampilkan saran untuk [raw] yang sedang diketik. Hanya selagi kolom alamat berfokus dan isinya berbeda dari alamat halaman
     * (jadi tidak muncul saat kolom baru diketuk, atau saat aplikasi mengisi alamat sendiri). Susunan dari atas: saran terburuk
     * ... saran terbaik, lalu baris Cari/Buka tepat di atas bar, seperti Brave dengan bar di bawah.
     */
    fun update(raw: String) {
        val q = raw.trim()
        if (!urlBox.hasFocus() || q.isEmpty() || q == pageUrl().trim()) {
            hide()
            return
        }
        val cands = ArrayList<UrlSuggest.Cand>()
        for (e in BrowserStore.bookmarks(activity)) cands.add(UrlSuggest.Cand(e.url, e.title, 'b'))
        for (e in BrowserStore.shortcuts(activity)) cands.add(UrlSuggest.Cand(e.url, e.title, 's'))
        for (e in BrowserStore.history(activity)) cands.add(UrlSuggest.Cand(e.url, e.title, 'h'))
        for (d in UrlSuggest.POPULAR) cands.add(UrlSuggest.Cand("https://$d", "", 'p'))
        val items = UrlSuggest.suggest(q, cands, 6)
        list.removeAllViews()
        val dp = activity.resources.displayMetrics.density
        val rowH = (56 * dp).toInt()
        for (it0 in items.asReversed()) {
            val host = UrlSuggest.hostOf(it0.url)
            val shownUrl = UrlSuggest.norm(it0.url)
            list.addView(
                row(
                    it0.title.trim().ifEmpty { host },
                    (if (it0.kind == 'b') "\u2605 " else "") + shownUrl.take(90),
                    { pick(it0.url) },
                    {
                        urlBox.setText(it0.url)
                        urlBox.setSelection(urlBox.text.length)
                    },
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH),
            )
        }
        val goLabel = if (UrlSuggest.looksLikeUrl(q)) activity.getString(R.string.br_suggest_open, q) else activity.getString(R.string.br_suggest_search, q)
        val engine = if (UrlSuggest.looksLikeUrl(q)) "" else BrowserStore.searchEngine(activity).name
        list.addView(row(goLabel, engine, { pick(q) }, null), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH))
        val lp = view.layoutParams as FrameLayout.LayoutParams
        val avail = (availableHeight() * 0.96f).toInt()
        val want = list.childCount * rowH
        lp.height = if (avail > 0) minOf(want, avail) else want
        view.layoutParams = lp
        view.visibility = View.VISIBLE
        view.post { view.fullScroll(View.FOCUS_DOWN) }
    }

    private fun pick(input: String) {
        hide()
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(urlBox.windowToken, 0)
        urlBox.clearFocus()
        onGo(input)
    }

    private fun row(heading: String, sub: String, onPick: () -> Unit, onFill: (() -> Unit)?): View =
        SuggestRow.build(activity, heading, sub, onPick, onFill)
}
