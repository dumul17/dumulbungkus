package app.dumulbungkus.browser.shell

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.sniff.DownloadBanner
import app.dumulbungkus.browser.sniff.GrabBanner
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.tab.TabContext

/**
 * v0.36.290: lapisan konten halaman (spanduk "Ambil file"/"Unduh"/popup, cari di halaman, saran alamat, halaman tab baru, dan
 * [FrameLayout] penumpuknya) dipindah dari [BrowserActivity.onCreate] apa adanya, urutan pembuatan dan urutan tumpuknya sama.
 * Keadaan tetap milik Activity lewat [Host] dan hasilnya diserahkan lewat [Built] (Activity yang memasangnya ke field).
 */
internal class BrowserContent(
    private val act: AppCompatActivity,
    private val host: Host,
    private val urlBox: EditText,
    private val ink: Int,
    /** Pembuat tombol ikon milik Activity: (ikon, deskripsi, padding, aksi). */
    private val iconButton: (Int, String, Int, () -> Unit) -> ImageButton,
) {
    interface Host {
        val web: WebView
        val pageUrl: String
        val context: TabContext
        val blockedPopup: String?
        val blockedPopupIncognito: Boolean

        /** WebView aktif beserta pembungkus tarik-untuk-muat-ulang; dipanggil sekali saat menumpuk lapisan. */
        fun wrappedWeb(): View

        fun go(input: String)

        fun openBlockedPopup()

        fun download(hit: SniffHit)

        fun headersFor(url: String, referer: String): Map<String, String>
    }

    class Built(
        val downloadBanner: DownloadBanner,
        val grabBanner: GrabBanner,
        val popupBar: PopupBar,
        val findBar: FindBar,
        val suggestPanel: SuggestPanel,
        val startPage: StartPage,
        val content: FrameLayout,
    )

    fun build(): Built {
        val dp = act.resources.displayMetrics.density
        lateinit var content: FrameLayout

        // spanduk "Unduh" ala IDM: muncul sendiri di dasar halaman untuk media terbesar yang terdeteksi
        val closeButton = { onClose: () -> Unit -> iconButton(R.drawable.ic_close, act.getString(R.string.br_browser_close), 12, onClose) }
        val downloadBanner = DownloadBanner(act, ink, closeButton) { host.download(it) }
        // spanduk "Ambil file" di atas halaman: link share yang dikenal ekstraktor dioper ke Cek di Beranda (seperti menu Bagikan)
        val grabBanner = GrabBanner(act, ink, closeButton, pageUrl = { host.pageUrl }, context = { host.context }, headersFor = { url, referer -> host.headersFor(url, referer) })

        val popupBar = PopupBar(act, ink, banner = { downloadBanner.view }, blocked = { host.blockedPopup }, blockedIncognito = { host.blockedPopupIncognito }, onOpen = { host.openBlockedPopup() })

        val findBar = FindBar(act, ink, web = { host.web }) { onClose -> iconButton(R.drawable.ic_close, act.getString(R.string.br_browser_close_find), 12, onClose) }

        val suggestPanel = SuggestPanel(act, urlBox, pageUrl = { host.pageUrl }, availableHeight = { content.height }, onGo = { host.go(it) })
        val start = StartPage(act, onOpen = { host.go(it) })
        content = FrameLayout(act).apply {
            addView(host.wrappedWeb(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // tepat di atas WebView (indeks 1), di bawah spanduk; pembungkus WebView tab baru selalu masuk di indeks 0
            addView(start.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(
                grabBanner.view,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.TOP
                    setMargins((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), 0)
                },
            )
            addView(
                downloadBanner.view,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                    setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt())
                },
            )
            addView(
                popupBar.view, // v0.36.80: di atas spanduk Unduh (margin bawahnya diatur di PopupBar.show)
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                    setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt())
                },
            )
            addView(
                suggestPanel.view, // v0.36.79: saran alamat, tepat di atas bar bawah
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                },
            )
            addView(
                findBar.view, // paling akhir = paling atas, menutupi spanduk selagi mencari
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                },
            )
        }
        return Built(downloadBanner, grabBanner, popupBar, findBar, suggestPanel, start, content)
    }
}
