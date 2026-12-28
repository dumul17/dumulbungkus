package app.dumulbungkus.browser.sniff

import android.app.Activity
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.core.Site
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.core.formatSize
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.101: dialog tanya sebelum file non-media dari halaman diunduh. Satu dialog sekali waktu: halaman yang memicu banyak
 * unduhan tidak menumpuk dialog. v0.36.264 (pecah BrowserActivity): dipindah apa adanya dari [BrowserActivity].
 */
internal class DownloadPrompt(
    private val activity: Activity,
    // v0.36.680: info DownloadListener (disposition/mime/ukuran) ikut diteruskan, bukan dibuang di dialog
    // v0.36.682 r2: konteks beku (mode+gen) dan alamat halaman asal ikut callback; dialog tidak membaca tab aktif
    private val download: (String, String?, String?, Long, TabContext, String) -> Unit,
) {
    private var current: AlertDialog? = null

    fun dismiss() {
        current?.dismiss()
        current = null
    }

    fun show(
        url: String,
        disposition: String?,
        mime: String?,
        length: Long,
        site: String,
        ctx: TabContext,
        asalUrl: String,
        nameOverride: String? = null, // v0.36.131: unduhan blob:/data: (alamatnya tidak bernama)
        start: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed || current?.isShowing == true) return
        val dp = activity.resources.displayMetrics.density
        val name = nameOverride ?: MediaSniffer.dispositionName(disposition) ?: MediaSniffer.displayName(url)
        val pageHost = PageHost.of(asalUrl) // halaman asal beku, bukan tab aktif saat dialog tampil
        val fileHost = PageHost.of(url).ifEmpty { if (nameOverride != null) pageHost else "" }
        val type = mime?.substringBefore(';')?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 8 }?.uppercase()
        val msg = buildString {
            append(name)
            append(activity.getString(R.string.br_dl_prompt_from, fileHost.ifEmpty { activity.getString(R.string.br_dl_prompt_unknown) }))
            if (pageHost.isNotEmpty() && !Site.same(pageHost, fileHost)) append(activity.getString(R.string.br_dl_prompt_page, pageHost))
            if (type != null) append(activity.getString(R.string.br_dl_prompt_type, type))
            if (length > 0) append(activity.getString(R.string.br_dl_prompt_size, formatSize(length)))
        }
        // tab penyamaran: tidak ada "Jangan tanya lagi", karena daftarnya disimpan permanen dan akan membocorkan situs yang dibuka
        val remember = if (!ctx.incognito && site.isNotEmpty()) {
            android.widget.CheckBox(activity).apply { text = activity.getString(R.string.br_dl_prompt_dont_ask, site) }
        } else {
            null
        }
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_dl_prompt_title))
            .setMessage(msg)
            .setPositiveButton(activity.getString(R.string.br_browser_download)) { _, _ ->
                if (remember?.isChecked == true) Prefs.trustDownloads(activity, site)
                if (start != null) start() else download(url, disposition, mime, length, ctx, asalUrl)
            }
            .setNegativeButton(activity.getString(R.string.br_browser_cancel), null)
        if (remember != null) {
            val box = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * dp).toInt(), 0, (20 * dp).toInt(), 0)
                addView(remember)
            }
            builder.setView(box)
        }
        val dialog = builder.create()
        dialog.setOnDismissListener { if (current === dialog) current = null }
        current = dialog
        dialog.show()
    }
}
