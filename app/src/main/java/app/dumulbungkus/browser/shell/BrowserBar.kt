package app.dumulbungkus.browser.shell

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.TabOps
import com.google.android.material.color.MaterialColors
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.LayerDrawable

/**
 * v0.36.289: bar bawah (kolom alamat berbentuk pil, tombol Tab, Menu, slot tombol kiri) dan bilah kemajuan dipindah dari
 * [BrowserActivity.onCreate] apa adanya, urutan pembuatannya sama. Yang dikerjakan di sini hanya membuat tampilan dan memasang
 * pendengarnya; keadaan tetap milik Activity lewat [Host] dan hasilnya diserahkan lewat [Built] (Activity yang memasangnya ke field).
 */
internal class BrowserBar(
    private val act: AppCompatActivity,
    private val host: Host,
    private val tabOps: TabOps,
    private val browserMenu: BrowserMenu,
    private val barHost: BottomBar.Host,
    private val ink: Int,
    /** Pembuat tombol ikon milik Activity (dipakai juga untuk tombol Tutup di spanduk): (ikon, deskripsi, padding, aksi). */
    private val iconButton: (Int, String, Int, () -> Unit) -> ImageButton,
) {
    interface Host {
        fun go(input: String)

        /** Lencana pengintai media ([FoundButton.view]); dibaca lambat, tombolnya baru dibuat sesudah bar. */
        fun foundView(): View

        fun suggestUpdate(text: String)

        fun suggestHide()
    }

    class Built(
        val urlBox: EditText,
        val urlWrap: FrameLayout,
        val tabBtn: TextView,
        val bar: SwipeBar,
        val bottomBar: BottomBar,
        val loadBar: ProgressBar,
    )

    fun build(): Built {
        val dp = act.resources.displayMetrics.density

        val urlBox = EditText(act).apply {
            // v0.36.99: kolom alamat hanya berfokus kalau diketuk ([SwipeBar.focusUrl]). Dulu EditText ini fokus sendiri tiap WebView
            // dibuang/dipasang (pindah tab): Android memberi fokus ke tampilan pertama yang bisa fokus di layar, dan clearFocus()
            // pun mengembalikannya ke sini, jadi kursor dan keyboard nyangkut di kolom alamat
            isFocusableInTouchMode = false
            setSingleLine()
            hint = "Cari atau ketik alamat"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, action, event ->
                if (action == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    host.go(text.toString())
                    act.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                    clearFocus()
                    true
                } else {
                    false
                }
            }
        }
        // v0.36.30: geser ke kiri/kanan di seluruh bar bawah = pindah tab, ditangani [SwipeBar] (bukan lagi fling di kolom alamat)
        // v0.36.11: lencana pengintai media (tombol Temuan) tinggal di dalam kolom alamat, di kanan; teks diberi ruang supaya tidak tertutup
        // v0.36.12: kolom alamat jadi pil bulat tanpa garis bawah, supaya lencana di dalamnya tidak lagi menimpa tepi kolom
        urlBox.background = null
        urlBox.minHeight = 0
        urlBox.textSize = 15f
        urlBox.setPaddingRelative((16 * dp).toInt(), (10 * dp).toInt(), (44 * dp).toInt(), (10 * dp).toInt())
        // v0.36.79: saran alamat dari bookmark, pintasan, riwayat, dan situs populer selagi mengetik
        urlBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                host.suggestUpdate(s?.toString().orEmpty())
            }
        })
        urlBox.setOnFocusChangeListener { _, has ->
            if (!has) {
                host.suggestHide()
                urlBox.isFocusableInTouchMode = false // v0.36.99: fokus lepas = tidak boleh diambil lagi tanpa ketukan
            }
        }
        val pillColor = MaterialColors.getColor(act, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY)
        val urlWrap = FrameLayout(act).apply {
            background = GradientDrawable().apply {
                cornerRadius = 22 * dp
                setColor(pillColor)
            }
            addView(
                urlBox,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL),
            )
        }
        val tabBtn = TextView(act).apply {
            gravity = Gravity.CENTER
            setTextColor(ink)
            textSize = 12f
            contentDescription = "Tab"
            background = GradientDrawable().apply {
                setStroke((2 * dp).toInt(), ink)
                cornerRadius = 4 * dp
            }
            setOnClickListener { tabOps.showTabs() }
        }
        lateinit var bottomBar: BottomBar
        val bar = SwipeBar(act, urlBox, { host.foundView() }, tabOps::canSwipeTab, tabOps::swipeTab, { act.isFinishing }).apply {
            pill = urlWrap
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // v0.36.12: bar pindah ke bawah (ala Brave); warnanya dibedakan dari halaman, dan naik bersama keyboard (adjustResize)
            setBackgroundColor(MaterialColors.getColor(act, com.google.android.material.R.attr.colorSurface, Color.BLACK))
            elevation = 4 * dp
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            // v0.36.99: tombol kiri (bawaan Kembali dan Maju) bisa diganti lewat Menu > Sesuaikan bar bawah; diisi [BottomBar.rebuild]
            val barSlots = LinearLayout(act).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            bottomBar = BottomBar(act, barSlots, barHost)
            addView(barSlots)
            addView(
                urlWrap,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins((4 * dp).toInt(), 0, (4 * dp).toInt(), 0) },
            )
            addView(
                tabBtn,
                LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply { setMargins((6 * dp).toInt(), 0, (6 * dp).toInt(), 0) },
            )
            val menuBtn = iconButton(R.drawable.ic_menu, "Menu", 10) {}
            menuBtn.setOnClickListener { browserMenu.show() }
            menuBtn.setOnLongClickListener { // v0.36.99: pintasan ke Sesuaikan bar bawah
                browserMenu.customizeBar()
                true
            }
            addView(menuBtn)
        }

        val loadBar = ProgressBar(act, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            // v0.36.467: bilah muat bergradien hijau, kuning, jingga
            val warna = intArrayOf(
                MaterialColors.getColor(act, com.google.android.material.R.attr.colorPrimary, 0),
                MaterialColors.getColor(act, com.google.android.material.R.attr.colorSecondary, 0),
                MaterialColors.getColor(act, com.google.android.material.R.attr.colorTertiary, 0),
            )
            val isi = ClipDrawable(GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, warna), Gravity.START, ClipDrawable.HORIZONTAL)
            progressDrawable = LayerDrawable(arrayOf(isi)).apply { setId(0, android.R.id.progress) }
        }
        return Built(urlBox, urlWrap, tabBtn, bar, bottomBar, loadBar)
    }
}
