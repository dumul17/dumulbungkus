package app.dumulbungkus.ui

import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.dumulbungkus.vault.AutoLock
import app.dumulbungkus.vault.SecretChars
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vault.VaultStore
import java.io.File

/**
 * v0.36.397 (password manager, batch 3): satu-satunya pemasang [Vault] ke Android. Satu instance per proses (kunci dan daftar entri
 * hanya hidup di memori selama terbuka), berkas di `filesDir/vault/` (privat app, `allowBackup=false` jadi tidak ikut cadangan Android),
 * KDF menurut versi Android ([Vault.kdfFor]), jam kunci otomatis `SystemClock.elapsedRealtime` (jalan juga saat HP tidur). Batas kunci
 * otomatis (1/5/15 menit) disimpan di berkas prefs sendiri `dumulbungkus_vault` supaya tidak bercampur dengan kunci pemilik lain.
 *
 * Kata sandi utama masuk sebagai `String` dari kolom teks lalu dijadikan `CharArray` lewat [SecretChars.use] yang menimpanya nol
 * sesudah dipakai. Operasi PBKDF2 (buat, buka, ganti sandi utama) memblokir ratusan milidetik: panggil dari thread IO.
 */
internal object VaultHolder {
    private const val PREFS = "dumulbungkus_vault"
    private const val KEY_LOCK_MINUTES = "auto_lock_minutes"

    @Volatile private var inst: Vault? = null

    fun get(ctx: Context): Vault {
        inst?.let { return it }
        synchronized(this) {
            inst?.let { return it }
            val app = ctx.applicationContext
            val minutes = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_LOCK_MINUTES, AutoLock.DEFAULT_MINUTES)
            val v = Vault(
                store = VaultStore(File(app.filesDir, "vault")),
                kdf = Vault.kdfFor(Build.VERSION.SDK_INT),
                autoLock = AutoLock(clock = { SystemClock.elapsedRealtime() }, minutes = minutes),
            )
            inst = v
            return v
        }
    }

    fun autoLockMinutes(ctx: Context): Int = (get(ctx).autoLock.timeoutMs / 60_000L).toInt()

    /** Ganti batas kunci otomatis dan ingat; false kalau nilainya bukan salah satu [AutoLock.OPTIONS_MINUTES]. */
    fun setAutoLockMinutes(ctx: Context, minutes: Int): Boolean {
        val v = get(ctx)
        if (!v.autoLock.setMinutes(minutes)) return false
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LOCK_MINUTES, minutes).apply()
        return true
    }

    fun create(ctx: Context, master: String): Vault.CreateResult = SecretChars.use(master) { get(ctx).create(it) }

    fun unlock(ctx: Context, master: String): Vault.UnlockResult = SecretChars.use(master) { get(ctx).unlock(it) }

    fun changeMaster(ctx: Context, old: String, new: String): Vault.ChangeMasterResult =
        SecretChars.use(old) { o -> SecretChars.use(new) { n -> get(ctx).changeMaster(o, n) } }
}
