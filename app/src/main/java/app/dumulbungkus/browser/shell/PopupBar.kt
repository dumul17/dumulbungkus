package app.dumulbungkus.browser.shell

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

/**
 * v0.36.80: spanduk "Popup diblokir" (tombol Buka + tutup) di dasar halaman. Hilang sendiri setelah beberapa detik, saat
 * halaman baru mulai, atau saat ditutup; host yang spanduknya ditutup user tidak memunculkannya lagi untuk sementara.
 * v0.36.260 (pecah BrowserActivity): dipindah apa adanya dari [BrowserActivity]. Popup terakhir yang ditahan tetap
 * dipegang activity dan dibaca lewat [blocked].
 */
internal class PopupBar(
    private val activity: Activity,
    ink: Int,
    private val banner: () -> View,
    private val blocked: () -> String?,
    private val blockedIncognito: () -> Boolean = { false },
    onOpen: () -> Unit,
) {
    // v0.36.627: diam per mode tab, bukan per host: popup spam merotasi host supaya kunci host selalu meleset.
    private val muted = HashMap<Boolean, Long>() // asal penyamaran -> waktu diamnya habis
    private val autoHide = Runnable { view.visibility = View.GONE }
    private var keepUntil = 0L // v0.36.619 (M8): reset pertama sesudah goBack pemulihan tidak menghapus spanduk Buka

    private val text = TextView(activity).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(ink)
    }

    val view: LinearLayout = LinearLayout(activity).apply {
        val dp = resources.displayMetrics.density
        val go = MaterialButton(activity).apply {
            text = activity.getString(R.string.br_popup_open)
            setOnClickListener { onOpen() }
        }
        val close = ImageButton(activity).apply {
            val pad = (12 * dp).toInt()
            setImageResource(R.drawable.ic_close)
            imageTintList = ColorStateList.valueOf(ink)
            contentDescription = activity.getString(R.string.br_browser_close)
            background = null
            setPadding(pad, pad, pad, pad)
            setOnClickListener {
                if (blocked() != null) muted[blockedIncognito()] = SystemClock.elapsedRealtime() + MUTE_MS
                hide()
            }
        }
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((16 * dp).toInt(), 0, 0, 0)
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp
            setColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
        }
        elevation = 8 * dp
        visibility = View.GONE
        addView(this@PopupBar.text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(go)
        addView(close)
    }

    /** Tampilkan spanduk Buka untuk popup [u] yang baru ditahan (kecuali hostnya sedang didiamkan). */
    fun show(u: String, incognito: Boolean = false) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            val host = AdBlock.hostOf(u)
            val muteUntil = muted[incognito]
            if (muteUntil != null && SystemClock.elapsedRealtime() < muteUntil) {
                AdBlock.noteNav(u, false, false, false, "SPANDUK-DIAM", incognito = incognito) // v0.36.88
                return@runOnUiThread
            }
            text.text = activity.getString(R.string.br_popup_blocked_host, host.ifEmpty { "?" })
            // di atas spanduk Unduh kalau sedang tampil; kalau tidak, sejajar dengannya
            (view.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val dp = activity.resources.displayMetrics.density
                val other = banner()
                lp.bottomMargin = (16 * dp).toInt() +
                    if (other.visibility == View.VISIBLE) ((maxOf(other.height, (56 * dp).toInt())) + 8 * dp).toInt() else 0
                view.layoutParams = lp
            }
            view.visibility = View.VISIBLE
            view.removeCallbacks(autoHide)
            view.postDelayed(autoHide, 8_000)
        }
    }

    fun hide() {
        keepUntil = 0L
        release()
        view.visibility = View.GONE
    }

    /** v0.36.567: sesi penyamaran berakhir: host yang didiamkan dari tab penyamaran ikut dilupakan. */
    fun forgetIncognito() {
        muted.remove(true)
    }

    /**
     * v0.36.619 (M8): POST ditahan lalu goBack memulihkan halaman asal; onPageStarted halaman
     * pemulihan itu memanggil [reset] dan dulu menghapus spanduk Buka yang baru tampil (berkedip).
     * Tahan satu reset terdekat saja, berbatas waktu; host yang sedang didiamkan tidak ikut
     * ditahan supaya spanduk lama yang lain tetap dibersihkan.
     */
    fun keepOnNextReset() {
        val u = blocked() ?: return
        val muteUntil = muted[blockedIncognito()]
        if (muteUntil != null && SystemClock.elapsedRealtime() < muteUntil) return
        keepUntil = SystemClock.elapsedRealtime() + KEEP_MS
    }

    /** Halaman baru: spanduk lama disembunyikan; diam yang belum habis tidak ikut terhapus reset pemulihan/navigasi. */
    fun reset() {
        val now = SystemClock.elapsedRealtime()
        muted.entries.removeAll { now >= it.value }
        if (SystemClock.elapsedRealtime() < keepUntil) {
            keepUntil = 0L
            return
        }
        hide()
    }

    fun release() {
        view.removeCallbacks(autoHide)
    }

    private companion object {
        /** v0.36.90: lama X di spanduk mendiamkan spanduk popup mode tab itu, host apa pun. */
        const val MUTE_MS = 15_000L

        /** v0.36.619 (M8): jendela goBack pemulihan sampai onPageStarted halaman asal. */
        const val KEEP_MS = 3_000L
    }
}
