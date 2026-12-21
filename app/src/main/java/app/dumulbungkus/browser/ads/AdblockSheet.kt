package app.dumulbungkus.browser.ads

import android.content.ClipData
import android.content.ClipboardManager
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdPrefs
import app.dumulbungkus.adblock.AdRules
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
        fun startPickAd()
        fun openBlocked(url: String)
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

    /** v0.36.67: apa saja yang disapu penyapu otomatis di halaman ini, dengan tombol untuk mengurungkan semuanya. */
    private fun showSweepLog() {
        web.evaluateJavascript("(function(){var s=window.__dumulSweep;return s?JSON.stringify({n:s.n,log:s.log}):''})()") { raw ->
            val txt = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: Exception) {
                null
            }
            if (txt.isNullOrEmpty()) {
                pickInfo("Penyapu tidak aktif di halaman ini (situs diizinkan, halaman dikecualikan, atau belum selesai dimuat).")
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
            if (log != null) for (i in 0 until log.length()) lines.add(log.optString(i))
            MaterialAlertDialogBuilder(activity)
                .setTitle("Sapuan di halaman ini ($n)")
                .setMessage(if (lines.isEmpty()) "Belum ada elemen yang disapu di halaman ini." else lines.joinToString("\n"))
                .setPositiveButton("Urungkan semua") { _, _ ->
                    web.evaluateJavascript("window.__dumulSweepUndo?window.__dumulSweepUndo():0") { r ->
                        BrowserToast.makeText(activity, "${r ?: "0"} elemen dikembalikan (sapuan berhenti sampai halaman dimuat ulang)", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Tutup", null)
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
    private fun showHiddenHere(host: String, onKeepChanged: () -> Unit) {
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
                    .setTitle("Disembunyikan di halaman ini")
                    .setMessage(
                        "Belum ada elemen yang disembunyikan di halaman ini (atau halamannya belum selesai dimuat).",
                    )
                    .setPositiveButton("Tutup", null)
                    .show()
                return@evalTop
            }
            val labels = Array(arr.length()) { i ->
                val o = arr.optJSONObject(i)
                val t = o?.optString("t").orEmpty()
                "[" + o?.optString("s").orEmpty() + "] " + o?.optString("d").orEmpty() + if (t.isEmpty()) "" else "\n" + t
            }
            MaterialAlertDialogBuilder(activity)
                .setTitle("Disembunyikan di halaman ini (${arr.length()})")
                .setItems(labels) { _, i ->
                    val key = arr.optJSONObject(i)?.optString("k").orEmpty()
                    fun restoreNow(done: String) {
                        evalTop(AdBlock.hiddenRestoreJs(i)) { r ->
                            BrowserToast.makeText(activity, done.replace("%n", r ?: "0"), Toast.LENGTH_SHORT).show()
                            showHiddenHere(host, onKeepChanged)
                        }
                    }
                    val dlg = MaterialAlertDialogBuilder(activity)
                        .setTitle("Kembalikan elemen ini?")
                        .setMessage(
                            labels[i] + "\n\n" + if (key.isEmpty() || host.isEmpty()) {
                                "Muncul lagi sampai halaman dimuat ulang. Elemen ini tidak punya id atau kelas, jadi tidak bisa dijadikan pengecualian permanen."
                            } else {
                                "\"Kembalikan\": muncul lagi sampai halaman dimuat ulang.\n\"Selalu di $host\": tidak disembunyikan lagi di situs ini (elemen dengan ciri sama: tag, id, kelas)."
                            },
                        )
                        .setPositiveButton("Kembalikan") { _, _ -> restoreNow("%n elemen dikembalikan") }
                        .setNegativeButton("Batal") { _, _ -> showHiddenHere(host, onKeepChanged) }
                        .setOnCancelListener { showHiddenHere(host, onKeepChanged) }
                    if (key.isNotEmpty() && host.isNotEmpty()) {
                        dlg.setNeutralButton("Selalu di $host") { _, _ ->
                            if (AdBlock.setKeep(activity, host, key, true)) {
                                onKeepChanged()
                                restoreNow("%n elemen dikembalikan; di $host tidak disembunyikan lagi (berlaku sesudah muat ulang)")
                            } else {
                                BrowserToast.makeText(activity, "Daftar pengecualian penuh", Toast.LENGTH_SHORT).show()
                                showHiddenHere(host, onKeepChanged)
                            }
                        }
                    }
                    dlg.show()
                }
                .setNeutralButton("Kembalikan semua") { _, _ ->
                    evalTop(AdBlock.hiddenUndoAllJs()) { r ->
                        BrowserToast.makeText(activity, "${r ?: "0"} elemen dikembalikan (penyembunyi berhenti sampai halaman dimuat ulang)", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Tutup", null)
                .show()
        }
    }

    /** v0.36.433 (patch B): daftar pengecualian sembunyi di [host]; ketuk satu untuk mencabutnya (elemen itu boleh disembunyikan lagi sesudah muat ulang). */
    private fun showKeepList(host: String, onKeepChanged: () -> Unit) {
        val keys = AdBlock.keepFor(host)
        if (keys.isEmpty()) {
            BrowserToast.makeText(activity, "Belum ada pengecualian di $host", Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Pengecualian di $host (${keys.size})")
            .setItems(keys.toTypedArray()) { _, i ->
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Cabut pengecualian ini?")
                    .setMessage(keys[i] + "\n\nElemen dengan ciri ini boleh disembunyikan lagi di $host sesudah halaman dimuat ulang.")
                    .setPositiveButton("Cabut") { _, _ ->
                        AdBlock.setKeep(activity, host, keys[i], false)
                        onKeepChanged()
                        showKeepList(host, onKeepChanged)
                    }
                    .setNegativeButton("Batal") { _, _ -> showKeepList(host, onKeepChanged) }
                    .setOnCancelListener { showKeepList(host, onKeepChanged) }
                    .show()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    /**
     * v0.36.68: Adblock sebagai panel layar penuh ([AdblockPanel]) seperti Bookmark/Riwayat: tiap fitur punya ikon, penjelasan singkat,
     * dan saklar (atau panah kalau membuka layar lain). Saklar tidak memuat ulang satu per satu; halaman dimuat ulang sekali saat panel ditutup.
     */
    fun show() {
        val host = AdBlock.hostOf(pageUrl)
        fun allowed() = host.isNotEmpty() && AdBlock.isAllowed(host)
        var needReload = false
        var keepDirty = false // v0.36.433: pengecualian sembunyi berubah: skrip dipasang ulang sebelum muat ulang
        val keepChanged = { keepDirty = true; needReload = true }
        // v0.36.465: hanya saklar global; izin per situs, aturan, pengecualian, daftar host, dan tanda popup tidak disentuh
        fun resetPlan(): List<AdblockPanel.Setting> {
            fun toggle(title: String, now: Boolean, def: Boolean, set: (Boolean) -> Unit) =
                AdblockPanel.Setting(title, AdblockPanel.onOff(now), AdblockPanel.onOff(def)) { set(def) }
            val modes = arrayOf("Mati", "204 kosong", "404", "JSON []", "JSON {}")
            return AdblockPanel.resetPlan(
                listOf(
                    toggle("Adblock", AdBlock.enabled, AdPrefs.DEFAULT_ENABLED) { AdBlock.setEnabled(activity, it) },
                    toggle("Sembunyikan elemen iklan", AdBlock.cosmetic, AdPrefs.DEFAULT_COSMETIC) { AdBlock.setCosmetic(activity, it) },
                    toggle("Tahan pengalihan halaman", AdBlock.navGuard, AdPrefs.DEFAULT_NAV_GUARD) { AdBlock.setNavGuard(activity, it) },
                    toggle("Ingat situs spam popup", AdBlock.wodPersist, AdPrefs.DEFAULT_WOD_PERSIST) { AdBlock.setWodPersist(activity, it) },
                    toggle("Sembunyikan video AV1", FrameRef.hideAv1, FrameRef.DEFAULT_HIDE_AV1) { FrameRef.setHideAv1(activity, it) },
                    toggle("Sapu iklan otomatis", AdBlock.sweep, AdPrefs.DEFAULT_SWEEP) { AdBlock.setSweep(activity, it) },
                    toggle("Blokir SDK iklan video", AdBlock.strictVideo, AdPrefs.DEFAULT_STRICT_VIDEO) { AdBlock.setStrictVideo(activity, it) },
                    toggle("Saring fetch di Web Worker", AdBlock.workerGuard, AdPrefs.DEFAULT_WORKER_GUARD) { AdBlock.setWorkerGuard(activity, it) },
                    toggle("Saring WebSocket dan EventSource", AdBlock.wsGuard, AdPrefs.DEFAULT_WS_GUARD) { AdBlock.setWsGuard(activity, it) },
                    toggle("Blokir analitik dan rekaman sesi", AdBlock.rumGuard, AdPrefs.DEFAULT_RUM_GUARD) { AdBlock.setRumGuard(activity, it) },
                    AdblockPanel.Setting("Jawab kosong", modes[AdBlock.emptyMode], modes[AdPrefs.DEFAULT_EMPTY_MODE]) {
                        AdBlock.setEmptyMode(activity, AdPrefs.DEFAULT_EMPTY_MODE)
                    },
                    toggle("Catat panggilan JS", AdBlock.diagNet, AdPrefs.DEFAULT_DIAG_NET) { AdBlock.setDiagNet(activity, it) },
                ),
            )
        }
        AdblockPanel.show(
            activity,
            footer = {
                AdblockPanel.Footer("Kembalikan saklar Adblock ke bawaan", resetPlan().isNotEmpty()) { c ->
                    val plan = resetPlan()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Kembalikan ke bawaan?")
                        .setMessage(
                            AdblockPanel.resetLines(plan) +
                                "\n\nIzin per situs, Aturan iklan saya, pengecualian, dan daftar host tidak diubah.",
                        )
                        .setPositiveButton("Kembalikan") { _, _ ->
                            plan.forEach { it.apply() }
                            AdBlock.installFrames(web)
                            needReload = true
                            c.refresh()
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            },
            status = {
                AdblockPanel.Status(
                    on = AdBlock.enabled && !allowed(),
                    headline = when {
                        !AdBlock.enabled -> "Adblock mati"
                        allowed() -> "Iklan diizinkan di $host"
                        else -> "${AdBlock.blockedOnPage.get()} diblokir di halaman ini"
                    },
                    sub = when {
                        !AdBlock.enabled -> "Tidak ada yang diblokir di semua situs"
                        host.isEmpty() -> "Belum ada halaman yang dibuka"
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
                        title = "Adblock",
                        desc = "Blokir permintaan ke host iklan dan pelacak, juga popup dari skrip. Berlaku di semua situs.",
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
                            title = "Izinkan iklan di $host",
                            desc = "Matikan adblock hanya untuk situs ini. Situs lain tetap diblokir.",
                            checked = allowed(),
                            enabled = on,
                        ) { c ->
                            AdBlock.setAllowed(activity, host, !allowed())
                            AdBlock.installFrames(web)
                            needReload = true
                            c.refresh()
                        },
                    )
                }
                // v0.36.28: sembunyikan elemen iklan dengan CSS punya saklar sendiri (lebih mungkin salah sembunyi daripada blokir host)
                utama.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_code,
                        title = "Sembunyikan elemen iklan (CSS)",
                        desc = "Sembunyikan kotak iklan yang lolos dari blokir host, termasuk kotak kosong dan label \"Iklan\" yang tersisa. Kadang ikut menyembunyikan bagian situs yang bukan iklan.",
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
                        title = "Tahan pengalihan halaman dari skrip",
                        desc = "Cegah skrip melempar halaman ke situs lain waktu video atau halaman diketuk. Yang ditahan bisa dibuka lagi dari panel ini.",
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
                        title = "Ingat situs spam popup 30 hari",
                        desc = "Situs yang membuka popup berlebih dalam satu ketukan diingat, lalu popup susulannya dijinakkan sejak muat berikutnya. Mati: ingatan hanya selama app hidup. Mengganti ke mati menghapus yang tersimpan. Mode penyamaran tidak pernah mencatat. Hapus riwayat browser juga menghapusnya.",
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
                        title = "Sembunyikan video AV1",
                        desc = "Minta situs memakai H.264 yang ringan didekode HP. Matikan kalau mau AV1: file lebih kecil, tapi lebih berat didekode.",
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
                        title = "Sapu iklan otomatis",
                        desc = "Cari iklan dari ciri bentuknya: ukuran baku, label Sponsored, lapisan penangkap ketukan. Masih eksperimental: bisa salah menyapu bagian yang bukan iklan.",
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
                        title = "Blokir SDK iklan video (IMA)",
                        desc = "Blokir imasdk.googleapis.com, pemuat iklan preroll Google di banyak pemutar. Pemutar sebagian situs ikut macet kalau SDK-nya tidak ada. Matikan atau izinkan situsnya kalau videonya tidak mau jalan.",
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
                        title = "Saring fetch di Web Worker",
                        desc = "Worker buatan halaman (blob:) tidak bisa lagi memanggil host iklan lewat fetch. Masih eksperimental. Membungkus worker bisa mengganggu situs yang memakai worker sendiri (pemutar, pemroses gambar). Muat ulang halaman setelah mengubah.",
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
                        title = "Saring WebSocket dan EventSource",
                        desc = "Sambungan WebSocket/EventSource ke host pelacak yang sudah dikenal ditolak dengan galat langsung, bukan gagal koneksi biasa. Masih eksperimental. Live chat atau skor langsung pihak ketiga bisa ikut putus, dan sebagian situs menampilkan galat. Muat ulang halaman setelah mengubah.",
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
                        title = "Blokir analitik, pelaporan error, dan rekaman sesi",
                        desc = "Tolak layanan pihak ketiga seperti Sentry, Datadog, New Relic, LogRocket, Hotjar, dan Mixpanel (permintaan dan fetch/XHR/beacon-nya). Situs yang memakai layanan itu untuk fiturnya sendiri bisa terganggu. Muat ulang halaman setelah mengubah.",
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

                // v0.36.71: jawab kosong permintaan iklan milik situs sendiri. v0.36.120: ketuk membuka pilihan bentuk jawaban
                // beserta penjelasannya (dulu berputar satu per satu tanpa keterangan), dan teksnya umum, bukan satu situs.
                val modes = arrayOf("Mati", "204 kosong", "404", "JSON []", "JSON {}")
                val modeInfo = arrayOf(
                    "Mati\nFitur tidak dipakai. Permintaan iklan milik situs dibiarkan lewat.",
                    "204 kosong\n\"Berhasil, tapi tanpa isi\". Bentuk paling umum, coba ini dulu.",
                    "404\n\"Tidak ditemukan\". Pemutar menganggap iklannya tidak ada.",
                    "JSON []\nDaftar iklan kosong. Untuk pemutar yang mengharapkan jawaban berupa daftar.",
                    "JSON {}\nObjek kosong. Untuk pemutar yang mengharapkan jawaban berupa objek.",
                )
                ketat.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_close,
                        title = "Jawab kosong permintaan iklan situs",
                        desc = "Untuk iklan yang diminta halaman dari server situs itu sendiri (bukan dari host iklan pihak ketiga), mis. " +
                            "permintaan \"/ads\" atau \"/preroll\" milik situs video. Permintaannya tidak diblokir, tapi dijawab kosong supaya " +
                            "pemutar menganggap tidak ada iklan dan langsung memutar video. Hanya berlaku di situs yang ada di daftar " +
                            "(bawaan atau Aturan iklan saya). Ketuk untuk memilih bentuk jawaban; pemutar tiap situs mengharapkan bentuk " +
                            "berbeda, jadi kalau video masih macet atau menunggu iklan, coba bentuk lain.",
                        value = modes[AdBlock.emptyMode],
                        defaultValue = modes[AdPrefs.DEFAULT_EMPTY_MODE],
                        enabled = on,
                    ) { c ->
                        MaterialAlertDialogBuilder(activity)
                            .setTitle("Bentuk jawaban")
                            .setSingleChoiceItems(modeInfo, AdBlock.emptyMode) { d, which ->
                                if (which != AdBlock.emptyMode) {
                                    AdBlock.setEmptyMode(activity, which)
                                    needReload = true
                                }
                                d.dismiss()
                                c.refresh()
                            }
                            .setNegativeButton("Batal", null)
                            .show()
                    },
                )

                val here = ArrayList<AdblockPanel.Row>()
                if (host.isNotEmpty()) {
                    // v0.36.60: tandai iklan dengan satu ketukan
                    here.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_flag,
                            title = "Tandai iklan",
                            desc = "Ketuk satu iklan di halaman. Aturannya disimpan dan dipakai di muatan berikutnya.",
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
                            title = "Disembunyikan di halaman ini",
                            desc = "Elemen yang disembunyikan otomatis di halaman ini. Ketuk satu untuk mengembalikannya kalau salah sembunyi.",
                            enabled = on,
                        ) { showHiddenHere(host, keepChanged) },
                    )
                    val kn = AdBlock.keepFor(host).size
                    if (kn > 0) {
                        here.add(
                            AdblockPanel.Row(
                                icon = R.drawable.ic_flag,
                                title = "Pengecualian sembunyi di $host",
                                desc = "Elemen yang sudah kamu tandai \"Selalu\" supaya tidak disembunyikan lagi di situs ini. Ketuk untuk melihat atau mencabut.",
                                value = "$kn",
                            ) { showKeepList(host, keepChanged) },
                        )
                    }
                    if (AdBlock.sweep) {
                        here.add(
                            AdblockPanel.Row(
                                icon = R.drawable.ic_description,
                                title = "Sapuan di halaman ini",
                                desc = "Lihat apa saja yang disapu penyapu otomatis. Kalau ada yang salah sembunyi, urungkan dari sana.",
                            ) { showSweepLog() },
                        )
                    }
                }
                lastBlockedPopup?.let { u ->
                    here.add(
                        AdblockPanel.Row(
                            icon = R.drawable.ic_open_in_new,
                            title = "Buka popup yang diblokir",
                            desc = "Popup terakhir yang ditahan. Ketuk untuk membukanya di tab baru.",
                            value = AdBlock.hostOf(u).ifEmpty { "?" },
                        ) { c ->
                            lastBlockedPopup = null
                            needReload = false
                            c.close()
                            page.openBlocked(u)
                        },
                    )
                }
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_swap_vert,
                        title = "Log jaringan",
                        desc = "Semua permintaan halaman ini; yang diblokir merah. Ketuk satu permintaan (mis. mp4 iklan) untuk memblokir hostnya atau alamatnya.",
                    ) { BrowserTools.showNetLog(activity, pageHost) },
                )
                // v0.36.85: diagnostik: catat panggilan JS (Worker, beacon, XHR, ...) ke log jaringan
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_search,
                        title = "Catat panggilan JS ke log jaringan",
                        desc = "Tulis Worker, beacon, XHR, fetch, WebSocket, dan src/href yang diset skrip ke log jaringan sebagai baris \"JS ...\". Hanya untuk mencari tahu permintaan yang lolos dari adblock. Muat ulang halamannya setelah menyalakan.",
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
                        title = "Diagnosa iklan melayang",
                        desc = "Salin laporan struktur halaman dan host pihak ketiga ke clipboard, untuk ditempel ke chat.",
                    ) { adReport() },
                )

                val rules = ArrayList<AdblockPanel.Row>()
                // v0.36.60: aturan sendiri (v0.36.77: satu daftar; impor menggabung ke sini)
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_view_list,
                        title = "Aturan iklan saya",
                        desc = "Semua aturan sendiri (dari Tandai iklan, diketik, atau diimpor). Ketuk untuk mencari, menambah, atau menghapus satu per satu.",
                        value = "${AdRules.userCount}",
                    ) { AdRulesDialogs(activity).showMyRules() },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_refresh,
                        title = "Impor aturan dari clipboard",
                        desc = "Tambahkan adrules.json dari clipboard ke Aturan iklan saya (tanpa menggandakan), atau ganti seluruhnya. Tidak lewat internet; berlaku di muatan berikutnya.",
                    ) { c -> AdRulesDialogs(activity).importRulesFromClipboard { c.refresh() } },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_open_in_new,
                        title = "Ekspor aturan ke clipboard",
                        desc = "Salin seluruh Aturan iklan saya sebagai adrules.json, untuk cadangan atau skrip Termux aturan.",
                    ) { AdRulesDialogs(activity).exportUserRules() },
                )
                // v0.36.44: daftar host iklan yang jauh lebih luas, diunduh sekali dari internet (bawaan hanya ~170 host)
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = if (AdBlock.extraCount > 0) "Perbarui daftar host iklan" else "Unduh daftar host iklan lengkap",
                        desc = "Daftar host iklan yang jauh lebih luas dari bawaan (sekitar 170 host): Peter Lowe dan ABPindo.",
                        value = if (AdBlock.extraCount > 0) "${AdBlock.extraCount}" else null,
                    ) { c ->
                        BrowserToast.makeText(activity, "Mengunduh daftar iklan…", Toast.LENGTH_SHORT).show()
                        AdBlock.updateExtra(activity) { n, err ->
                            BrowserToast.makeText(
                                activity,
                                if (n != null) "Daftar iklan diperbarui: $n host" + (AdBlock.updateWarning?.let { " (gagal: $it)" } ?: "") else "Gagal memperbarui daftar iklan: $err",
                                Toast.LENGTH_LONG,
                            ).show()
                            c.refresh()
                        }
                    },
                )

                listOf(
                    AdblockPanel.Section("Utama", utama),
                    AdblockPanel.Section("Lebih ketat", ketat, "Bawaannya mati karena bisa mengganggu situs. Ikut mati kalau Adblock mati."),
                    AdblockPanel.Section("Di halaman ini", here),
                    AdblockPanel.Section("Aturan dan daftar", rules),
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
     * halaman ([AdBlock.diagJs]), susun teksnya lewat [DiagReport], lalu salin ke papan klip.
     */
    private fun adReport() {
        val w = web
        w.evaluateJavascript(AdBlock.diagPingJs(), null)
        w.postDelayed({
            if (w !== web || activity.isFinishing) return@postDelayed
            w.evaluateJavascript(AdBlock.diagJs()) { raw ->
                val report = DiagReport.build(
                    url = w.url,
                    fbReport = FbSkeleton.report(),
                    jsReport = BrowserTools.decodeJsString(raw),
                    navReport = AdBlock.navReport(),
                    requests = NetLog.snapshot(),
                    pageHost = pageHost,
                    watch = if (NetLog.off) emptyList() else HostWatch.snapshot(), // v0.36.425: tab penyamaran tidak menampilkan memori tab biasa
                )
                activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("diagnosa", report))
                BrowserToast.makeText(activity, "Laporan disalin, tempel ke chat", Toast.LENGTH_LONG).show()
            }
        }, 900)
    }

    /** Tambah halaman yang sedang dibuka ke pintasan halaman tab baru. */
}
