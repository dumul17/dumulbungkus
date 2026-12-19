package app.dumulbungkus.browser.shell

import android.app.Activity
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import app.dumulbungkus.vault.CaptureCandidate
import app.dumulbungkus.vault.CaptureClass
import app.dumulbungkus.vault.CaptureClassify
import app.dumulbungkus.vault.CaptureKind
import app.dumulbungkus.vault.CapturePromptGate
import app.dumulbungkus.vault.PendingUsernames
import app.dumulbungkus.vault.Vault
import app.dumulbungkus.vault.VaultOrigin
import app.dumulbungkus.vaultsession.VaultHolder
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/**
 * v0.36.400 (password manager, batch 5 capture): prompt native "Simpan untuk <origin>?" sesudah submit login terpercaya
 * yang ditangkap [app.dumulbungkus.browser.page.CaptureScript]. Tidak pernah simpan otomatis: user yang memutuskan, dan
 * teks prompt tidak mengklaim login berhasil (submit yang ditolak server tetap memunculkan prompt, seperti password
 * manager pada umumnya).
 *
 * Alur keadaan vault (keputusan batch 5):
 * - belum dibuat: kandidat dibuang, petunjuk sekali ke layar Password (tidak membangun setup kedua di dialog, dan
 *   kredensial kandidat tidak jalan-jalan menunggu);
 * - terbuka: klasifikasi dulu — sama persis = tanpa prompt, password beda = prompt perbarui, baru = prompt simpan;
 * - terkunci: prompt simpan dulu, unlock inline sesudah user setuju, baru klasifikasi (hasilnya bisa berubah jadi
 *   perbarui, atau hilang karena ternyata sama persis). Unlock lewat membuka layar vault tidak dipakai: finish layar
 *   itu langsung mengunci, dan kandidat tidak boleh lewat intent extra.
 * Sesinya satu [Vault] yang sama lewat [VaultHolder] (`vaultsession`), bukan sesi kedua.
 *
 * Keamanan dialog: `FLAG_SECURE` di jendela dialog sendiri (jendela browser tidak dilindungi; halaman di belakang tetap
 * bisa di-screenshot — batas jujur), kolom kata sandi utama tanpa autofill sistem, master disalin ke `CharArray`,
 * kolom dikosongkan segera, salinan ditimpa nol sesudah unlock. PBKDF2 dan tulis vault di thread IO. Satu slot dialog
 * (pola DownloadPrompt): prompt kedua selagi satu tampil dibuang, bukan diantre. Menolak = mute origin+username di
 * memori saja ([CapturePromptGate]). Password kandidat adalah `String` dari pesan jembatan dan tidak bisa di-wipe;
 * umurnya dibuat sependek mungkin dan tidak pernah di-log/disimpan ke saved state.
 */
