package app.dumulbungkus.browser.sniff

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.core.SourceRouter
import app.dumulbungkus.core.ActivityTargets
import app.dumulbungkus.core.formatSize
import app.dumulbungkus.storage.SniffHeaders
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors

/*
 * v0.36.273 (pecah BrowserActivity): tombol pengintai dan dua spanduk di halaman, dipindah apa adanya dari [BrowserActivity].
 * Keadaan pengintai dan halaman tetap dipegang activity.
 */

/** Tombol bulat pengintai berlencana di dalam kolom alamat. */
internal class FoundButton(private val activity: AppCompatActivity, onTap: () -> Unit, onHold: () -> Unit) {
    private val dp = activity.resources.displayMetrics.density
    private val hits = BrowserStore.hits
    private val foundBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
    private val foundIcon = ImageView(activity).apply { setImageResource(R.drawable.ic_bungkus) }
    private val foundBadge = TextView(activity).apply {
        gravity = Gravity.CENTER
        textSize = 10f
        setTextColor(Color.WHITE)
        minWidth = (18 * dp).toInt()
        minHeight = (18 * dp).toInt()
        setPadding((4 * dp).toInt(), 0, (4 * dp).toInt(), 0)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 9 * dp
            setColor(0xFFD32F2F.toInt())
        }
        visibility = View.GONE
    }
    private val found: FrameLayout = FrameLayout(activity).apply {
        background = foundBg
        isClickable = true
        setOnClickListener { onTap() }
        setOnLongClickListener {
            onHold()
            true
        }
        addView(foundIcon, FrameLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt(), Gravity.CENTER))
        addView(foundBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
    }
    val view: View get() = found

    fun update(sniffOn: Boolean, onStart: Boolean) {
        val n = if (sniffOn) hits.values.count { !it.hidden } else 0
        fun color(attr: Int, fallback: Int) = MaterialColors.getColor(activity, attr, fallback)
        // nyala = warna utama + ikon terang; mati = warna permukaan + ikon biasa, agak pudar
        foundBg.setColor(
            if (sniffOn) color(com.google.android.material.R.attr.colorPrimary, Color.DKGRAY)
            else color(com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY),
        )
        foundIcon.imageTintList = ColorStateList.valueOf(
            if (sniffOn) color(com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)
            else color(com.google.android.material.R.attr.colorOnSurface, Color.BLACK),
        )
        found.alpha = if (sniffOn) 1f else 0.75f
        foundBadge.text = if (n > 99) "99+" else n.toString()
        foundBadge.visibility = if (n > 0) View.VISIBLE else View.GONE
        found.contentDescription = if (sniffOn) activity.getString(R.string.br_sniffer_on_cd, n) else activity.getString(R.string.br_sniffer_off_cd)
        found.visibility = if (onStart) View.GONE else View.VISIBLE
    }
}

/** Spanduk "Unduh" di dasar halaman. */
internal class DownloadBanner(
    activity: AppCompatActivity,
    ink: Int,
    closeButton: (onClose: () -> Unit) -> ImageButton,
    onDownload: (SniffHit) -> Unit,
) {
    private val hits = BrowserStore.hits
    private val dismissed = BrowserStore.dismissed
    private var bannerHit: SniffHit? = null

    private val bannerText = TextView(activity).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(ink)
    }
    private val go = MaterialButton(activity).apply {
        text = activity.getString(R.string.br_browser_download)
        setOnClickListener { bannerHit?.let { onDownload(it) } }
    }
    private val close = closeButton {
        bannerHit?.let { dismissed.add(it.key) }
        update()
    }

    val view: LinearLayout = LinearLayout(activity).apply {
        val dp = resources.displayMetrics.density
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((16 * dp).toInt(), 0, 0, 0)
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp
            setColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
        }
        elevation = 8 * dp
        visibility = View.GONE
        addView(bannerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(go)
        addView(close)
    }

    /** Spanduk untuk temuan terbesar yang sudah selesai diukur dan belum ditutup; ukuran tak diketahui dihitung terkecil. */
    fun update() {
        val best = hits.values
            .filter { it.kind.direct && it.probed && !it.hidden && it.key !in dismissed }
            .maxWithOrNull(compareBy<SniffHit>({ it.size.coerceAtLeast(0L) }, { if (it.kind == SniffKind.HLS) -it.seq else it.seq })) // HLS tak punya ukuran: yang paling awal (biasanya playlist master) menang, bukan playlist anak yang menyusul
        bannerHit = best
        if (best == null) {
            view.visibility = View.GONE
            return
        }
        bannerText.text = "[${best.kind.label}] ${HitNames.name(best)}" +
            if (best.size > 0) " · ${formatSize(best.size)}" else ""
        view.visibility = View.VISIBLE
    }
}

