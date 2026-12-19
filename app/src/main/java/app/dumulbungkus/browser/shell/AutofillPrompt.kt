package app.dumulbungkus.browser.shell

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.vault.AutofillFill
import app.dumulbungkus.vault.AutofillMode
import app.dumulbungkus.vault.VaultEntry
import app.dumulbungkus.vault.VaultOrigin
import app.dumulbungkus.vaultsession.VaultHolder
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.concurrent.Executors

/**
 * v0.36.405 (password manager, batch 6 autofill ketuk): alur native "Isi password" dari menu — cek penyamaran/https,
 * unlock inline bersama capture ([VaultUnlockDialog], satu slot dialog), pemilih entri origin persis (label tanpa
 * password; satu entri pun tetap lewat pemilih sebagai konfirmasi visual origin+username), lalu probe→isi lewat
 * `evaluateJavascript` ([AutofillFill]). Tidak lewat jembatan capture (satu arah itu dikunci pagar), tidak ada skrip
 * registry/`WIDE_ALLOWED` baru, clipboard tidak dipakai, tidak ada auto-submit.
 *
 * Origin dari `VaultOrigin.of(web.url)` (bukan pageUrl), dicek ulang tepat sebelum probe dan tepat sebelum isi:
 * tab/WebView yang sama, bukan penyamaran, masih tampil ([Host.tapOk]), origin masih persis. Skrip isi sendiri mulai
 * dengan cek `location.origin`. Halaman pindah origin selagi pemilih/unlock tampil = batal (menumpang
 * `capturePageMoved`). Toast hasil singkat tanpa password, berhasil maupun gagal.
 */
internal class AutofillPrompt(
    private val activity: Activity,
    private val unlock: VaultUnlockDialog,
    private val host: Host,
) {
    interface Host {
        val web: WebView
        val tabKey: Long
        val incognito: Boolean
        fun tapOk(): Boolean
    }

    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var busy = false
    private var pendingOrigin: String? = null
    private var pendingTab: Long = 0L

    /** Ketukan menu "Isi password". Penolakan penyamaran/http terjadi sebelum master password diminta. */
    fun start() {
        if (activity.isFinishing || activity.isDestroyed || busy || unlock.isShowing) return
        if (host.incognito) {
            toast("Isi password mati di tab penyamaran.")
            return
        }
        val origin = host.web.url?.let { VaultOrigin.of(it) }
        if (origin == null) {
            toast("Isi password hanya untuk situs https.")
            return
        }
        if (!VaultHolder.get(activity).exists()) {
            toast("Brankas password belum dibuat. Buat dulu di Lainnya > Password.")
            return
        }
        busy = true
        pendingOrigin = origin
        pendingTab = host.tabKey
        loadEntries(origin)
    }

    /** Halaman pindah: pemilih/unlock untuk origin lain batal; origin sama (multi-langkah) lanjut. */
    fun pageMoved(url: String?) {
        val origin = pendingOrigin ?: return
        if (busy && url?.let { VaultOrigin.of(it) } != origin) {
            unlock.dismiss()
            busy = false
            pendingOrigin = null
        }
    }

    fun shutdown() {
        unlock.dismiss()
        busy = false
        pendingOrigin = null
        io.shutdown()
    }

    private fun loadEntries(origin: String) {
        io.execute {
            val entries = VaultHolder.get(activity).entries()
            main.post {
                if (activity.isFinishing || activity.isDestroyed || !busy) return@post
                if (entries == null) {
                    unlock.showUnlock(
                        io,
                        "Masukkan kata sandi utama untuk mengisi login $origin.",
                        "Buka brankas",
                        onUnlocked = { loadEntries(origin) },
                        onCancel = { finish() },
                    )
                } else {
                    showPicker(origin, AutofillFill.matching(entries, origin))
                }
            }
        }
    }

    private fun showPicker(origin: String, matches: List<VaultEntry>) {
        if (matches.isEmpty()) {
            finish()
            toast("Tidak ada password tersimpan untuk $origin.")
            return
        }
        val labels = matches.map { e ->
            val who = e.username.ifEmpty { "(tanpa nama pengguna)" }
            if (e.title.isNotBlank()) "$who — ${e.title}" else who
        }.toTypedArray()
        var decided = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle("Isi password untuk $origin")
            .setItems(labels) { _, which ->
                decided = true
                probeThenFill(origin, matches[which])
            }
            .setNegativeButton("Batal", null)
            .create()
        if (!unlock.showSecure(dialog) { if (!decided) finish() }) finish()
    }

    private fun probeThenFill(origin: String, entry: VaultEntry) {
        val web = checkedWeb(origin) ?: run {
            finish()
            toast("Halaman berubah, pengisian dibatalkan.")
            return
        }
        web.evaluateJavascript(AutofillFill.probeScript(origin)) { raw ->
            if (activity.isFinishing || activity.isDestroyed || !busy) return@evaluateJavascript
            val mode = AutofillFill.parseResult(raw)
            val script = mode?.let { AutofillFill.fillScript(origin, it, entry.username, entry.password) }
            if (script == null) {
                finish()
                toast(
                    when (mode) {
                        AutofillMode.AMBIGUOUS -> "Form login tidak jelas, tidak diisi."
                        AutofillMode.ORIGIN_MISMATCH -> "Halaman berubah, pengisian dibatalkan."
                        else -> "Tidak ada form login yang bisa diisi di halaman ini."
                    },
                )
                return@evaluateJavascript
            }
            val web2 = checkedWeb(origin)
            if (web2 == null) {
                finish()
                toast("Halaman berubah, pengisian dibatalkan.")
                return@evaluateJavascript
            }
            web2.evaluateJavascript(script) { rawFill ->
                finish()
                if (activity.isFinishing || activity.isDestroyed) return@evaluateJavascript
                toast(
                    when (AutofillFill.parseResult(rawFill)) {
                        AutofillMode.OK -> "Terisi untuk $origin."
                        AutofillMode.AMBIGUOUS -> "Form login tidak jelas, tidak diisi."
                        AutofillMode.ORIGIN_MISMATCH -> "Halaman berubah, pengisian dibatalkan."
                        else -> "Gagal mengisi form login."
                    },
                )
            }
        }
    }

    /** WebView aktif kalau semua syarat masih persis; null = batal isi. */
    private fun checkedWeb(origin: String): WebView? {
        if (host.incognito || !host.tapOk() || host.tabKey != pendingTab) return null
        val web = host.web
        if (web.url?.let { VaultOrigin.of(it) } != origin) return null
        return web
    }

    private fun finish() {
        busy = false
        pendingOrigin = null
    }

    private fun toast(text: String) {
        Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }
}
