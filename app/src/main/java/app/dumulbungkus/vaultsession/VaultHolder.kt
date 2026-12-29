package app.dumulbungkus.vaultsession

import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.dumulbungkus.vault.AutoLock
import app.dumulbungkus.vault.SecretChars
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vault.VaultStore
import java.io.File

/**
 * v0.36.397 (password manager, batch 3): satu-satunya pemasang [Vault] ke Android.
 * v0.36.400 (batch 5 capture): pindah dari package `ui` ke `vaultsession` (lapisan di atas `vault`, di bawah `ui`/`browser`)
 * supaya prompt capture di browser dan layar vault memakai SATU sesi yang sama — `browser` dan `ui` selapisan dan terlarang
 * saling impor, dan dua instance [Vault] ke berkas yang sama akan membuat keadaan kunci/sesi divergen. Satu instance per proses (kunci dan daftar entri
 * hanya hidup di memori selama terbuka), berkas di `filesDir/vault/` (privat app, `allowBackup=false` jadi tidak ikut cadangan Android),
 * KDF menurut versi Android ([Vault.kdfFor]), jam kunci otomatis `SystemClock.elapsedRealtime` (jalan juga saat HP tidur). Batas kunci
 * otomatis (1/5/15 menit, atau 0 = Tidak sejak v0.36.407) disimpan di berkas prefs sendiri `dumulbungkus_vault` supaya tidak bercampur dengan kunci pemilik lain.
 *
 * Kata sandi utama masuk sebagai `String` dari kolom teks lalu dijadikan `CharArray` lewat [SecretChars.use] yang menimpanya nol
 * sesudah dipakai. Operasi PBKDF2 (buat, buka, ganti sandi utama) memblokir ratusan milidetik: panggil dari thread IO.
 */
internal object VaultHolder {
    private const val PREFS = "dumulbungkus_vault"
    private const val KEY_LOCK_MINUTES = "auto_lock_minutes"

    @Volatile private var inst: Vault? = null
    @Volatile private var wrongCount = 0

    /** v0.36.712: jeda sandi salah di luar kunci Vault, supaya lock() dari UI tidak ikut menunggu. */
    private fun jedaSandiSalah(r: Vault.UnlockResult): Vault.UnlockResult {
        if (r == Vault.UnlockResult.WrongPassword) {
            wrongCount++
            try { Thread.sleep(minOf(1_000L, 100L shl minOf(wrongCount - 1, 4))) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        } else if (r == Vault.UnlockResult.Unlocked) wrongCount = 0
        return r
    }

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

    fun autoLockMinutes(ctx: Context): Int {
        val lock = get(ctx).autoLock
        return if (lock.never) AutoLock.NEVER_MINUTES else (lock.timeoutMs / 60_000L).toInt()
    }

    /** Ganti batas kunci otomatis dan ingat; false kalau nilainya bukan salah satu [AutoLock.OPTIONS_MINUTES]. */
    fun setAutoLockMinutes(ctx: Context, minutes: Int): Boolean {
        val v = get(ctx)
        if (!v.autoLock.setMinutes(minutes)) return false
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_LOCK_MINUTES, minutes).commit() // v0.36.705: commit, bukan apply, supaya tidak hilang kalau proses dibunuh persis sesudah diubah
        return true
    }

    fun create(ctx: Context, master: String): Vault.CreateResult = SecretChars.use(master) { get(ctx).create(it) }

    fun unlock(ctx: Context, master: String): Vault.UnlockResult = jedaSandiSalah(SecretChars.use(master) { get(ctx).unlock(it) })

    /**
     * v0.36.400 (batch 5 capture): unlock dari dialog prompt browser, yang menyalin kolomnya ke [CharArray] sendiri lalu
     * mengosongkan kolomnya. [master] milik pemanggil: pemanggil wajib menimpanya nol sesudah panggilan ini (thread IO).
     */
    fun unlockChars(ctx: Context, master: CharArray): Vault.UnlockResult = jedaSandiSalah(get(ctx).unlock(master))

    /** v0.36.569 (NB-M4): unlock dialog + epoch sesinya atomik, buat kunci-balik yang tidak menyentuh sesi baru. */
    fun unlockCharsEpoch(ctx: Context, master: CharArray): Pair<Vault.UnlockResult, Long> {
        val r = get(ctx).unlockEpoch(master)
        jedaSandiSalah(r.first)
        return r
    }

    fun changeMaster(ctx: Context, old: String, new: String): Vault.ChangeMasterResult =
        SecretChars.use(old) { o -> SecretChars.use(new) { n -> get(ctx).changeMaster(o, n) } }
}