internal class CapturePrompt(private val activity: Activity) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var current: AlertDialog? = null
    private var busy = false // slot terisi: dialog tampil atau klasifikasi/unlock/simpan sedang jalan
    private var lockWatch: Runnable? = null

    /** Kandidat password dari [tabKey] untuk [origin] kanonik. Dipanggil di thread utama sesudah cek view aktif/penyamaran. */
    fun offer(tabKey: Long, origin: String, candidate: CaptureCandidate) {
        val now = SystemClock.elapsedRealtime()
        if (candidate.kind == CaptureKind.USERNAME_ONLY) {
            pending.put(tabKey, origin, candidate.username, now)
            return
        }
        if (activity.isFinishing || activity.isDestroyed || busy || current?.isShowing == true) return
        val username = candidate.username.ifEmpty { pending.take(tabKey, origin, now) ?: "" }
        if (gate.isMuted(origin, username, now)) return
        val vault = VaultHolder.get(activity)
        if (!vault.exists()) {
            if (!hintShown) {
                hintShown = true
                Toast.makeText(
                    activity,
                    "Brankas password belum dibuat. Buat dulu di Lainnya > Password, lalu login lagi untuk menyimpan.",
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        busy = true
        io.execute {
            // klasifikasi membaca entries() (ikut touch sesi); vault terkunci = null, prompt generik dulu baru unlock
            val cls = vault.entries()?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) {
                    busy = false
                    return@post
                }
                when (cls) {
                    is CaptureClass.Same -> busy = false // login berulang kredensial sama: diam
                    else -> {
                        if (!gate.allowPrompt(SystemClock.elapsedRealtime())) {
                            busy = false
                            return@post
                        }
                        showConfirm(origin, username, candidate, cls)
                    }
                }
            }
        }
    }

    /** Halaman baru mulai/alamat SPA berganti: pending username origin lain di tab ini batal. */
    fun pageMoved(tabKey: Long, url: String?) {
        pending.cancelOtherOrigins(tabKey, url?.let { VaultOrigin.of(it) })
    }

    fun dismiss() {
        current?.dismiss()
        current = null
        busy = false
    }

    /** v0.36.401: activity hancur — dialog + pewaktu dilepas dan executor IO dimatikan (tugas antre selesai dulu, lalu thread mati; tidak menahan activity lama). */
    fun shutdown() {
        dismiss()
        stopAutoLockWatch()
        io.shutdown()
    }

    /** Pewaktu kunci otomatis sisi browser: sesi yang dibuka dari prompt ikut terkunci walau layar vault tidak hidup. */
    fun startAutoLockWatch() {
        if (lockWatch != null) return
        val r = object : Runnable {
            override fun run() {
                try {
                    VaultHolder.get(activity).lockIfExpired()
                } catch (_: Exception) {
                }
                main.postDelayed(this, 30_000L)
            }
        }
        lockWatch = r
        main.postDelayed(r, 30_000L)
    }

    fun stopAutoLockWatch() {
        lockWatch?.let { main.removeCallbacks(it) }
        lockWatch = null
    }

    private fun showConfirm(origin: String, username: String, candidate: CaptureCandidate, cls: CaptureClass?) {
        val update = cls is CaptureClass.Update
        val title = when {
            update -> "Perbarui password untuk $origin?"
            candidate.kind == CaptureKind.NEW -> "Simpan akun baru untuk $origin?"
            else -> "Simpan untuk $origin?"
        }
        val who = if (username.isNotEmpty()) "Nama pengguna: $username\n\n" else ""
        val msg = who + if (update) {
            "Password untuk nama pengguna ini di brankas berbeda dengan yang barusan dipakai. Perbarui yang di brankas?"
        } else {
            "Simpan nama pengguna dan password yang barusan dipakai ke brankas terenkripsi di HP ini?"
        }
        var decided = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(if (update) "Perbarui" else "Simpan") { _, _ ->
                decided = true
                if (cls == null) showUnlock(origin, username, candidate) else save(origin, username, candidate, cls)
            }
            .setNegativeButton("Jangan simpan", null)
            .create()
        dialog.setOnDismissListener {
            if (current === dialog) current = null
            if (!decided) {
                // ditolak/ditutup: jangan tanya lagi origin+username ini (memori saja); slot bebas
                gate.mute(origin, username, SystemClock.elapsedRealtime())
                busy = false
            }
        }
        showSecure(dialog)
    }

    private fun showUnlock(origin: String, username: String, candidate: CaptureCandidate) {
        val dp = activity.resources.displayMetrics.density
        val field = EditText(activity).apply {
            hint = "Kata sandi utama"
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
        var decided = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Brankas terkunci")
            .setMessage("Masukkan kata sandi utama untuk menyimpan login $origin.")
            .setView(box)
            .setPositiveButton("Buka dan simpan", null) // klik dipasang sesudah show supaya salah sandi tidak menutup dialog
            .setNegativeButton("Batal", null)
            .create()
        dialog.setOnDismissListener {
            if (current === dialog) current = null
            if (!decided) {
                gate.mute(origin, username, SystemClock.elapsedRealtime())
                busy = false
            }
        }
        showSecure(dialog)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val text = field.text
            val chars = CharArray(text.length)
            text.getChars(0, text.length, chars, 0)
            text.clear() // kolom dikosongkan segera; yang hidup tinggal salinan CharArray yang di-wipe di bawah
            if (chars.isEmpty()) {
                chars.fill('\u0000')
                Toast.makeText(activity, "Kata sandi utama kosong.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            io.execute {
                val result = try {
                    VaultHolder.unlockChars(activity, chars)
                } finally {
                    chars.fill('\u0000')
                }
                val cls = if (result == Vault.UnlockResult.Unlocked) {
                    VaultHolder.get(activity).entries()
                        ?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
                } else {
                    null
                }
                main.post {
                    if (activity.isFinishing || activity.isDestroyed) {
                        busy = false
                        return@post
                    }
                    when (result) {
                        Vault.UnlockResult.Unlocked -> {
                            decided = true
                            dialog.dismiss()
                            when (cls) {
                                is CaptureClass.Same -> {
                                    busy = false
                                    Toast.makeText(activity, "Sudah tersimpan sama persis di brankas.", Toast.LENGTH_SHORT).show()
                                }
                                // user sudah setuju simpan; kalau ternyata bentrok password, tanya perbarui secara eksplisit
                                is CaptureClass.Update -> showConfirm(origin, username, candidate, cls)
                                else -> save(origin, username, candidate, CaptureClass.New)
                            }
                        }
                        Vault.UnlockResult.WrongPassword -> {
                            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                            Toast.makeText(activity, "Kata sandi utama salah.", Toast.LENGTH_SHORT).show()
                        }
                        else -> {
                            decided = true
                            dialog.dismiss()
                            busy = false
                            Toast.makeText(activity, "Brankas tidak bisa dibuka.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    private fun save(origin: String, username: String, candidate: CaptureCandidate, cls: CaptureClass) {
        io.execute {
            val vault = VaultHolder.get(activity)
            val result = when (cls) {
                is CaptureClass.Update -> vault.update(
                    cls.entry.id, cls.entry.title, origin, username, candidate.password, cls.entry.notes,
                )
                else -> vault.add(CaptureClassify.titleFor(origin), origin, username, candidate.password, "")
            }
            main.post {
                busy = false
                if (activity.isFinishing || activity.isDestroyed) return@post
                val text = when (result) {
                    is Vault.EditResult.Saved -> "Tersimpan di brankas."
                    is Vault.EditResult.Locked -> "Brankas terkunci lagi, login tidak disimpan."
                    is Vault.EditResult.Invalid -> "Tidak disimpan: ${result.reason}."
                    else -> "Gagal menyimpan ke brankas."
                }
                Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showSecure(dialog: AlertDialog) {
        // FLAG_SECURE di jendela dialog sendiri sebelum tampil: screenshot/thumbnail prompt dan kolom master diblokir
        dialog.window?.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        current = dialog
        dialog.show()
    }

    private companion object {
        // Keadaan proses, bukan per activity: mute/pending/petunjuk bertahan melewati activity yang dibuat ulang,
        // tetap hanya di memori dan tidak pernah ditulis disk.
        val pending = PendingUsernames()
        val gate = CapturePromptGate()
        var hintShown = false
    }
}
