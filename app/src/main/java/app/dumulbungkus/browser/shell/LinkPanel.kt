package app.dumulbungkus.browser.shell

import android.graphics.Color
import android.webkit.WebView
import android.widget.Toast
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.page.AppLink
import app.dumulbungkus.browser.page.AppLinkGate
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.TapTarget
import app.dumulbungkus.core.LinkClean
import app.dumulbungkus.core.SourceRouter
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.275: tahan lama di halaman: link atau gambar. Dipindah apa adanya dari [BrowserActivity] (pecah BrowserActivity);
 * tab, unduhan, dan spanduk "Ambil file" tetap milik Activity dan dipanggil lewat lambda.
 */
internal class LinkPanel(
    private val activity: AppCompatActivity,
    private val web: () -> WebView,
    private val context: () -> TabContext,
    private val pageUrl: () -> String,
    private val grab: (SourceRouter.Match, TabContext, String) -> Unit,
    private val openTab: (String, Boolean) -> Unit,
    private val openIncognito: (String) -> Unit,
    private val download: (String, TabContext, String) -> Unit,
) {
    /**
     * Tahan lama di halaman: link atau gambar. v0.36.79: panel bergaya Brave (judul + alamat, lalu daftar aksi): buka di tab baru,
     * buka di tab Privat, salin URL, salin tautan yang bersih (kalau ada pelacaknya), salin teks link, unduh, bagikan, dan
     * "Ambil file" kalau link-nya TeraBox/Drive ([SourceRouter]). Mengembalikan true kalau yang ditahan memang link atau gambar.
     */
    fun longPress(): Boolean {
        // v0.36.682: konteks tab asal dibekukan saat tahan lama. Teks link ditunggu async (maks
        // 500 ms) dan panel bisa dijawab sesudah pindah tab; aksi tidak boleh membaca mode tab aktif.
        val ctx = context()
        val asalUrl = pageUrl() // alamat halaman asal ikut dibekukan: referer/situs tepercaya bukan milik tab tujuan
        val r = web().hitTestResult
        // v0.36.602: tahan lama tautan magnet: panel pelempar torrent (buka di app torrent/salin/bagikan),
        // bukan panel http biasa yang akan menawarkan tab/unduh untuk alamat yang tidak bisa dimuat.
        // v0.36.671 (batch refactor 8): keputusan panel magnet satu pintu AppLinkGate TAHAN_LAMA
        val magnet = (AppLinkGate.decide(
            AppLinkGate.Pintu.TAHAN_LAMA, AppLink.anchorHref(web(), r), true, r.type, null,
        ) as? AppLinkGate.Hasil.Buka)?.target
        if (magnet != null) {
            showMagnetPanel(magnet)
            return true
        }
        val url = r.extra?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return false
        val isImage = r.type == WebView.HitTestResult.IMAGE_TYPE
        val isLink = TapTarget.isAnchor(r.type)
        if (!isImage && !isLink) return false
        if (!isLink) {
            showLinkPanel(url, true, "", ctx, asalUrl)
            return true
        }
        // teks link ("Salin teks link" dan judul panel) ditanyakan ke WebView; kalau jawabannya tidak datang, panel tetap tampil
        var shown = false
        val main = android.os.Looper.getMainLooper()
        val h = android.os.Handler(main) { m ->
            if (!shown) {
                shown = true
                showLinkPanel(url, false, m.data?.getString("title").orEmpty(), ctx, asalUrl)
            }
            true
        }
        web().requestFocusNodeHref(h.obtainMessage())
        android.os.Handler(main).postDelayed(
            {
                if (!shown) {
                    shown = true
                    showLinkPanel(url, false, "", ctx, asalUrl)
                }
            },
            500,
        )
        return true
    }

    private fun showLinkPanel(url: String, isImage: Boolean, linkText: String, ctx: TabContext, asalUrl: String) {
        if (activity.isFinishing) return
        val dp = activity.resources.displayMetrics.density
        val share = if (isImage) null else SourceRouter.match(url)
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        fun add(label: String, act: () -> Unit) {
            labels.add(label)
            acts.add(act)
        }
        if (share != null) add(activity.getString(R.string.br_link_grab_file, if (share.source.id == "direct") activity.getString(R.string.br_direct_link_label) else share.source.label)) { grab(share, ctx, asalUrl) }
        add(if (isImage) activity.getString(R.string.br_link_open_image_new_tab) else activity.getString(R.string.br_link_open_new_tab)) { openTab(url, ctx.incognito) }
        add(activity.getString(R.string.br_link_open_private_tab)) { openIncognito(url) }
        add(if (isImage) activity.getString(R.string.br_link_copy_image_address) else activity.getString(R.string.br_link_copy_url)) { copyText(url) }
        val clean = LinkClean.clean(url)
        if (clean != url) add(activity.getString(R.string.br_link_copy_clean)) { copyText(clean) }
        if (!isImage && linkText.isNotBlank()) add(activity.getString(R.string.br_link_copy_text)) { copyText(linkText.trim()) }
        add(if (isImage) activity.getString(R.string.br_link_download_image) else activity.getString(R.string.br_link_download_link)) { download(url, ctx, asalUrl) }
        add(if (isImage) activity.getString(R.string.br_link_share_image) else activity.getString(R.string.br_link_share_link)) { shareText(url) }
        val ink = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val dim = MaterialColors.getColor(activity, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val head = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (12 * dp).toInt())
            addView(
                TextView(activity).apply {
                    setText(linkText.trim().ifEmpty { hostOf(url) }.ifEmpty { url })
                    setTextColor(ink)
                    textSize = 16f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
            addView(
                TextView(activity).apply {
                    setText(url)
                    setTextColor(dim)
                    textSize = 12f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                },
            )
        }
        MaterialAlertDialogBuilder(activity)
            .setCustomTitle(head)
            .setItems(labels.toTypedArray()) { _, i -> acts[i]() }
            .show()
    }

    /** v0.36.602: panel tahan lama magnet; membuka = lempar ke app torrent terpasang, tidak ada app = toast. */
    private fun showMagnetPanel(target: AppLink.Target) {
        if (activity.isFinishing) return
        val labels = arrayOf(
            activity.getString(R.string.br_torrent_open),
            activity.getString(R.string.br_link_copy_url),
            activity.getString(R.string.br_link_share_link),
        )
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.br_torrent_title)
            .setMessage(target.url)
            .setItems(labels) { _, i ->
                when (i) {
                    0 -> if (!AppLink.open(activity, target)) {
                        BrowserToast.makeText(activity, activity.getString(R.string.br_browser_torrent_missing), Toast.LENGTH_SHORT).show()
                    }
                    1 -> copyText(target.url)
                    else -> shareText(target.url)
                }
            }
            .show()
    }

    private fun copyText(t: String) = LinkActions.copy(activity, t)

    private fun shareText(t: String) = LinkActions.share(activity, t)

    private fun hostOf(url: String): String = PageHost.of(url)
}
