package app.dumulbungkus.browser.sniff

import android.net.Uri
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.page.AppLink
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.DirectLinks
import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.MediaName
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.core.Site
import app.dumulbungkus.download.DownloadHub
import app.dumulbungkus.download.DownloadLauncher
import app.dumulbungkus.download.ErrorMessages
import app.dumulbungkus.extract.DirectExtractor
import app.dumulbungkus.media.HlsChoice
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SniffHeaders
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * v0.36.270: unduhan dari halaman (tautan, blob:/data:) dan temuan pengintai ke antrean, dipindah apa adanya dari
 * [BrowserActivity]. Keadaan halaman dibaca lewat [Page]; pemilih folder, header, dan spanduk tetap di Activity.
 */
internal class HitDownloads(
    private val activity: AppCompatActivity,
    private val scope: CoroutineScope,
    private val page: Page,
) {
    interface Page {
        val web: WebView
        val pageUrl: String
        val context: TabContext
        fun nextSeq(): Int
        fun takeAutoStart(): Boolean
        fun headersFor(url: String, referer: String, halaman: String = referer): Map<String, String>
        fun pickFolder(then: () -> Unit)
        fun refresh()
    }

    private val hits = BrowserStore.hits
    private val fbTracks = BrowserStore.fbTracks

    /** v0.36.7: dialog pilih kualitas HLS yang sedang tampil (ditutup di [dismiss] supaya tidak bocor). */
    private var qualityDialog: androidx.appcompat.app.AlertDialog? = null

    /** v0.36.812 (M12): satu dialog kualitas sekali waktu; permintaan lain antre (urut datang), tidak ditumpuk dan tidak dibuang. */
    private val qualityGate = Mutex()

    /** v0.36.101: dialog tanya unduhan file dari halaman yang sedang tampil (ditutup di [dismiss]). */
    private val downloadPrompt = DownloadPrompt(activity, download = { u, d, m, l, ctx, asal -> start(u, d, m, l, ctx, asal) })

    /** v0.36.602: dialog pilihan file `.torrent` yang sedang tampil (satu sekali waktu, seperti [downloadPrompt]). */
    private var torrentDialog: androidx.appcompat.app.AlertDialog? = null
    private val torrentGate = TorrentDialogGate()

    private val inlineSaver = InlineSaver(object : InlineSaver.Host {
        override val context: android.content.Context get() = activity
        override val scope: CoroutineScope get() = this@HitDownloads.scope
        override fun alive() = !activity.isFinishing && !activity.isDestroyed
        override fun current() = page.web
        override fun folder() = SaveFolder.current(activity)
        override fun pickFolder(then: () -> Unit) = page.pickFolder(then)
        override fun folderName(uri: Uri) = SaveFolder.name(activity, uri)
        override fun runOnUi(block: () -> Unit) = activity.runOnUiThread { block() }
    })

    /**
     * Alamat unduhan biasa dari halaman (bukan temuan pengintai). v0.36.101: media (video, audio, HLS) tetap langsung masuk
     * antrean; file lain (APK, ZIP, PDF, dll.) ditanya dulu, kecuali situs halamannya sudah diberi "Jangan tanya lagi".
     * Alamat non-http(s) (blob:, data:, content:, dll.) ditolak: tidak bisa diunduh dari luar halamannya.
     */
    fun link(url: String, disposition: String? = null, mime: String? = null, length: Long = -1L, frozen: TabContext? = null, frozenPageUrl: String? = null) {
        // v0.36.682 r2: konteks (mode+gen) dan alamat halaman asal dibekukan di pintu masuk,
        // sebelum cek torrent/dialog apa pun; DownloadListener tidak membawa konteks, jadi
        // tangkapan di sini yang jadi asal, bukan tab aktif saat dialog dijawab.
        val ctx = frozen ?: page.context
        val asalUrl = frozenPageUrl ?: page.pageUrl
        val scheme = Uri.parse(url).scheme?.lowercase().orEmpty()
        if (scheme == "blob" || scheme == "data") {
            downloadInline(url, scheme, disposition, mime, length, ctx, asalUrl) // v0.36.131: tombol Export di halaman (berkas dibuat di browser)
            return
        }
        if (scheme != "http" && scheme != "https") {
            BrowserToast.makeText(activity, activity.getString(R.string.br_hit_unsupported_url), Toast.LENGTH_SHORT).show()
            return
        }
        // v0.36.602: file .torrent selalu ditanya dulu, walau situs tepercaya/media: DownloadListener tidak membawa
        // bukti ketukan, jadi skrip tidak boleh melempar user ke app torrent (atau mengunduh diam-diam) sendiri.
        if (MediaSniffer.isTorrentDownload(url, mime, disposition)) {
            showTorrentChoice(url, disposition, mime, length, ctx, asalUrl)
            return
        }
        val incog = ctx.incognito
        val site = Site.of(hostOf(asalUrl)) // situs tepercaya dinilai dari halaman asal beku, bukan tab aktif
        val direct = MediaSniffer.isMediaDownload(url, mime, disposition) || (!incog && Prefs.dlTrusted(activity, site))
        // v0.36.102: batas unduhan tanpa tanya per halaman; lewat itu (skrip yang menembakkan unduhan terus-menerus) ditanya juga
        if (direct && page.takeAutoStart()) {
            start(url, disposition, mime, length, ctx, asalUrl)
            return
        }
        downloadPrompt.show(url, disposition, mime, length, site, ctx, asalUrl)
    }

    /**
     * v0.36.131: unduhan `blob:` / `data:` (tombol Export di situs web: CSV, JSON, Markdown, dll.). Tidak ada alamat jaringan untuk
     * diantrekan: isinya dibaca dari halaman (blob, maksimal [InlineFile.BLOB_MAX_BYTES]) atau dari alamatnya (data), lalu langsung
     * ditulis ke folder simpan. Aturan tanya-dulu dan batas unduhan otomatis per halaman sama dengan unduhan biasa.
     */
    private fun downloadInline(url: String, scheme: String, disposition: String?, mime: String?, length: Long, ctx: TabContext, asalUrl: String) {
        val name = InlineFile.nameFor(disposition, mime, activity.getString(R.string.br_inline_fallback_name))
        val incog = ctx.incognito
        val site = Site.of(hostOf(asalUrl))
        // v0.36.153 (audit #17): blob hanya hidup di halaman asalnya, jadi WebView-nya dicatat sekarang (dialog tanya bisa lama dijawab,
        // tab bisa pindah di antaranya)
        val origin = page.web
        val go: () -> Unit = { if (scheme == "data") inlineSaver.saveDataUrl(url, name, incog) else inlineSaver.saveBlob(origin, url, name, incog) } // v0.36.681: mode beku ditangkap di sini
        if (!incog && Prefs.dlTrusted(activity, site) && page.takeAutoStart()) {
            go()
            return
        }
        downloadPrompt.show(url, disposition, mime, length, site, ctx, asalUrl, nameOverride = name, start = go)
    }

    /**
     * v0.36.602: pilihan file `.torrent`: lempar alamatnya ke app torrent terpasang, atau unduh filenya seperti
     * biasa. Tidak ada app torrent = toast lalu filenya diunduh, supaya klik user tidak hilang begitu saja.
     * Bungkus sendiri tidak mengunduh isi torrent-nya (bukan mesin torrent).
     */
    private fun showTorrentChoice(url: String, disposition: String?, mime: String?, length: Long, ctx: TabContext, asalUrl: String) {
        if (activity.isFinishing || activity.isDestroyed || torrentDialog?.isShowing == true) return
        // v0.36.626: skrip bisa menembakkan unduhan .torrent berulang; dialog dibatasi per host
        // (3 per menit, lalu diam 5 menit) supaya tidak jadi spam dialog sesudah user menutupnya.
        val gateHost = hostOf(asalUrl).ifEmpty { hostOf(url) }
        if (!torrentGate.allow(gateHost, System.currentTimeMillis())) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_torrent_muted), Toast.LENGTH_SHORT).show()
            return
        }
        val name = MediaSniffer.dispositionName(disposition) ?: MediaSniffer.displayName(url)
        var chosen = false // r2: hanya batal/tutup yang dihitung gerbang; pilihan user mereset hitungan
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.br_torrent_title)
            .setMessage(activity.getString(R.string.br_torrent_message, name))
            .setPositiveButton(R.string.br_torrent_open) { _, _ ->
                chosen = true; torrentGate.chosen(gateHost)
                if (!AppLink.openTorrentFile(activity, url)) {
                    BrowserToast.makeText(activity, activity.getString(R.string.br_browser_torrent_missing), Toast.LENGTH_SHORT).show()
                    start(url, disposition, mime, length, ctx, asalUrl)
                }
            }
            .setNegativeButton(R.string.br_browser_download) { _, _ -> chosen = true; torrentGate.chosen(gateHost); start(url, disposition, mime, length, ctx, asalUrl) }
            .setNeutralButton(R.string.br_browser_cancel, null)
            .create()
        dialog.setOnDismissListener {
            if (!chosen) torrentGate.dismissed(gateHost, System.currentTimeMillis())
            if (torrentDialog === dialog) torrentDialog = null
        }
        torrentDialog = dialog
        dialog.show()
    }

    fun start(url: String, disposition: String? = null, mime: String? = null, length: Long = -1L, frozen: TabContext? = null, frozenPageUrl: String? = null) {
        val ctx = frozen ?: page.context
        val asalUrl = frozenPageUrl ?: page.pageUrl
        val key = MediaSniffer.keyOf(url)
        val kind = if (MediaSniffer.classify(url) == SniffKind.HLS) SniffKind.HLS else SniffKind.VIDEO
        val h = hits[key] ?: SniffHit(url, kind, asalUrl, key, page.nextSeq()) // referer = halaman asal beku
        // v0.36.680: attachment terbukti dari DownloadListener tidak di-probe ulang (probe bisa ditolak
        // padahal unduhan aslinya sah); info listener diteruskan apa adanya ke antrean
        enqueue(listOf(h), DirectLinks.attachmentInfo(url, disposition, mime, length), ctx, asalUrl)
    }

    /**
     * Masukkan temuan ke antrean unduhan app (folder simpan, satu per satu di latar). Browser tetap terbuka: progres dan
     * Jeda/Batal lewat notifikasi dan tab Antrean. Cek link (satu permintaan Range) dilakukan di latar untuk nama dan ukuran asli.
     */
    fun enqueue(list: List<SniffHit>, attachment: ShareInfo? = null, frozen: TabContext? = null, frozenPageUrl: String? = null) {
        // konteks ditangkap sebelum pemilih folder: jawaban pemilih yang lama tidak membaca tab aktif
        val ctx = frozen ?: page.context
        val asalUrl = frozenPageUrl ?: page.pageUrl
        val folder = SaveFolder.current(activity)
        if (folder == null) {
            page.pickFolder { enqueue(list, attachment, ctx, asalUrl) }
            return
        }
        val todo = list.filter { !inQueue(it) }
        if (todo.isEmpty()) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_hit_already_queued), Toast.LENGTH_SHORT).show()
            return
        }
        val app = activity.applicationContext
        val incog = ctx.incognito // tab penyamaran: header (cookie) hanya di memori, dan unduhan tidak dicatat di Sesi
        // header diambil sekarang (utas utama): cookie paling baru, dan tersimpan untuk Cek, unduh, dan Lanjutkan
        // v0.36.25: temuan Facebook: alamat yang diantrekan memuat alamat suaranya ([DashMark]); dipasangkan sekarang (utas utama)
        val fbLinks = HashMap<String, String>()
        for (h in todo) {
            // v0.36.682 r2: header hanya diambil bila sesi asal masih sesi aktif (mode sama dan,
            // untuk penyamaran, gen sama seperti Grab; sesi B tidak meminjam cookie-nya ke unduhan
            // sesi A). Beda sesi = put TIDAK dipanggil sama sekali: put map kosong artinya hapus
            // titipan lama + aliasnya, unduhan antre/jeda ber-URL sama bisa kehilangan cookie.
            val kini = page.context
            val sesiSama = if (incog) kini.incognito && kini.gen == ctx.gen else !kini.incognito
            // v0.36.736 (M2): halaman milik temuan (dibekukan saat terlihat), bukan halaman aktif
            // saat tombol Unduh diketuk
            val halaman = h.halaman.ifEmpty { asalUrl }
            if (sesiSama) SniffHeaders.put(app, h.url, page.headersFor(h.url, h.referer.ifEmpty { halaman }, halaman), memoryOnly = incog)
            h.preparing = true
            if (h.kind == SniffKind.FBDASH) {
                val audio = HitNames.audioFor(fbTracks, h)
                if (audio == null) {
                    BrowserToast.makeText(app, app.getString(R.string.br_hit_no_audio_track), Toast.LENGTH_LONG).show()
                }
                fbLinks[h.key] = DashMark.make(h.url, audio, h.title)
            }
        }
        page.refresh()
        val keep = Prefs.keepFolders(app)
        val wifi = Prefs.wifiOnly(app)
        scope.launch {
            val extractor = DirectExtractor(rememberHeaders = { from, to ->
                // spekulatif (semua varian master): anti-destruktif, titipan antre/jeda tidak ditimpa
                SniffHeaders.rememberAlias(app, from, to, memoryOnly = incog)
            }, snapshotFor = { SniffHeaders.snapshot(app, it, memoryOnly = incog) })
            for (h in todo) {
                try {
                    var link = fbLinks[h.key] ?: h.url
                    if (h.kind == SniffKind.HLS) {
                        // v0.36.7: playlist HLS: pilih kualitas dulu; alamat yang diantrekan adalah alamat kualitas itu (berpenanda)
                        val picked = chooseHls(app, h, extractor, incog)
                        if (picked == null) {
                            withContext(Dispatchers.Main) {
                                h.preparing = false // user membatalkan: boleh dicoba lagi
                                refreshIfAlive()
                            }
                            continue
                        }
                        link = picked
                    }
                    // attachment listener hanya untuk file biasa satu ini; HLS/DASH tetap lewat Cek
                    val fromListener = attachment != null && todo.size == 1 && (h.kind == SniffKind.VIDEO || h.kind == SniffKind.AUDIO)
                    // v0.36.765: file biasa bernama generik memakai judul halaman
                    if (!fromListener && h.kind != SniffKind.HLS && h.kind != SniffKind.FBDASH && HitNames.usesTitle(h)) {
                        link = MediaName.mark(h.url, MediaName.stem(h.pageTitle, h.quality))
                    }
                    val info = if (fromListener) {
                        attachment
                    } else {
                        extractor.fetch(link)
                    }
                    withContext(Dispatchers.Main) {
                        queueOne(app, folder, link, info, keep, wifi, incog)
                        h.queuedLink = link
                        h.preparing = false
                    }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        h.preparing = false // boleh dicoba lagi
                        refreshIfAlive()
                        BrowserToast.makeText(app, app.getString(R.string.br_hit_check_fail, HitNames.name(h), ErrorMessages.from(app, e).message), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /**
     * v0.36.7: alamat HLS yang akan di-Cek untuk [h]. Playlist master: user memilih kualitas lewat [askQuality] (kalau hanya satu
     * yang bisa diunduh, langsung dipakai). Playlist media: apa adanya. Null = user membatalkan. Galat dilempar ke pemanggil.
     */
    private suspend fun chooseHls(app: android.content.Context, h: SniffHit, extractor: DirectExtractor, incog: Boolean): String? {
        val choices = extractor.hlsChoices(h.url) ?: return HlsMark.mark(h.url, hlsName(h, h.quality))
        val picked = if (choices.size == 1) choices[0] else askQuality(h, choices) ?: return null
        // Hanya kualitas terpilih yang dialiaskan ke pemilik master; ini pilihan eksplisit yang akan diantrekan,
        // jadi force: alias lama ke pemilik lain dipindah (master tanpa header = alias lama diputus), tetapi entri
        // langsung di alamat varian tetap dipertahankan. Header disaring per tujuan saat unduh, varian lintas
        // situs tidak menerima cookie master.
        SniffHeaders.rememberAlias(app, h.url, picked.variant.url, memoryOnly = incog, force = true)
        val height = picked.variant.height
        val tag = if (picked.kind != "video") picked.kind else if (height > 0) "${height}p" else h.quality
        return HlsMark.mark(picked.variant.url, hlsName(h, tag))
    }

    /** Nama file HLS: judul halaman + resolusi; "" = biarkan ekstraktor menamai dari alamat. */
    private fun hlsName(h: SniffHit, tag: String): String = if (h.pageTitle.isEmpty()) "" else MediaName.stem(h.pageTitle, tag)

    /**
     * v0.36.7: dialog pilih kualitas (terbaik di atas, sudah terpilih). Null = Batal atau dialog tertutup. Kalau browser sedang
     * ditutup atau diminimalkan (tidak ada layar untuk dialog), dipakai kualitas terbaik saja daripada unduhannya hilang.
     * v0.36.812 (M12): lewat [qualityGate]. Keadaan layar dicek sesudah giliran didapat, bukan saat mulai antre.
     */
    private suspend fun askQuality(h: SniffHit, choices: List<HlsChoice>): HlsChoice? = qualityGate.withLock {
        showQualityDialog(h, choices)
    }

    private suspend fun showQualityDialog(h: SniffHit, choices: List<HlsChoice>): HlsChoice? = withContext(Dispatchers.Main) {
        if (activity.isFinishing || activity.isDestroyed) return@withContext choices.first()
        suspendCancellableCoroutine<HlsChoice?> { cont ->
            var chosen = 0
            val labels = choices.map { it.label() }.toTypedArray()
            val dialog = MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.br_hit_choose_quality, HitNames.name(h)))
                .setSingleChoiceItems(labels, 0) { _, i -> chosen = i }
                .setPositiveButton(activity.getString(R.string.br_browser_download)) { _, _ -> if (cont.isActive) cont.resume(choices[chosen]) }
                .setNegativeButton(activity.getString(R.string.br_browser_cancel), null)
                .setOnDismissListener { if (cont.isActive) cont.resume(null) } // Batal, ketuk di luar, atau activity ditutup
                .create()
            qualityDialog = dialog
            cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
            dialog.show()
        }
    }

    /** Temuan ini sedang disiapkan, menunggu, atau berjalan di antrean. Utas utama. */
    fun inQueue(h: SniffHit): Boolean = h.inQueue(DownloadHub.inFlight().mapTo(HashSet()) { it.link })

    private fun refreshIfAlive() {
        if (!activity.isFinishing && !activity.isDestroyed) page.refresh()
    }

    /**
     * Jalan di utas utama. Tidak memakai activity (browser boleh sudah ditutup). v0.36.188 (Fase 2c): browser hanya menyerahkan
     * permintaan ke [DownloadLauncher.submitFolder]; sesi, jalur, dan antrean diurus di sana, di sini tinggal toast.
     */
    private fun queueOne(app: android.content.Context, folder: Uri, link: String, info: ShareInfo, keep: Boolean, wifi: Boolean, incognito: Boolean = false) {
        val res = DownloadLauncher.submitFolder(app, DownloadLauncher.FolderRequest(folder, link, info, keep, wifi, incognito))
        val out = res.outcome
        when (out) {
            is DownloadLauncher.Outcome.Duplicate -> {
                BrowserToast.makeText(app, R.string.queue_duplicate, Toast.LENGTH_SHORT).show()
                return
            }
            is DownloadLauncher.Outcome.Queued ->
                BrowserToast.makeText(app, app.getString(R.string.queue_added, out.waiting) + ": ${res.label}", Toast.LENGTH_SHORT).show()
            is DownloadLauncher.Outcome.Started ->
                BrowserToast.makeText(app, app.getString(R.string.br_hit_starting, res.label), Toast.LENGTH_SHORT).show()
        }
        if (res.serviceDenied) {
            BrowserToast.makeText(app, app.getString(R.string.br_hit_open_app_queue), Toast.LENGTH_LONG).show()
        }
    }

    /** Tutup dialog yang masih tampil; dipanggil dari onDestroy. */
    fun dismiss() {
        qualityDialog?.dismiss()
        qualityDialog = null
        torrentDialog?.dismiss()
        torrentDialog = null
        downloadPrompt.dismiss()
    }

    private fun hostOf(url: String): String = PageHost.of(url)
}

/**
 * v0.36.626: pagar spam dialog `.torrent` per host. r2: yang dihitung hanya dialog yang
 * dibatalkan/ditutup user (3 dalam semenit -> host didiamkan 5 menit, percobaan selama diam
 * tidak memperpanjang); user memilih buka/unduh mereset hitungan, jadi tap asli beruntun
 * tidak pernah diblokir. Murni waktu+host supaya bisa diuji tanpa Android.
 */
internal class TorrentDialogGate {
    private val dismissed = HashMap<String, ArrayDeque<Long>>()
    private val mutedUntil = HashMap<String, Long>()

    fun allow(host: String, now: Long): Boolean = now >= (mutedUntil[host] ?: 0L)

    fun dismissed(host: String, now: Long) {
        if (!allow(host, now)) return
        val q = dismissed.getOrPut(host) { ArrayDeque() }
        while (q.isNotEmpty() && now - q.first() >= WINDOW_MS) q.removeFirst()
        q.addLast(now)
        if (q.size >= MAX_PER_WINDOW) {
            mutedUntil[host] = now + MUTE_MS
            q.clear()
        }
    }

    fun chosen(host: String) {
        dismissed.remove(host)
        mutedUntil.remove(host)
    }

    companion object {
        const val MAX_PER_WINDOW = 3
        const val WINDOW_MS = 60_000L
        const val MUTE_MS = 300_000L
    }
}
