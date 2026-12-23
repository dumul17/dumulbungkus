package app.dumulbungkus.browser.shell

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import app.dumulbungkus.R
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
internal class CapturePrompt(private val activity: Activity, private val unlock: VaultUnlockDialog) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false // slot terisi: dialog tampil atau klasifikasi/unlock/simpan sedang jalan
    private var lockWatch: Runnable? = null

    /** Kandidat password dari [tabKey] untuk [origin] kanonik. Dipanggil di thread utama sesudah cek view aktif/penyamaran. */
    fun offer(tabKey: Long, origin: String, candidate: CaptureCandidate) {
        val now = SystemClock.elapsedRealtime()
        if (candidate.kind == CaptureKind.FOCUS || candidate.kind == CaptureKind.BLUR) return // sinyal bar autofill, bukan kandidat
        if (candidate.kind == CaptureKind.USERNAME_ONLY) {
            pending.put(tabKey, origin, candidate.username, now)
            return
        }
        if (activity.isFinishing || activity.isDestroyed || busy || unlock.flowBusy || unlock.isShowing) return
        val username = candidate.username.ifEmpty { pending.take(tabKey, origin, now) ?: "" }
        if (gate.isMuted(origin, username, now)) return
        val vault = VaultHolder.get(activity)
        if (!vault.exists()) {
            if (!hintShown) {
                hintShown = true
                BrowserToast.makeText(
                    activity,
                    activity.getString(R.string.br_capture_no_vault),
                    Toast.LENGTH_LONG,
                ).show()
            }
            return
        }
        if (!gate.canPrompt(now)) return // v0.36.561 M1: jatah prompt habis = jangan baca entri sama sekali
        if (!unlock.tryClaimFlow()) return // M7: alur autofill sedang jalan (termasuk fase tanpa dialog)
        busy = true
        io.execute {
            // v0.36.561 M1: klasifikasi snapshot tanpa touch, kiriman halaman tidak memperpanjang sesi;
            // vault terkunci = null, prompt generik dulu baru unlock
            val cls = vault.entriesSnapshot()?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
            main.post {
                if (activity.isFinishing || activity.isDestroyed) {
                    endFlow()
                    return@post
                }
                when (cls) {
                    is CaptureClass.Same -> endFlow() // login berulang kredensial sama: diam
                    else -> {
                        if (!gate.allowPrompt(SystemClock.elapsedRealtime())) {
                            endFlow()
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
        unlock.dismiss()
        endFlow()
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

    /** Akhiri alur capture dan lepaskan busy bersama (M7); aman dipanggil dua kali. */
    private fun endFlow() {
        if (!busy) return // bukan pemegang klaim: jangan lepas milik alur autofill
        busy = false
        unlock.releaseFlow()
    }

    private fun showConfirm(origin: String, username: String, candidate: CaptureCandidate, cls: CaptureClass?) {
        val update = cls is CaptureClass.Update
        val title = when {
            update -> activity.getString(R.string.br_capture_update_title, origin)
            candidate.kind == CaptureKind.NEW -> activity.getString(R.string.br_capture_new_title, origin)
            else -> activity.getString(R.string.br_capture_save_title, origin)
        }
        val who = if (username.isNotEmpty()) activity.getString(R.string.br_capture_username, username) else ""
        val msg = who + if (update) {
            activity.getString(R.string.br_capture_update_msg)
        } else {
            activity.getString(R.string.br_capture_save_msg)
        }
        var decided = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setMessage(msg)
            .setPositiveButton(if (update) activity.getString(R.string.br_capture_update_btn) else activity.getString(R.string.br_browser_save)) { _, _ ->
                decided = true
                if (cls == null) {
                    // v0.36.560 (B1): listener jalan sebelum dialog ini dismiss, slot masih terisi dialog
                    // konfirmasi sendiri — showUnlock sinkron ditolak slot dan onCancel-nya memute 24 jam.
                    // Tunda satu putaran main sesudah dismiss; busy bersama tetap dipegang selama menunggu.
                    main.post {
                        if (activity.isFinishing || activity.isDestroyed) {
                            endFlow()
                            return@post
                        }
                        showUnlock(origin, username, candidate)
                    }
                } else {
                    save(origin, username, candidate, cls)
                }
            }
            .setNegativeButton(activity.getString(R.string.br_capture_dont_save), null)
            .create()
        if (!unlock.showSecure(dialog) {
                if (!decided) {
                    // ditolak/ditutup: jangan tanya lagi origin+username ini (memori saja); slot bebas
                    gate.mute(origin, username, SystemClock.elapsedRealtime())
                    endFlow()
                }
            }
        ) {
            endFlow()
        }
    }

    private fun showUnlock(origin: String, username: String, candidate: CaptureCandidate) {
        // v0.36.405: dialog unlock bersama autofill (VaultUnlockDialog); sesudah terbuka klasifikasi jalan di IO
        unlock.showUnlock(
            io,
            activity.getString(R.string.br_capture_unlock_msg, origin),
            activity.getString(R.string.br_capture_unlock_btn),
            onUnlocked = {
                io.execute {
                    val cls = VaultHolder.get(activity).entriesSnapshot() // M1: sesudah unlock pun tanpa touch ekstra
                        ?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
                    main.post {
                        if (activity.isFinishing || activity.isDestroyed) {
                            endFlow()
                            return@post
                        }
                        when (cls) {
                            is CaptureClass.Same -> {
                                endFlow()
                                BrowserToast.makeText(activity, activity.getString(R.string.br_capture_already_saved), Toast.LENGTH_SHORT).show()
                            }
                            // user sudah setuju simpan; kalau ternyata bentrok password, tanya perbarui secara eksplisit
                            is CaptureClass.Update -> showConfirm(origin, username, candidate, cls)
                            else -> save(origin, username, candidate, CaptureClass.New)
                        }
                    }
                }
            },
            onCancel = {
                gate.mute(origin, username, SystemClock.elapsedRealtime())
                endFlow()
            },
        )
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
                endFlow()
                if (activity.isFinishing || activity.isDestroyed) return@post
                val text = when (result) {
                    is Vault.EditResult.Saved -> activity.getString(R.string.br_capture_saved)
                    is Vault.EditResult.Locked -> activity.getString(R.string.br_capture_locked_again)
                    is Vault.EditResult.Invalid -> activity.getString(R.string.br_capture_not_saved, result.reason)
                    else -> activity.getString(R.string.br_capture_save_fail)
                }
                BrowserToast.makeText(activity, text, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private companion object {
        // Keadaan proses, bukan per activity: mute/pending/petunjuk bertahan melewati activity yang dibuat ulang,
        // tetap hanya di memori dan tidak pernah ditulis disk.
        val pending = PendingUsernames()
        val gate = CapturePromptGate()
        var hintShown = false
    }
}
