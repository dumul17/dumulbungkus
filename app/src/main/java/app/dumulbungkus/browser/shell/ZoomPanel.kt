package app.dumulbungkus.browser.shell

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import app.dumulbungkus.R
import com.google.android.material.color.MaterialColors

/**
 * v0.36.39: panel Zoom halaman ala Brave, melayang di atas bar bawah: kapsul "100 % | Reset" dan di bawahnya − geseran +.
 * Langkahnya [STEPS] (persen ukuran teks halaman). Panel menutup sendiri [HIDE_MS] setelah sentuhan terakhir, atau lewat [dismiss].
 * Nilai disimpan per situs oleh pemanggil ([get] / [set]); panel hanya menampilkan dan mengubah.
 */
class ZoomPanel(
    private val act: Activity,
    private val host: FrameLayout,
    private val get: () -> Int,
    private val set: (Int) -> Unit,
) {
    private val dp = act.resources.displayMetrics.density
    private val handler = Handler(Looper.getMainLooper())
    private val hide = Runnable { dismiss() }
    private var panel: View? = null
    private var label: TextView? = null
    private var seek: SeekBar? = null
    private var updating = false

    private fun px(v: Int) = (v * dp).toInt()

    private fun color(attr: Int, fallback: Int) = MaterialColors.getColor(act, attr, fallback)

    fun show() {
        if (panel != null) {
            sync()
            touch()
            return
        }
        val bg = color(com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY)
        val ink = color(com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val accent = color(com.google.android.material.R.attr.colorPrimary, Color.CYAN)

        fun capsule() = GradientDrawable().apply {
            cornerRadius = 40 * dp
            setColor(bg)
        }

        fun txt(s: String, size: Float, bold: Boolean = false) = TextView(act).apply {
            text = s
            textSize = size
            setTextColor(ink)
            gravity = Gravity.CENTER
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

        label = txt("100 %", 16f).apply { setPadding(px(24), px(14), px(24), px(14)) }
        val reset = txt(act.getString(R.string.br_zoom_reset), 16f, bold = true).apply {
            setTextColor(accent)
            setPadding(px(28), px(14), px(28), px(14))
            setOnClickListener {
                set(100)
                sync()
                touch()
            }
        }
        val top = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = capsule()
            addView(label)
            addView(View(act).apply { setBackgroundColor(Color.argb(60, 128, 128, 128)) }, LinearLayout.LayoutParams(px(1), px(28)))
            addView(reset)
        }

        fun stepBtn(sym: String, dir: Int) = txt(sym, 26f).apply {
            contentDescription = if (dir < 0) act.getString(R.string.br_zoom_out) else act.getString(R.string.br_zoom_in)
            setPadding(px(16), px(6), px(16), px(8))
            setOnClickListener { stepBy(dir) }
        }

        seek = SeekBar(act).apply {
            max = STEPS.size - 1
            progressTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(accent)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (updating || !fromUser) return
                    set(STEPS[progress])
                    label?.text = "${STEPS[progress]} %"
                    touch()
                }

                override fun onStartTrackingTouch(s: SeekBar?) = handler.removeCallbacks(hide)
                override fun onStopTrackingTouch(s: SeekBar?) = touch()
            })
        }
        val bottom = LinearLayout(act).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = capsule()
            setPadding(px(6), px(4), px(6), px(4))
            addView(stepBtn("−", -1))
            addView(seek, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(stepBtn("+", 1))
        }

        val col = LinearLayout(act).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            elevation = 12 * dp
            addView(top)
            addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(10) })
        }
        panel = col
        host.addView(
            col,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply {
                setMargins(px(16), 0, px(16), px(20))
            },
        )
        sync()
        touch()
    }

    fun dismiss() {
        handler.removeCallbacks(hide)
        panel?.let { host.removeView(it) }
        panel = null
        label = null
        seek = null
    }

    private fun nearest(pct: Int): Int {
        var best = 0
        for (i in STEPS.indices) if (Math.abs(STEPS[i] - pct) < Math.abs(STEPS[best] - pct)) best = i
        return best
    }

    private fun stepBy(dir: Int) {
        val i = (nearest(get()) + dir).coerceIn(0, STEPS.size - 1)
        set(STEPS[i])
        sync()
        touch()
    }

    /** Samakan teks dan geseran dengan nilai sekarang. */
    private fun sync() {
        val cur = get()
        label?.text = "$cur %"
        updating = true
        seek?.progress = nearest(cur)
        updating = false
    }

    private fun touch() {
        handler.removeCallbacks(hide)
        handler.postDelayed(hide, HIDE_MS)
    }

    private companion object {
        val STEPS = intArrayOf(25, 33, 50, 67, 75, 80, 90, 100, 110, 125, 150, 175, 200, 250, 300, 400, 500)
        const val HIDE_MS = 4000L
    }
}
