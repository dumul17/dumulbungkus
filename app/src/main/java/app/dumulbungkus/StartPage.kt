package app.dumulbungkus

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.15: halaman tab baru browser mini ([BrowserActivity]): kotak tempel link, pintasan, dan bookmark terbaru.
 * Tampil menutupi WebView selagi tab belum punya alamat; mengetuk apa pun memanggil [onOpen] (browser memuatnya di tab ini
 * dan halaman ini hilang). Link TeraBox / Drive yang dibuka dari sini otomatis memunculkan spanduk "Ambil file" seperti biasa.
 *
 * Pintasan: daftar di [BrowserStore.shortcuts] (awalnya beberapa situs bawaan, bisa ditambah dari menu ⋮, tahan = hapus).
 */
class StartPage(
    private val act: Activity,
    private val onOpen: (String) -> Unit,
    private val onAllBookmarks: () -> Unit,
    private val onHistory: () -> Unit,
) {
    private val dp = act.resources.displayMetrics.density
    private val ink = MaterialColors.getColor(act, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
    private val paper = MaterialColors.getColor(act, com.google.android.material.R.attr.colorSurface, Color.WHITE)
    private val faint = ColorUtils.setAlphaComponent(ink, 28)
    private val soft = ColorUtils.setAlphaComponent(ink, 150)

    private fun px(v: Int) = (v * dp).toInt()

    private val box = EditText(act).apply {
        setSingleLine()
        hint = "Tempel link TeraBox, Drive, atau video"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        imeOptions = EditorInfo.IME_ACTION_GO
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_GO) {
                openFromBox()
                true
            } else {
                false
            }
        }
    }
    private val shortcutArea = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }
    private val bookmarkArea = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    val view: ScrollView = ScrollView(act).apply {
        setBackgroundColor(paper)
        isFillViewport = true
        visibility = View.GONE
        addView(
            LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(px(16), px(16), px(16), px(24))
                addView(label("Tempel link"))
                addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(
                    LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            MaterialButton(act).apply {
                                text = "Tempel & buka"
                                setOnClickListener { pasteAndOpen() }
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(8) },
                        )
                        addView(
                            MaterialButton(act).apply {
                                text = "Buka"
                                setOnClickListener { openFromBox() }
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                    },
                )
                addView(label("Pintasan").apply { setPadding(0, px(20), 0, px(4)) })
                addView(shortcutArea)
                addView(label("Bookmark").apply { setPadding(0, px(20), 0, px(4)) })
                addView(bookmarkArea)
                addView(
                    LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                                text = "Semua bookmark"
                                setOnClickListener { onAllBookmarks() }
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(8) },
                        )
                        addView(
                            MaterialButton(act, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                                text = "Riwayat"
                                setOnClickListener { onHistory() }
                            },
                            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                        )
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12) },
                )
            },
        )
    }

    /** Susun ulang pintasan dan bookmark (dipanggil tiap halaman ini ditampilkan dan setelah ada yang dihapus). */
    fun refresh() {
        view.scrollTo(0, 0)
        fillShortcuts()
        fillBookmarks()
    }

    private fun label(text: String) = TextView(act).apply {
        this.text = text
        textSize = 13f
        setTextColor(soft)
        setTypeface(typeface, Typeface.BOLD)
    }

    private fun hostOf(url: String): String = Uri.parse(url).host.orEmpty().removePrefix("www.")

    private fun hideKeyboard() {
        act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(box.windowToken, 0)
        box.clearFocus()
    }

    /** Isi kotak (link di dalam teks bebas diambil, selain itu teksnya dipakai apa adanya: alamat tanpa skema atau kata pencarian). */
    private fun openFromBox() {
        val t = box.text.toString().trim()
        if (t.isEmpty()) return
        hideKeyboard()
        box.text.clear()
        onOpen(LinkFinder.findAny(t) ?: t)
    }

    /** Baca papan klip: ada link -> langsung buka; tidak ada -> teksnya ditaruh di kotak supaya bisa diperiksa dulu. */
    private fun pasteAndOpen() {
        val cm = act.getSystemService(ClipboardManager::class.java)
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(act)?.toString()
        if (text.isNullOrBlank()) {
            Toast.makeText(act, "Papan klip kosong", Toast.LENGTH_SHORT).show()
            return
        }
        val link = LinkFinder.findAny(text)
        if (link != null) {
            hideKeyboard()
            onOpen(link)
        } else {
            box.setText(text.trim())
            box.setSelection(box.text.length)
            Toast.makeText(act, "Tidak ada link di papan klip; teksnya ditaruh di kotak", Toast.LENGTH_SHORT).show()
        }
    }

    private fun fillShortcuts() {
        shortcutArea.removeAllViews()
        val list = BrowserStore.shortcuts(act)
        if (list.isEmpty()) {
            shortcutArea.addView(hint("Belum ada pintasan. Buka situsnya, lalu menu ⋮ > Tambah pintasan."))
            return
        }
        for (rowItems in list.chunked(COLS)) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (e in rowItems) row.addView(tile(e), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            repeat(COLS - rowItems.size) { row.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f)) } // kolom kosong supaya lebar kotak sama
            shortcutArea.addView(row)
        }
        shortcutArea.addView(hint("Tahan pintasan = hapus"))
    }

    private fun tile(e: BrowserStore.Entry): View {
        val name = e.title.ifEmpty { hostOf(e.url).ifEmpty { e.url } }
        val circle = TextView(act).apply {
            gravity = Gravity.CENTER
            text = name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            textSize = 20f
            setTextColor(ink)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(faint)
            }
        }
        val caption = TextView(act).apply {
            text = name
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(ink)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(px(4), px(8), px(4), px(8))
            addView(circle, LinearLayout.LayoutParams(px(52), px(52)))
            addView(
                caption,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(6) },
            )
            setOnClickListener { onOpen(e.url) }
            setOnLongClickListener {
                MaterialAlertDialogBuilder(act)
                    .setMessage("Hapus pintasan \"$name\"?")
                    .setPositiveButton("Hapus") { _, _ ->
                        BrowserStore.removeShortcut(act, e.url)
                        refresh()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
                true
            }
        }
    }

    private fun fillBookmarks() {
        bookmarkArea.removeAllViews()
        val list = BrowserStore.bookmarks(act)
        if (list.isEmpty()) {
            bookmarkArea.addView(hint("Belum ada bookmark. Buka halamannya, lalu menu ⋮ > Tambah bookmark."))
            return
        }
        for (e in list.take(MAX_SHOWN)) bookmarkArea.addView(bookmarkRow(e))
        if (list.size > MAX_SHOWN) bookmarkArea.addView(hint("${list.size - MAX_SHOWN} bookmark lain ada di Semua bookmark"))
    }

    private fun bookmarkRow(e: BrowserStore.Entry): View {
        val head = e.title.ifEmpty { hostOf(e.url).ifEmpty { e.url } }
        return LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(4), px(10), px(4), px(10))
            addView(
                TextView(act).apply {
                    text = head
                    textSize = 15f
                    setTextColor(ink)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            addView(
                TextView(act).apply {
                    text = e.url.substringAfter("://").take(80)
                    textSize = 12f
                    setTextColor(soft)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            setOnClickListener { onOpen(e.url) }
            setOnLongClickListener {
                MaterialAlertDialogBuilder(act)
                    .setMessage("Hapus bookmark \"$head\"?")
                    .setPositiveButton("Hapus") { _, _ ->
                        BrowserStore.removeBookmark(act, e.url)
                        refresh()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
                true
            }
        }
    }

    private fun hint(text: String) = TextView(act).apply {
        this.text = text
        textSize = 12f
        setTextColor(soft)
        setPadding(px(4), px(8), px(4), 0)
    }

    private companion object {
        const val COLS = 4
        const val MAX_SHOWN = 8
    }
}
