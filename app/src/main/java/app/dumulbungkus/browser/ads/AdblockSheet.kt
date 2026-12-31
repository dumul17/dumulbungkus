package app.dumulbungkus.browser.ads

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import app.dumulbungkus.browser.shell.BrowserToast
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdFirstParty
import app.dumulbungkus.adblock.AdPrefs
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.adblock.PickSidik
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.shell.FbSkeleton
import app.dumulbungkus.browser.tools.BrowserTools
import app.dumulbungkus.browser.tools.DiagReport
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NetLog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import org.json.JSONTokener

/**
 * v0.36.253: isi panel Adblock, "Sapuan di halaman ini", dan "Diagnosa iklan melayang", dipindah apa adanya dari
 * [BrowserActivity]. Keadaan halaman dibaca lewat [Page]; pemilih elemen iklan tetap di Activity.
 */
internal class AdblockSheet(private val activity: AppCompatActivity, private val page: Page) {

    interface Page {
        val web: WebView
        val pageUrl: String
        val pageHost: String
        val onStart: Boolean
        val incognito: Boolean
        var lastBlockedPopup: String?
        /** v0.36.574 (BV2): mode pasangan [lastBlockedPopup], ditangkap bersama alamatnya saat sheet dibangun. */
        val lastBlockedPopupIncognito: Boolean
        fun startPickAd()
        /** v0.36.574 (BV2): [incognito] pasangan alamat saat sheet dibangun, bukan global saat diklik. */
        fun openBlocked(url: String, incognito: Boolean): Boolean
        fun info(msg: String)
    }

    private val web get() = page.web
    private val pageUrl get() = page.pageUrl
    private val pageHost get() = page.pageHost
    private val onStart get() = page.onStart
    private var lastBlockedPopup: String?
        get() = page.lastBlockedPopup
        set(value) { page.lastBlockedPopup = value }

    private fun startPickAd() = page.startPickAd()
    private fun pickInfo(msg: String) = page.info(msg)

