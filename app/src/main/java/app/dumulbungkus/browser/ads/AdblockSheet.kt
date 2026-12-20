package app.dumulbungkus.browser.ads

import android.content.ClipData
import android.content.ClipboardManager
import android.webkit.WebView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.shell.FbSkeleton
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tools.BrowserTools
import app.dumulbungkus.browser.tools.DiagReport
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.storage.Prefs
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
                        Toast.makeText(activity, "${r ?: "0"} elemen dikembalikan (sapuan berhenti sampai halaman dimuat ulang)", Toast.LENGTH_LONG).show()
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
                            Toast.makeText(activity, done.replace("%n", r ?: "0"), Toast.LENGTH_SHORT).show()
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
                                Toast.makeText(activity, "Daftar pengecualian penuh", Toast.LENGTH_SHORT).show()
                                showHiddenHere(host, onKeepChanged)
                            }
                        }
                    }
                    dlg.show()
                }
                .setNeutralButton("Kembalikan semua") { _, _ ->
                    evalTop(AdBlock.hiddenUndoAllJs()) { r ->
                        Toast.makeText(activity, "${r ?: "0"} elemen dikembalikan (penyembunyi berhenti sampai halaman dimuat ulang)", Toast.LENGTH_LONG).show()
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
            Toast.makeText(activity, "Belum ada pengecualian di $host", Toast.LENGTH_SHORT).show()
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
        AdblockPanel.show(
            activity,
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
                val protect = ArrayList<AdblockPanel.Row>()
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Adblock",
                        desc = "Blokir permintaan ke host iklan dan pelacak, juga popup dari skrip. Berlaku di semua situs.",
                        checked = on,
                    ) { c ->
                        AdBlock.setEnabled(activity, !AdBlock.enabled)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                if (host.isNotEmpty()) {
                    protect.add(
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
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_code,
                        title = "Sembunyikan elemen iklan (CSS)",
                        desc = "Sembunyikan kotak iklan yang lolos dari blokir host, termasuk kotak kosong dan label \"Iklan\" yang tersisa. Kadang ikut menyembunyikan bagian situs yang bukan iklan.",
                        checked = AdBlock.cosmetic,
                        enabled = on,
                    ) { c ->
                        AdBlock.setCosmetic(activity, !AdBlock.cosmetic)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.67: sapu iklan otomatis (heuristik; bawaan mati)
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_cleaning,
                        title = "Sapu iklan otomatis (eksperimental)",
                        desc = "Cari iklan dari ciri bentuknya: ukuran baku, label Sponsored, lapisan penangkap ketukan. Bawaan mati.",
                        checked = AdBlock.sweep,
                        enabled = on,
                    ) { c ->
                        AdBlock.setSweep(activity, !AdBlock.sweep)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.84: blokir SDK iklan video IMA (preroll); bawaan mati karena bisa membuat pemutar sebagian situs macet
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_block,
                        title = "Blokir SDK iklan video (IMA)",
                        desc = "Blokir imasdk.googleapis.com, pemuat iklan preroll Google di banyak pemutar. Bawaan mati: pemutar sebagian situs ikut macet kalau SDK-nya tidak ada. Matikan atau izinkan situsnya kalau videonya tidak mau jalan.",
                        checked = AdBlock.strictVideo,
                        enabled = on,
                    ) { c ->
                        AdBlock.setStrictVideo(activity, !AdBlock.strictVideo)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.86: fetch di Web Worker (blob:) ikut digagalkan untuk host iklan; eksperimental, bawaan mati
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Saring fetch di Web Worker (eksperimental)",
                        desc = "Worker buatan halaman (blob:) tidak bisa lagi memanggil host iklan lewat fetch. Bawaan mati: membungkus worker bisa mengganggu situs yang memakai worker sendiri (pemutar, pemroses gambar). Muat ulang halaman setelah mengubah.",
                        checked = AdBlock.workerGuard,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWorkerGuard(activity, !AdBlock.workerGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.406: WebSocket/EventSource ke host pelacak ditolak (vonis kuat saja); eksperimental, bawaan mati
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Saring WebSocket dan EventSource (eksperimental)",
                        desc = "Sambungan WebSocket/EventSource ke host pelacak yang sudah dikenal ditolak dengan galat langsung, bukan gagal koneksi biasa. Bawaan mati: live chat atau skor langsung pihak ketiga bisa ikut putus, dan sebagian situs menampilkan galat. Muat ulang halaman setelah mengubah.",
                        checked = AdBlock.wsGuard,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWsGuard(activity, !AdBlock.wsGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.430 (adblock adaptif, patch 6): layanan pelaporan error, RUM, rekaman sesi, dan analitik produk pihak ketiga; bawaan mati
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Blokir analitik, pelaporan error, dan rekaman sesi",
                        desc = "Tolak layanan pihak ketiga seperti Sentry, Datadog, New Relic, LogRocket, Hotjar, dan Mixpanel (permintaan dan fetch/XHR/beacon-nya). Bawaan mati: situs yang memakai layanan itu untuk fiturnya sendiri bisa terganggu. Muat ulang halaman setelah mengubah.",
                        checked = AdBlock.rumGuard,
                        enabled = on,
                    ) { c ->
                        AdBlock.setRumGuard(activity, !AdBlock.rumGuard)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.85: diagnostik: catat panggilan JS (Worker, beacon, XHR, ...) ke log jaringan
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_search,
                        title = "Catat panggilan JS ke log jaringan (diagnostik)",
                        desc = "Tulis Worker, beacon, XHR, fetch, WebSocket, dan src/href yang diset skrip ke log jaringan sebagai baris \"JS ...\". Hanya untuk mencari tahu permintaan yang lolos dari adblock. Bawaan mati; muat ulang halamannya setelah menyalakan.",
                        checked = AdBlock.diagNet,
                        enabled = on,
                    ) { c ->
                        AdBlock.setDiagNet(activity, !AdBlock.diagNet)
                        AdBlock.installFrames(web)
                        needReload = true
                        c.refresh()
                    },
                )
                // v0.36.50: tahan pengalihan halaman utama dari skrip (klik video yang langsung melempar ke situs lain)
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_block,
                        title = "Tahan pengalihan halaman dari skrip",
                        desc = "Cegah skrip melempar halaman ke situs lain waktu video atau halaman diketuk. Yang ditahan bisa dibuka lagi dari panel ini.",
                        checked = AdBlock.navGuard,
                        enabled = on,
                    ) { c ->
                        AdBlock.setNavGuard(activity, !AdBlock.navGuard)
                        c.refresh()
                    },
                )
                // v0.36.447: WOD adaptif: situs yang terbukti membuka popup berlebih diingat; opsi ini hanya soal berapa lama
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_block,
                        title = "Ingat situs spam popup 30 hari",
                        desc = "Situs yang membuka popup berlebih dalam satu ketukan diingat, lalu popup susulannya dijinakkan sejak muat berikutnya. Mati: ingatan hanya selama app hidup. Mengganti ke mati menghapus yang tersimpan. Mode penyamaran tidak pernah mencatat. Hapus riwayat browser juga menghapusnya.",
                        checked = AdBlock.wodPersist,
                        enabled = on,
                    ) { c ->
                        AdBlock.setWodPersist(activity, !AdBlock.wodPersist)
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
                protect.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_close,
                        title = "Jawab kosong permintaan iklan situs",
                        desc = "Untuk iklan yang diminta halaman dari server situs itu sendiri (bukan dari host iklan pihak ketiga), mis. " +
                            "permintaan \"/ads\" atau \"/preroll\" milik situs video. Permintaannya tidak diblokir, tapi dijawab kosong supaya " +
                            "pemutar menganggap tidak ada iklan dan langsung memutar video. Hanya berlaku di situs yang ada di daftar " +
                            "(bawaan atau Aturan iklan saya). Ketuk untuk memilih bentuk jawaban; pemutar tiap situs mengharapkan bentuk " +
                            "berbeda, jadi kalau video masih macet atau menunggu iklan, coba bentuk lain.",
                        value = modes[AdBlock.emptyMode],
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
                        Toast.makeText(activity, "Mengunduh daftar iklan…", Toast.LENGTH_SHORT).show()
                        AdBlock.updateExtra(activity) { n, err ->
                            Toast.makeText(
                                activity,
                                if (n != null) "Daftar iklan diperbarui: $n host" + (AdBlock.updateWarning?.let { " (gagal: $it)" } ?: "") else "Gagal memperbarui daftar iklan: $err",
                                Toast.LENGTH_LONG,
                            ).show()
                            c.refresh()
                        }
                    },
                )

                // v0.36.62: saklar AV1 (sejak v0.36.61 selalu disembunyikan): H.264 ringan didekode tapi file lebih besar, AV1 sebaliknya
                val video = listOf(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_videocam,
                        title = "Sembunyikan video AV1",
                        desc = "Minta situs memakai H.264 yang ringan didekode HP. Matikan kalau mau AV1: file lebih kecil, tapi lebih berat didekode.",
                        checked = FrameRef.hideAv1,
                    ) { c ->
                        FrameRef.setHideAv1(activity, !FrameRef.hideAv1)
                        needReload = true
                        c.refresh()
                    },
                )

                // v0.36.82: privasi di luar adblock (cookie pihak ketiga, sinyal opt-out, parameter pelacak, derau sidik jari)
                val privacy = ArrayList<AdblockPanel.Row>()
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_public,
                        title = "Blokir cookie pihak ketiga",
                        desc = "Iklan dan pelacak tidak bisa menaruh cookie lewat situs lain. Situs yang iklannya diizinkan di panel ini ikut dibebaskan, begitu pula YouTube (pemutarnya butuh cookie lintas situs). Matikan kalau login atau pemutar sebuah situs rusak.",
                        checked = Privacy.block3p,
                    ) { c ->
                        Privacy.setBlock3p(activity, !Privacy.block3p)
                        Incognito.cookies(page.incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Sinyal opt-out (GPC) dan matikan API iklan",
                        desc = "Beri tahu situs lewat skrip bahwa kamu menolak dilacak, dan buang API iklan Privacy Sandbox. Header Sec-GPC tidak bisa dikirim dari WebView, jadi hanya situs yang membaca sinyal lewat skrip yang menurut.",
                        checked = Privacy.optOut,
                    ) { c ->
                        Privacy.setOptOut(activity, !Privacy.optOut)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Matikan WebRTC (cegah bocor IP)",
                        desc = "Halaman tidak bisa memakai WebRTC, jadi IP asli tidak bocor lewat STUN di balik VPN atau proxy (tab penyamaran ikut). Bawaan nyala. Matikan kalau panggilan video/suara di web (Meet, Discord, dst.) mau dipakai. Worker dan mesin ekstraktor belum tercakup.",
                        checked = Privacy.noRtc,
                    ) { c ->
                        Privacy.setNoRtc(activity, !Privacy.noRtc)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_link,
                        title = "Buang parameter pelacak di tautan",
                        desc = "utm_*, fbclid, gclid, dan sejenisnya dihapus dari tautan yang diketuk sebelum halaman dimuat. Alamat yang kamu ketik sendiri tidak diubah.",
                        checked = Privacy.stripParams,
                    ) { c ->
                        Privacy.setStripParams(activity, !Privacy.stripParams)
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_incognito,
                        title = "Acak sidik jari kanvas dan audio (eksperimental)",
                        desc = "Beri derau sangat kecil pada gambar kanvas dan audio supaya sidik jarinya berganti tiap halaman. Bawaan mati: bisa mengganggu tantangan Cloudflare atau pembaca QR. Tidak menyentuh WebGL dan font.",
                        checked = Privacy.farble,
                    ) { c ->
                        Privacy.setFarble(activity, !Privacy.farble)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = "Unduhan file tanpa tanya",
                        desc = "Situs yang kamu beri \"Jangan tanya lagi\" di dialog unduhan file. Ketuk untuk mengosongkan daftar: file dari situs itu ditanya lagi. Video, audio, dan HLS tidak pernah ditanya.",
                        value = Prefs.dlTrustCount(activity).toString(),
                    ) { c ->
                        if (Prefs.dlTrustCount(activity) > 0) {
                            Prefs.clearDlTrust(activity)
                            Toast.makeText(activity, "Daftar dikosongkan", Toast.LENGTH_SHORT).show()
                        }
                        c.refresh()
                    },
                )
                val wv = Privacy.webViewVersion(activity)
                val wvMajor = wv?.substringBefore('.')?.toIntOrNull()
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_info,
                        title = "Mesin halaman (WebView sistem)",
                        desc = if (wvMajor != null && wvMajor < 120) {
                            "Versi $wv tergolong tua: tidak lagi menerima tambalan keamanan dan sebagian situs modern rusak. Perbarui Android System WebView dari pengaturan ROM atau toko app."
                        } else {
                            "Browser mini memakai WebView sistem, jadi tambalan keamanannya mengikuti versi WebView di HP."
                        },
                        value = wv?.substringBefore('.') ?: "?",
                    ) { c -> c.refresh() },
                )

                listOf(
                    AdblockPanel.Section("Perlindungan", protect),
                    AdblockPanel.Section("Privasi", privacy),
                    AdblockPanel.Section("Di halaman ini", here),
                    AdblockPanel.Section("Aturan dan daftar", rules),
                    AdblockPanel.Section("Video", video),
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
                Toast.makeText(activity, "Laporan disalin, tempel ke chat", Toast.LENGTH_LONG).show()
            }
        }, 900)
    }

    /** Tambah halaman yang sedang dibuka ke pintasan halaman tab baru. */
}
