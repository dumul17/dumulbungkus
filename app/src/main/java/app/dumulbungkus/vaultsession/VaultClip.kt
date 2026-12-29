package app.dumulbungkus.vaultsession

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock
import app.dumulbungkus.vault.ClipGuard

/**
 * v0.36.397 (password manager, batch 3): menyalin rahasia ke clipboard atas ketukan user. Klip ditandai sensitif (Android 13+
 * menyembunyikan pratinjaunya; kunci extra-nya sama dengan `ClipDescription.EXTRA_IS_SENSITIVE`, dipakai sebagai string supaya
 * aman di Android lebih lama), lalu dibersihkan sesudah 30 detik HANYA kalau isinya masih persis yang kita taruh ([ClipGuard]).
 *
 * Android 10+ melarang app membaca clipboard kalau jendelanya tidak sedang berfokus. Tenggat yang jatuh saat app di latar tidak
 * dipaksakan (kita tidak bisa memastikan isinya masih milik kita): pembersihan ditunda dan dijalankan begitu salah satu layar app
 * berfokus lagi ([onFocus], dipanggil dari `VaultActivity`, `ComposeHostActivity`, dan `BrowserActivity` (v0.36.622: fokus browser ikut membersihkan, dulu sandi tinggal lewat 30 detik selama user di browser)). v0.36.715: token acak nempel di klip dan disimpan, jadi kalau proses mati sebelum 30 detik, pembersihan jalan begitu app dibuka lagi. Token bukan sidik sandi, tidak membocorkan apa pun.
 */
internal object VaultClip {
    private const val EXTRA_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    private const val EXTRA_TOKEN = "dumul.clip.token"
    private const val PREFS = "dumulbungkus_clip"
    private const val KEY_TOKEN = "token"
    private const val KEY_DEADLINE_WALL = "deadline_wall"

    private val guard = ClipGuard({ SystemClock.elapsedRealtime() })
    private val handler = Handler(Looper.getMainLooper())
    private val tick = Runnable { check() }
    private val sisaLama = Runnable { bersihkanSisa() }

    @Volatile private var focused = false
    @Volatile private var appCtx: Context? = null

    /** Taruh [text] di clipboard (ditandai sensitif) dan jadwalkan pembersihan. */
    fun copy(ctx: Context, label: String, text: String) {
        val app = ctx.applicationContext
        appCtx = app
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        val token = java.util.UUID.randomUUID().toString()
        val clip = ClipData.newPlainText(label, text)
        clip.description.extras = PersistableBundle().apply {
            putBoolean(EXTRA_SENSITIVE, true)
            putString(EXTRA_TOKEN, token)
        }
        cm.setPrimaryClip(clip)
        guard.placed(text)
        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_TOKEN, token)
            .putLong(KEY_DEADLINE_WALL, System.currentTimeMillis() + guard.ttlMs)
            .apply()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, guard.ttlMs)
    }

    /** Dipanggil dari `onWindowFocusChanged` layar app mana pun. */
    fun onFocus(ctx: Context, hasFocus: Boolean) {
        focused = hasFocus
        if (!hasFocus) return
        appCtx = ctx.applicationContext
        if (guard.hasPending()) check() else bersihkanSisa()
    }

    /** Sisa catatan dari proses sebelumnya: token di klip harus sama persis baru dibersihkan. */
    private fun bersihkanSisa(paksa: Boolean = false) {
        val app = appCtx ?: return
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val token = prefs.getString(KEY_TOKEN, null) ?: return
        val sisa = prefs.getLong(KEY_DEADLINE_WALL, 0L) - System.currentTimeMillis()
        handler.removeCallbacks(sisaLama)
        if (!paksa && sisa > 0) {
            handler.postDelayed(sisaLama, minOf(sisa, guard.ttlMs))
            return
        }
        if (Build.VERSION.SDK_INT >= 29 && !focused) return
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        if (cm.primaryClipDescription?.extras?.getString(EXTRA_TOKEN) == token) clear(cm)
        prefs.edit().clear().apply()
    }

    /** v0.36.705: kunci manual membersihkan clipboard sekarang juga, tidak menunggu tenggat 30 detik. */
    fun clearNow(ctx: Context) {
        if (!guard.hasPending()) {
            appCtx = ctx.applicationContext
            bersihkanSisa(paksa = true)
            return
        }
        appCtx = ctx.applicationContext
        val app = appCtx ?: return
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        val readable = Build.VERSION.SDK_INT < 29 || focused
        val current = if (readable) cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() else null
        if (guard.evaluate(current, readable) == ClipGuard.Action.Clear) clear(cm)
    }

    private fun check() {
        if (!guard.due()) {
            if (guard.hasPending()) {
                handler.removeCallbacks(tick)
                handler.postDelayed(tick, guard.remainingMs().coerceAtLeast(1L))
            }
            return
        }
        val app = appCtx ?: return
        val cm = app.getSystemService(ClipboardManager::class.java) ?: return
        val readable = Build.VERSION.SDK_INT < 29 || focused
        val current = if (readable) cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text?.toString() else null
        val action = guard.evaluate(current, readable)
        if (action != ClipGuard.Action.Retry) {
            app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
        }
        if (action == ClipGuard.Action.Clear) clear(cm)
    }

    private fun clear(cm: ClipboardManager) {
        if (Build.VERSION.SDK_INT >= 28) cm.clearPrimaryClip() else cm.setPrimaryClip(ClipData.newPlainText("", ""))
    }
}
