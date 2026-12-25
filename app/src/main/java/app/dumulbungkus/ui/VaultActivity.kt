package app.dumulbungkus.ui

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import app.dumulbungkus.vaultsession.VaultClip
import app.dumulbungkus.vaultsession.VaultHolder

/**
 * v0.36.397 (password manager, batch 3): layar vault, Activity tersendiri (bukan tab) supaya seluruh jendelanya bisa dilindungi:
 * - `FLAG_SECURE` dipasang SEBELUM konten ada: screenshot, rekaman layar, dan thumbnail Recents diblokir selama layar ini. Dialog
 *   Compose punya jendela sendiri yang tidak mewarisi flag ini, jadi semua dialog di layar vault memakai `SecureFlagPolicy.SecureOn`.
 * - Autofill sistem dimatikan untuk seluruh pohon view (layanan autofill lain tidak ditawari menyimpan kata sandi utama / isi vault).
 * - `exported=false` di manifest: hanya app ini yang bisa membukanya.
 * Kunci: keluar dari layar ini (finish) langsung mengunci vault, KECUALI pilihan kunci otomatis "Tidak pernah" (v0.36.413: sesi tetap
 * terbuka supaya isi password di browser tidak minta kata sandi utama lagi); ke latar mencatat waktu ([app.dumulbungkus.vault.AutoLock.onBackground]),
 * balik ke depan sesudah lewat batas = terkunci ([VaultRoot] mengecek di ON_START). Rotasi tidak membuat ulang Activity
 * (`configChanges`), jadi isian yang sedang diketik tidak perlu disimpan ke Bundle (kata sandi TIDAK PERNAH masuk saved state).
 */
class VaultActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        if (Build.VERSION.SDK_INT >= 26) {
            window.decorView.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }
        setContent {
            DumulBungkusTheme {
                VaultRoot(onClose = { finish() })
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // finish(): layar pemanggil (browser) sudah onResume dan membersihkan catatan latar duluan; mencatat latar lagi di sini
        // meninggalkan catatan basi yang mengunci vault 5 menit kemudian walau app di depan
        if (!isFinishing) VaultHolder.get(this).autoLock.onBackground()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        VaultClip.onFocus(this, hasFocus)
    }

    override fun onDestroy() {
        if (isFinishing) {
            // lock() disinkronkan dengan operasi PBKDF2 yang mungkin masih jalan di thread IO: jangan blokir thread UI menunggunya
            val vault = VaultHolder.get(applicationContext)
            if (!vault.autoLock.never) Thread { vault.lock() }.start()
        }
        super.onDestroy()
    }
}
