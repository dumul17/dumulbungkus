package app.dumulbungkus.browser.shell

import android.graphics.Color
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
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
    private val grab: (SourceRouter.Match) -> Unit,
    private val openTab: (String) -> Unit,
    private val openIncognito: (String) -> Unit,
    private val download: (String) -> Unit,
) {
    /**
     * Tahan lama di halaman: link atau gambar. v0.36.79: panel bergaya Brave (judul + alamat, lalu daftar aksi): buka di tab baru,
     * buka di tab Privat, salin URL, salin tautan yang bersih (kalau ada pelacaknya), salin teks link, unduh, bagikan, dan
     * "Ambil file" kalau link-nya TeraBox/Drive ([SourceRouter]). Mengembalikan true kalau yang ditahan memang link atau gambar.
     */
    fun longPress(): Boolean {
        val r = web().hitTestResult
        val url = r.extra?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return false
        val isImage = r.type == WebView.HitTestResult.IMAGE_TYPE
        val isLink = TapTarget.isAnchor(r.type)
        if (!isImage && !isLink) return false
        if (!isLink) {
            showLinkPanel(url, true, "")
            return true
        }
        // teks link ("Salin teks link" dan judul panel) ditanyakan ke WebView; kalau jawabannya tidak datang, panel tetap tampil
        var shown = false
        val main = android.os.Looper.getMainLooper()
        val h = android.os.Handler(main) { m ->
            if (!shown) {
                shown = true
                showLinkPanel(url, false, m.data?.getString("title").orEmpty())
            }
            true
        }
        web().requestFocusNodeHref(h.obtainMessage())
        android.os.Handler(main).postDelayed(
            {
                if (!shown) {
                    shown = true
                    showLinkPanel(url, false, "")
                }
            },
            500,
        )
        return true
    }

    private fun showLinkPanel(url: String, isImage: Boolean, linkText: String) {
        if (activity.isFinishing) return
        val dp = activity.resources.displayMetrics.density
        val share = if (isImage) null else SourceRouter.match(url)
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        fun add(label: String, act: () -> Unit) {
            labels.add(label)
            acts.add(act)
        }
        if (share != null) add("Ambil file (${share.source.label})") { grab(share) }
        add(if (isImage) "Buka gambar di tab baru" else "Buka di tab baru") { openTab(url) }
        add("Buka di tab Privat") { openIncognito(url) }
        add(if (isImage) "Salin alamat gambar" else "Salin URL") { copyText(url) }
        val clean = LinkClean.clean(url)
        if (clean != url) add("Salin tautan yang bersih") { copyText(clean) }
        if (!isImage && linkText.isNotBlank()) add("Salin teks link") { copyText(linkText.trim()) }
        add(if (isImage) "Unduh gambar" else "Unduh link") { download(url) }
        add(if (isImage) "Bagikan alamat gambar" else "Bagikan link") { shareText(url) }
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

    private fun copyText(t: String) = LinkActions.copy(activity, t)

    private fun shareText(t: String) = LinkActions.share(activity, t)

    private fun hostOf(url: String): String = PageHost.of(url)
}
