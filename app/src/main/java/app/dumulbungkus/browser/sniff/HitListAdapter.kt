package app.dumulbungkus.browser.sniff

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.Checkable
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.SniffHit
import com.google.android.material.color.MaterialColors

/**
 * v0.36.26: baris daftar Temuan dengan gambar mini ([HitThumbs]), pengganti `setMultiChoiceItems` yang hanya teks.
 * Dipasang di ListView dialog dengan mode pilih banyak: baris ini [Checkable], jadi centang, "Semua", dan hitungan
 * "Unduh (n)" tetap dikelola dialognya. [title] = baris atas, [subtitle] = baris bawah (diberi hasil gambar mini, null = belum diambil).
 */
class HitListAdapter(
    private val ctx: Context,
    private val list: List<SniffHit>,
    private val incognito: Boolean,
    private val title: (SniffHit) -> String,
    private val subtitle: (SniffHit, HitThumbs.Thumb?) -> String,
) : BaseAdapter() {

    override fun getCount(): Int = list.size

    override fun getItem(position: Int): Any = list[position]

    override fun getItemId(position: Int): Long = position.toLong()

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
        val row = (convertView as? Row) ?: Row(ctx)
        val h = list[position]
        val t = HitThumbs.peek(h.key, incognito)
        row.bind(title(h), subtitle(h, t), t?.bitmap, h.kind == SniffKind.AUDIO)
        return row
    }

    private class Row(ctx: Context) : LinearLayout(ctx), Checkable {
        private val dp = ctx.resources.displayMetrics.density
        private val ink = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        private val inkSoft = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        private val thumb = ImageView(ctx)
        private val name = TextView(ctx)
        private val info = TextView(ctx)
        private val box = CheckBox(ctx)

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt(), (8 * dp).toInt())

            thumb.background = GradientDrawable().apply {
                cornerRadius = 6 * dp
                setColor(MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
            }
            thumb.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, 6 * dp)
                }
            }
            thumb.clipToOutline = true
            addView(thumb, LayoutParams((72 * dp).toInt(), (48 * dp).toInt()))

            val texts = LinearLayout(ctx).apply { orientation = VERTICAL }
            name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            name.setTextColor(ink)
            name.maxLines = 2
            name.ellipsize = TextUtils.TruncateAt.END
            info.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            info.setTextColor(inkSoft)
            info.maxLines = 2
            info.ellipsize = TextUtils.TruncateAt.END
            texts.addView(name)
            texts.addView(info)
            addView(texts, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = (12 * dp).toInt() })

            // klik ditangani ListView (mode pilih banyak), bukan kotak centangnya
            box.isClickable = false
            box.isFocusable = false
            addView(box, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        }

        fun bind(titleText: String, infoText: String, bmp: android.graphics.Bitmap?, audio: Boolean) {
            name.text = titleText
            info.text = infoText
            if (bmp != null) {
                thumb.imageTintList = null
                thumb.scaleType = ImageView.ScaleType.CENTER_CROP
                thumb.setImageBitmap(bmp)
            } else {
                thumb.scaleType = ImageView.ScaleType.CENTER
                thumb.setImageResource(if (audio) R.drawable.ic_audiotrack else R.drawable.ic_videocam)
                thumb.imageTintList = android.content.res.ColorStateList.valueOf(inkSoft)
            }
        }

        override fun setChecked(checked: Boolean) {
            box.isChecked = checked
        }

        override fun isChecked(): Boolean = box.isChecked

        override fun toggle() {
            box.isChecked = !box.isChecked
        }
    }
}
