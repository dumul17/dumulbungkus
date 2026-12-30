package app.dumulbungkus.browser.sniff

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.webkit.WebView
import android.widget.BaseAdapter
import android.widget.ListView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.extract.WebGet
import app.dumulbungkus.core.formatSize
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import okhttp3.OkHttpClient
import java.util.concurrent.ExecutorService

/**
 * v0.36.271: daftar Temuan (centang banyak lalu Unduh) dan pengambilan gambar mininya, dipindah apa adanya dari
 * [BrowserActivity]. Pool, klien, dan header tetap milik Activity.
 */
internal class HitListDialog(
    private val activity: AppCompatActivity,
    private val probePool: ExecutorService,
    private val probeClient: OkHttpClient,
    private val web: () -> WebView,
    private val headersFor: (url: String, referer: String, halaman: String) -> Map<String, String>,
    private val context: () -> TabContext,
    private val enqueue: (List<SniffHit>, TabContext) -> Unit,
    private val inQueue: (SniffHit) -> Boolean,
) {
    private val hits = BrowserStore.hits

    fun show() {
        if (activity.isFinishing) return
        // terbesar dulu (yang ukurannya diketahui), lalu sisanya dari yang terbaru
        val visible = HitProbe.shown(hits.values).reversed()
        val bySize = visible.filter { it.size > 0 }.sortedByDescending { it.size } + visible.filter { it.size <= 0 }
        val list = bySize.sortedBy { if (it.kind == SniffKind.AUDIO) 1 else 0 } // v0.36.765: video dulu, lalu audio
        if (list.isEmpty()) {
            BrowserToast.makeText(activity, activity.getString(R.string.br_hit_none_detected), Toast.LENGTH_LONG).show()
            return
        }
        val ctx = context() // v0.36.658/668: konteks ditangkap saat daftar dibuka; v0.36.682 r2 ikut ke enqueue (mode+gen), bukan dibaca ulang saat tombol diketuk
        val incognito = ctx.incognito
        val adapter = HitListAdapter(
            activity,
            list,
            incognito,
            { HitNames.row(it) },
        ) { h, t ->
            val sz = if (h.size > 0) " · ${formatSize(h.size)}" else ""
            val ms = t?.durationMs ?: 0L
            val dur = if (ms > 0L) " · ${HitThumbs.durText(ms)}" else ""
            val cost = if (HitThumbs.SHOW_COST && t != null && t.bytes > 0L) activity.getString(R.string.br_hit_thumb_cost, formatSize(t.bytes)) else ""
            val why = if (HitThumbs.SHOW_COST && t != null && t.bitmap == null && t.why.isNotEmpty()) activity.getString(R.string.br_hit_no_thumb, t.why) else ""
            val note = when {
                inQueue(h) -> activity.getString(R.string.br_hit_queued_note)
                !h.kind.direct -> activity.getString(R.string.br_hit_not_downloadable)
                else -> ""
            }
            val res = if (h.qualities.isEmpty()) "" else " · ${h.qualities}"
            "${h.kind.label} · ${PageHost.of(h.url)}$res$sz$dur$cost$why$note"
        }
        // ketuk = centang; yang sudah di antrean tidak ikut tercentang. Tombol Unduh memasukkan semua yang tercentang ke antrean
        val checked = BooleanArray(list.size)
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_hit_found_title, list.size))
            .setAdapter(adapter, null)
            .setPositiveButton(activity.getString(R.string.br_browser_download), null)
            .setNeutralButton(activity.getString(R.string.br_hit_all), null)
            .setNegativeButton(activity.getString(R.string.br_browser_close), null)
            .create()
        dialog.setOnDismissListener { thumbGen++ } // pengambilan gambar yang belum mulai dibatalkan
        dialog.setOnShowListener {
            val go = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE)
            go.isEnabled = false
            // mode pilih banyak dipasang di sini: baris [HitListAdapter] adalah Checkable, ListView yang mengurus centangnya
            val lv = dialog.listView
            lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
            lv.setOnItemClickListener { _, _, i, _ ->
                checked[i] = lv.isItemChecked(i)
                val n = checked.count { it }
                go.text = if (n > 0) activity.getString(R.string.br_hit_download_count, n) else activity.getString(R.string.br_browser_download)
                go.isEnabled = n > 0
            }
            loadThumbs(list, adapter, incognito)
            go.setOnClickListener {
                val picked = list.filterIndexed { i, _ -> checked[i] }
                dialog.dismiss()
                val direct = picked.filter { it.kind.direct }
                val streams = picked.filter { !it.kind.direct }
                if (streams.isNotEmpty()) {
                    // HLS/DASH: alamatnya playlist, bukan file; belum bisa diunduh di sini
                    // v0.36.625: URL stream sering membawa token; tandai sensitif supaya pratinjau clipboard disembunyikan
                    val clip = ClipData.newPlainText("stream", streams.first().url)
                    clip.description.extras = PersistableBundle().apply {
                        putBoolean("android.content.extra.IS_SENSITIVE", true)
                    }
                    activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                    BrowserToast.makeText(activity, activity.getString(R.string.br_hit_stream_copied, streams.first().kind.label), Toast.LENGTH_LONG).show()
                }
                if (direct.isNotEmpty()) enqueue(direct, ctx)
            }
            // "Semua": centang semua yang bisa diunduh dan belum di antrean (bisa dibalik); dialog tidak ditutup
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
                val eligible = list.indices.filter { list[it].kind.direct && list[it].kind != SniffKind.HLS && !inQueue(list[it]) } // HLS satu per satu: tiap playlist master punya dialog kualitas sendiri
                val allOn = eligible.isNotEmpty() && eligible.all { checked[it] }
                for (i in eligible) {
                    checked[i] = !allOn
                    dialog.listView.setItemChecked(i, !allOn)
                }
                val n = checked.count { it }
                go.text = if (n > 0) activity.getString(R.string.br_hit_download_count, n) else activity.getString(R.string.br_browser_download)
                go.isEnabled = n > 0
            }
        }
        dialog.show()
    }

    /**
     * v0.36.26: ambil gambar mini + durasi untuk temuan video dan trek Facebook di [list] (yang belum punya hasil), di pool
     * pengukuran (dua sekaligus, urutan daftar). Hanya selagi dialog terbuka: [thumbGen] naik saat dialog ditutup dan
     * pekerjaan yang belum mulai dibuang. Tiap hasil masuk ke cache [HitThumbs], lalu daftar digambar ulang.
     */
    @Volatile
    private var thumbGen = 0

    private fun loadThumbs(list: List<SniffHit>, adapter: BaseAdapter, incognito: Boolean) {
        val gen = ++thumbGen
        HitThumbs.forgetFailed() // v0.36.65: yang gagal dicoba lagi tiap daftar dibuka
        // v0.36.658: WebGet berjalan di profil biasa; temuan penyamaran tidak boleh memakai cadangannya
        if (!incognito) WebGet.attach(activity.applicationContext, web().settings.userAgentString) // v0.36.53: cadangan lewat WebView tersembunyi kalau permintaan biasa 403
        for (h in list) {
            if (h.kind != SniffKind.VIDEO && h.kind != SniffKind.FBDASH && h.kind != SniffKind.HLS) continue
            if (HitThumbs.peek(h.key, incognito) != null) continue
            val headers = headersFor(h.url, h.referer, h.halaman) // utas utama: cookie paling baru
            try {
                probePool.execute {
                    if (gen != thumbGen || activity.isFinishing || activity.isDestroyed) return@execute
                    HitThumbs.load(probeClient, h.key, h.url, headers, h.kind == SniffKind.HLS, incognito)
                    activity.runOnUiThread {
                        if (gen == thumbGen && !activity.isFinishing && !activity.isDestroyed) adapter.notifyDataSetChanged()
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // activity sedang ditutup
            }
        }
    }
}