    /**
     * v0.36.656 (M5): memori adblock per situs yang lahir dari tab penyamaran tidak lagi diam-diam permanen.
     * Di tab biasa [then] langsung jalan; di penyamaran user harus menyetujui penyimpanan permanennya dulu.
     * Mencabut izin/pengecualian yang sudah ada tidak lewat sini: menghapus simpanan selalu aman.
     */
    private fun confirmPermanent(incognito: Boolean, msgRes: Int, host: String, then: () -> Unit) {
        if (!incognito) { then(); return }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_ad_permanent_title))
            .setMessage(activity.getString(msgRes, host))
            .setPositiveButton(activity.getString(R.string.br_ad_permanent_save)) { _, _ -> then() }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
            .show()
    }

    /** v0.36.67: apa saja yang disapu penyapu otomatis di halaman ini, dengan tombol untuk mengurungkan semuanya. */
    private fun showSweepLog() {
        web.evaluateJavascript("(function(){var s=window.__dumulSweep;return s?JSON.stringify({n:s.n,log:s.log}):''})()") { raw ->
            val txt = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: Exception) {
                null
            }
            if (txt.isNullOrEmpty()) {
                pickInfo(activity.getString(R.string.br_sweep_inactive))
                return@evaluateJavascript
            }
            val o = try {
                JSONObject(txt)
            } catch (_: Exception) {
                null
            }
            val n = o?.optInt("n") ?: 0
            val log = o?.optJSONArray("log")
            val lines = ArrayList<String>()
            if (log != null) for (i in 0 until log.length()) {
                // v0.36.485: alasan sapuan dari JS diterjemahkan hanya untuk dialog ini; log JS (Diagnosa) tidak diubah
                val line = log.optString(i)
                val why = when (line.substringBefore(": ")) {
                    "penanda" -> activity.getString(R.string.br_sweep_why_marker)
                    "label" -> activity.getString(R.string.br_sweep_why_label)
                    "lapisan" -> activity.getString(R.string.br_sweep_why_layer)
                    "spanduk melayang" -> activity.getString(R.string.br_sweep_why_banner)
                    else -> null
                }
                lines.add(if (why == null) line else why + line.substring(line.indexOf(": ")))
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.br_sweep_title_count, n))
                .setMessage(if (lines.isEmpty()) activity.getString(R.string.br_sweep_empty) else lines.joinToString("\n"))
                .setPositiveButton(activity.getString(R.string.br_undo_all)) { _, _ ->
                    web.evaluateJavascript("window.__dumulSweepUndo?window.__dumulSweepUndo():0") { r ->
                        BrowserToast.makeText(activity, activity.getString(R.string.br_sweep_undone, r ?: "0"), Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(activity.getString(R.string.br_close), null)
                .show()
        }
    }

    /** v0.36.432: satu pintu `evaluateJavascript` untuk daftar "Disembunyikan di halaman ini" (RegistryRatchetTest: AdblockSheet 4→5). */
    private fun evalTop(code: String, done: (String?) -> Unit) {
        web.evaluateJavascript(code) { done(it) }
    }

    /**
     * v0.36.432 (UI Aturan iklan saya, patch A): daftar elemen yang disembunyikan skrip di halaman ini, bukan daftar aturan mentah.
     * Ketuk satu untuk mengembalikannya (beserta kotak pembungkus yang ikut disembunyikan).
     * v0.36.433 (patch B): "Selalu di [host]" menyimpan pengecualian permanen per situs ([AdBlock.setKeep]); [onKeepChanged] memberi tahu
     * panel supaya memasang ulang skrip dan memuat ulang halaman saat ditutup. v0.36.434 (patch C): yang disembunyikan aturan CSS ikut tercantum dan bisa dikembalikan/dikecualikan permanen.
     */
    private fun showHiddenHere(host: String, incognito: Boolean, onKeepChanged: () -> Unit) {
        evalTop(AdBlock.hiddenListJs()) { raw ->
            val txt = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: Exception) {
                null
            }
            val arr = try {
                if (txt.isNullOrEmpty()) null else org.json.JSONArray(txt)
            } catch (_: Exception) {
                null
            }
            if (arr == null || arr.length() == 0) {
                MaterialAlertDialogBuilder(activity)
                    .setTitle(activity.getString(R.string.br_hidden_here))
                    .setMessage(
                        activity.getString(R.string.br_hidden_empty),
                    )
                    .setPositiveButton(activity.getString(R.string.br_close), null)
                    .show()
                return@evalTop
            }
            val labels = Array(arr.length()) { i ->
                val o = arr.optJSONObject(i)
                val t = if (o?.optInt("g") == 1) activity.getString(R.string.br_hidden_image) else o?.optString("t").orEmpty()
                val src = when (o?.optString("s")) {
                    "sweep" -> activity.getString(R.string.br_hidden_src_sweep)
                    "collapse" -> activity.getString(R.string.br_hidden_src_collapse)
                    "fbbox" -> activity.getString(R.string.br_hidden_src_fbbox)
                    "push" -> activity.getString(R.string.br_hidden_src_push)
                    else -> activity.getString(R.string.br_hidden_src_css)
                }
                "[" + src + "] " + o?.optString("d").orEmpty() + if (t.isEmpty()) "" else "\n" + t
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.br_hidden_title_count, arr.length()))
                .setItems(labels) { _, i ->
                    val key = arr.optJSONObject(i)?.optString("k").orEmpty()
                    fun restoreNow(done: String) {
                        evalTop(AdBlock.hiddenRestoreJs(i)) { r ->
                            BrowserToast.makeText(activity, done.replace("%n", r ?: "0"), Toast.LENGTH_SHORT).show()
                            showHiddenHere(host, incognito, onKeepChanged)
                        }
                    }
                    val dlg = MaterialAlertDialogBuilder(activity)
                        .setTitle(activity.getString(R.string.br_hidden_restore_title))
                        .setMessage(
                            labels[i] + "\n\n" + if (key.isEmpty() || host.isEmpty()) {
                                activity.getString(R.string.br_hidden_restore_msg_plain)
                            } else {
                                activity.getString(R.string.br_hidden_restore_msg, host)
                            },
                        )
                        .setPositiveButton(activity.getString(R.string.br_restore)) { _, _ -> restoreNow(activity.getString(R.string.br_hidden_restored, "%n")) }
                        .setNegativeButton(activity.getString(R.string.br_cancel)) { _, _ -> showHiddenHere(host, incognito, onKeepChanged) }
                        .setOnCancelListener { showHiddenHere(host, incognito, onKeepChanged) }
                    if (key.isNotEmpty() && host.isNotEmpty()) {
                        dlg.setNeutralButton(activity.getString(R.string.br_hidden_always, host)) { _, _ ->
                            confirmPermanent(incognito, R.string.br_ad_permanent_keep_msg, host) {
                                if (AdBlock.setKeep(activity, host, key, true)) {
                                    onKeepChanged()
                                    restoreNow(activity.getString(R.string.br_hidden_restored_keep, "%n", host))
                                } else {
                                    BrowserToast.makeText(activity, activity.getString(R.string.br_hidden_keep_full), Toast.LENGTH_SHORT).show()
                                    showHiddenHere(host, incognito, onKeepChanged)
                                }
                            }
                        }
                    }
                    dlg.show()
                }
                .setNeutralButton(activity.getString(R.string.br_hidden_restore_all)) { _, _ ->
                    evalTop(AdBlock.hiddenUndoAllJs()) { r ->
                        BrowserToast.makeText(activity, activity.getString(R.string.br_hidden_undone_all, r ?: "0"), Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton(activity.getString(R.string.br_close), null)
                .show()
        }
    }

    /** v0.36.433 (patch B): daftar pengecualian sembunyi di [host]; ketuk satu untuk mencabutnya (elemen itu boleh disembunyikan lagi sesudah muat ulang). */
    private fun showKeepList(host: String, onKeepChanged: () -> Unit) {
        val keys = AdBlock.keepFor(host)
        if (keys.isEmpty()) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_keep_none, host), Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_keep_title_count, host, keys.size))
            .setItems(keys.toTypedArray()) { _, i ->
                MaterialAlertDialogBuilder(activity)
                    .setTitle(activity.getString(R.string.br_keep_revoke_title))
                    .setMessage(keys[i] + activity.getString(R.string.br_keep_revoke_msg, host))
                    .setPositiveButton(activity.getString(R.string.br_keep_revoke)) { _, _ ->
                        AdBlock.setKeep(activity, host, keys[i], false)
                        onKeepChanged()
                        showKeepList(host, onKeepChanged)
                    }
                    .setNegativeButton(activity.getString(R.string.br_cancel)) { _, _ -> showKeepList(host, onKeepChanged) }
                    .setOnCancelListener { showKeepList(host, onKeepChanged) }
                    .show()
            }
            .setNegativeButton(activity.getString(R.string.br_close), null)
            .show()
    }

    /**
     * v0.36.68: Adblock sebagai panel layar penuh ([AdblockPanel]) seperti Bookmark/Riwayat: tiap fitur punya ikon, penjelasan singkat,
     * dan saklar (atau panah kalau membuka layar lain). Saklar tidak memuat ulang satu per satu; halaman dimuat ulang sekali saat panel ditutup.
     */
    fun show() {
        val incognito = page.incognito // v0.36.656 (M5): mode ditangkap saat panel dibuka, bukan dibaca ulang saat saklar diketuk
        val host = AdBlock.hostOf(pageUrl)
        fun allowed() = host.isNotEmpty() && AdBlock.isAllowed(host)
        var needReload = false
        var keepDirty = false // v0.36.433: pengecualian sembunyi berubah: skrip dipasang ulang sebelum muat ulang
        val keepChanged = { keepDirty = true; needReload = true }
        // v0.36.465: hanya saklar global; izin per situs, aturan, pengecualian, daftar host, dan tanda popup tidak disentuh
        fun resetPlan(): List<AdblockPanel.Setting> {
            fun toggle(title: String, now: Boolean, def: Boolean, set: (Boolean) -> Unit) =
                AdblockPanel.Setting(title, AdblockPanel.onOff(activity, now), AdblockPanel.onOff(activity, def)) { set(def) }
            val modes = arrayOf(activity.getString(R.string.br_mode_off), activity.getString(R.string.br_mode_204), "404", "JSON []", "JSON {}")
            return AdblockPanel.resetPlan(
                listOf(
                    toggle(activity.getString(R.string.br_adblock), AdBlock.enabled, AdPrefs.DEFAULT_ENABLED) { AdBlock.setEnabled(activity, it) },
                    toggle(activity.getString(R.string.br_ad_hide_elements_short), AdBlock.cosmetic, AdPrefs.DEFAULT_COSMETIC) { AdBlock.setCosmetic(activity, it) },
                    toggle(activity.getString(R.string.br_ad_nav_guard_short), AdBlock.navGuard, AdPrefs.DEFAULT_NAV_GUARD) { AdBlock.setNavGuard(activity, it) },
                    toggle(activity.getString(R.string.br_ad_wod_short), AdBlock.wodPersist, AdPrefs.DEFAULT_WOD_PERSIST) { AdBlock.setWodPersist(activity, it) },
                    toggle(activity.getString(R.string.br_ad_hide_av1), FrameRef.hideAv1, FrameRef.DEFAULT_HIDE_AV1) { FrameRef.setHideAv1(activity, it) },
                    toggle(activity.getString(R.string.br_ad_sweep), AdBlock.sweep, AdPrefs.DEFAULT_SWEEP) { AdBlock.setSweep(activity, it) },
                    toggle(activity.getString(R.string.br_ad_strict_video_short), AdBlock.strictVideo, AdPrefs.DEFAULT_STRICT_VIDEO) { AdBlock.setStrictVideo(activity, it) },
                    toggle(activity.getString(R.string.br_ad_worker_short), AdBlock.workerGuard, AdPrefs.DEFAULT_WORKER_GUARD) { AdBlock.setWorkerGuard(activity, it) },
                    toggle(activity.getString(R.string.br_ad_ws_short), AdBlock.wsGuard, AdPrefs.DEFAULT_WS_GUARD) { AdBlock.setWsGuard(activity, it) },
                    toggle(activity.getString(R.string.br_ad_rum_short), AdBlock.rumGuard, AdPrefs.DEFAULT_RUM_GUARD) { AdBlock.setRumGuard(activity, it) },
                    toggle(activity.getString(R.string.br_ad_youtube_short), AdBlock.youtubeAds, AdPrefs.DEFAULT_YOUTUBE_ADS) { AdBlock.setYoutubeAds(activity, it) },
                    AdblockPanel.Setting(activity.getString(R.string.br_ad_empty_short), modes[AdBlock.emptyMode], modes[AdPrefs.DEFAULT_EMPTY_MODE]) {
                        AdBlock.setEmptyMode(activity, AdPrefs.DEFAULT_EMPTY_MODE)
                    },
                    toggle(activity.getString(R.string.br_ad_diag_short), AdBlock.diagNet, AdPrefs.DEFAULT_DIAG_NET) { AdBlock.setDiagNet(activity, it) },
                    toggle(activity.getString(R.string.br_ad_list_test_short), AdBlock.listTest, AdPrefs.DEFAULT_LIST_TEST) { AdBlock.setListTest(activity, it); HostWatch.clear() },
                ),
            )
        }
        AdblockPanel.show(
            activity,
            footer = {
                AdblockPanel.Footer(activity.getString(R.string.br_ad_reset_footer), resetPlan().isNotEmpty()) { c ->
                    val plan = resetPlan()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(activity.getString(R.string.br_reset_title))
                        .setMessage(
                            AdblockPanel.resetLines(plan) +
                                activity.getString(R.string.br_ad_reset_note),
                        )
                        .setPositiveButton(activity.getString(R.string.br_restore)) { _, _ ->
                            plan.forEach { it.apply() }
                            AdBlock.installFrames(web)
                            needReload = true
                            c.refresh()
                        }
                        .setNegativeButton(activity.getString(R.string.br_cancel), null)
                        .show()
                }
            },
            status = {
                AdblockPanel.Status(
                    on = AdBlock.enabled && !allowed(),
                    headline = when {
                        !AdBlock.enabled -> activity.getString(R.string.br_ad_status_off)
                        allowed() -> activity.getString(R.string.br_ad_status_allowed, host)
                        else -> activity.getString(R.string.br_ad_status_blocked, AdBlock.blockedOnPage.get())
                    },
                    sub = when {
                        !AdBlock.enabled -> activity.getString(R.string.br_ad_status_sub_off)
                        host.isEmpty() -> activity.getString(R.string.br_no_page)
                        else -> host
                    },
                )
            },
            build = {
                val on = AdBlock.enabled
                val utama = ArrayList<AdblockPanel.Row>()
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = activity.getString(R.string.br_adblock),
                        desc = activity.getString(R.string.br_ad_desc),
                        checked = on,
                        defaultChecked = AdPrefs.DEFAULT_ENABLED,
                    ) { c ->
                        AdBlock.setEnabled(activity, !AdBlock.enabled)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                if (host.isNotEmpty()) {
                    utama.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_public,
                            title = activity.getString(R.string.br_ad_allow_host, host),
                            desc = activity.getString(if (incognito) R.string.br_ad_allow_host_desc_incognito else R.string.br_ad_allow_host_desc),
                            checked = allowed(),
                            enabled = on,
                        ) { c ->
                            val apply = {
                                AdBlock.setAllowed(activity, host, !allowed())
                                AdBlock.installFrames(web)
                                needReload = true
                                c.refresh()
                            }
                            // menyalakan izin dari penyamaran = simpanan permanen baru; mematikannya hanya menghapus
                            if (allowed()) apply() else confirmPermanent(incognito, R.string.br_ad_permanent_allow_msg, host, apply)
                        },
                    )
                }
                // v0.36.28: sembunyikan elemen iklan dengan CSS punya saklar sendiri (lebih mungkin salah sembunyi daripada blokir host)
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_code,
                        title = activity.getString(R.string.br_ad_cosmetic),
                        desc = activity.getString(R.string.br_ad_cosmetic_desc),
                        checked = AdBlock.cosmetic,
                        defaultChecked = AdPrefs.DEFAULT_COSMETIC,
                        enabled = on,
                    ) { c ->
                        AdBlock.setCosmetic(activity, !AdBlock.cosmetic)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.50: tahan pengalihan halaman utama dari skrip (klik video yang langsung melempar ke situs lain)
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_block,
                        title = activity.getString(R.string.br_ad_nav_guard),
                        desc = activity.getString(R.string.br_ad_nav_guard_desc),
                        checked = AdBlock.navGuard,
                        defaultChecked = AdPrefs.DEFAULT_NAV_GUARD,
                        enabled = on,
                    ) { c ->
                        AdBlock.setNavGuard(activity, !AdBlock.navGuard)
                        c.refresh()
                    },
                )

                // v0.36.447: WOD adaptif: situs yang terbukti membuka popup berlebih diingat; opsi ini hanya soal berapa lama
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_history,
                        title = activity.getString(R.string.br_ad_wod),
                        desc = activity.getString(R.string.br_ad_wod_desc),
                        checked = AdBlock.wodPersist,
                        defaultChecked = AdPrefs.DEFAULT_WOD_PERSIST,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWodPersist(activity, !AdBlock.wodPersist)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.62: saklar AV1 (sejak v0.36.61 selalu disembunyikan): H.264 ringan didekode tapi file lebih besar, AV1 sebaliknya
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_videocam,
                        title = activity.getString(R.string.br_ad_hide_av1),
                        desc = activity.getString(R.string.br_ad_hide_av1_desc),
                        checked = FrameRef.hideAv1,
                        defaultChecked = FrameRef.DEFAULT_HIDE_AV1,
                    ) { c ->
                        FrameRef.setHideAv1(activity, !FrameRef.hideAv1)
                        needReload = true
                        c.refresh()
                    },
                )

                val ketat = ArrayList<AdblockPanel.Row>()
                // v0.36.67: sapu iklan otomatis (heuristik; bawaan mati)
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_cleaning,
                        title = activity.getString(R.string.br_ad_sweep),
                        desc = activity.getString(R.string.br_ad_sweep_desc),
                        checked = AdBlock.sweep,
                        defaultChecked = AdPrefs.DEFAULT_SWEEP,
                        enabled = on,
                    ) { c ->
                        AdBlock.setSweep(activity, !AdBlock.sweep)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.84: blokir SDK iklan video IMA (preroll); bawaan mati karena bisa membuat pemutar sebagian situs macet
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_play_arrow,
                        title = activity.getString(R.string.br_ad_strict_video),
                        desc = activity.getString(R.string.br_ad_strict_video_desc),
                        checked = AdBlock.strictVideo,
                        defaultChecked = AdPrefs.DEFAULT_STRICT_VIDEO,
                        enabled = on,
                    ) { c ->
                        AdBlock.setStrictVideo(activity, !AdBlock.strictVideo)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.86: fetch di Web Worker (blob:) ikut digagalkan untuk host iklan; eksperimental, bawaan mati
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_memory,
                        title = activity.getString(R.string.br_ad_worker),
                        desc = activity.getString(R.string.br_ad_worker_desc),
                        checked = AdBlock.workerGuard,
                        defaultChecked = AdPrefs.DEFAULT_WORKER_GUARD,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWorkerGuard(activity, !AdBlock.workerGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.406: WebSocket/EventSource ke host pelacak ditolak (vonis kuat saja); eksperimental, bawaan mati
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_link,
                        title = activity.getString(R.string.br_ad_ws_short),
                        desc = activity.getString(R.string.br_ad_ws_desc),
                        checked = AdBlock.wsGuard,
                        defaultChecked = AdPrefs.DEFAULT_WS_GUARD,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWsGuard(activity, !AdBlock.wsGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.430 (adblock adaptif, patch 6): layanan pelaporan error, RUM, rekaman sesi, dan analitik produk pihak ketiga; bawaan mati
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_bar_chart,
                        title = activity.getString(R.string.br_ad_rum),
                        desc = activity.getString(R.string.br_ad_rum_desc),
                        checked = AdBlock.rumGuard,
                        defaultChecked = AdPrefs.DEFAULT_RUM_GUARD,
                        enabled = on,
                    ) { c ->
                        AdBlock.setRumGuard(activity, !AdBlock.rumGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.502: saklar opt-in iklan YouTube (set-constant + json-prune hanya youtube.com); bawaan mati
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_play_arrow,
                        title = activity.getString(R.string.br_ad_youtube),
                        desc = activity.getString(R.string.br_ad_youtube_desc),
                        checked = AdBlock.youtubeAds,
                        defaultChecked = AdPrefs.DEFAULT_YOUTUBE_ADS,
                        enabled = on,
                    ) { c ->
                        AdBlock.setYoutubeAds(activity, !AdBlock.youtubeAds)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.71: jawab kosong permintaan iklan milik situs sendiri. v0.36.120: ketuk membuka pilihan bentuk jawaban
                // beserta penjelasannya (dulu berputar satu per satu tanpa keterangan), dan teksnya umum, bukan satu situs.
                val modes = arrayOf(activity.getString(R.string.br_mode_off), activity.getString(R.string.br_mode_204), "404", "JSON []", "JSON {}")
                val modeInfo = arrayOf(
                    activity.getString(R.string.br_mode_off_info),
                    activity.getString(R.string.br_mode_204_info),
                    activity.getString(R.string.br_mode_404_info),
                    activity.getString(R.string.br_mode_json_list_info),
                    activity.getString(R.string.br_mode_json_obj_info),
                )
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_close,
                        title = activity.getString(R.string.br_ad_empty),
                        desc = activity.getString(R.string.br_ad_empty_desc),
                        value = modes[AdBlock.emptyMode],
                        defaultValue = modes[AdPrefs.DEFAULT_EMPTY_MODE],
                        enabled = on,
                    ) { c ->
                        MaterialAlertDialogBuilder(activity)
                            .setTitle(activity.getString(R.string.br_ad_empty_shape))
                            .setSingleChoiceItems(modeInfo, AdBlock.emptyMode) { d, which ->
                                if (which != AdBlock.emptyMode) {
                                    AdBlock.setEmptyMode(activity, which)
                                    needReload = true
                                }
                                d.dismiss()
                                c.refresh()
                            }
                            .setNegativeButton(activity.getString(R.string.br_cancel), null)
                            .show()
                    },
                )

                val here = ArrayList<AdblockPanel.Row>()
                if (host.isNotEmpty()) {
                    // v0.36.60: tandai iklan dengan satu ketukan
                    here.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_flag,
                            title = activity.getString(R.string.br_pick_ad),
                            desc = activity.getString(R.string.br_ad_pick_desc),
                            enabled = on,
                        ) { c ->
                            needReload = false // memuat ulang sekarang akan menghapus halaman yang mau ditandai
                            c.close()
                            startPickAd()
                        },
                    )
                    // v0.36.432: daftar yang disembunyikan di halaman ini, ketuk untuk mengembalikan
                    here.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_view_list,
                            title = activity.getString(R.string.br_hidden_here),
                            desc = activity.getString(R.string.br_ad_hidden_desc),
                            enabled = on,
                        ) { showHiddenHere(host, incognito, keepChanged) },
                    )
                    val kn = AdBlock.keepFor(host).size
                    if (kn > 0) {
                        here.add(
                            AdblockPanel.Row(
                                icon = R.drawable.ic_flag,
                                title = activity.getString(R.string.br_ad_keep_host, host),
                                desc = activity.getString(R.string.br_ad_keep_desc),
                                value = "$kn",
                            ) { showKeepList(host, keepChanged) },
                        )
                    }
                    if (AdBlock.sweep) {
                        here.add(
                            AdblockPanel.Row(
                                icon = R.drawable.ic_description,
                                title = activity.getString(R.string.br_sweep_here),
                                desc = activity.getString(R.string.br_ad_sweep_here_desc),
                            ) { showSweepLog() },
                        )
                    }
                }
                lastBlockedPopup?.let { u ->
                    val uIncognito = page.lastBlockedPopupIncognito // v0.36.574 (BV2): pasangan alamat+mode ditangkap bersama
                    here.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_open_in_new,
                            title = activity.getString(R.string.br_ad_blocked_popup),
                            desc = activity.getString(R.string.br_ad_blocked_popup_desc),
                            value = AdBlock.hostOf(u).ifEmpty { "?" },
                        ) { c ->
                            // v0.36.567: tab penuh beda mode = tidak terbuka; alamat ditahan jangan dibuang, menu ini jalan pulangnya
                            // v0.36.574 (BV2): dibuka dengan mode pasangannya; pasangan global hanya dibuang kalau masih pasangan ini
                            if (page.openBlocked(u, uIncognito) && lastBlockedPopup == u && page.lastBlockedPopupIncognito == uIncognito) lastBlockedPopup = null
                            needReload = false
                            c.close()
                        },
                    )
                }
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_swap_vert,
                        title = activity.getString(R.string.br_ad_netlog),
                        desc = activity.getString(R.string.br_ad_netlog_desc),
                    ) { BrowserTools.showNetLog(activity, pageHost) },
                )
                // v0.36.85: diagnostik: catat panggilan JS (Worker, beacon, XHR, ...) ke log jaringan
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_search,
                        title = activity.getString(R.string.br_ad_diag_net),
                        desc = activity.getString(R.string.br_ad_diag_net_desc),
                        checked = AdBlock.diagNet,
                        defaultChecked = AdPrefs.DEFAULT_DIAG_NET,
                        enabled = on,
                    ) { c ->
                        AdBlock.setDiagNet(activity, !AdBlock.diagNet)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.49: laporan struktur halaman + host jaringan, disalin ke papan klip supaya bisa ditempel ke chat
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_travel_explore,
                        title = activity.getString(R.string.br_ad_diag),
                        desc = activity.getString(R.string.br_ad_diag_desc),
                    ) { adReport() },
                )

                val rules = ArrayList<AdblockPanel.Row>()
                // v0.36.60: aturan sendiri (v0.36.77: satu daftar; impor menggabung ke sini)
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_view_list,
                        title = activity.getString(R.string.br_my_rules),
                        desc = activity.getString(R.string.br_ad_my_rules_desc),
                        value = "${AdRules.userCount}",
                    ) { AdRulesDialogs(activity) { AdBlock.installFrames(web) }.showMyRules() },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_refresh,
                        title = activity.getString(R.string.br_ad_import_rules),
                        desc = activity.getString(R.string.br_ad_import_rules_desc),
                    ) { c -> AdRulesDialogs(activity) { AdBlock.installFrames(web) }.importRulesFromClipboard { c.refresh() } },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_open_in_new,
                        title = activity.getString(R.string.br_ad_export_rules),
                        desc = activity.getString(R.string.br_ad_export_rules_desc),
                    ) { AdRulesDialogs(activity).exportUserRules() },
                )
                // v0.36.44: daftar host iklan yang jauh lebih luas, diunduh sekali dari internet (bawaan hanya ~170 host)
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = if (AdBlock.extraCount > 0) activity.getString(R.string.br_ad_extra_update) else activity.getString(R.string.br_ad_extra_download),
                        desc = activity.getString(R.string.br_ad_extra_desc),
                        value = if (AdBlock.extraCount > 0) "${AdBlock.extraCount}" else null,
                    ) { c ->
                        BrowserToast.makeText(activity, activity.getString(R.string.br_ad_extra_downloading), Toast.LENGTH_SHORT).show()
                        AdBlock.updateExtra(activity) { n, err ->
                            BrowserToast.makeText(
                                activity,
                                if (n != null) activity.getString(R.string.br_ad_extra_updated, n) + (AdBlock.updateWarning?.let { activity.getString(R.string.br_ad_extra_failed_part, it) } ?: "") else activity.getString(R.string.br_ad_extra_update_fail, err),
                                Toast.LENGTH_LONG,
                            ).show()
                            c.refresh()
                        }
                    },
                )

                // v0.36.541: mode tes daftar host (bawaan mati) + reset daftar unduhan Peter Lowe/ABPindo
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_search,
                        title = activity.getString(R.string.br_ad_list_test),
                        desc = activity.getString(R.string.br_ad_list_test_desc),
                        checked = AdBlock.listTest,
                        defaultChecked = AdPrefs.DEFAULT_LIST_TEST,
                        enabled = on,
                    ) { c ->
                        AdBlock.setListTest(activity, !AdBlock.listTest); HostWatch.clear()
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                if (AdBlock.extraCount > 0) {
                    rules.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_refresh,
                            title = activity.getString(R.string.br_ad_extra_reset),
                            desc = activity.getString(R.string.br_ad_extra_reset_desc),
                            value = "${AdBlock.extraCount}",
                        ) { c ->
                            MaterialAlertDialogBuilder(activity)
                                .setTitle(activity.getString(R.string.br_ad_extra_reset))
                                .setMessage(activity.getString(R.string.br_ad_extra_reset_msg, AdBlock.extraCount))
                                .setPositiveButton(activity.getString(R.string.br_restore)) { _, _ ->
                                    if (AdBlock.resetExtra(activity)) {
                                        BrowserToast.makeText(activity, activity.getString(R.string.br_ad_extra_reset_done), Toast.LENGTH_LONG).show()
                                        AdBlock.installFrames(web)
                                        needReload = true
                                    } else {
                                        BrowserToast.makeText(activity, activity.getString(R.string.br_ad_extra_reset_busy), Toast.LENGTH_LONG).show()
                                    }
                                    c.refresh()
                                }
                                .setNegativeButton(activity.getString(R.string.br_cancel), null)
                                .show()
                        },
                    )
                }

                listOf(
                    AdblockPanel.Section(activity.getString(R.string.br_ad_section_main), utama),
                    AdblockPanel.Section(activity.getString(R.string.br_ad_section_strict), ketat, activity.getString(R.string.br_ad_section_strict_note)),
                    AdblockPanel.Section(activity.getString(R.string.br_ad_section_here), here),
                    AdblockPanel.Section(activity.getString(R.string.br_ad_section_rules), rules),
                )
            },
            onDismiss = {
                if (keepDirty) AdBlock.installFrames(web)
                if (needReload && !onStart && web.url != null) web.reload()
            },
        )
    }

    /**
     * v0.36.49: diagnosa iklan melayang. Ping dulu ke frame anak yang punya pemburu, tunggu sebentar, lalu ambil laporan struktur
     * halaman ([AdBlock.diagJs]), susun teksnya lewat [DiagReport]. v0.36.537: laporan ditulis jadi berkas .txt di cache/diag/
     * lalu dibagikan lewat lembar bagikan (FileProvider yang sama dengan pembaruan); gagal tulis/bagikan = salin papan klip seperti dulu.
     */
    private fun adReport() {
        val w = web
        // v0.36.656 (M6): mode+host ditangkap saat Diagnosa diketuk; pindah tab/halaman selagi menunggu membatalkan laporan,
        // supaya isi tab lain tidak ikut dan memori tab biasa tidak bocor ke laporan penyamaran (atau sebaliknya)
        val incognito = page.incognito
        val host = pageHost
        w.evaluateJavascript(AdBlock.diagPingJs(), null)
        // v0.36.656 r2: batal karena halaman/tab berubah diberi tahu, bukan diam seperti tombol rusak
        fun stale(): Boolean {
            val berubah = w !== web || page.incognito != incognito || pageHost != host
            if (berubah && !activity.isFinishing) {
                BrowserToast.makeText(activity, activity.getString(R.string.br_ad_diag_stale), Toast.LENGTH_LONG).show()
            }
            return berubah || activity.isFinishing
        }
        w.postDelayed({
            if (stale()) return@postDelayed
            w.evaluateJavascript(AdBlock.diagJs()) { raw ->
                if (stale()) return@evaluateJavascript
                val requests = if (incognito) emptyList() else NetLog.snapshot()
                val hits = DiagReport.firstParty(requests, host)
                w.evaluateJavascript(AdFirstParty.slotJs(hits.map { it.first })) { slotRaw ->
                    if (stale()) return@evaluateJavascript
                    val watch = if (incognito) emptyList() else HostWatch.snapshot() // v0.36.425: tab penyamaran tidak menampilkan memori tab biasa
                    val report = DiagReport.build(
                        url = w.url,
                        // v0.36.656 r2: memori global tab biasa (watchdog FB + navigasi) tidak ikut laporan penyamaran
                        fbReport = if (incognito) "(disembunyikan di penyamaran)" else FbSkeleton.report(),
                        jsReport = BrowserTools.decodeJsString(raw),
                        navReport = if (incognito) "(disembunyikan di penyamaran)" else AdBlock.navReport(),
                        requests = requests,
                        pageHost = host,
                        watch = watch,
                        sidik = if (incognito) "" else PickSidik.report(),
                        slots = BrowserTools.decodeJsString(slotRaw)?.split('\n') ?: emptyList(),
                        listTest = AdBlock.listTest,
                    )
                    previewReport(report, host, incognito, watch, AdBlock.listTest)
                }
            }
        }, 900)
    }

    /**
     * v0.36.656 (M6): isi laporan ditampilkan dulu; berkas baru ditulis sesudah user menekan Bagikan.
     * Batal di pratinjau = tidak ada berkas yang tertinggal di cache, termasuk dari tab penyamaran.
     */
    private fun previewReport(report: String, host: String, incognito: Boolean, watch: List<HostWatch.Row>, listTest: Boolean) {
        val msg = if (incognito) activity.getString(R.string.br_ad_diag_preview_incognito) + "\n\n" + report else report
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_ad_diag_preview_title))
            .setMessage(msg)
            .setPositiveButton(activity.getString(R.string.br_ad_diag_share_btn)) { _, _ -> shareReport(report, host, incognito) }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
        // v0.36.776: ekspor semua baris HostWatch hanya dari tab biasa dan hanya kalau ada datanya;
        // snapshot penyamaran kosong, jadi tombolnya tidak pernah muncul di sana
        if (!incognito && watch.isNotEmpty()) {
            dlg.setNeutralButton(activity.getString(R.string.br_ad_diag_export_btn)) { _, _ -> previewWatchExport(watch, listTest) }
        }
        dlg.show()
    }

    /** v0.36.537: tulis [report] jadi .txt bernama host+stempel (tanpa query) dan bagikan; berkas diag lama dibuang. */
    private fun shareReport(report: String, host: String, incognito: Boolean) {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        shareText(report, DiagReport.fileName(host, stamp, incognito))
    }

    /**
     * v0.36.776: pratinjau ekspor HostWatch sebelum berkas ditulis, sama seperti laporan: isinya semua host pihak
     * ketiga sesi ini, jadi jumlah baris dan contoh kepalanya ditunjukkan dulu, berkas baru ditulis sesudah Bagikan.
     */
    private fun previewWatchExport(watch: List<HostWatch.Row>, listTest: Boolean) {
        val csv = DiagReport.watchExport(watch, listTest = listTest)
        val contoh = csv.lineSequence().take(14).joinToString("\n")
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_ad_diag_export_title))
            .setMessage(activity.getString(R.string.br_ad_diag_export_msg, watch.size) + "\n\n" + contoh)
            .setPositiveButton(activity.getString(R.string.br_ad_diag_share_btn)) { _, _ ->
                val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                shareText(csv, DiagReport.watchFileName(stamp))
            }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
            .show()
    }

    /** Satu pintu tulis+Bagikan berkas diag ([shareReport] dan ekspor HostWatch); gagal = salin papan klip sensitif. */
    private fun shareText(report: String, name: String) {
        try {
            val dir = File(activity.cacheDir, "diag").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, name)
            file.writeText(report)
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".updates", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = if (name.endsWith(".csv")) "text/csv" else "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, activity.getString(R.string.br_ad_diag_share)))
        } catch (_: Exception) {
            // v0.36.622: fallback papan klip ditandai sensitif seperti VaultClip (pratinjau disembunyikan Android 13+)
            val clip = ClipData.newPlainText(activity.getString(R.string.br_ad_diag_clip_label), report)
            clip.description.extras = android.os.PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
            activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
            BrowserToast.makeText(activity, activity.getString(R.string.br_ad_diag_copied), Toast.LENGTH_LONG).show()
        }
    }
}
