package app.dumulbungkus

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Color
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.graphics.ColorUtils
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Halaman tab kosong / Beranda browser mini ([BrowserActivity]), versi minimalis: logo app, kolom link TeraBox / Drive,
 * tombol Tempel & buka (ikon saja) dan Buka, lalu pintasan (v0.36.38, tanpa judul; daftar di [BrowserStore.shortcuts], ditambah dari
 * menu "Tambah pintasan", tahan = hapus). Bookmark dan riwayat tidak di sini (ada di menu).
 * Tampil menutupi WebView selagi tab belum punya alamat; [onOpen] memuat link di tab ini dan halaman ini hilang.
 * Link TeraBox / Drive yang dibuka dari sini otomatis memunculkan spanduk "Ambil file" seperti biasa.
 */
class StartPage(
    private val act: Activity,
    private val onOpen: (String) -> Unit,
) {
    private val dp = act.resources.displayMetrics.density
    private val paper = MaterialColors.getColor(act, com.google.android.material.R.attr.colorSurface, Color.WHITE)
    private val ink = MaterialColors.getColor(act, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
    private val faint = ColorUtils.setAlphaComponent(ink, 28)
    private val shortcutArea = LinearLayout(act).apply { orientation = LinearLayout.VERTICAL }

    private fun px(v: Int) = (v * dp).toInt()

    private val box = EditText(act).apply {
        setSingleLine()
        hint = "Tempel link TeraBox atau Google Drive"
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

    val view: ScrollView = ScrollView(act).apply {
        setBackgroundColor(paper)
        isFillViewport = true
        visibility = View.GONE
        addView(
            LinearLayout(act).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.CENTER_VERTICAL
                setPadding(px(24), px(16), px(24), px(72)) // bawah lebih tebal: isi sedikit di atas tengah
                addView(
                    ImageView(act).apply {
                        setImageResource(R.drawable.ic_launcher_foreground)
                        scaleType = ImageView.ScaleType.FIT_CENTER
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    },
                    // kanvas ikon 108 dp punya ruang kosong di sekeliling gambar; margin negatif merapatkannya
                    LinearLayout.LayoutParams(px(140), px(140)).apply {
                        topMargin = px(-16)
                        bottomMargin = px(-8)
                    },
                )
                addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                addView(
                    LinearLayout(act).apply {
                        orientation = LinearLayout.HORIZONTAL
                        addView(
                            MaterialButton(act).apply {
                                setIconResource(R.drawable.ic_paste)
                                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                                iconPadding = 0
                                contentDescription = "Tempel & buka"
                                setOnClickListener { pasteAndOpen() }
                            },
                            LinearLayout.LayoutParams(px(72), px(52)).apply { marginEnd = px(8) },
                        )
                        addView(
                            MaterialButton(act).apply {
                                text = "Buka"
                                setOnClickListener { openFromBox() }
                            },
                            LinearLayout.LayoutParams(0, px(52), 1f),
                        )
                    },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12) },
                )
                addView(
                    shortcutArea,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(20) },
                )
            },
        )
    }

    /** Dipanggil tiap halaman ini ditampilkan (dan setelah pintasan dihapus): kembali ke atas, pintasan disusun ulang. */
    fun refresh() {
        view.scrollTo(0, 0)
        fillShortcuts()
    }

    private fun hostOf(url: String): String = Uri.parse(url).host.orEmpty().removePrefix("www.")

    /** Kisi [COLS] kolom; kosong = tidak ada apa-apa (tanpa judul atau petunjuk, supaya halaman tetap minimalis). */
    private fun fillShortcuts() {
        shortcutArea.removeAllViews()
        for (rowItems in BrowserStore.shortcuts(act).chunked(COLS)) {
            val row = LinearLayout(act).apply { orientation = LinearLayout.HORIZONTAL }
            for (e in rowItems) row.addView(tile(e), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            repeat(COLS - rowItems.size) { row.addView(View(act), LinearLayout.LayoutParams(0, 1, 1f)) } // kolom kosong supaya lebar kotak sama
            shortcutArea.addView(row)
        }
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

    private companion object {
        const val COLS = 4
    }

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
}
