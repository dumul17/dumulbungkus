package app.dumulbungkus.ui

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.ImageView
import androidx.core.app.NotificationCompat
import app.dumulbungkus.R
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.ui.ComposeHostActivity
import kotlin.math.abs

/**
 * v0.35.111: gelembung kecil yang melayang di atas app lain. Digeser bebas, lepas = menempel ke tepi kiri atau kanan.
 * Ketuk = [ClipPasteActivity] membaca clipboard lalu mengirim link-nya ke Bungkus (Cek langsung).
 *
 * Jalan sebagai foreground service (jenis specialUse) supaya tidak dimatikan sistem saat app di latar, dengan notifikasi
 * tanpa suara yang punya tombol Matikan. Murni View biasa (tanpa Compose) supaya ringan: HP memori sempit.
 * Perlu izin "Tampil di atas app lain" ([Settings.canDrawOverlays]); tanpa izin service langsung berhenti.
 * START_NOT_STICKY: kalau sistem mematikan proses, gelembung hilang sampai Bungkus dibuka lagi ([restoreIfOn]).
 */
class BubbleService : Service() {

    private var wm: WindowManager? = null
    private var bubble: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var snap: ValueAnimator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // startForegroundService() mewajibkan startForeground() segera, apa pun yang terjadi sesudahnya
        goForeground()
        if (intent?.action == ACTION_OFF) {
            Prefs.setBubbleOn(this, false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        showBubble()
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // layar diputar: letakkan lagi di tepi yang sama dengan tinggi yang masuk akal
        val v = bubble ?: return
        val p = params ?: return
        place(p, v.layoutParams.width)
        try {
            wm?.updateViewLayout(v, p)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        snap?.cancel()
        bubble?.let {
            try {
                wm?.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubble = null
        super.onDestroy()
    }

    // ---------- notifikasi ----------

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CH_BUBBLE, getString(R.string.ch_bubble), NotificationManager.IMPORTANCE_LOW),
            )
        }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, ComposeHostActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val off = PendingIntent.getService(
            this, 1,
            Intent(this, BubbleService::class.java).setAction(ACTION_OFF),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n: Notification = NotificationCompat.Builder(this, CH_BUBBLE)
            .setSmallIcon(R.drawable.ic_download)
            .setContentTitle(getString(R.string.bubble_notif_title))
            .setContentText(getString(R.string.bubble_notif_text))
            .setContentIntent(open)
            .addAction(0, getString(R.string.bubble_notif_off), off)
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(ID_NOTIF, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(ID_NOTIF, n)
        }
    }

    // ---------- gelembung ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun showBubble() {
        if (bubble != null) return
        val manager = getSystemService(WindowManager::class.java)
        wm = manager
        val size = dp(BUBBLE_DP)

        val view = ImageView(this).apply {
            setImageResource(R.drawable.ic_download)
            setColorFilter(Color.WHITE)
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF2E7D32.toInt())
            }
            alpha = 0.9f
            elevation = dp(4).toFloat()
            contentDescription = getString(R.string.bubble_cd)
        }

        val type = if (Build.VERSION.SDK_INT >= 26) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val p = WindowManager.LayoutParams(
            size, size, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START }
        place(p, size)

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    snap?.cancel()
                    downX = e.rawX
                    downY = e.rawY
                    startX = p.x
                    startY = p.y
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) {
                        p.x = (startX + dx).toInt()
                        p.y = (startY + dy).toInt()
                        try {
                            manager.updateViewLayout(v, p)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) dock(v, p, size) else {
                        v.performClick()
                        onTap()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            manager.addView(view, p)
            bubble = view
            params = p
        } catch (_: Exception) {
            // izin dicabut di tengah jalan, atau sistem menolak: berhenti diam-diam, saklar di Lainnya tetap bisa dicoba lagi
            stopSelf()
        }
    }

    /** Letakkan di tepi (kanan atau kiri) pada tinggi tersimpan, dijepit ke dalam layar. */
    private fun place(p: WindowManager.LayoutParams, size: Int) {
        val dm = resources.displayMetrics
        p.x = if (Prefs.bubbleRight(this)) dm.widthPixels - size else 0
        val saved = Prefs.bubbleY(this)
        val y = if (saved >= 0) saved else (dm.heightPixels * 0.4f).toInt()
        p.y = y.coerceIn(0, (dm.heightPixels - size).coerceAtLeast(0))
    }

    /** Lepas jari: menempel ke tepi terdekat, lalu simpan sisi dan tinggi. */
    private fun dock(v: View, p: WindowManager.LayoutParams, size: Int) {
        val dm = resources.displayMetrics
        val right = p.x + size / 2 > dm.widthPixels / 2
        val toX = if (right) dm.widthPixels - size else 0
        p.y = p.y.coerceIn(0, (dm.heightPixels - size).coerceAtLeast(0))
        Prefs.setBubbleRight(this, right)
        Prefs.setBubbleY(this, p.y)
        snap?.cancel()
        snap = ValueAnimator.ofInt(p.x, toX).apply {
            duration = 150
            addUpdateListener {
                p.x = it.animatedValue as Int
                try {
                    wm?.updateViewLayout(v, p)
                } catch (_: Exception) {
                }
            }
            start()
        }
    }

    private fun onTap() {
        try {
            startActivity(
                Intent(this, ClipPasteActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        } catch (_: Exception) {
        }
    }

    companion object {
        private const val CH_BUBBLE = "gelembung"
        private const val ID_NOTIF = 1003
        private const val ACTION_OFF = "app.dumulbungkus.BUBBLE_OFF"
        private const val BUBBLE_DP = 48

        /** Nyalakan gelembung (dipanggil dari layar yang sedang terlihat). Tanpa izin overlay tidak melakukan apa-apa. */
        fun start(ctx: Context) {
            if (!Settings.canDrawOverlays(ctx)) return
            val i = Intent(ctx, BubbleService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i) else ctx.startService(i)
            } catch (_: Exception) {
            }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, BubbleService::class.java))
        }

        /** Dipanggil saat app dibuka: kalau saklarnya menyala dan izinnya ada, gelembung dipulihkan (proses bisa saja pernah dimatikan sistem). */
        fun restoreIfOn(ctx: Context) {
            if (Prefs.bubbleOn(ctx)) start(ctx)
        }
    }
}
