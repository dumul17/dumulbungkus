package app.dumulbungkus.browser.shell

import android.app.ActivityManager
import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.core.ThemePalette

/**
 * v0.36.472: bahan "kaca" untuk View browser, kembaran `Modifier.glass` dan `GlassToast` di package ui (tidak diimpor dari sana:
 * aturan arah package melarang browser memanggil ui). Statis, tanpa blur: dasar hijau tua buram (bar berdiri di atas halaman web, jadi
 * tidak boleh tembus pandang), kilau putih di atas yang memudar ke semburat ungu jantung pisang di bawah, dan garis tepi tipis.
 * v0.36.474: warna dasar, semburat, dan toast dibaca dari palet aktif (`core.ActivePalette`), bukan literal.
 */
object BrowserGlass {
    // v0.36.478: kilau dari onSurface palet (putih di palet gelap, abu tua di palet terang); putih tetap bikin bar terang makin pucat.
    private fun sheen(): IntArray {
        val p = ActivePalette.current
        return intArrayOf(
            ThemePalette.withAlpha(p.onSurface, 0x26).toInt(),
            ThemePalette.withAlpha(p.onSurface, 0x0A).toInt(),
            p.glassSheen.toInt(),
        )
    }

    /** Latar bar bawah browser: dasar buram, kilau, garis putih 1dp di tepi atas. */
    fun bar(density: Float): Drawable {
        val base = GradientDrawable().apply { setColor(ActivePalette.current.barBase.toInt()) }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, sheen())
        val edge = GradientDrawable().apply {
            setColor(ThemePalette.withAlpha(ActivePalette.current.onSurface, 0x40).toInt())
        }
        return LayerDrawable(arrayOf(base, shine, edge)).apply {
            setLayerGravity(2, Gravity.TOP)
            setLayerHeight(2, (1 * density).toInt().coerceAtLeast(1))
        }
    }

    /** Kapsul kolom alamat: kaca di atas bar, bertepi putih tipis. */
    fun pill(density: Float, radiusDp: Float = 22f): Drawable {
        val r = radiusDp * density
        val base = GradientDrawable().apply { cornerRadius = r; setColor(ActivePalette.current.pillBaseInt) }
        val shine = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, sheen()).apply { cornerRadius = r }
        val rim = GradientDrawable().apply {
            cornerRadius = r
            setStroke(
                (1 * density).toInt().coerceAtLeast(1),
                ThemePalette.withAlpha(ActivePalette.current.outline, 0x80).toInt(),
            )
        }
        return LayerDrawable(arrayOf(base, shine, rim))
    }
}

/**
 * Toast kaca untuk browser (kembaran `ui.GlassToast`, bentuk pemanggilan sama dengan `Toast.makeText`). Tampilan kustom hanya saat app
 * benar-benar di depan (Android 11+ membuang toast View kustom dari latar belakang); selain itu toast teks biasa supaya pesan tidak hilang.
 */
object BrowserToast {
    fun makeText(ctx: Context, @StringRes resId: Int, duration: Int): Toast = makeText(ctx, ctx.getString(resId), duration)

    @Suppress("DEPRECATION")
    fun makeText(ctx: Context, text: CharSequence, duration: Int): Toast {
        val app = ctx.applicationContext
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        if (info.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return Toast.makeText(app, text, duration)
        val dm = app.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()
        val pal = ActivePalette.current
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            pal.toastGradient,
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), pal.rimBottomInt)
        }
        val tv = TextView(app).apply {
            this.text = text
            setTextColor(pal.onSurface.toInt())
            textSize = 14f
            maxLines = 5
            maxWidth = (dm.widthPixels * 0.88f).toInt()
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = bg
        }
        return Toast(app).apply {
            this.duration = duration
            view = tv
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(112))
        }
    }
}
