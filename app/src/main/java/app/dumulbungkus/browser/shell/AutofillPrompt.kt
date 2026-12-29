package app.dumulbungkus.browser.shell

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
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
 * v0.36.407: bar native "Isi password" muncul saat field login/password fokus (sinyal fokus dari skrip capture, tanpa
 * nilai dan tanpa tahu entri — bar netral juga saat vault terkunci, jadi keberadaan akun tidak bocor; vault belum
 * dibuat = bar tidak muncul). Ketuk bar = alur menu yang sama (unlock/pemilih baru sesudah ketukan user). Pemilih
 * TIDAK pernah muncul sendiri dari sinyal fokus: sinyal itu bisa dipalsukan halaman lewat jembatan, jadi dialog modal
 * + oracle keberadaan akun dari sinyal fokus ditolak sadar. Penyamaran/http/iframe ditolak sebelum bar (host + sini).
 *
 * Origin dari `VaultOrigin.of(web.url)` (bukan pageUrl), dicek ulang tepat sebelum probe dan tepat sebelum isi:
 * tab/WebView yang sama, bukan penyamaran, masih tampil ([Host.tapOk]), origin masih persis. Skrip isi sendiri mulai
 * dengan cek `location.origin`. Halaman pindah origin selagi pemilih/unlock tampil = batal (menumpang
 * `capturePageMoved`). Toast hasil singkat tanpa password, berhasil maupun gagal.
 */
