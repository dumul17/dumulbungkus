package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import app.dumulbungkus.R
import app.dumulbungkus.core.MediaKind
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.Prefs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * v0.36.314 (bedah [DownloadFlow] batch 4): gerbang dialog sebelum unduhan masuk antrean ([begin], [askClash], dan jawaban
 * dialog nama bentrok/ruang/Wi-Fi/MP4) dipindah verbatim dari [DownloadFlow]. Pintu publik `DownloadFlow.clashChoose`/
 * `clashCancel`/`spaceContinue`/`spaceCancel`/`wifiChoose`/`wifiCancel`/`mp4Choose`/`mp4Cancel` tetap sebagai penerus,
 * jadi `DownloadDialogs` tidak berubah.
 *
 * Urutan dialog (ruang di `startZip`/`startFolder`, lalu MP4, nama bentrok, Wi-Fi) dan flag `mp4Asked`/`clashAsked` yang
 * mencegah dialog sama ditanya dua kali saat jawaban masuk lagi ke [begin] dipindah apa adanya. Sejak v0.36.661
 * semua dialog keputusan baru masuk lewat `dialogs.offer` (antre): persiapan unduhan B yang selesai selagi
 * dialog A menunggu tidak lagi menimpa dan menghilangkan keputusan A diam-diam; jawaban dialog mengosongkan
 * `current` dulu, jadi dialog lanjutan alur yang sama tetap tampil sesudah antrean yang lebih dulu datang.
 * `DownloadFlow.launch` tetap milik [DownloadFlow] dan masuk lewat lambda [launchNow]
 * dengan tanda tangan persis `DownloadFlow.launch`.
 */
