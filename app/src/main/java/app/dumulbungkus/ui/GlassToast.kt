package app.dumulbungkus.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import android.widget.Toast
import androidx.annotation.StringRes
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.storage.TemaStore

/**
 * v0.36.471: toast berbahan kaca (hijau daun di atas, semburat ungu jantung pisang di bawah, tepi kuning tipis; v0.36.474: warnanya dari palet aktif), pengganti
 * `Toast.makeText` di package ui. Bentuk pemanggilan sengaja sama persis: `GlassToast.makeText(ctx, teks, Toast.LENGTH_SHORT).show()`.
 *
 * Android 11+ menolak toast berisi View kustom dari app yang sedang di latar belakang (toastnya tidak tampil sama sekali), jadi
 * tampilan kustom hanya dipakai saat proses app benar-benar di depan; selain itu jatuh ke toast teks biasa supaya pesan tidak hilang.
 * View dibangun dari kode (tanpa layout XML, tanpa tema), satu TextView + satu GradientDrawable, tanpa blur.
 */
object GlassToast {
    fun makeText(ctx: Context, @StringRes resId: Int, duration: Int): Toast = makeText(ctx, ctx.getString(resId), duration)

    @Suppress("DEPRECATION")
    fun makeText(ctx: Context, text: CharSequence, duration: Int): Toast {
        val app = ctx.applicationContext
        TemaStore.muat(app) // v0.36.476: toast bisa jadi hal pertama yang tampil di proses baru (mis. dari layanan)
        if (!inForeground(app)) return Toast.makeText(app, text, duration)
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

    private fun inForeground(app: Context): Boolean {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        return info.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
    }
}