internal class AutofillPrompt(
    private val activity: AppCompatActivity,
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
    // v0.36.569 (NB-M1): generasi alur, naik tiap klaim baru dan tiap alur diakhiri dari luar
    // (pageMoved/shutdown). Callback probe/isi/loadEntries basi membawa generasi lama dan dibuang,
    // tidak bisa melepas klaim alur baru atau mengisi entri lama.
    private var generation = 0L
    private var pendingOrigin: String? = null
    private var pendingTab: Long = 0L
    private var bar: LinearLayout? = null
    private var barLabel: TextView? = null
    private var barOrigin: String? = null
    private var barTab: Long = 0L // v0.36.692: bar terikat tab asal sinyal fokus; label basi di tab lain tidak boleh diketuk
    private var barDismissedOrigin: String? = null
    private var transitions = 0
    private var transitionsSince = 0L
    private var mutedUntil = 0L
    private var hideLater: Runnable? = null

    /** Ketukan bar "Isi password" (v0.36.413: menu tidak lagi punya item ini). Penolakan penyamaran/http terjadi sebelum master password diminta. */
    fun start() {
        if (barOrigin != null && barTab != host.tabKey) {
            hideBar() // label bar dari tab lain: sembunyikan, jangan mulai alur dari konteks yang salah baca
            return
        }
        if (activity.isFinishing || activity.isDestroyed || busy || unlock.flowBusy || unlock.isShowing) return
        if (!host.tapOk()) return // v0.36.407: Beranda menutupi/activity pause = diam, bukan pemilih sia-sia
        if (host.incognito) {
            toast(activity.getString(R.string.br_autofill_off_incognito))
            return
        }
        val origin = host.web.url?.let { VaultOrigin.of(it) }
        if (origin == null) {
            toast(activity.getString(R.string.br_autofill_https_only))
            return
        }
        if (!VaultHolder.get(activity).exists()) {
            toast(activity.getString(R.string.br_autofill_no_vault))
            return
        }
        if (!unlock.tryClaimFlow()) return // M7: alur capture sedang jalan (termasuk fase tanpa dialog)
        busy = true
        val gen = ++generation
        pendingOrigin = origin
        pendingTab = host.tabKey
        loadEntries(origin, gen)
    }

    /**
     * Bar native di atas bar bawah browser; dibuat sekali, awalnya sembunyi. Ketuk = [start], X = sembunyi sampai blur/pindah.
     * v0.36.411: kartu membulat melayang (jarak tepi dipasang BrowserActivity), judul + domain dua baris (domain dipotong dari depan),
     * tombol X seluas 48dp.
     */
    fun barView(): View {
        bar?.let { return it }
        val l = BrowserPanels.Look(activity)
        val title = TextView(activity).apply {
            text = activity.getString(R.string.br_autofill_bar_title)
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(l.ink)
            maxLines = 1
        }
        val domain = TextView(activity).apply {
            textSize = 12f
            setTextColor(l.ink)
            alpha = 0.7f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START // v0.36.711: domain terdaftar di ujung tetap kelihatan
        }
        val texts = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(domain)
        }
        val label = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(16), l.px(10), l.px(8), l.px(10))
            l.pressable(this)
            contentDescription = activity.getString(R.string.br_autofill_bar_title)
            addView(l.icon(R.drawable.ic_lock, l.ink), l.lp(l.px(20), l.px(20)))
            addView(texts, l.lp(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = l.px(12) })
            setOnClickListener { start() }
        }
        val close = l.icon(R.drawable.ic_close, l.ink).apply {
            contentDescription = activity.getString(R.string.br_autofill_hide_bar)
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener {
                barDismissedOrigin = barOrigin
                hideBar()
            }
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(l.variant)
                cornerRadius = l.px(16).toFloat()
            }
            clipToOutline = true // riak ketukan tidak keluar dari sudut membulat
            elevation = l.px(8).toFloat()
            visibility = View.GONE
            addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(close, l.lp(l.px(48), l.px(48)))
        }.also { bar = it; barLabel = domain }
    }

    /** Domain tanpa skema untuk teks ke user (bar, pemilih, toast), supaya seragam. */
    private fun shown(origin: String): String = origin.removePrefix("https://")

    private fun hideBar() {
        bar?.visibility = View.GONE
        barOrigin = null
        barTab = 0L
    }

    /**
     * Sinyal fokus field login dari halaman (origin https kanonik dari sourceOrigin, main-frame, tab aktif, bukan
     * penyamaran — dicek host sebelum sampai sini; di sini dicek ulang lawan alamat tab aktif). Hanya bar netral yang
     * tampil: sesi vault tidak dibaca/disentuh sama sekali sebelum user mengetuk bar (exists() cuma cek berkas).
     */
    fun onLoginFocus(origin: String) {
        if (activity.isFinishing || activity.isDestroyed || busy || unlock.flowBusy || unlock.isShowing) return
        if (host.incognito || !host.tapOk()) return
        if (host.web.url?.let { VaultOrigin.of(it) } != origin) return
        if (!VaultHolder.get(activity).exists()) return
        hideLater?.let { main.removeCallbacks(it) }
        hideLater = null
        if (barDismissedOrigin == origin || SystemClock.elapsedRealtime() < mutedUntil) return
        if (barOrigin == origin && bar?.visibility == View.VISIBLE) {
            barTab = host.tabKey // fokus origin sama di tab lain: bar yang sama kini milik tab ini
            return
        }
        if (!allowTransition()) return
        barOrigin = origin
        barTab = host.tabKey
        barLabel?.text = shown(origin)
        bar?.visibility = View.VISIBLE
    }

    /** Rem kedip: laporan fokus/blur bisa dipalsukan halaman; transisi berlebihan = bar diam semenit. */
    private fun allowTransition(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - transitionsSince > 10_000L) {
            transitionsSince = now
            transitions = 0
        }
        if (++transitions > 10) {
            mutedUntil = now + 60_000L
            hideBar()
            return false
        }
        return true
    }

    /** Field login kehilangan fokus ke bukan-field-login: bar sembunyi, penolakan bar berakhir. */
    fun onLoginBlur() {
        if (bar?.visibility != View.VISIBLE) {
            barDismissedOrigin = null
            return
        }
        val r = Runnable {
            hideLater = null
            if (allowTransition()) hideBar()
            barDismissedOrigin = null
        }
        hideLater = r
        main.postDelayed(r, 250L) // pindah field/SPA mengganti field tidak mengedipkan bar
    }

    /** Halaman pindah: pemilih/unlock untuk origin lain batal; origin sama (multi-langkah) lanjut. */
    fun pageMoved(url: String?) {
        if (url?.let { VaultOrigin.of(it) } != barOrigin) {
            hideBar()
            barDismissedOrigin = null
        }
        val origin = pendingOrigin ?: return
        if (busy && url?.let { VaultOrigin.of(it) } != origin) {
            unlock.dismiss() // onCancel unlock (kalau tampil) ikut finish generasi itu; finish kedua aman
            finishCurrent()
        }
    }

    fun shutdown() {
        hideLater?.let { main.removeCallbacks(it) }
        hideBar()
        unlock.dismiss()
        finishCurrent()
        io.shutdown()
    }

    /** Konteks alur masih persis: tab sama, bukan penyamaran, masih tampil, origin halaman masih sama. */
    private fun contextStill(origin: String): Boolean =
        !host.incognito && host.tapOk() && host.tabKey == pendingTab &&
            host.web.url?.let { VaultOrigin.of(it) } == origin

    private fun loadEntries(origin: String, gen: Long) {
        io.execute {
            // v0.36.569 (NB-L6): exception IO tetap memposting pelepasan klaim, flowBusy tidak bocor
            val entries = try {
                VaultHolder.get(activity).entries()
            } catch (_: Exception) {
                main.post { finish(gen) }
                return@execute
            }
            main.post {
                if (activity.isFinishing || activity.isDestroyed || !busy || gen != generation) return@post
                if (!contextStill(origin)) {
                    finish(gen) // tab/origin berganti selagi baca entri: unlock/pemilih tidak muncul di konteks salah
                    toast(activity.getString(R.string.br_autofill_page_changed))
                    return@post
                }
                if (entries == null) {
                    unlock.showUnlock(
                        io,
                        activity.getString(R.string.br_autofill_unlock_msg, shown(origin)),
                        activity.getString(R.string.br_autofill_unlock_btn),
                        onUnlocked = { if (gen == generation) loadEntries(origin, gen) },
                        onCancel = { finish(gen) },
                    )
                } else {
                    showPicker(origin, AutofillFill.matching(entries, origin), gen)
                }
            }
        }
    }

    private fun showPicker(origin: String, matches: List<VaultEntry>, gen: Long) {
        if (matches.isEmpty()) {
            finish(gen)
            toast(activity.getString(R.string.br_autofill_none_for, shown(origin)))
            return
        }
        val labels = matches.map { e ->
            val who = PromptText.oneLine(e.username).ifEmpty { activity.getString(R.string.br_autofill_no_username) }
            val title = PromptText.oneLine(e.title)
            if (title.isNotEmpty()) "$who — $title" else who
        }.toTypedArray()
        var decided = false
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_autofill_picker_title, shown(origin)))
            .setItems(labels) { _, which ->
                decided = true
                if (gen == generation) probeThenFill(origin, matches[which], gen)
            }
            .setNegativeButton(activity.getString(R.string.br_browser_cancel), null)
            .create()
        if (!unlock.showSecure(dialog) { if (!decided) finish(gen) }) finish(gen)
    }

    private fun probeThenFill(origin: String, entry: VaultEntry, gen: Long) {
        if (!VaultHolder.get(activity).isOpen()) { // H3: picker ditinggal melewati auto-lock
            finish(gen)
            toast(activity.getString(R.string.br_autofill_locked_again))
            return
        }
        val web = checkedWeb(origin) ?: run {
            finish(gen)
            toast(activity.getString(R.string.br_autofill_page_changed))
            return
        }
        web.evaluateJavascript(AutofillFill.probeScript(origin)) { raw ->
            if (activity.isFinishing || activity.isDestroyed || !busy || gen != generation) return@evaluateJavascript
            val mode = AutofillFill.parseResult(raw)
            val script = mode?.let { AutofillFill.fillScript(origin, it, entry.username, entry.password) }
            if (script == null) {
                finish(gen)
                toast(
                    when (mode) {
                        AutofillMode.AMBIGUOUS -> activity.getString(R.string.br_autofill_ambiguous)
                        AutofillMode.ORIGIN_MISMATCH -> activity.getString(R.string.br_autofill_page_changed)
                        else -> activity.getString(R.string.br_autofill_no_form)
                    },
                )
                return@evaluateJavascript
            }
            val web2 = checkedWeb(origin)
            if (web2 == null) {
                finish(gen)
                toast(activity.getString(R.string.br_autofill_page_changed))
                return@evaluateJavascript
            }
            web2.evaluateJavascript(script) { rawFill ->
                // NB-M1: callback isi basi tidak melepas klaim alur baru dan tidak menembak toast basi
                if (!finish(gen)) return@evaluateJavascript
                if (activity.isFinishing || activity.isDestroyed) return@evaluateJavascript
                toast(
                    when (AutofillFill.parseResult(rawFill)) {
                        AutofillMode.OK -> activity.getString(R.string.br_autofill_filled_for, shown(origin))
                        AutofillMode.AMBIGUOUS -> activity.getString(R.string.br_autofill_ambiguous)
                        AutofillMode.ORIGIN_MISMATCH -> activity.getString(R.string.br_autofill_page_changed)
                        else -> activity.getString(R.string.br_autofill_fill_fail)
                    },
                )
            }
        }
    }

    /**
     * WebView aktif kalau semua syarat masih persis; null = batal isi. v0.36.560 (H3): vault wajib masih
     * terbuka (cek tanpa touch) — snapshot picker tidak boleh diisi sesudah auto-lock. Dicek sebelum probe
     * dan lagi sebelum isi karena dua-duanya lewat sini.
     */
    private fun checkedWeb(origin: String): WebView? {
        if (!VaultHolder.get(activity).isOpen()) return null
        if (host.incognito || !host.tapOk() || host.tabKey != pendingTab) return null
        val web = host.web
        if (web.url?.let { VaultOrigin.of(it) } != origin) return null
        return web
    }

    /** Akhiri alur [gen]; true hanya kalau alur itu memang pemegang klaim sekarang (NB-M1). */
    private fun finish(gen: Long): Boolean {
        if (!busy || gen != generation) return false // callback basi tidak melepas klaim alur baru/capture
        busy = false
        pendingOrigin = null
        unlock.releaseFlow() // M7: lepaskan busy bersama
        return true
    }

    /** Akhiri alur yang sedang jalan dari luar (pageMoved/shutdown) dan basi-kan callbacknya. */
    private fun finishCurrent() {
        generation++
        if (!busy) return
        busy = false
        pendingOrigin = null
        unlock.releaseFlow()
    }

    private fun toast(text: String) {
        BrowserToast.makeText(activity, text, Toast.LENGTH_SHORT).show()
    }

}