internal class BeginGate(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val prepare: PrepareSlot,
    private val retryState: RetryState,
    private val uiScope: CoroutineScope,
    private val launchNow: (
        uri: Uri,
        info: ShareInfo,
        wifiOnly: Boolean,
        retry: RetryPlan?,
        toFolder: Boolean,
        items: List<FailedFile>?,
        ctx: ResumeCtx?,
        convertMp4: Boolean,
        clash: NameClash?,
        retryDone: RetryPlan?,
        incognito: Boolean,
    ) -> Unit,
) {
    /** Opsi "hanya Wi-Fi" aktif tapi koneksi aktif bukan Wi-Fi (data seluler): tanya dulu. Selain itu langsung jalan. */
    internal fun begin(
        uri: Uri,
        info: ShareInfo,
        retry: RetryPlan? = null,
        toFolder: Boolean = false,
        items: List<FailedFile>? = null,
        ctx: ResumeCtx? = null,
        convertMp4: Boolean = true,
        mp4Asked: Boolean = false,
        clash: NameClash? = null,
        clashAsked: Boolean = false,
        retryDone: RetryPlan? = null, // v0.36.344: kartu Unduh penuh ulang (mode zip; dialog MP4/nama bentrok khusus folder)
        incognito: Boolean = false, // v0.36.653: ditangkap StartFlow, dibawa semua dialog
    ) {
        // v0.36.24: HLS .ts ke folder akan diubah ke MP4 dan .ts dihapus: beri tahu sekali sebelum jalan
        if (toFolder && !mp4Asked && Prefs.autoMp4(this.ctx) && !Prefs.mp4Informed(this.ctx) &&
            (items?.map { it.file } ?: info.files).any { it.kind == MediaKind.HLS && it.name.endsWith(".ts", ignoreCase = true) }
        ) {
            dialogs.offer(PendingDialog.Mp4(uri, info, retry, toFolder, items, ctx, incognito)) // v0.36.661: antre, tidak menimpa dialog lain
            return
        }
        // v0.36.126: setelan nama bentrok = Tanya: periksa folder dulu, tanya hanya kalau ada file yang bentrok. Urutan dialog:
        // ruang, MP4, nama bentrok, Wi-Fi; jawabannya ikut sampai unduhan masuk antrean
        if (toFolder && !incognito && !clashAsked && NameClashSetting.chosen(this.ctx) == NameClash.ASK) { // v0.36.660: penyamaran selalu nama bebas, dialog timpa tidak ditawarkan
            askClash(uri, info, retry, items, ctx, convertMp4, incognito)
            return
        }
        val wifiOnly = Prefs.wifiOnly(this.ctx)
        if (!wifiOnly || !NetworkCheck.notOnWifi(this.ctx)) {
            launchNow(uri, info, wifiOnly, retry, toFolder, items, ctx, convertMp4, clash, retryDone, incognito)
            return
        }
        dialogs.offer(PendingDialog.Wifi(uri, info, retry, toFolder, items, ctx, convertMp4, clash, retryDone, incognito)) // v0.36.661: antre, tidak menimpa dialog lain
    }

    /**
     * v0.36.126: baca isi folder tujuan (kartu persiapan tampil), lalu tanya kalau ada file yang bentrok. Tidak ada yang bentrok =
     * lanjut tanpa dialog, dengan perilaku Otomatis (tidak ada yang perlu diputuskan).
     */
    private fun askClash(uri: Uri, info: ShareInfo, retry: RetryPlan?, items: List<FailedFile>?, ctx: ResumeCtx?, convertMp4: Boolean, incognito: Boolean) {
        uiScope.launch {
            val pid = prepare.begin(info.title, R.string.prepare_stage_folder, coroutineContext[Job])
            val clashing = try {
                withContext(Dispatchers.IO) { probe.clashingNames(uri, info, items) }
            } catch (e: CancellationException) {
                if (retryState.autoMerge?.first == uri) retryState.autoMerge = null
                throw e
            } finally {
                prepare.end(pid)
            }
            if (clashing.isEmpty()) {
                begin(uri, info, retry, true, items, ctx, convertMp4, mp4Asked = true, clash = NameClash.AUTO, clashAsked = true, incognito = incognito)
            } else {
                dialogs.offer(PendingDialog.Clash(uri, info, retry, items, ctx, convertMp4, clashing.size, clashing.take(3), incognito)) // v0.36.156: tidak menimpa dialog lain
            }
        }
    }

    /** Jawaban dialog nama bentrok: [choice] berlaku untuk unduhan ini saja (setelan Opsi tidak berubah). */
    fun clashChoose(d: PendingDialog.Clash, choice: NameClash) {
        dialogs.current = null
        begin(d.uri, d.info, d.retry, true, d.items, d.ctx, d.convertMp4, mp4Asked = true, clash = choice, clashAsked = true, incognito = d.incognito)
    }

    /** Batal dari dialog nama bentrok (mode folder: folder pilihan user tidak pernah dihapus). */
    fun clashCancel(d: PendingDialog.Clash) {
        dialogs.current = null
        if (retryState.autoMerge?.first == d.uri) retryState.autoMerge = null
    }

    // ---------- keputusan dari dialog ----------

    fun spaceContinue(d: PendingDialog.Space) {
        dialogs.current = null
        begin(d.uri, d.info, d.retry, d.toFolder, ctx = d.ctx, retryDone = d.retryDone, incognito = d.incognito)
    }

    fun spaceCancel(d: PendingDialog.Space) {
        dialogs.current = null
        if (retryState.autoMerge?.first == d.uri) retryState.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) probe.discardEmptyZip(d.uri)
    }

    /** [wifiOnly] true = tunggu Wi-Fi; false = pakai data seluler untuk unduhan ini saja. */
    fun wifiChoose(d: PendingDialog.Wifi, wifiOnly: Boolean) {
        dialogs.current = null
        launchNow(d.uri, d.info, wifiOnly, d.retry, d.toFolder, d.items, d.ctx, d.convertMp4, d.clash, d.retryDone, d.incognito)
    }

    /** [convert] true = Lanjut dan diingat (tidak ditanya lagi); false = unduhan ini saja tanpa ubah ke MP4. */
    fun mp4Choose(d: PendingDialog.Mp4, convert: Boolean) {
        dialogs.current = null
        if (convert) Prefs.setMp4Informed(ctx, true)
        begin(d.uri, d.info, d.retry, d.toFolder, d.items, d.ctx, convertMp4 = convert, mp4Asked = true, incognito = d.incognito)
    }

    /** Batal dari dialog MP4 (hanya mode folder, folder pilihan user tidak pernah dihapus). */
    fun mp4Cancel(d: PendingDialog.Mp4) {
        dialogs.current = null
        if (retryState.autoMerge?.first == d.uri) retryState.autoMerge = null
    }

    fun wifiCancel(d: PendingDialog.Wifi) {
        dialogs.current = null
        if (retryState.autoMerge?.first == d.uri) retryState.autoMerge = null
        // folder pilihan user jangan pernah dihapus; hanya zip kosong buatan pemilih lokasi yang dibuang
        if (!d.toFolder) probe.discardEmptyZip(d.uri)
    }
}
