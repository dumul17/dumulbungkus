package app.dumulbungkus.browser.shell

import android.app.Activity
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.graphics.ColorUtils
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.core.LinkFinder
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Halaman tab kosong / Beranda browser mini ([BrowserActivity]), v0.36.40: logo app jadi watermark pudar di belakang,
 * pintasan (daftar di [BrowserStore.shortcuts], ditambah dari menu "Tambah pintasan", tahan = hapus) menempel di bawah
 * supaya terjangkau jempol, dan satu chip "Buka" muncul di atasnya hanya kalau papan klip berisi link.
 * Tidak ada kolom tempel lagi: bilah alamat browser satu-satunya pintu masuk. Bookmark dan riwayat ada di menu.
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

    /** Link papan klip yang sudah dibuka lewat chip; tidak ditawarkan lagi sampai papan klip berganti. */
    private var usedClip: String? = null

    private fun px(v: Int) = (v * dp).toInt()

    /** Watermark di belakang: logo app, atau hantu kalau tab ini tab penyamaran. */
    private val mark = ImageView(act).apply {
        setImageResource(R.drawable.ic_launcher_foreground)
        scaleType = ImageView.ScaleType.FIT_CENTER
        alpha = 0.10f
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private var incog = false

    private val clipChip = MaterialButton(act).apply {
        setIconResource(R.drawable.ic_paste)
        iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
        isAllCaps = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.MIDDLE
        visibility = View.GONE
    }

    val view: FrameLayout = FrameLayout(act).apply {
        setBackgroundColor(paper)
        visibility = View.GONE
        // watermark: logo besar dan pudar di belakang pintasan, tidak menangkap sentuhan
        addView(mark, FrameLayout.LayoutParams(px(260), px(260)).apply { gravity = Gravity.CENTER })
        addView(
            ScrollView(act).apply {
                isFillViewport = true
                addView(
                    LinearLayout(act).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.BOTTOM
                        setPadding(px(16), px(16), px(16), px(12))
                        addView(
                            clipChip,
                            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, px(44)).apply {
                                gravity = Gravity.CENTER_HORIZONTAL
                                bottomMargin = px(12)
                            },
                        )
                        addView(shortcutArea, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                    },
                    ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            },
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    /** Dipanggil tiap halaman ini ditampilkan (dan setelah pintasan dihapus): pintasan disusun ulang, chip papan klip dicek. */
    fun refresh(incognito: Boolean = incog) {
        incog = incognito
        if (incognito) {
            mark.setImageResource(R.drawable.ic_incognito)
            mark.imageTintList = ColorStateList.valueOf(ink)
            mark.alpha = 0.16f
        } else {
            mark.setImageResource(R.drawable.ic_launcher_foreground)
            mark.imageTintList = null
            mark.alpha = 0.10f
        }
        fillShortcuts()
        updateClipChip()
    }

    /** Chip hanya muncul kalau papan klip berisi teks dengan link TeraBox / Drive (atau link lain) yang belum dipakai. */
    private fun updateClipChip() {
        clipChip.visibility = View.GONE
        val cm = act.getSystemService(ClipboardManager::class.java) ?: return
        val clip = cm.primaryClip?.takeIf { it.itemCount > 0 } ?: return
        if (cm.primaryClipDescription?.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN) != true) return
        val text = clip.getItemAt(0).coerceToText(act)?.toString().orEmpty()
        val link = LinkFinder.findAny(text) ?: return
        if (link == usedClip) return
        val shown = link.removePrefix("https://").removePrefix("http://").removePrefix("www.")
        clipChip.text = act.getString(R.string.br_start_clip_open, if (shown.length > 30) shown.take(30) + "…" else shown)
        clipChip.setOnClickListener {
            usedClip = link
            clipChip.visibility = View.GONE
            onOpen(link)
        }
        clipChip.visibility = View.VISIBLE
    }

    private fun hostOf(url: String): String = Uri.parse(url).host.orEmpty().removePrefix("www.")

    /** Kisi [COLS] kolom; kosong = tidak ada apa-apa (tanpa judul atau petunjuk, supaya halaman tetap minimalis). Nama satu baris, dipotong di tengah. */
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
            ellipsize = TextUtils.TruncateAt.MIDDLE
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
                    .setMessage(act.getString(R.string.br_start_delete_shortcut, name))
                    .setPositiveButton(act.getString(R.string.br_browser_delete)) { _, _ ->
                        BrowserStore.removeShortcut(act, e.url)
                        refresh()
                    }
                    .setNegativeButton(act.getString(R.string.br_browser_cancel), null)
                    .show()
                true
            }
        }
    }

    private companion object {
        const val COLS = 4
    }
}
