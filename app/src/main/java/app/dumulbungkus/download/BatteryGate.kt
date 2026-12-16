package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager

/** Aksi yang dihasilkan [BatteryGate.next] untuk satu tik pengawas. */
enum class BatteryAct { NONE, PAUSE, RESUME, CLEAR_OVERRIDE }

/**
 * v0.36.127: jeda otomatis saat baterai rendah. Bagian keputusan murni (tanpa Android) supaya mudah diuji;
 * [read] mengambil keadaan baterai dari BatteryManager lewat siaran lengket (tanpa receiver, tanpa izin).
 */
object BatteryGate {
    /** Keadaan baterai: persen 0..100 dan sedang diisi daya atau tidak. */
    data class State(val percent: Int, val charging: Boolean)

    /** Rendah = tidak sedang diisi dan persennya sudah di batas atau di bawahnya. */
    fun isLow(percent: Int, charging: Boolean, threshold: Int): Boolean =
        !charging && percent in 0..threshold

    /**
     * Keputusan satu tik.
     * - [low]: hasil [isLow]
     * - [paused]: unduhan sedang dijeda
     * - [auto]: jeda saat ini dipasang oleh gerbang ini (bukan user)
     * - [override]: user menekan Lanjutkan selagi baterai rendah; jangan dijeda lagi sampai baterai pulih
     * - [canPause]: unduhan sedang benar-benar mentransfer file (bukan menyiapkan atau mengubah ke MP4)
     */
    fun next(low: Boolean, paused: Boolean, auto: Boolean, override: Boolean, canPause: Boolean): BatteryAct = when {
        !low && auto && paused -> BatteryAct.RESUME
        !low && override -> BatteryAct.CLEAR_OVERRIDE
        low && !paused && !override && canPause -> BatteryAct.PAUSE
        else -> BatteryAct.NONE
    }

    /** Keadaan baterai sekarang, atau null kalau sistem tidak memberinya. */
    fun read(ctx: Context): State? {
        val i: Intent = try {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        } catch (_: Exception) {
            null
        } ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return null
        val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ||
            status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return State(level * 100 / scale, charging)
    }
}
