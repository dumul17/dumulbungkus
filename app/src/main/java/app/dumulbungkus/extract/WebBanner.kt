package app.dumulbungkus.extract

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

/**
 * v0.36.27: spanduk melayang yang sama dengan spanduk "Ambil file" / "Unduh" di `BrowserActivity` (pil membulat, warna
 * permukaan, bayangan 8dp, teks + tombol utama + ikon), dipakai layar [LoginActivity] dan [WebFetchActivity] supaya
 * tampilannya seragam dengan browser. Dipasang di dalam FrameLayout dengan [params] (menempel di dasar, margin 16dp).
 */
internal class WebBanner(
    private val ctx: Context,
    actionLabel: String,
    onAction: () -> Unit,
) {
    private val dp = ctx.resources.displayMetrics.density
    private val ink = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)

    /** Teks status di kiri (maksimal dua baris, sisanya dipotong). */
    val message = TextView(ctx).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(ink)
    }

    /** Tombol utama (teks), di kanan teks status. */
    val action = MaterialButton(ctx).apply {
        text = actionLabel
        setOnClickListener { onAction() }
    }

    val view = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((16 * dp).toInt(), 0, 0, 0)
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp
            setColor(MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
        }
        elevation = 8 * dp
        addView(message, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(action)
    }

    fun setText(s: CharSequence) {
        message.text = s
    }

    /** Tambah tombol ikon di ujung kanan (urutan penambahan = urutan dari kiri). Penerima klik: tombolnya sendiri. */
    fun addIcon(res: Int, desc: String, onClick: (View) -> Unit): ImageButton {
        val pad = (12 * dp).toInt()
        val b = ImageButton(ctx).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(ink)
            contentDescription = desc
            background = null
            setPadding(pad, pad, pad, pad)
            setOnClickListener { onClick(it) }
        }
        view.addView(b)
        return b
    }

    /** Posisi di FrameLayout: menempel di dasar, sama dengan spanduk Unduh di browser. */
    fun params() = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        gravity = Gravity.BOTTOM
        setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt())
    }
}
