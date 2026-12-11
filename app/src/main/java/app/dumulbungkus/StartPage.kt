package app.dumulbungkus

import android.app.Activity
import android.content.ClipboardManager
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

/**
 * Halaman tab kosong / Beranda browser mini ([BrowserActivity]), versi minimalis: logo app, kolom link TeraBox / Drive,
 * tombol Tempel & buka (ikon saja) dan Buka. Pintasan, bookmark, dan riwayat tidak lagi di sini (bookmark dan riwayat ada di menu).
 * Tampil menutupi WebView selagi tab belum punya alamat; [onOpen] memuat link di tab ini dan halaman ini hilang.
 * Link TeraBox / Drive yang dibuka dari sini otomatis memunculkan spanduk "Ambil file" seperti biasa.
 */
class StartPage(
    private val act: Activity,
    private val onOpen: (String) -> Unit,
) {
    private val dp = act.resources.displayMetrics.density
    private val paper = MaterialColors.getColor(act, com.google.android.material.R.attr.colorSurface, Color.WHITE)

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
            },
        )
    }

    /** Dipanggil tiap halaman ini ditampilkan: kembali ke atas. */
    fun refresh() {
        view.scrollTo(0, 0)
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
