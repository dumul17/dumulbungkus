package app.dumulbungkus.browser.shell

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout

/** v0.36.256: keputusan gerakan [SwipeBar], tanpa View supaya bisa dites. */
internal object SwipeRules {
    fun isHorizontal(dx: Float, dy: Float, slop: Int): Boolean = Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)

    /** Cukup jauh (lebih dari 64 dp), atau ngebut searah geseran dan minimal 16 dp. [dens] = piksel per dp. */
    fun isFar(dx: Float, vx: Float, dens: Float): Boolean =
        Math.abs(dx) > 64 * dens || (Math.abs(vx) > 700f && Math.abs(dx) > 16 * dens && (vx < 0) == (dx < 0))
}

/**
 * v0.36.30: geser di seluruh bar bawah (tombol, kolom alamat, celah) = pindah tab.
 * Dulu hanya kolom alamat dan hanya kalau gerakannya cukup ngebut (fling); sekarang cukup digeser melewati jarak tertentu.
 * Selama digeser, kolom alamat ikut jari (lebih berat kalau di ujung daftar tab), lalu meluncur keluar, tab ditukar, dan
 * kolom alamat masuk dari sisi seberang. Penukaran tab dikerjakan sesudah jari lepas (bukan di dalam rangkaian sentuhan),
 * dan geseran baru diabaikan selama animasi berjalan supaya WebView tidak dibuat-dibuang beruntun. Tidak aktif saat mengetik alamat.
 */
internal class SwipeBar(
    ctx: Context,
    private val urlField: EditText,
    private val badge: () -> View,
    private val canSwipe: (Int) -> Boolean,
    private val onSwipe: (Int) -> Unit,
    private val closing: () -> Boolean,
) : LinearLayout(ctx) {
    var pill: View? = null
    private var downX = 0f
    private var downY = 0f
    private var dragging = false
    private var tracking = false
    private var busy = false

    /** v0.36.36: sentuhan dimulai di kolom alamat (di luar tombol Temuan) selagi tidak berfokus: ditangani bar, bukan kolom alamat. */
    private var onPill = false
    private var vt: android.view.VelocityTracker? = null
    private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
    private val dens = ctx.resources.displayMetrics.density

    private fun begin(ev: MotionEvent) {
        downX = ev.x
        downY = ev.y
        dragging = false
        tracking = !busy && !urlField.hasFocus()
        onPill = tracking && hitsPill(ev)
        vt?.recycle()
        vt = android.view.VelocityTracker.obtain().also { it.addMovement(ev) }
    }

    private fun cleanup() {
        vt?.recycle()
        vt = null
        dragging = false
        tracking = false
        onPill = false
    }

    /** Titik sentuh ada di kolom alamat tapi bukan di tombol Temuan (yang tinggal di dalamnya dan tetap menerima ketukan sendiri). */
    private fun hitsPill(ev: MotionEvent): Boolean {
        val p = pill ?: return false
        val x = ev.x.toInt()
        val y = ev.y.toInt()
        if (x < p.left || x > p.right || y < p.top || y > p.bottom) return false
        val found = badge()
        if (found.visibility == View.VISIBLE) {
            val r = android.graphics.Rect()
            found.getHitRect(r)
            r.offset(p.left, p.top)
            if (r.contains(x, y)) return false
        }
        return true
    }

    private fun isHorizontal(ev: MotionEvent): Boolean = SwipeRules.isHorizontal(ev.x - downX, ev.y - downY, slop)

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(ev)
                // v0.36.36: di kolom alamat yang belum berfokus, bar mengambil seluruh sentuhan sejak awal: geser = pindah tab,
                // ketukan bersih = fokus + keyboard (lihat onTouchEvent). Dulu kolom alamat menerima sentuhan dulu, jadi geseran yang
                // sedikit miring (jari lepas sebelum cukup horizontal) terbaca sebagai ketukan dan kolom alamat berfokus tanpa sengaja.
                if (onPill) return true
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(ev)
                if (tracking && !dragging && isHorizontal(ev)) {
                    dragging = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    return true // tombol di bar menerima CANCEL, jadi tidak ada ketukan nyasar
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cleanup()
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                begin(ev)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                vt?.addMovement(ev)
                if (!dragging && tracking && isHorizontal(ev)) dragging = true
                if (dragging) {
                    val dx = ev.x - downX
                    val ok = canSwipe(if (dx < 0) 1 else -1)
                    pill?.translationX = dx * (if (ok) 0.7f else 0.25f)
                }
            }
            MotionEvent.ACTION_UP -> {
                vt?.addMovement(ev)
                vt?.computeCurrentVelocity(1000)
                val vx = vt?.xVelocity ?: 0f
                val dx = ev.x - downX
                val dy = ev.y - downY
                val was = dragging
                val tap = onPill && !was && Math.abs(dx) <= slop && Math.abs(dy) <= slop
                cleanup()
                if (was) finish(dx, vx) else if (tap) focusUrl()
            }
            MotionEvent.ACTION_CANCEL -> {
                val was = dragging
                cleanup()
                if (was) bounce()
            }
        }
        return true
    }

    /** Ketukan bersih di kolom alamat: fokus, pilih semua (bawaan kolom), dan tampilkan keyboard. */
    private fun focusUrl() {
        urlField.isFocusableInTouchMode = true // v0.36.99: fokus hanya lewat ketukan
        urlField.requestFocus()
        context.getSystemService(InputMethodManager::class.java)?.showSoftInput(urlField, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun bounce() {
        pill?.animate()?.translationX(0f)?.setDuration(180)?.setInterpolator(android.view.animation.OvershootInterpolator())?.start()
    }

    private fun finish(dx: Float, vx: Float) {
        val dir = if (dx < 0) 1 else -1
        val far = SwipeRules.isFar(dx, vx, dens)
        val p = pill
        if (p == null || !far || !canSwipe(dir)) {
            bounce()
            return
        }
        busy = true
        val w = (if (p.width > 0) p.width else (240 * dens).toInt()) * 0.6f
        p.animate().translationX(-dir * w).alpha(0f).setDuration(90).withEndAction {
            if (!closing()) onSwipe(dir)
            p.translationX = dir * w
            p.animate().translationX(0f).alpha(1f).setDuration(150)
                .setInterpolator(android.view.animation.DecelerateInterpolator())
                .withEndAction { busy = false }
                .start()
        }.start()
    }
}
