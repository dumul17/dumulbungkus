package app.dumulbungkus.browser.shell

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import app.dumulbungkus.R
import com.google.android.material.color.MaterialColors

/** v0.36.256: tampilan satu baris saran alamat, dipindah apa adanya dari [BrowserActivity]. */
internal object SuggestRow {
    /** Satu baris saran: judul, alamat kecil di bawahnya, dan (kalau [onFill] ada) panah serong untuk memasukkannya ke kolom alamat. */
    fun build(context: Context, heading: String, sub: String, onPick: () -> Unit, onFill: (() -> Unit)?): View {
        val dp = context.resources.displayMetrics.density
        val ink = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val dim = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val texts = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(context).apply {
                    setText(heading)
                    setTextColor(ink)
                    textSize = 15f
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
            if (sub.isNotEmpty()) {
                addView(
                    TextView(context).apply {
                        setText(sub)
                        setTextColor(dim)
                        textSize = 12f
                        setSingleLine()
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                )
            }
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            isClickable = true
            val tv = android.util.TypedValue()
            if (context.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            setOnClickListener { onPick() }
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (onFill != null) {
                addView(
                    ImageButton(context).apply {
                        setImageResource(R.drawable.ic_arrow_back)
                        rotation = 45f // panah kiri diputar jadi serong ke kiri-atas
                        setColorFilter(dim)
                        background = null
                        contentDescription = context.getString(R.string.br_suggest_fill_url)
                        setOnClickListener { onFill() }
                    },
                    LinearLayout.LayoutParams((48 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
        }
    }
}
