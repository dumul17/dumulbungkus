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
internal class CapturePrompt(
    private val activity: Activity,
    private val unlock: VaultUnlockDialog,
    // v0.36.692: kunci tab aktif yang sedang tampil (null = tertutup Beranda/penyamaran/belum siap);
    // alur capture terikat ke tab asal kandidat, bukan tab apa pun yang aktif saat dialog muncul
    private val activeTab: () -> Long?,
) {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false // slot terisi: dialog tampil atau klasifikasi/unlock/simpan sedang jalan
    // v0.36.569: generasi alur seperti AutofillPrompt (NB-M1) — callback IO/dialog basi tidak melepas
    // klaim alur baru dan tidak memute/menyimpan dari alur yang sudah diakhiri dari luar
    private var generation = 0L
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
        if (!gate.allowClassify(now)) return // v0.36.569 sisa M1: kandidat Same berulang tidak menyalin entri tanpa rem
        if (!unlock.tryClaimFlow()) return // M7: alur autofill sedang jalan (termasuk fase tanpa dialog)
        busy = true
        val gen = ++generation
        io.execute {
            // v0.36.561 M1: klasifikasi snapshot tanpa touch, kiriman halaman tidak memperpanjang sesi;
            // vault terkunci = null, prompt generik dulu baru unlock
            // v0.36.569 (NB-L6): exception IO tetap memposting pelepasan klaim, flowBusy tidak bocor
            val cls = try {
                vault.entriesSnapshot()?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
            } catch (_: Exception) {
                main.post { endFlow(gen) }
                return@execute
            }
            main.post {
                if (gen != generation) return@post
                if (!contextStill(tabKey)) {
                    endFlow(gen) // tab berganti/tertutup selagi klasifikasi: batal diam, bukan penolakan user
                    return@post
                }
                when (cls) {
                    is CaptureClass.Same -> endFlow(gen) // login berulang kredensial sama: diam
                    else -> {
                        if (!gate.allowPrompt(SystemClock.elapsedRealtime())) {
                            endFlow(gen)
                            return@post
                        }
                        showConfirm(tabKey, origin, username, candidate, cls, gen)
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
        endFlowCurrent()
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

    /** Akhiri alur capture [gen] dan lepaskan busy bersama (M7); true hanya pemegang klaim sekarang. */
    private fun endFlow(gen: Long): Boolean {
        if (!busy || gen != generation) return false // bukan pemegang klaim: jangan lepas milik alur lain
        busy = false
        unlock.releaseFlow()
        return true
    }

    /** Akhiri alur yang sedang jalan dari luar (dismiss/shutdown) dan basi-kan callbacknya. */
    private fun endFlowCurrent() {
        generation++
        if (!busy) return
        busy = false
        unlock.releaseFlow()
    }

    /** Konteks alur masih sah: tab asal kandidat masih tab aktif yang tampil. Redirect login/SSO di tab yang sama tetap sah. */
    private fun contextStill(tabKey: Long): Boolean =
        !activity.isFinishing && !activity.isDestroyed && activeTab() == tabKey

    /**
     * v0.36.692 r2: konteks hilang sesudah user pencet Simpan (mis. link luar membuka tab baru selagi
     * dialog tampil) wajib berkabar; diam hanya wajar sebelum dialog pertama, bukan sesudah persetujuan.
     */
    private fun batalSetelahSetuju(gen: Long) {
        if (!endFlow(gen)) return
        if (activity.isFinishing || activity.isDestroyed) return
        BrowserToast.makeText(activity, activity.getString(R.string.br_capture_save_fail), Toast.LENGTH_SHORT).show()
    }

    private fun showConfirm(tabKey: Long, origin: String, username: String, candidate: CaptureCandidate, cls: CaptureClass?, gen: Long) {
        val update = cls is CaptureClass.Update
        val title = when {
            update -> activity.getString(R.string.br_capture_update_title, origin)
            candidate.kind == CaptureKind.NEW -> activity.getString(R.string.br_capture_new_title, origin)
            else -> activity.getString(R.string.br_capture_save_title, origin)
        }
        val shownUser = PromptText.oneLine(username)
        val who = if (shownUser.isNotEmpty()) activity.getString(R.string.br_capture_username, shownUser) else ""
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
                        if (gen != generation) return@post
                        if (!contextStill(tabKey)) {
                            batalSetelahSetuju(gen)
                            return@post
                        }
                        showUnlock(tabKey, origin, username, candidate, gen)
                    }
                } else {
                    if (gen == generation) save(tabKey, origin, username, candidate, cls, gen)
                }
            }
            .setNegativeButton(activity.getString(R.string.br_capture_dont_save), null)
            .create()
        if (!unlock.showSecure(dialog) {
                if (!decided && gen == generation) {
                    // ditolak/ditutup: jangan tanya lagi origin+username ini (memori saja); slot bebas
                    gate.mute(origin, username, SystemClock.elapsedRealtime())
                    endFlow(gen)
                }
            }
        ) {
            endFlow(gen)
        }
    }

    private fun showUnlock(tabKey: Long, origin: String, username: String, candidate: CaptureCandidate, gen: Long) {
        // v0.36.405: dialog unlock bersama autofill (VaultUnlockDialog); sesudah terbuka klasifikasi jalan di IO
        unlock.showUnlock(
            io,
            activity.getString(R.string.br_capture_unlock_msg, origin),
            activity.getString(R.string.br_capture_unlock_btn),
            onUnlocked = {
                if (gen == generation && !contextStill(tabKey)) batalSetelahSetuju(gen)
                else if (gen == generation) io.execute {
                    val cls = try {
                        VaultHolder.get(activity).entriesSnapshot() // M1: sesudah unlock pun tanpa touch ekstra
                            ?.let { CaptureClassify.classify(it, origin, username, candidate.password) }
                    } catch (_: Exception) {
                        main.post { endFlow(gen) }
                        return@execute
                    }
                    main.post {
                        if (gen != generation) return@post
                        if (!contextStill(tabKey)) {
                            batalSetelahSetuju(gen)
                            return@post
                        }
                        when (cls) {
                            is CaptureClass.Same -> {
                                endFlow(gen)
                                BrowserToast.makeText(activity, activity.getString(R.string.br_capture_already_saved), Toast.LENGTH_SHORT).show()
                            }
                            // user sudah setuju simpan; kalau ternyata bentrok password, tanya perbarui secara eksplisit
                            is CaptureClass.Update -> showConfirm(tabKey, origin, username, candidate, cls, gen)
                            else -> save(tabKey, origin, username, candidate, CaptureClass.New, gen)
                        }
                    }
                }
            },
            onCancel = {
                if (gen == generation) {
                    gate.mute(origin, username, SystemClock.elapsedRealtime())
                    endFlow(gen)
                }
            },
        )
    }

    private fun save(tabKey: Long, origin: String, username: String, candidate: CaptureCandidate, cls: CaptureClass, gen: Long) {
        if (!contextStill(tabKey)) {
            batalSetelahSetuju(gen) // tab sudah berganti: jangan simpan dari konteks yang salah, tanpa mute, tapi berkabar
            return
        }
        io.execute {
            val vault = VaultHolder.get(activity)
            // NB-L6: exception simpan tetap memposting pelepasan klaim + toast gagal, bukan bocor busy
            val result = try {
                when (cls) {
                    is CaptureClass.Update -> vault.update(
                        cls.entry.id, cls.entry.title, origin, username, candidate.password, cls.entry.notes, cls.entry.updatedAt,
                    )
                    else -> vault.add(CaptureClassify.titleFor(origin), origin, username, candidate.password, "")
                }
            } catch (_: Exception) {
                null
            }
            main.post {
                if (!endFlow(gen)) return@post
                if (activity.isFinishing || activity.isDestroyed) return@post
                val text = when (result) {
                    is Vault.EditResult.Saved -> activity.getString(R.string.br_capture_saved)
                    is Vault.EditResult.SavedNotDurable -> activity.getString(R.string.br_capture_saved_not_durable)
                    is Vault.EditResult.SavedMirrorFailed -> activity.getString(R.string.vault_mirror_failed)
                    is Vault.EditResult.Locked -> activity.getString(R.string.br_capture_locked_again)
                    is Vault.EditResult.Invalid -> activity.getString(R.string.br_capture_not_saved, result.reason)
                    is Vault.EditResult.TooLarge -> activity.getString(R.string.vault_err_too_large)
                    Vault.EditResult.Stale, Vault.EditResult.NotFound, Vault.EditResult.WriteFailed, null ->
                        activity.getString(R.string.br_capture_save_fail)
                }
                val lama = result is Vault.EditResult.SavedNotDurable || result is Vault.EditResult.SavedMirrorFailed
                BrowserToast.makeText(activity, text, if (lama) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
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

/**
 * v0.36.692: teks dari halaman/entri (username, judul) yang masuk dialog native wajib satu baris bersih.
 * Karakter kontrol, format (termasuk bidi override/isolate dan zero-width), dan pemisah baris/paragraf
 * dilipat jadi satu spasi, lalu dipotong dengan elipsis. Yang disimpan tetap nilai aslinya; ini hanya
 * tampilan, supaya halaman tidak bisa menyelipkan baris perintah palsu ke prompt resmi.
 */
internal object PromptText {
    fun oneLine(raw: String, max: Int = 80): String {
        val sb = StringBuilder()
        var pendingSpace = false
        var i = 0
        while (i < raw.length) {
            // per code point, bukan per Char: karakter format di luar BMP (mis. tag U+E0041) ikut dibuang
            val cp = Character.codePointAt(raw, i)
            i += Character.charCount(cp)
            val type = Character.getType(cp)
            // isSpaceChar ikut: Character.isWhitespace saja meloloskan spasi non-breaking (U+00A0/U+2007/U+202F),
            // padahal Char.isWhitespace versi lama melipatnya
            val junk = Character.isWhitespace(cp) || Character.isSpaceChar(cp) ||
                type == Character.CONTROL.toInt() ||
                type == Character.FORMAT.toInt() || type == Character.LINE_SEPARATOR.toInt() ||
                type == Character.PARAGRAPH_SEPARATOR.toInt()
            if (junk) {
                pendingSpace = sb.isNotEmpty()
            } else {
                if (pendingSpace) sb.append(' ')
                pendingSpace = false
                sb.appendCodePoint(cp)
            }
        }
        if (sb.length <= max) return sb.toString()
        var cut = max - 1
        if (sb[cut - 1].isHighSurrogate()) cut-- // jangan belah pasangan surrogate di batas potong
        return sb.substring(0, cut).trimEnd() + "…"
    }
}
