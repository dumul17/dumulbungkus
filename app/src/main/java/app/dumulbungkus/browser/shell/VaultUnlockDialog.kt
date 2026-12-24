package app.dumulbungkus.browser.shell

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import app.dumulbungkus.R
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vaultsession.VaultHolder
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.ExecutorService

/**
 * v0.36.405 (password manager, batch 6): dialog unlock inline bersama capture (batch 5) dan autofill ketuk, plus satu slot
 * dialog brankas untuk keduanya — prompt simpan dan pemilih autofill tidak pernah bertumpuk. Diekstrak dari CapturePrompt
 * apa adanya: `FLAG_SECURE` di jendela dialog sendiri sebelum tampil, kolom kata sandi utama tanpa autofill sistem,
 * master disalin ke `CharArray`, kolom dikosongkan segera (`text.clear()`), salinan ditimpa nol sesudah unlock, PBKDF2
 * di thread IO pemanggil. Salah sandi = dialog tetap terbuka.
 */
internal class VaultUnlockDialog(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())
    private var current: AlertDialog? = null

    val isShowing: Boolean get() = current?.isShowing == true

    /**
     * v0.36.560 (M7): satu busy bersama capture+autofill, bukan cuma slot dialog tampil. Fase tanpa dialog
     * (klasifikasi/loadEntries IO, probe/isi) ikut terkunci, jadi alur yang kalah tidak hilang senyap di tengah
     * jalan dan dialog satu alur tidak muncul di tengah alur lain. Thread utama saja.
     */
    var flowBusy = false
        private set

    fun tryClaimFlow(): Boolean {
        if (flowBusy || isShowing) return false
        flowBusy = true
        return true
    }

    fun releaseFlow() {
        flowBusy = false
    }

    /** Tampilkan [dialog] di slot bersama dengan FLAG_SECURE; false kalau slot sedang terisi (dialog dibuang, bukan diantre). */
    fun showSecure(dialog: AlertDialog, onDismiss: () -> Unit = {}): Boolean {
        if (current?.isShowing == true) return false
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        current = dialog
        dialog.setOnDismissListener {
            if (current === dialog) current = null
            onDismiss()
        }
        dialog.show()
        return true
    }

    fun dismiss() {
        current?.dismiss()
        current = null
    }

    /**
     * Minta kata sandi utama lalu unlock di [io]. [onUnlocked] jalan di thread utama sesudah dialog tertutup;
     * [onCancel] jalan kalau user membatalkan/menutup atau brankas tidak bisa dibuka. Salah sandi tidak memanggil keduanya.
     */
    fun showUnlock(
        io: ExecutorService,
        message: String,
        positiveLabel: String,
        onUnlocked: () -> Unit,
        onCancel: () -> Unit,
    ) {
        val dp = activity.resources.displayMetrics.density
        val field = EditText(activity).apply {
            hint = activity.getString(R.string.br_vault_master_hint)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            if (Build.VERSION.SDK_INT >= 26) {
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
            }
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(field)
        }
        // bar indeterminate tipis di bawah kolom: muncul hanya selama PBKDF2 jalan
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        box.addView(progress)
        var decided = false
        var cancelled = false // v0.36.560 (H2): dismiss selagi PBKDF2 jalan membatalkan hasil IO-nya
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_vault_locked_title))
            .setMessage(message)
            .setView(box)
            .setPositiveButton(positiveLabel, null) // klik dipasang sesudah show supaya salah sandi tidak menutup dialog
            .setNegativeButton(activity.getString(R.string.br_browser_cancel), null)
            .create()
        if (!showSecure(dialog) {
                if (!decided) {
                    cancelled = true
                    onCancel()
                }
            }
        ) {
            onCancel()
            return
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = field.text
            val chars = CharArray(text.length)
            text.getChars(0, text.length, chars, 0)
            text.clear() // kolom dikosongkan segera; yang hidup tinggal salinan CharArray yang di-wipe di bawah
            if (chars.isEmpty()) {
                chars.fill('\u0000')
                BrowserToast.makeText(activity, activity.getString(R.string.br_vault_master_empty), Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            progress.visibility = View.VISIBLE
            io.execute {
                // v0.36.569 (NB-L6): exception IO tidak boleh meninggalkan dialog+flowBusy menggantung;
                // v0.36.569 (NB-M4): epoch sesi hasil unlock ini, buat kunci-balik yang tepat sasaran
                val (result, epoch) = try {
                    VaultHolder.unlockCharsEpoch(activity, chars)
                } catch (_: Exception) {
                    Vault.UnlockResult.Corrupt to -1L
                } finally {
                    chars.fill('\u0000')
                }
                main.post {
                    // listener dismiss dikirim lewat antrean: hasil IO bisa mendahuluinya sesudah dialog tertutup
                    if (!dialog.isShowing) cancelled = true
                    if (cancelled || activity.isFinishing || activity.isDestroyed) {
                        // batal/activity mati dihormati: callback tidak jalan lagi (tidak ada simpan/picker
                        // basi, tidak ada onCancel kedua), dan sesi yang keburu terbuka dikunci lagi — hanya
                        // sesi unlock ini sendiri (epoch), bukan sesi baru yang lahir sesudah batal (NB-M4)
                        if (result == Vault.UnlockResult.Unlocked) VaultHolder.get(activity).lockIfEpoch(epoch)
                        return@post
                    }
                    progress.visibility = View.GONE
                    when (result) {
                        Vault.UnlockResult.Unlocked -> {
                            decided = true
                            dialog.dismiss()
                            onUnlocked()
                        }
                        Vault.UnlockResult.WrongPassword -> {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            BrowserToast.makeText(activity, activity.getString(R.string.br_vault_master_wrong), Toast.LENGTH_SHORT).show()
                        }
                        else -> {
                            decided = true
                            dialog.dismiss()
                            BrowserToast.makeText(activity, activity.getString(R.string.br_vault_open_fail), Toast.LENGTH_LONG).show()
                            onCancel()
                        }
                    }
                }
            }
        }
    }
}