/** Spanduk "Ambil file" di atas halaman, untuk link share yang dikenal ekstraktor. */
internal class GrabBanner(
    private val activity: AppCompatActivity,
    ink: Int,
    closeButton: (onClose: () -> Unit) -> ImageButton,
    private val pageUrl: () -> String,
    private val context: () -> TabContext,
    private val headersFor: (String, String) -> Map<String, String>,
) {
    private var grabMatch: SourceRouter.Match? = null

    private val grabText = TextView(activity).apply {
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(ink)
    }
    private val go = MaterialButton(activity).apply {
        text = activity.getString(R.string.br_browser_grab_file)
        setOnClickListener { open() }
    }
    private val close = closeButton {
        grabMatch?.let { BrowserStore.grabDismissed.add(it.key) }
        update(pageUrl())
    }

    val view: LinearLayout = LinearLayout(activity).apply {
        val dp = resources.displayMetrics.density
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding((16 * dp).toInt(), 0, 0, 0)
        background = GradientDrawable().apply {
            cornerRadius = 16 * dp
            setColor(MaterialColors.getColor(activity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
        }
        elevation = 8 * dp
        visibility = View.GONE
        addView(grabText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        addView(go)
        addView(close)
    }

    /** Tawarkan "Ambil file" kalau [url] link share yang dikenal dan belum ditutup user. */
    fun update(url: String?) {
        val m = SourceRouter.match(url)?.takeIf { it.key !in BrowserStore.grabDismissed }
        grabMatch = m
        if (m == null) {
            view.visibility = View.GONE
            return
        }
        grabText.text = activity.getString(R.string.br_grab_link_on_page, if (m.source.id == "direct") activity.getString(R.string.br_direct_link_label) else m.source.label)
        view.visibility = View.VISIBLE
    }

    /**
     * Oper link ke Beranda persis seperti menu Bagikan (ACTION_SEND, langsung Cek). Layar utama singleTask, jadi browser ini
     * ikut ditutup dan WebView-nya dititipkan hidup di [ParkedWeb.view]: kembali ke browser tanpa muat ulang.
     */
    fun open(m: SourceRouter.Match? = grabMatch, frozen: TabContext? = null, frozenPageUrl: String? = null) {
        if (m == null) return
        // v0.36.653: mode tab saat Grab diketuk ikut ke Beranda. Header link langsung dari penyamaran
        // hanya dititipkan di memori, sama seperti temuan media; Beranda tidak meminjam profil biasa.
        val privateGrab = (frozen ?: context()).incognito // v0.36.682: panel tahan-link membawa konteks beku tab asal; spanduk menangkap saat diketuk
        // v0.36.682: header hanya diambil bila sesi penyamaran asal masih sesi yang aktif;
        // sesudah pindah tab/wipe, headersFor membaca cookie tab aktif dan tidak boleh dipinjam.
        val kini = context()
        val sesiSama = if (privateGrab) {
            kini.incognito && (frozen == null || kini.gen == frozen.gen)
        } else {
            !kini.incognito
        }
        if (sesiSama) {
            // v0.36.720: tab biasa juga menitipkan header, bukan cuma penyamaran;
            // ekspor butuh-login lewat spanduk tidak lagi gagal karena header kosong
            SniffHeaders.put(activity.applicationContext, m.link, headersFor(m.link, frozenPageUrl ?: pageUrl()), memoryOnly = privateGrab)
        }
        activity.startActivity(
            Intent().setClassName(activity, ActivityTargets.COMPOSE_HOST)
                .setAction(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, m.link)
                .putExtra(ActivityTargets.EXTRA_INCOGNITO_GRAB, privateGrab),
        )
    }
}
