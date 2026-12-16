package app.dumulbungkus.browser

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.MutableContextWrapper
import android.content.res.ColorStateList
import android.content.Intent
import android.net.Uri
import android.webkit.ValueCallback
import android.graphics.Color
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Toast
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.TextView
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.adblock.AdblockPanel
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.adblock.PrivateNet
import app.dumulbungkus.adblock.RedirectGuard
import app.dumulbungkus.adblock.Site
import app.dumulbungkus.download.DownloadLauncher
import app.dumulbungkus.extract.DirectExtractor
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.extract.DisguisedHls
import app.dumulbungkus.extract.ShareInfo
import app.dumulbungkus.extract.SourceRouter
import app.dumulbungkus.extract.WebGet
import app.dumulbungkus.media.DashMark
import app.dumulbungkus.media.FbDash
import app.dumulbungkus.media.HlsChoice
import app.dumulbungkus.media.HlsMark
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.ui.ComposeHostActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.documentfile.provider.DocumentFile
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.ui.formatSize
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONTokener
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import java.util.concurrent.TimeUnit

private typealias Hit = SniffHit

/**
 * v0.36.0: browser mini dengan pelacak sumber daya. Hanya satu halaman (tanpa tab, bookmark, atau riwayat sendiri), tugasnya satu:
 * mengintip request halaman, mencatat yang berupa video/audio ([MediaSniffer]), lalu menyerahkan pilihan user ke alur unduh biasa.
 *
 * v0.36.4: Unduh (spanduk atau panel Temuan, boleh banyak sekaligus) langsung masuk antrean [DownloadHub] ke folder simpan
 * ([Prefs.lastFolder], ditanya sekali kalau belum ada) dan jalan di [DownloadService]; browser tetap terbuka, kendalinya lewat
 * notifikasi dan tab Antrean. Header halaman (User-Agent, Referer, Cookie) dititipkan lewat [SniffHeaders] dan dipakai
 * [DirectExtractor]. v0.36.26: daftar Temuan memakai gambar mini + durasi ([HitThumbs], [HitListAdapter]), diambil hanya saat dialog dibuka.
 * v0.36.3: ukuran tiap temuan diukur di latar (daftar terbesar dulu, yang kecil disembunyikan) dan spanduk
 * "Unduh" muncul sendiri untuk temuan terbesar. v0.36.7: stream HLS (.m3u8) bisa diunduh: playlist master memunculkan dialog
 * pilih kualitas ([askQuality]), hasilnya satu file. DASH terdeteksi tapi belum bisa diunduh: ketukannya menyalin alamatnya.
 *
 * v0.36.11: tombol Maju, tarik-ke-bawah untuk muat ulang, lencana pengintai pindah ke dalam kolom alamat (tombol mengambang
 * dihapus), dan tombol Minimalkan dihapus (Kembali di halaman pertama tetap meminimalkan lewat [goBackOrLeave]).
 *
 * v0.36.12: bar (kolom alamat berbentuk pil, Kembali/Maju, Tab, Menu) pindah ke bawah ala Brave, tombol Tutup pindah ke menu,
 * dan menu punya jalan ke Antrean dan layar utama.
 *
 * v0.36.18: menu, daftar tab, serta Riwayat dan Bookmark disederhanakan ala Via ([BrowserPanels]): menu berupa kisi ikon,
 * tab berupa daftar satu baris dengan X, Riwayat dan Bookmark satu panel layar penuh dengan kolom Cari.
 *
 * Cookie WebView dipakai bersama dengan layar login TeraBox (satu penyimpanan per app), jadi login situs tetap ada antar sesi.
 */
class BrowserActivity : AppCompatActivity() {

    private lateinit var web: WebView

    /**
     * v0.36.98: WebView tab pembuka yang ditahan hidup (tidak dibuang) selagi tab dari link-nya dipakai. Dulu tiap pindah tab
     * WebView lama dibuang lalu dipulihkan dari [WebView.saveState]; untuk Facebook (halaman satu-layar dengan banyak entri riwayat)
     * hasilnya sering halaman putih kosong yang tidak mau dimuat ulang. Ditahan, tab pembuka kembali persis seperti ditinggalkan.
     * Paling banyak [MAX_HELD]; yang lebih tua dibuang, dan semuanya dibuang kalau memori sempit atau activity hancur.
     */
    private class Held(val tab: BrowserStore.Tab, val web: WebView) {
        @Volatile var dead = false // proses render-nya mati saat ditahan: jangan dipakai lagi
    }

    private val held = ArrayList<Held>()

    /** v0.36.98: pemulihan dari [WebView.restoreState] belum selesai dimuat (lihat [armRestoreWatch]). */
    private var restoreDone = true
    private var restoreSeq = 0
    private var restoreBack: List<String> = emptyList()

    /** v0.36.240: token watchdog skeleton beranda FB, sendiri supaya tidak saling membatalkan pengawas pemulihan. */
    private var fbHomeSeq = 0
    private var fbHomeArmedUrl: String? = null
    private var fbHomeFiredTab: BrowserStore.Tab? = null
    private var fbHomeFiredUrl: String? = null
    private var fbHomeFiredAt = 0L
    private var fbHomeFires = 0

    /** v0.36.241: gerbang masuk rute vertikal lewat SPA (lihat [VerticalEntry]); anti-loop muat segar per tab+alamat. */
    private val verticalGate = VerticalEntry.Gate()
    private var verticalFiredTab: BrowserStore.Tab? = null
    private var verticalFiredUrl: String? = null
    private var verticalFiredAt = 0L
    private lateinit var content: FrameLayout // wadah halaman: WebView di indeks 0, spanduk dan tombol di atasnya
    private lateinit var tabBtn: TextView
    private lateinit var barSlots: LinearLayout // v0.36.99: tombol bar bawah yang bisa disesuaikan, di kiri kolom alamat
    private val barButtons = LinkedHashMap<String, ImageButton>()

    /** v0.36.15: halaman tab baru ([StartPage]); [onStart] = sedang tampil menutupi WebView (tab belum punya alamat). */
    private lateinit var start: StartPage
    private var onStart = false

    /** v0.36.144: izin ketuk AutoUnmute milik activity ini (lihat [TapPermit]); dipasang di onCreate, dilepas di onDestroy. */
    private val tapOk: () -> Boolean = {
        lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) && !onStart && !homeOver
    }

    /** v0.36.36: keyboard sedang tampil atau tidak (pantauan terakhir), untuk melepas fokus kolom alamat saat keyboard ditutup. */
    private var imeShown = false

    /** v0.36.39: panel Zoom halaman ([ZoomPanel]); zoom disimpan per situs di [BrowserStore.zoomFor]. */
    private lateinit var zoomPanel: ZoomPanel

    /** v0.36.129: dua jari (atau lebih) sedang di halaman: tarik-untuk-muat-ulang ditahan supaya cubit di paling atas tidak memuat ulang halaman. */
    private var pinching = false

    private fun zoomHost(): String = hostOf(web.url.orEmpty().ifEmpty { pageUrl })

    private fun setPageZoom(pct: Int) {
        web.settings.textZoom = pct
        if (!curTab().incognito) BrowserStore.setZoom(this, zoomHost(), pct) // penyamaran: zoom tidak dicatat per situs
    }

    private fun showZoom() {
        if (onStart || web.url.isNullOrEmpty()) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        zoomPanel.show()
    }

    private fun imeVisible(): Boolean {
        val d = window.decorView
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return androidx.core.view.ViewCompat.getRootWindowInsets(d)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        val r = android.graphics.Rect()
        d.getWindowVisibleDisplayFrame(r)
        return d.rootView.height - r.bottom > d.rootView.height * 0.15f
    }

    // v0.36.12: cari di halaman
    private lateinit var findBar: LinearLayout
    private lateinit var findInput: EditText
    private lateinit var findCount: TextView

    // v0.36.12: video layar penuh dan upload file dari halaman
    private var customView: View? = null
    private var customCallback: WebChromeClient.CustomViewCallback? = null
    private var filePicker: ValueCallback<Array<Uri>>? = null
    private val pickFile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = filePicker
        filePicker = null
        cb?.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res.resultCode, res.data)) // batal = null
    }

    /** Ditutup sungguhan lewat X: WebView dibuang. Selain itu WebView dititipkan di [ParkedWeb.view] saat activity hancur. */
    private var closing = false
    private lateinit var urlBox: EditText

    /** v0.36.79: daftar saran alamat di atas bar bawah, tampil selagi mengetik di kolom alamat ([updateSuggestions]). */
    private lateinit var suggestBox: android.widget.ScrollView
    private lateinit var suggestList: LinearLayout
    private lateinit var loadBar: ProgressBar

    /**
     * v0.36.16: tombol mengambang pengintai media (ikon app + lencana jumlah temuan), menggantikan tombol "Temuan (n)".
     * [sniffOn] = cermin [BrowserStore.Tab.sniff] tab aktif, supaya aman dibaca dari utas WebView (shouldInterceptRequest).
     */
    private lateinit var found: FrameLayout
    private lateinit var foundBg: GradientDrawable
    private lateinit var foundIcon: ImageView
    private lateinit var foundBadge: TextView

    @Volatile
    private var sniffOn = false

    // diubah dari thread WebView (shouldInterceptRequest) hanya lewat runOnUiThread; dibaca di thread utama
    // v0.36.6: dipegang [BrowserStore] supaya temuan ikut hidup saat browser diminimalkan
    private val hits = BrowserStore.hits
    private val fbTracks = BrowserStore.fbTracks // v0.36.25: trek DASH Facebook yang terlihat (ikut hidup saat diminimalkan)

    @Volatile
    private var pageUrl = ""
        set(value) {
            field = value
            pageHost = AdBlock.hostOf(value)
        }

    /** v0.36.17: host halaman yang sedang dibuka ([AdBlock.hostOf]), ikut berubah bersama [pageUrl]; dibaca adblock dari utas WebView. */
    @Volatile
    private var pageHost = ""

    private var hitSeq = 0 // dilanjutkan dari temuan yang sudah ada saat browser dibuka lagi

    /** Pekerjaan Cek link + masuk antrean: sengaja tidak ikut dibatalkan saat browser ditutup (unduhan sudah diminta user). */
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Aksi yang menunggu folder simpan dipilih (unduhan pertama, atau izin folder lama sudah hilang). */
    private var afterFolder: (() -> Unit)? = null
    private val pickFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val next = afterFolder
        afterFolder = null
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            } catch (_: Exception) {
                // izin sementara sudah cukup untuk sesi ini
            }
            Prefs.setLastFolder(this, uri.toString())
            Toast.makeText(this, "Folder simpan: ${folderName(uri)}", Toast.LENGTH_SHORT).show()
            next?.invoke()
        }
    }
    private val dismissed = BrowserStore.dismissed // temuan yang spanduknya sudah ditutup user (per halaman)
    private var bannerHit: Hit? = null

    /** v0.36.7: dialog pilih kualitas HLS yang sedang tampil (ditutup di [onDestroy] supaya tidak bocor). */
    private var qualityDialog: androidx.appcompat.app.AlertDialog? = null

    /** v0.36.101: dialog tanya unduhan file dari halaman yang sedang tampil (ditutup di [onDestroy]). */
    private var downloadDialog: androidx.appcompat.app.AlertDialog? = null
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView

    /** v0.36.10: spanduk "Ambil file" untuk halaman TeraBox / Drive ([SourceRouter]); [grabMatch] = halaman yang sedang ditawarkan. */
    private lateinit var grab: LinearLayout
    private lateinit var grabText: TextView
    private var grabMatch: SourceRouter.Match? = null

    /**
     * v0.36.80: spanduk "Popup diblokir" (tombol Buka + tutup) di dasar halaman, menggantikan toast yang tidak bisa diketuk.
     * Yang dibuka = [lastBlockedPopup]. Hilang sendiri setelah beberapa detik, saat halaman baru mulai, atau saat ditutup;
     * host yang spanduknya ditutup user ([popupMuted]) tidak memunculkannya lagi di halaman itu (menu Adblock tetap bisa).
     */
    private lateinit var popupBar: LinearLayout
    private lateinit var popupText: TextView
    private val popupMuted = HashMap<String, Long>() // v0.36.90: host -> waktu (elapsedRealtime) diamnya habis
    private val popupHide = Runnable { if (::popupBar.isInitialized) popupBar.visibility = View.GONE }

    // pengukuran ukuran di latar (v0.36.3): dua utas cukup, permintaannya hanya Range 0-0
    private val probePool = Executors.newFixedThreadPool(2)

    /** v0.36.43: penerjemah halaman ([PageTranslate]); keadaannya per halaman, dibuang tiap halaman atau tab berganti. */
    private val translator = PageTranslate(this) { web }
    private val probeClient = PrivateNet.install(RedirectGuard.install(OkHttpClient.Builder())) // v0.36.102: tidak menjangkau jaringan lokal
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AdBlock.installServiceWorker() // v0.36.85: permintaan Service Worker ikut disaring dan dicatat
        AdBlock.load(applicationContext) // daftar host iklan + saklar; murah, dan tidak memuat ulang daftar kalau sudah ada
        AdRules.load(applicationContext) // v0.36.74: aturan pribadi dibaca dari HP saja, tidak lagi diunduh dari GitHub
        Privacy.load(applicationContext) // v0.36.82: saklar privasi (cookie pihak ketiga, GPC, parameter pelacak, derau sidik jari)
        FrameRef.onMedia = mediaFromFrame // v0.36.58: media yang dilaporkan frame (termasuk iframe lintas situs) masuk Temuan
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val tint = ColorStateList.valueOf(ink)
        val dp = resources.displayMetrics.density

        fun iconButton(res: Int, desc: String, pad: Int = 12, onClick: () -> Unit) = ImageButton(this).apply {
            setImageResource(res)
            imageTintList = tint
            contentDescription = desc
            background = null
            setPadding((pad * dp).toInt(), (pad * dp).toInt(), (pad * dp).toInt(), (pad * dp).toInt())
            setOnClickListener { onClick() }
        }

        urlBox = EditText(this).apply {
            // v0.36.99: kolom alamat hanya berfokus kalau diketuk ([SwipeBar.focusUrl]). Dulu EditText ini fokus sendiri tiap WebView
            // dibuang/dipasang (pindah tab): Android memberi fokus ke tampilan pertama yang bisa fokus di layar, dan clearFocus()
            // pun mengembalikannya ke sini, jadi kursor dan keyboard nyangkut di kolom alamat
            isFocusableInTouchMode = false
            setSingleLine()
            hint = "Cari atau ketik alamat"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            setSelectAllOnFocus(true)
            setOnEditorActionListener { _, action, event ->
                if (action == EditorInfo.IME_ACTION_GO ||
                    (event != null && event.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
                ) {
                    go(text.toString())
                    getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
                    clearFocus()
                    true
                } else {
                    false
                }
            }
        }
        // v0.36.30: geser ke kiri/kanan di seluruh bar bawah = pindah tab, ditangani [SwipeBar] (bukan lagi fling di kolom alamat)
        // v0.36.11: lencana pengintai media (tombol Temuan) tinggal di dalam kolom alamat, di kanan; teks diberi ruang supaya tidak tertutup
        // v0.36.12: kolom alamat jadi pil bulat tanpa garis bawah, supaya lencana di dalamnya tidak lagi menimpa tepi kolom
        urlBox.background = null
        urlBox.minHeight = 0
        urlBox.textSize = 15f
        urlBox.setPaddingRelative((16 * dp).toInt(), (10 * dp).toInt(), (44 * dp).toInt(), (10 * dp).toInt())
        // v0.36.79: saran alamat dari bookmark, pintasan, riwayat, dan situs populer selagi mengetik
        urlBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                updateSuggestions(s?.toString().orEmpty())
            }
        })
        urlBox.setOnFocusChangeListener { _, has ->
            if (!has) {
                hideSuggestions()
                urlBox.isFocusableInTouchMode = false // v0.36.99: fokus lepas = tidak boleh diambil lagi tanpa ketukan
            }
        }
        val pillColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY)
        val urlWrap = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                cornerRadius = 22 * dp
                setColor(pillColor)
            }
            addView(
                urlBox,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL),
            )
        }
        tabBtn = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(ink)
            textSize = 12f
            contentDescription = "Tab"
            background = GradientDrawable().apply {
                setStroke((2 * dp).toInt(), ink)
                cornerRadius = 4 * dp
            }
            setOnClickListener { showTabs() }
        }
        val bar = SwipeBar(this).apply {
            pill = urlWrap
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            // v0.36.12: bar pindah ke bawah (ala Brave); warnanya dibedakan dari halaman, dan naik bersama keyboard (adjustResize)
            setBackgroundColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurface, Color.BLACK))
            elevation = 4 * dp
            setPadding((4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt(), (4 * dp).toInt())
            // v0.36.99: tombol kiri (bawaan Kembali dan Maju) bisa diganti lewat Menu > Sesuaikan bar bawah; diisi [rebuildBar]
            barSlots = LinearLayout(this@BrowserActivity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            addView(barSlots)
            addView(
                urlWrap,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins((4 * dp).toInt(), 0, (4 * dp).toInt(), 0) },
            )
            addView(
                tabBtn,
                LinearLayout.LayoutParams((26 * dp).toInt(), (26 * dp).toInt()).apply { setMargins((6 * dp).toInt(), 0, (6 * dp).toInt(), 0) },
            )
            val menuBtn = iconButton(R.drawable.ic_menu, "Menu", pad = 10) {}
            menuBtn.setOnClickListener { showMenu(menuBtn) }
            menuBtn.setOnLongClickListener { // v0.36.99: pintasan ke Sesuaikan bar bawah
                customizeBar()
                true
            }
            addView(menuBtn)
        }

        loadBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = android.view.View.GONE
        }

        // v0.36.6: WebView hidup lebih lama dari activity (dititipkan di ParkedWeb.view saat diminimalkan), jadi dibuat dengan
        // konteks pembungkus yang bisa ditukar: activity dipasang saat browser tampil, dilepas saat dititipkan (tidak membocorkan activity)
        val parked = ParkedWeb.view
        ParkedWeb.view = null
        (parked?.parent as? ViewGroup)?.removeView(parked)
        // v0.36.14: memori kosong (app dimatikan sistem, atau browser ditutup lewat X) -> pulihkan tab dari simpanan
        val restored = BrowserStore.restoreTabs(this)
        if (BrowserStore.tabs.isEmpty()) BrowserStore.tabs.add(BrowserStore.Tab())
        // v0.36.41: tidak ada tab penyamaran yang hidup = sisa profil penyamaran (proses dimatikan sistem) dibuang sebelum dipakai lagi
        if (BrowserStore.tabs.none { it.incognito }) Incognito.wipe()
        web = parked ?: newWebView(curTab().incognito, onNoProfile = { downgradeIncognito(curTab()) })
        if (parked == null && (curTab().desktop || curTab().ua != 0)) applyAgent(web, curTab()) // sebelum memuat apa pun
        AutoUnmute.permit.set(tapOk) // v0.36.144: WebView titipan dari activity lama ikut memakai izin activity ini
        attachWeb(web)
        rebuildBar() // v0.36.99: tombol bar bawah sesuai susunan simpanan (butuh web dan tab sudah siap)

        // v0.36.16: tombol bulat pengintai; ketuk = nyalakan pengintai (kalau mati) atau buka daftar temuan, tahan = nyala/mati
        // v0.36.11: tidak lagi mengambang di atas halaman, tapi di dalam kolom alamat (lihat [urlWrap])
        sniffOn = curTab().sniff
        foundBg = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        foundIcon = ImageView(this).apply { setImageResource(R.drawable.ic_bungkus) }
        foundBadge = TextView(this).apply {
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
        found = FrameLayout(this).apply {
            background = foundBg
            isClickable = true
            setOnClickListener { onFoundTap() }
            setOnLongClickListener {
                toggleSniff()
                true
            }
            addView(foundIcon, FrameLayout.LayoutParams((20 * dp).toInt(), (20 * dp).toInt(), Gravity.CENTER))
            addView(foundBadge, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END))
        }
        urlWrap.addView(
            found,
            FrameLayout.LayoutParams((32 * dp).toInt(), (32 * dp).toInt(), Gravity.END or Gravity.CENTER_VERTICAL).apply {
                marginEnd = (5 * dp).toInt()
            },
        )
        updateButton()

        // spanduk "Unduh" ala IDM: muncul sendiri di dasar halaman untuk media terbesar yang terdeteksi
        bannerText = TextView(this).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ink)
        }
        val bannerGo = MaterialButton(this).apply {
            text = "Unduh"
            setOnClickListener { bannerHit?.let { enqueueHits(listOf(it)) } }
        }
        val bannerClose = iconButton(R.drawable.ic_close, "Tutup") {
            bannerHit?.let { dismissed.add(it.key) }
            updateBanner()
        }
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), 0, 0, 0)
            background = GradientDrawable().apply {
                cornerRadius = 16 * dp
                setColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
            }
            elevation = 8 * dp
            visibility = View.GONE
            addView(bannerText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(bannerGo)
            addView(bannerClose)
        }

        // spanduk "Ambil file" di atas halaman: link share yang dikenal ekstraktor dioper ke Cek di Beranda (seperti menu Bagikan)
        grabText = TextView(this).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ink)
        }
        val grabGo = MaterialButton(this).apply {
            text = "Ambil file"
            setOnClickListener { grabFiles() }
        }
        val grabClose = iconButton(R.drawable.ic_close, "Tutup") {
            grabMatch?.let { BrowserStore.grabDismissed.add(it.key) }
            updateGrab(pageUrl)
        }
        grab = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), 0, 0, 0)
            background = GradientDrawable().apply {
                cornerRadius = 16 * dp
                setColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
            }
            elevation = 8 * dp
            visibility = View.GONE
            addView(grabText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(grabGo)
            addView(grabClose)
        }

        // v0.36.80: spanduk "Popup diblokir": Buka = jadikan tab baru, X = tutup dan diamkan host itu di halaman ini
        popupText = TextView(this).apply {
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(ink)
        }
        val popupGo = MaterialButton(this).apply {
            text = "Buka"
            setOnClickListener { openBlockedPopup() }
        }
        val popupClose = iconButton(R.drawable.ic_close, "Tutup") {
            lastBlockedPopup?.let { popupMuted[AdBlock.hostOf(it)] = android.os.SystemClock.elapsedRealtime() + POPUP_MUTE_MS }
            hidePopupBar()
        }
        popupBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), 0, 0, 0)
            background = GradientDrawable().apply {
                cornerRadius = 16 * dp
                setColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
            }
            elevation = 8 * dp
            visibility = View.GONE
            addView(popupText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(popupGo)
            addView(popupClose)
        }

        // bilah cari di halaman (muncul dari menu): kolom, hitungan, sebelumnya, berikutnya, tutup
        fun textButton(label: String, desc: String, onClick: () -> Unit) = TextView(this).apply {
            text = label
            textSize = 18f
            gravity = Gravity.CENTER
            setTextColor(ink)
            contentDescription = desc
            setPadding((14 * dp).toInt(), (10 * dp).toInt(), (14 * dp).toInt(), (10 * dp).toInt())
            setOnClickListener { onClick() }
        }
        findInput = EditText(this).apply {
            setSingleLine()
            hint = "Cari di halaman"
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: android.text.Editable?) {
                    val q = s?.toString().orEmpty()
                    if (q.isEmpty()) {
                        web.clearMatches()
                        findCount.text = ""
                    } else {
                        web.findAllAsync(q)
                    }
                }
            })
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    web.findNext(true)
                    true
                } else {
                    false
                }
            }
        }
        findCount = TextView(this).apply { setTextColor(ink) }
        findBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((12 * dp).toInt(), 0, 0, 0)
            setBackgroundColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY))
            elevation = 8 * dp
            visibility = View.GONE
            addView(findInput, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(findCount)
            addView(textButton("▲", "Sebelumnya") { web.findNext(false) })
            addView(textButton("▼", "Berikutnya") { web.findNext(true) })
            addView(iconButton(R.drawable.ic_close, "Tutup pencarian") { closeFind() })
        }

        suggestList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        suggestBox = android.widget.ScrollView(this).apply {
            visibility = View.GONE
            isVerticalScrollBarEnabled = false
            elevation = 8 * dp
            background = GradientDrawable().apply {
                val r = 16 * dp
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
                setColor(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurface, Color.BLACK))
            }
            addView(suggestList, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        start = StartPage(this, onOpen = { go(it) })
        content = FrameLayout(this).apply {
            addView(wrap(web), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // tepat di atas WebView (indeks 1), di bawah spanduk; pembungkus WebView tab baru selalu masuk di indeks 0
            addView(start.view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(
                grab,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.TOP
                    setMargins((16 * dp).toInt(), (8 * dp).toInt(), (16 * dp).toInt(), 0)
                },
            )
            addView(
                banner,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                    setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt())
                },
            )
            addView(
                popupBar, // v0.36.80: di atas spanduk Unduh (margin bawahnya diatur di showPopupBar)
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                    setMargins((16 * dp).toInt(), 0, (16 * dp).toInt(), (16 * dp).toInt())
                },
            )
            addView(
                suggestBox, // v0.36.79: saran alamat, tepat di atas bar bawah
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                },
            )
            addView(
                findBar, // paling akhir = paling atas, menutupi spanduk selagi mencari
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM
                },
            )
        }
        zoomPanel = ZoomPanel(this, content, get = { BrowserStore.zoomFor(this, zoomHost()) }, set = { setPageZoom(it) })
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
                addView(loadBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))
                addView(bar)
            },
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = goBackOrLeave()
            },
        )

        // v0.36.36: keyboard ditutup lewat tombol Kembali sistem tidak melepas fokus kolom alamat, jadi kursornya tertinggal dan geser tab
        // mati (SwipeBar nonaktif selama kolom alamat berfokus). Begitu keyboard hilang, fokusnya dilepas.
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
            val ime = imeVisible()
            if (imeShown && !ime && urlBox.hasFocus()) {
                // v0.36.37: kolom alamat dikembalikan ke alamat halaman (kosong di halaman tab baru): hapus teks lalu tutup keyboard
                // tanpa menekan Go tidak lagi meninggalkan kolomnya kosong atau berisi ketikan setengah jadi
                urlBox.clearFocus()
                urlBox.setText(pageUrl)
            }
            imeShown = ime
        }

        val given = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("http") }
        if (parked != null) {
            // dibuka lagi setelah diminimalkan: halaman yang sama, masih hidup (tanpa muat ulang)
            pageUrl = parked.url.orEmpty()
            urlBox.setText(pageUrl)
            showStart(pageUrl.isEmpty() && curTab().url.isEmpty()) // tab baru yang belum dipakai diminimalkan: halaman tab baru lagi
            hitSeq = hits.values.maxOfOrNull { it.seq } ?: 0
            // pengukuran yang terputus saat diminimalkan diulang
            for (h in hits.values) if (h.kind.direct && !h.probed) probe(h, headersFor(h.url, h.referer))
            refresh()
            if (given != null) openGiven(given) else watchParkedEmpty(parked) // v0.36.238: dokumen titipan bisa mengosongkan diri selagi dijeda

        } else {
            val cu = curTab().url
            when {
                savedInstanceState != null && web.restoreState(savedInstanceState) != null -> applyAutoplayForCurrent(web) // Kembali/Maju dan gulir ikut pulih; v0.36.169: kebijakan autoplay ikut halaman yang dipulihkan
                given != null -> {
                    // v0.36.242: WebView masih kosong, jadi tab baru cukup ditambahkan tanpa membekukan yang lama
                    if (cu.isNotEmpty() && BrowserStore.tabs.size < BrowserStore.MAX_TABS) {
                        val inc = curTab().incognito
                        BrowserStore.tabs.add(BrowserStore.Tab().also { it.incognito = inc })
                        BrowserStore.cur = BrowserStore.tabs.lastIndex
                    }
                    go(given)
                    persistTabs()
                }
                cu.startsWith("http") -> go(cu) // tab yang tersimpan
                else -> {
                    // halaman terakhir hanya untuk pemasangan lama yang belum punya tab tersimpan; selain itu halaman tab baru
                    val last = if (restored) "" else SniffHeaders.lastPage(this)
                    if (last.startsWith("http")) go(last) else showStart(true)
                }
            }
        }
        updateTabCount()
    }

    // ---------- tab (v0.36.11) ----------

    /** WebView baru dengan setelan browser. Konteksnya pembungkus yang bisa ditukar (lihat [attachWeb]). */
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun newWebView(incognito: Boolean = false, onNoProfile: (() -> Unit)? = null) = WebView(MutableContextWrapper(applicationContext)).apply {
        // sebelum apa pun, WebView belum boleh memuat. Ditolak = tab tidak boleh berpura-pura penyamaran (lihat [downgradeIncognito])
        if (incognito && !Incognito.attach(this)) onNoProfile?.invoke()
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.javaScriptCanOpenWindowsAutomatically = false // tanpa popup yang tidak diminta user (lihat onCreateWindow)
        // v0.36.158 (audit #2): autoplay tanpa ketukan hanya untuk host YouTube ([MediaPolicy]); bawaan WebView (butuh ketukan) di tempat lain.
        // Dipasang per halaman lewat [applyAutoplay] (onPageStarted, [go], [attachWeb]); sebelum host diketahui tetap yang paling ketat.
        // Tab di latar tetap dijeda lewat [pauseMedia] dan onPause.
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setSupportMultipleWindows(true) // target=_blank dan window.open dari ketukan user -> tab baru
        // v0.36.129: zoom halaman dengan cubit (tombol +/- bawaan WebView tidak ditampilkan); meta viewport yang mengunci zoom dilonggarkan [PinchZoom]
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        PinchZoom.install(this)
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> pinching = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> pinching = false
            }
            false // WebView tetap memproses sentuhannya sendiri
        }
        // v0.36.19: UA dibuat sama persis dengan Chrome seluler ([chromeUa]); header X-Requested-With (berisi nama paket app, penanda
        // WebView yang dibaca Cloudflare dkk.) tidak dikirim ke situs mana pun
        settings.userAgentString = chromeUa()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        // v0.36.47: situs tidak mengikuti tema sistem (prefers-color-scheme dipaksa terang); gelap-terang halaman hanya ditentukan
        // saklar Mode malam/siang ([NightMode]). Tanpa ini situs yang punya tema gelap ikut gelap sendiri saat HP mode malam, lalu
        // bertabrakan dengan pembalikan warna (terang sesaat, lalu gelap).
        lockLightScheme(settings)
        applyNight(this, BrowserStore.nightMode(applicationContext))
        AdBlock.installFrames(this) // v0.36.48: pemburu spanduk di semua frame (termasuk iframe lintas situs)
        Privacy.install(this) // v0.36.82: sinyal opt-out + derau sidik jari di awal dokumen semua frame
        FrameRef.install(this) // v0.36.48: asal frame untuk Referer/Origin media di iframe lintas situs
        // v0.36.141: video halaman tontonan YouTube dibunyikan otomatis (tanpa ketuk "Ketuk untuk bunyikan").
        // v0.36.143 (audit #1): ketukan sintetis hanya lewat saat activity sedang tampil dan Beranda tidak menutupi WebView.
        // v0.36.144: izinnya dipasang activity yang tampil lewat [tapOk] (bukan ditangkap di sini), supaya WebView titipan tetap bekerja.
        AutoUnmute.install(this)
    }

    @Suppress("DEPRECATION")
    private fun lockLightScheme(settings: WebSettings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
    }

    /**
     * v0.36.47: pasang ([on]) atau lepas mode malam di [w]. Skrip awal dokumen jalan sebelum halaman digambar (tanpa kedipan terang)
     * di setiap halaman baru; latar WebView ikut hitam supaya tidak ada kilatan putih di antara halaman.
     */
    private fun applyNight(w: WebView, on: Boolean) {
        w.setBackgroundColor(if (on) Color.BLACK else Color.WHITE)
        // v0.36.173: pegangan skripnya dipegang [ScriptRegistry] (cadangan kalau WebView tanpa skrip awal dokumen: [Client.applyNight] per halaman).
        // v0.36.174: [ScriptRegistry.sync] (nyala = pasang kalau belum, mati = lepas); tidak lagi lepas-pasang manual tiap panggilan.
        ScriptRegistry.sync(w, NightMode.ENTRY.name, if (on) NightMode.ENTRY else null)
    }

    /**
     * UA bawaan WebView dibersihkan jadi bentuk Chrome seluler: "; wv" membuat sebagian situs menganggap ini WebView dan
     * menyajikan halaman lain / menolak, dan token " Version/4.0" hanya ada di WebView (Chrome asli tidak punya).
     */
    private fun chromeUa(): String =
        WebSettings.getDefaultUserAgent(applicationContext).replace("; wv", "").replace(" Version/4.0", "")

    /**
     * v0.36.6: WebView hidup lebih lama dari activity (dititipkan di ParkedWeb.view saat diminimalkan), jadi konteksnya
     * pembungkus: activity dipasang saat browser tampil, dilepas saat dititipkan (tidak membocorkan activity).
     */
    /**
     * v0.36.137: poster pengganti untuk <video> tanpa atribut poster (player MSE/blob seperti YouTube). Tanpa ini WebView memakai
     * ikon bawaannya (ic_media_video_poster) yang direntangkan ke seluruh kotak video, jadi muncul oval "play" raksasa.
     */
    private val blankPoster: Bitmap by lazy {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).also { it.eraseColor(Color.BLACK) }
    }

    private fun attachWeb(w: WebView) {
        (w.context as? MutableContextWrapper)?.baseContext = this
        w.webViewClient = Client()
        w.webChromeClient = object : WebChromeClient() {
            override fun getDefaultVideoPoster(): Bitmap? = blankPoster

            // v0.36.85: pencatat panggilan JS ([AdBlock.diagNet]) menulis lewat console; dipindah ke log jaringan sebagai baris "JS ..."
            override fun onConsoleMessage(cm: ConsoleMessage?): Boolean {
                val m = cm?.message().orEmpty()
                if (!m.startsWith("__dumul|")) return super.onConsoleMessage(cm)
                val parts = m.split('|', limit = 4)
                if (parts.size >= 3) NetLog.add("JS " + parts[1], parts[2] + (if (parts.size == 4) "  [" + parts[3] + "]" else ""), false, false)
                return true
            }

            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                loadBar.progress = newProgress
                loadBar.visibility = if (newProgress in 1..99) android.view.View.VISIBLE else android.view.View.GONE
                if (newProgress >= 100) (view?.parent as? SwipeRefreshLayout)?.isRefreshing = false
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                (window.decorView as FrameLayout).addView(
                    view,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }

            override fun onHideCustomView() = exitFullscreen()

            override fun onShowFileChooser(
                webView: WebView?,
                cb: ValueCallback<Array<Uri>>?,
                params: FileChooserParams?,
            ): Boolean {
                val intent = try {
                    params?.createIntent()
                } catch (_: Exception) {
                    null
                }
                if (cb == null || intent == null) return false
                filePicker?.onReceiveValue(null) // pilihan sebelumnya yang masih menggantung dibatalkan
                filePicker = cb
                try {
                    pickFile.launch(intent)
                } catch (_: Exception) {
                    filePicker = null
                    cb.onReceiveValue(null)
                }
                return true
            }

            override fun onCreateWindow(view: WebView?, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
                // popup tanpa ketukan user ditolak; yang lain: WebView sementara hanya untuk menangkap alamatnya, lalu jadi tab baru
                val msg = resultMsg ?: return false
                val transport = msg.obj as? WebView.WebViewTransport ?: return false
                if (!isUserGesture) {
                    // v0.36.88: dicatat ke Diagnosa (dulu ditolak diam-diam)
                    AdBlock.noteNav("(window.open tanpa ketukan)", false, false, false, "POPUP-TOLAK")
                    return false
                }
                // v0.36.44: yang diketuk user tepat sebelum popup muncul: tautan sungguhan (href http) atau bukan
                val hit = view?.hitTestResult
                val onLink = hit != null &&
                    (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) &&
                    hit.extra?.startsWith("http", ignoreCase = true) == true
                val tmp = WebView(applicationContext)
                // popup dari tab penyamaran: WebView sementara ini memuat alamat popup (dan menerima cookie-nya), jadi harus di profil
                // penyamaran juga; kalau profilnya tidak bisa dipasang, popup ditolak daripada dimuat di profil biasa
                if (curTab().incognito && !Incognito.attach(tmp)) {
                    tmp.destroy()
                    return false
                }
                var done = false
                // v0.36.103: WebView sementara ini juga bisa kehilangan proses render; tanpa penanganan sistem mematikan proses app
                var gone = false
                fun killTmp() {
                    if (gone) return
                    gone = true
                    runCatching { tmp.stopLoading() }
                    runCatching { tmp.destroy() }
                }
                fun take(u: String?) {
                    if (done || u.isNullOrEmpty() || !u.startsWith("http", ignoreCase = true)) return
                    done = true
                    val ad = AdBlock.shouldBlock(u, pageHost) // popup ke host iklan: dibuang, tidak jadi tab
                    // popup dari skrip (ketukan bukan pada tautan) ke situs lain: hampir selalu iklan; masuk pintu masuk login dan situs sendiri tetap boleh
                    val scripted = !ad && AdBlock.enabled && !onLink && !AdBlock.isAllowed(pageHost) && !popupOk(u)
                    AdBlock.noteNav(u, true, false, onLink, if (ad) "POPUP-IKLAN" else if (scripted) "POPUP-SKRIP" else "POPUP-TAB") // v0.36.88
                    if (ad || scripted) {
                        AdBlock.blockedOnPage.incrementAndGet()
                        if (scripted) lastBlockedPopup = u
                        runOnUiThread {
                            if (scripted) {
                                showPopupBar(u) // v0.36.80: spanduk dengan tombol Buka, bukan toast
                            } else {
                                Toast.makeText(this@BrowserActivity, "Popup iklan diblokir", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    // v0.36.89: lewat Handler utama. tmp.post() tidak pernah jalan: WebView sementara tidak menempel di layar,
                    // jadi runnable-nya menunggu "attach" yang tidak datang dan tab link tidak pernah dibuka
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        killTmp()
                        if (!ad && !scripted && !isFinishing && !isDestroyed) newTab(u, fromLink = true)
                    }
                }
                tmp.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView?, request: WebResourceRequest?): Boolean {
                        take(request?.url?.toString())
                        return true
                    }

                    override fun onPageStarted(v: WebView?, url: String?, favicon: Bitmap?) = take(url)

                    override fun onRenderProcessGone(v: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                        done = true
                        killTmp()
                        return true
                    }
                }
                transport.webView = tmp
                msg.sendToTarget()
                // v0.36.88: jendela sementara yang tidak pernah dapat alamat dicatat lalu dibuang (dulu menggantung di memori)
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                    if (!done) {
                        done = true
                        AdBlock.noteNav("(popup tanpa alamat)", true, false, onLink, "POPUP-KOSONG")
                        killTmp()
                    }
                }, 5_000)
                return true
            }
        }
        w.setOnLongClickListener { longPress() }
        w.setFindListener { active, total, _ -> findCount.text = if (total == 0) "0" else "${active + 1}/$total" }
        // tautan yang memang unduhan (Content-Disposition: attachment, dll.) diperlakukan seperti temuan
        w.setDownloadListener { url, _, disposition, mime, length -> downloadLink(url, disposition, mime, length) }
        Incognito.cookies(curTab().incognito).apply {
            setAcceptCookie(true)
            // v0.36.82: dulu selalu true; dibebaskan per situs di onPageStarted. v0.36.147 (audit #12): dihitung dari alamat tab saat
            // dipasang (bukan !block3p polos), supaya pengecualian YouTube tidak hilang di WebView titipan yang pindah tab/activity:
            // onPageStarted tidak terpicu navigasi SPA, jadi pengecualiannya tidak dipasang ulang di sana.
            setAcceptThirdPartyCookies(w, Privacy.accept3p(AdBlock.hostOf(w.url.orEmpty())))
        }
        applyAutoplay(w, w.url) // v0.36.158
        verticalGate.reset(UrlSuggest.isVerticalFeed(w.url), !MediaPolicy.requiresGesture(AdBlock.hostOf(w.url.orEmpty()), w.url)) // v0.36.241
    }

    private fun curTab(): BrowserStore.Tab = BrowserStore.tabs[BrowserStore.cur]

    /** v0.36.158/v0.36.239: autoplay hanya di host YouTube dan rute feed vertikal ([MediaPolicy]). */
    private fun applyAutoplay(w: WebView, url: String?) {
        val need = MediaPolicy.requiresGesture(AdBlock.hostOf(url.orEmpty()), url)
        if (w.settings.mediaPlaybackRequiresUserGesture != need) w.settings.mediaPlaybackRequiresUserGesture = need
    }

    /**
     * v0.36.169 (audit #10): Kembali/Maju memuat alamat dari riwayat tanpa lewat [go], jadi kebijakan autoplay harus dihitung dari
     * alamat tujuan ([delta] -1 = Kembali, +1 = Maju), bukan dari halaman yang sedang ditinggalkan.
     */
    private fun applyAutoplayForHistory(w: WebView, delta: Int) {
        val l = w.copyBackForwardList()
        applyAutoplay(w, l.getItemAtIndex(l.currentIndex + delta)?.url)
    }

    /** v0.36.169 (audit #10): sesudah `restoreState`, kebijakan autoplay mengikuti halaman aktif yang dipulihkan. */
    private fun applyAutoplayForCurrent(w: WebView) {
        applyAutoplay(w, w.copyBackForwardList().currentItem?.url ?: w.url)
    }

    /**
     * WebView menolak profil penyamaran: tab ini sebenarnya berjalan di profil biasa. Jangan ditampilkan sebagai penyamaran
     * (cookie dan riwayatnya akan bercampur dengan tab biasa sementara user mengira terpisah); jadikan tab biasa dan beri tahu.
     */
    private fun downgradeIncognito(t: BrowserStore.Tab) {
        t.incognito = false
        Toast.makeText(this, "Penyamaran tidak bisa dipakai di WebView ini. Tab dibuka sebagai tab biasa (riwayat dan cookie tersimpan).", Toast.LENGTH_LONG).show()
    }

    /** v0.36.44: popup skrip terakhir yang ditahan (untuk "Buka popup yang diblokir" di menu Adblock). Utas utama. */
    private var lastBlockedPopup: String? = null

    /** v0.36.80: tampilkan spanduk Buka untuk popup [u] yang baru ditahan (kecuali hostnya sudah didiamkan user di halaman ini). */
    private fun showPopupBar(u: String) {
        runOnUiThread {
            if (isFinishing || isDestroyed || !::popupBar.isInitialized) return@runOnUiThread
            val host = AdBlock.hostOf(u)
            val muteUntil = popupMuted[host]
            if (muteUntil != null && android.os.SystemClock.elapsedRealtime() < muteUntil) {
                AdBlock.noteNav(u, false, false, false, "SPANDUK-DIAM") // v0.36.88
                return@runOnUiThread
            }
            popupText.text = "Popup diblokir: ${host.ifEmpty { "?" }}"
            // di atas spanduk Unduh kalau sedang tampil; kalau tidak, sejajar dengannya
            (popupBar.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                val dp = resources.displayMetrics.density
                lp.bottomMargin = (16 * dp).toInt() +
                    if (banner.visibility == View.VISIBLE) ((maxOf(banner.height, (56 * dp).toInt())) + 8 * dp).toInt() else 0
                popupBar.layoutParams = lp
            }
            popupBar.visibility = View.VISIBLE
            popupBar.removeCallbacks(popupHide)
            popupBar.postDelayed(popupHide, 8_000)
        }
    }

    /** v0.36.90: lama X di spanduk popup mendiamkan host itu (dulu sampai halaman dimuat ulang, jadi di situs satu-halaman tidak pernah balik). */
    private val POPUP_MUTE_MS = 15_000L

    private fun hidePopupBar() {
        if (!::popupBar.isInitialized) return
        popupBar.removeCallbacks(popupHide)
        popupBar.visibility = View.GONE
    }

    /** v0.36.80: tombol Buka di spanduk: popup yang ditahan dibuka di tab baru (sama dengan Menu > Adblock > Buka popup yang diblokir). */
    private fun openBlockedPopup() {
        val u = lastBlockedPopup ?: return hidePopupBar()
        lastBlockedPopup = null
        hidePopupBar()
        newTab(u, fromLink = true)
    }

    /** Popup skrip yang tetap diizinkan: ke situs yang sama dengan halaman, atau ke layanan login yang lazim memakai jendela popup. */
    private fun popupOk(u: String): Boolean {
        val h = AdBlock.hostOf(u)
        if (h.isEmpty()) return false
        if (pageHost.isNotEmpty() && AdBlock.sameSite(h, pageHost)) return true
        return POPUP_AUTH.any { h == it || h.endsWith(".$it") }
    }

    /**
     * v0.36.11: tiap WebView dibungkus [SwipeRefreshLayout] sendiri: tarik ke bawah dari paling atas halaman = muat ulang.
     * Pembungkus mengingat targetnya sekali saja, jadi WebView baru (tab lain) selalu dapat pembungkus baru, dan pembungkus lama
     * dibuang bersama WebView-nya ([unmount]). Halaman yang isinya menggulir sendiri (bukan WebView-nya) tetap dibaca "di paling atas".
     */
    private fun wrap(w: WebView): SwipeRefreshLayout = SwipeRefreshLayout(this).apply {
        setDistanceToTriggerSync((96 * resources.displayMetrics.density).toInt())
        setProgressBackgroundColorSchemeColor(
            MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY),
        )
        setColorSchemeColors(MaterialColors.getColor(this@BrowserActivity, com.google.android.material.R.attr.colorPrimary, Color.BLUE))
        setOnChildScrollUpCallback { _, _ -> w.canScrollVertically(-1) || customView != null || pinching || UrlSuggest.isVerticalFeed(w.url) } // v0.36.238/v0.36.239: feed vertikal menggulir di kontainer internal, tarik-ke-bawah mencuri gesturnya
        setOnRefreshListener {
            reloadPage(w) // v0.36.98
            postDelayed({ isRefreshing = false }, 12_000) // jaring pengaman kalau halaman tidak pernah melapor selesai
        }
        addView(w, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** Lepas [w] dari layar bersama pembungkus tarik-ke-bawahnya. */
    private fun unmount(w: WebView) {
        val p = w.parent as? ViewGroup ?: return
        p.removeView(w)
        if (p is SwipeRefreshLayout) content.removeView(p)
    }

    /** Maju pudar dan mati kalau tidak ada halaman di depan. */
    private fun updateNav() {
        updateBarState()
    }

    /** Salin alamat dan judul halaman yang tampil ke tab aktif (untuk daftar tab). */
    private fun syncTab() {
        val t = curTab()
        web.url?.let { t.url = it }
        web.title?.takeIf { it.isNotEmpty() }?.let { t.title = it }
    }

    /** Beranda dari menu: halaman kosong ditaruh di atas halaman tab ini; Kembali menutupnya dan halaman semula tampil lagi. */
    private var homeOver = false

    /** Menu Beranda: tab ini jadi halaman kosong ([StartPage]). Halaman sebelumnya tetap di riwayat tab, Kembali membukanya lagi. */
    private fun goHome() {
        closeFind()
        if (onStart) return
        syncTab()
        // v0.36.138: halaman Beranda hanya menutupi WebView, activity tidak berhenti (onPause tidak terpanggil), jadi video yang
        // sedang diputar tetap bersuara di belakangnya. Dijeda eksplisit; Kembali memunculkan halamannya lagi dalam keadaan jeda.
        pauseMedia(web)
        showStart(true)
        homeOver = true
    }

    /** Tampilkan atau sembunyikan halaman tab baru. Selagi tampil: tombol Temuan disembunyikan dan kolom alamat dikosongkan. */
    private fun showStart(on: Boolean) {
        onStart = on
        if (!on) {
            homeOver = false
            if (this::web.isInitialized) releaseMedia(web) // Kembali dari Beranda: halaman semula boleh memutar lagi
        }
        start.view.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            start.refresh(curTab().incognito)
            pageUrl = ""
            loadBar.visibility = View.GONE
            if (!urlBox.hasFocus()) urlBox.setText("")
        }
        updateButton()
    }

    /** v0.36.14: simpan daftar tab ke disk (alamat, judul, mode desktop) supaya bertahan kalau app dimatikan sistem. */
    private fun persistTabs() {
        snapshotBack()
        BrowserStore.saveTabs(this)
    }

    /**
     * v0.36.21: daftar halaman "Kembali" tab [t]: [BrowserStore.Tab.base] (riwayat yang sudah hilang) lalu halaman-halaman
     * sebelum halaman sekarang di riwayat WebView. Tanpa duplikat berurutan, paling lama [BrowserStore.MAX_BACK].
     */
    private fun effectiveBack(t: BrowserStore.Tab): List<String> {
        val out = ArrayList<String>(t.base)
        try {
            val l = web.copyBackForwardList()
            for (i in 0 until l.currentIndex) {
                val u = l.getItemAtIndex(i)?.url ?: continue
                if (u.startsWith("http") && out.lastOrNull() != u) out.add(u)
            }
        } catch (_: Exception) {
            // WebView sedang tidak bisa ditanya: pakai yang ada
        }
        return out.takeLast(BrowserStore.MAX_BACK)
    }

    private fun snapshotBack() {
        if (BrowserStore.tabs.isEmpty()) return
        val t = curTab()
        t.snap = effectiveBack(t)
    }

    private fun updateTabCount() {
        tabBtn.text = BrowserStore.tabs.size.toString()
        // tab penyamaran: kotak hitungan tab diisi warna utama supaya jelas sedang di mode penyamaran
        val inc = BrowserStore.tabs.getOrNull(BrowserStore.cur)?.incognito == true
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val primary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary, Color.BLUE)
        val onPrimary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnPrimary, Color.WHITE)
        tabBtn.setTextColor(if (inc) onPrimary else ink)
        tabBtn.background = GradientDrawable().apply {
            setStroke((2 * resources.displayMetrics.density).toInt(), if (inc) primary else ink)
            cornerRadius = 4 * resources.displayMetrics.density
            if (inc) setColor(primary)
        }
    }

    /** Lepas WebView tab aktif. [keep]: simpan keadaannya di tab (beku); false = tab ini dibuang. */
    private fun freezeCurrent(keep: Boolean, hold: Boolean = false) {
        val t = curTab()
        exitFullscreen()
        closeFind()
        if (keep) {
            syncTab()
            t.snap = effectiveBack(t) // tab beku tetap punya daftar Kembali untuk disimpan ke disk
            val b = Bundle()
            web.saveState(b)
            t.state = b
        }
        unmount(web)
        if (keep && hold) {
            holdWeb(t, web) // v0.36.98: tab pembuka ditahan hidup, tidak dibuang
            return
        }
        web.webViewClient = WebViewClient() // panggilan balik terakhir tidak boleh menyentuh layar ini
        web.webChromeClient = null
        web.setDownloadListener(null)
        web.setOnLongClickListener(null)
        web.setFindListener(null)
        web.destroy()
    }

    /**
     * v0.36.137: jeda semua <video>/<audio> di dokumen utama [w]. WebView.onPause() saja tidak menjamin media berhenti (YouTube
     * mobile memang melanjutkan audio saat halaman tak terlihat), jadi dijeda eksplisit sebelum WebView ditahan atau dititipkan.
     * Iframe (mis. pemutar tersemat) tidak terjangkau dari sini.
     */
    private fun pauseMedia(w: WebView) {
        // v0.36.157 (audit #1): bukan hanya sekali tembak. Selama tahan, pendengar `play`/`playing` (fase tangkap, jadi menjangkau media
        // yang baru ditambahkan: playlist maju sendiri, autoplay berikutnya) menjeda lagi media yang mulai tanpa gestur user.
        // Ketukan user sendiri lolos (userActivation aktif), jadi tidak pernah mengunci pemutar kalau [releaseMedia] terlewat.
        runCatching {
            w.evaluateJavascript(
                "(function(){var d=document;window.__dumulHold=true;" +
                    "if(!window.__dumulHoldL){window.__dumulHoldL=function(ev){if(!window.__dumulHold)return;" +
                    "var u=navigator.userActivation;if(u&&u.isActive)return;" +
                    "var t=ev.target;if(t&&t.pause){try{t.pause()}catch(e){}}};" +
                    "d.addEventListener('play',window.__dumulHoldL,true);d.addEventListener('playing',window.__dumulHoldL,true)}" +
                    "d.querySelectorAll('video,audio').forEach(function(m){try{m.pause()}catch(e){}})})()",
                null,
            )
        }
    }

    /** v0.36.157: tab tampil lagi; media boleh mulai seperti biasa (lawan [pauseMedia]). */
    private fun releaseMedia(w: WebView) {
        runCatching { w.evaluateJavascript("window.__dumulHold=false", null) }
    }

    private val MAX_HELD = 2
    private val RESTORE_WATCH_MS = 10_000L

    /** v0.36.98: titipkan [w] (milik tab [t], sudah dilepas dari layar) hidup-hidup; yang paling lama ditahan dibuang kalau lewat [MAX_HELD]. */
    private fun holdWeb(t: BrowserStore.Tab, w: WebView) {
        held.firstOrNull { it.tab === t }?.let { dropHeld(it) }
        val h = Held(t, w)
        // klien pengaman: tanpa ini proses render yang mati (memori sempit) menjatuhkan seluruh app lewat WebViewClient bawaan
        w.webViewClient = object : WebViewClient() {
            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                h.dead = true
                return true
            }
        }
        w.webChromeClient = null
        w.setDownloadListener(null)
        w.setOnLongClickListener(null)
        w.setFindListener(null)
        pauseMedia(w) // sebelum onPause: tab pembuka yang ditahan tidak boleh terus berbunyi
        w.onPause()
        (w.context as? MutableContextWrapper)?.baseContext = applicationContext // tidak membocorkan activity
        held.add(h)
        while (held.size > MAX_HELD) dropHeld(held[0])
    }

    private fun dropHeld(h: Held) {
        held.remove(h)
        try {
            h.web.destroy()
        } catch (_: Exception) {
            // sudah rusak: tidak ada yang perlu dibersihkan lagi
        }
    }

    private fun dropAllHeld() {
        while (held.isNotEmpty()) dropHeld(held[0])
    }

    /**
     * v0.36.98: jaring pengaman untuk tab beku yang dipulihkan lewat restoreState: kalau dalam [RESTORE_WATCH_MS] halamannya belum
     * selesai dimuat (putih kosong, tidak mau muat ulang), halaman dimuat dari alamatnya lagi ([freshLoad]).
     */
    private fun armRestoreWatch(w: WebView, t: BrowserStore.Tab) {
        val seq = ++restoreSeq
        restoreDone = false
        restoreBack = t.snap
        w.postDelayed({
            if (seq != restoreSeq || restoreDone || w !== web || isFinishing || isDestroyed) return@postDelayed
            freshLoad(w)
        }, RESTORE_WATCH_MS)
    }

    /** Muat alamat tab aktif dari nol (tanpa riwayat hasil pulihan yang rusak); halaman-halaman sebelumnya diingat di [BrowserStore.Tab.base]. */
    private fun freshLoad(w: WebView) {
        val t = curTab()
        val u = t.url
        restoreSeq++
        restoreDone = true
        if (!u.startsWith("http")) {
            w.reload()
            return
        }
        t.base.clear()
        t.base.addAll(restoreBack)
        wipeHistory = true
        w.stopLoading()
        applyAutoplay(w, u) // v0.36.158
        w.loadUrl(u)
    }

    /**
     * v0.36.238/v0.36.240: probe isi dokumen sekali jalan, satu evaluateJavascript untuk dua pagar.
     * Status: "busy" masih memuat, "empty" kosong polos, "ok" sehat tanpa penanda loading,
     * "feed:<len>" artikel feed sudah ada, "skeleton:<len>" penanda loading ada tapi artikel nol.
     * SPA seperti Facebook bisa mengosongkan dokumennya atau meninggalkan skeleton selagi dijeda/ditinggalkan
     * sementara renderer-nya tetap hidup, jadi pagar render-gone tidak kena dan reload() biasa tidak memulihkan.
     */
    private fun probeDoc(w: WebView, act: (String) -> Unit) {
        val u = w.url.orEmpty()
        if (!u.startsWith("http")) { act("ok"); return }
        w.evaluateJavascript(
            "(function(){if(document.readyState!=='complete')return'busy';var b=document.body;if(!b)return'empty';" +
                "var t=(b.innerText||'').trim().length;" +
                "if(Array.prototype.some.call(b.querySelectorAll('article,[role=\"article\"]')," +
                "function(a){return(a.innerText||'').trim().length>=40}))return'feed:'+t;" +
                "if(b.querySelector('[aria-busy=\"true\"],[role=\"progressbar\"]'))return'skeleton:'+t;" +
                "var m=b.querySelector('video,canvas,img,iframe');" +
                "if(!m&&(b.children.length===0||t===0))return'empty';" +
                "return(t<400&&!b.querySelector('input[type=\"password\"]'))?'thin:'+t:'ok'})()",
        ) { raw -> act(raw?.trim('"') ?: "ok") }
    }

    private fun ifDocEmpty(w: WebView, act: (Boolean) -> Unit) = probeDoc(w) { act(it == "empty") }

    /** v0.36.238: sesudah WebView titipan dipasang lagi, cek sekali isi dokumennya; kosong = muat segar dari alamat tab. */
    private fun watchParkedEmpty(w: WebView) {
        val seq = ++restoreSeq
        w.postDelayed({
            if (seq != restoreSeq || w !== web || isFinishing || isDestroyed) return@postDelayed
            ifDocEmpty(w) { empty -> if (empty && seq == restoreSeq && w === web && !isFinishing && !isDestroyed) freshLoad(w) }
        }, 600) // beri SPA kesempatan remount dulu sesudah onResume
        armFbHomeWatch(w) // v0.36.240: skeleton lolos cek kosong di atas, watchdog yang menangkapnya
    }

    /**
     * v0.36.240/v0.36.243: watchdog skeleton beranda FB. Balik ke beranda (SPA, Kembali, resume, parkir, tab ditahan) bisa
     * meninggalkan placeholder loading yang fetch feed-nya tidak pernah dilanjutkan SPA-nya. Probe berkala (pertama +8 dtk,
     * lalu tiap 6 dtk) sampai feed terlihat atau jatah [FbSkeleton.MAX_TICKS] habis. Dua probe berturut nyangkut = muat
     * segar. Anti-loop: maks [FbSkeleton.MAX_FIRES] muat segar per tab+alamat; jatah kembali sesudah feed terlihat atau
     * [FbSkeleton.RESET_MS] tanpa muat segar. Status tiap probe masuk laporan Diagnosa.
     */
    private fun armFbHomeWatch(w: WebView) {
        val u = w.url.orEmpty()
        if (!UrlSuggest.isFbHome(u) || onStart || homeOver) { fbHomeSeq++; fbHomeArmedUrl = null; return }
        if (fbHomeArmedUrl == u) return // sudah terpasang untuk alamat ini; jangan undur terus oleh update riwayat SPA
        fbHomeArmedUrl = u
        val seq = ++fbHomeSeq
        var prev: String? = null
        var ticks = 0
        fun alive() = seq == fbHomeSeq && w === web && !isFinishing && !isDestroyed && !onStart && !homeOver &&
            UrlSuggest.isFbHome(w.url)
        fun tick(delay: Long) {
            w.postDelayed({
                if (!alive()) return@postDelayed
                probeDoc(w) { st ->
                    if (!alive()) return@probeDoc
                    FbSkeleton.note("probe ${++ticks}: $st")
                    if (st.startsWith("feed:")) {
                        fbHomeFiredTab = null; fbHomeFiredUrl = null; fbHomeFires = 0; fbHomeArmedUrl = null
                        return@probeDoc
                    }
                    if (FbSkeleton.stuck(prev, st)) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (fbHomeFiredTab !== curTab() || fbHomeFiredUrl != w.url || now - fbHomeFiredAt > FbSkeleton.RESET_MS) fbHomeFires = 0
                        if (fbHomeFires < FbSkeleton.MAX_FIRES) {
                            fbHomeFires++
                            FbSkeleton.note("muat segar ke-$fbHomeFires")
                            fbHomeFiredTab = curTab(); fbHomeFiredUrl = w.url; fbHomeFiredAt = now
                            fbHomeArmedUrl = null
                            syncTab() // alamat SPA beranda belum tentu ada di tab; freshLoad memuat dari alamat tab
                            restoreBack = effectiveBack(curTab()) // jangan timpa riwayat Kembali dengan restoreBack basi
                            freshLoad(w)
                            armFbHomeWatch(w) // jadwalkan lagi: hasil muat segar juga bisa nyangkut
                            return@probeDoc
                        }
                    }
                    prev = st
                    if (ticks < FbSkeleton.MAX_TICKS) tick(6_000) else fbHomeArmedUrl = null
                }
            }, delay)
        }
        tick(8_000)
    }

    /** Muat ulang: kalau halaman hasil pulihan belum utuh atau dokumennya kosong polos, muat dari nol (reload() di WebView seperti itu tidak berefek). */
    private fun reloadPage(w: WebView = web) {
        if (w !== web) { w.reload(); return }
        if (!restoreDone) { freshLoad(w); return }
        // cek dulu sebelum reload: reload yang sudah jalan membuat readyState sibuk dan cek kosongnya tidak akan kena
        ifDocEmpty(w) { empty -> if (w === web) { if (empty) freshLoad(w) else w.reload() } }
    }

    /** Pasang WebView baru untuk tab aktif: muat [url] kalau diberikan, selain itu pulihkan keadaan bekunya, atau halaman awal. */
    private fun openCurrent(url: String?) {
        zoomPanel.dismiss() // panel zoom milik tab sebelumnya
        translator.reset()
        val t = curTab()
        restoreSeq++ // pengawas pemulihan tab sebelumnya tidak berlaku lagi
        fbHomeSeq++; fbHomeArmedUrl = null // v0.36.240: watchdog tab sebelumnya tidak berlaku lagi
        restoreDone = true
        // v0.36.98: tab ini ditahan hidup waktu ditinggalkan: pakai WebView-nya lagi, tanpa muat ulang atau pulihkan riwayat
        val reuse = held.firstOrNull { it.tab === t }
        if (reuse != null && (reuse.dead || url != null)) {
            dropHeld(reuse)
        } else if (reuse != null) {
            held.remove(reuse)
        }
        val keepAlive = reuse?.takeIf { !it.dead && url == null }
        val w = keepAlive?.web ?: newWebView(t.incognito, onNoProfile = { downgradeIncognito(t) })
        NetLog.off = t.incognito // log jaringan tidak mencatat tab penyamaran
        NetLog.clear()
        if (keepAlive == null && (t.desktop || t.ua != 0)) applyAgent(w, t) // sebelum memuat apa pun, supaya halaman pertama sudah memakai alamat pilihan
        attachWeb(w)
        if (keepAlive != null) {
            w.onResume()
            releaseMedia(w) // v0.36.157: tab yang ditahan tampil lagi
        }
        web = w
        content.addView(wrap(w), 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        hits.clear()
        resetDisguised() // temuan halaman tab sebelumnya tidak berlaku; halaman ini mencari sendiri saat dimuat
        fbTracks.clear()
        dismissed.clear()
        sniffOn = t.sniff // pengintai per tab: tab lain tidak ikut menyala
        pageUrl = t.url
        urlBox.setText(t.url)
        val st = t.state
        t.state = null
        showStart(false)
        when {
            keepAlive != null -> {
                w.url?.let { t.url = it }
                pageUrl = t.url
                urlBox.setText(t.url)
                loadBar.progress = w.progress
                loadBar.visibility = if (w.progress in 1..99) View.VISIBLE else View.GONE
                updateNav()
                armFbHomeWatch(w) // v0.36.240: tab ditahan hidup balik tanpa cek apa pun sebelumnya
            }
            url != null -> go(url)
            st != null && w.restoreState(st) != null -> {
                applyAutoplayForCurrent(w) // v0.36.169 (audit #10): halaman yang dipulihkan bukan lewat go()
                armRestoreWatch(w, t)
                armFbHomeWatch(w) // v0.36.240: shell FB selesai dimuat melucuti armRestoreWatch walau feed masih skeleton
            }
            t.url.startsWith("http") -> {
                applyAutoplay(w, t.url) // v0.36.158
                w.loadUrl(t.url)
            }
            else -> showStart(true) // tab baru: halaman awal buatan sendiri, tidak lagi langsung ke mesin pencari
        }
        refresh()
        updateTabCount()
    }

    /** [fromLink]: dibuka dari link di halaman (bukan tombol Tab baru), jadi Kembali di halaman pertamanya menutup tab ini. */
    private fun newTab(url: String? = null, fromLink: Boolean = false, incognito: Boolean = curTab().incognito) {
        if (BrowserStore.tabs.size >= BrowserStore.MAX_TABS) {
            // penuh: link tetap terbuka, di tab yang sama
            if (url != null) go(url) else Toast.makeText(this, "Maksimal ${BrowserStore.MAX_TABS} tab", Toast.LENGTH_SHORT).show()
            return
        }
        freezeCurrent(keep = true, hold = fromLink) // v0.36.98: tab pembuka ditahan hidup supaya Kembali ke sana instan
        BrowserStore.tabs.add(BrowserStore.Tab().also {
            it.fromLink = fromLink
            it.incognito = incognito // tab baru dari tab penyamaran (tombol +, link) ikut penyamaran
        })
        BrowserStore.cur = BrowserStore.tabs.lastIndex
        openCurrent(url)
        persistTabs()
    }

    // ---------- terjemahkan halaman (v0.36.43) ----------

    /** Menu Terjemahkan: belum diterjemahkan = terjemahkan ke Indonesia; sudah = pilih Tampilkan asli atau Terjemahkan konten baru. */
    private fun toggleTranslate() {
        if (onStart || web.url.isNullOrEmpty()) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        if (!translator.active) {
            translator.start()
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Halaman diterjemahkan")
            .setItems(arrayOf("Tampilkan asli", "Terjemahkan konten baru")) { _, which ->
                if (which == 0) translator.restore() else translator.start()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    // ---------- mode penyamaran (v0.36.41) ----------

    /** Tombol Penyamaran di daftar tab: buka tab penyamaran baru (di HP tanpa profil WebView terpisah, tanya dulu). */
    private fun openIncognitoTab(url: String? = null) {
        // v0.36.79: dengan [url] (tahan link > Buka di tab Privat). Tab penuh: jangan jatuh ke tab biasa, karena itu membocorkan penyamaran
        if (url != null && BrowserStore.tabs.size >= BrowserStore.MAX_TABS) {
            Toast.makeText(this, "Maksimal ${BrowserStore.MAX_TABS} tab, tutup satu dulu", Toast.LENGTH_SHORT).show()
            return
        }
        if (Incognito.supported()) {
            newTab(url, fromLink = url != null, incognito = true)
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Mode penyamaran")
            .setMessage("WebView di HP ini belum bisa memisahkan cookie. Tab penyamaran tetap tanpa riwayat dan tidak disimpan, tapi cookie dan login-nya tercampur dengan tab biasa. Perbarui Android System WebView supaya terpisah sepenuhnya.")
            .setPositiveButton("Lanjut") { _, _ -> newTab(url, fromLink = url != null, incognito = true) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirmExitIncognito() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Tutup semua tab penyamaran?")
            .setMessage("Semua tab penyamaran ditutup dan cookie serta data situsnya dihapus.")
            .setPositiveButton("Tutup") { _, _ -> exitIncognito() }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Tutup semua tab penyamaran, hapus profilnya, lalu pindah ke tab biasa terdekat sebelum kelompok penyamaran. */
    private fun exitIncognito() {
        val tabs = BrowserStore.tabs
        if (tabs.none { it.incognito }) return
        val before = tabs.take(BrowserStore.cur + 1).count { !it.incognito }
        val wasIncognito = curTab().incognito
        if (wasIncognito) freezeCurrent(keep = false)
        tabs.removeAll { it.incognito }
        if (tabs.isEmpty()) tabs.add(BrowserStore.Tab())
        BrowserStore.cur = (before - 1).coerceIn(0, tabs.lastIndex)
        if (wasIncognito) openCurrent(null) else updateTabCount()
        // WebView penyamaran yang masih dititipkan menahan profilnya: tanpa dibuang dulu, deleteProfile gagal dan cookie hidup lagi
        for (h in held.filter { it.tab.incognito }) dropHeld(h)
        Incognito.wipe()
        persistTabs()
    }

    // ---------- layar penuh, cari di halaman, mode desktop (v0.36.12) ----------

    /** Tutup video layar penuh (tombol Kembali, atau tab ditinggalkan) dan tampilkan lagi bilah sistem. */
    private fun exitFullscreen() {
        val v = customView ?: return
        (v.parent as? ViewGroup)?.removeView(v)
        customView = null
        val cb = customCallback
        customCallback = null
        cb?.onCustomViewHidden()
        WindowInsetsControllerCompat(window, window.decorView).show(WindowInsetsCompat.Type.systemBars())
    }

    private fun showFind() {
        findBar.visibility = View.VISIBLE
        findInput.requestFocus()
        findInput.selectAll()
        findInput.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(findInput, InputMethodManager.SHOW_IMPLICIT) }
        val q = findInput.text.toString()
        if (q.isNotEmpty()) web.findAllAsync(q)
    }

    private fun closeFind() {
        if (findBar.visibility != View.VISIBLE) return
        web.clearMatches()
        findCount.text = ""
        findBar.visibility = View.GONE
        findInput.clearFocus()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(findInput.windowToken, 0)
    }

    /**
     * Alamat browser tab [t]: pilihan Agen pengguna ([UserAgents], v0.36.20) kalau ada; selain itu [BrowserStore.Tab.desktop] = Chrome Linux
     * (tanpa "Android" dan "Mobile"); selain itu bawaan WebView tanpa "; wv".
     */
    private fun uaFor(t: BrowserStore.Tab): String {
        val base = chromeUa()
        val chrome = Regex("Chrome/[\\d.]+").find(base)?.value ?: "Chrome/120.0.0.0"
        if (t.ua != 0) UserAgents.presets.getOrNull(t.ua)?.let { return it.build(chrome) }
        if (!t.desktop) return base
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    }

    private fun applyAgent(w: WebView, t: BrowserStore.Tab) {
        val wide = t.desktop || (t.ua != 0 && UserAgents.presets.getOrNull(t.ua)?.wide == true)
        w.settings.userAgentString = uaFor(t)
        w.settings.useWideViewPort = wide // mati = perilaku bawaan sebelum ada mode desktop
        w.settings.loadWithOverviewMode = wide
    }

    private fun toggleDesktop() {
        val t = curTab()
        t.desktop = !t.desktop
        t.ua = 0 // Mode desktop dan pilihan Agen pengguna tidak dipakai bersamaan
        applyAgent(web, t)
        web.reload()
        persistTabs()
    }

    /** Dialog pilih Agen pengguna untuk tab ini; halaman dimuat ulang kalau berubah. */
    private fun showUserAgent() {
        val t = curTab()
        val labels = UserAgents.presets.map { it.label }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Agen pengguna")
            .setSingleChoiceItems(labels, t.ua) { d, which ->
                d.dismiss()
                if (which != t.ua) {
                    t.ua = which
                    applyAgent(web, t)
                    if (!onStart && web.url != null) web.reload()
                    persistTabs()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun canSwipeTab(dir: Int): Boolean = (BrowserStore.cur + dir) in BrowserStore.tabs.indices

    private var swipeToast: Toast? = null

    /** Pindah ke tab sebelah ([dir] 1 = berikutnya, -1 = sebelumnya). Di ujung tidak berputar. Dipanggil dari [SwipeBar]. */
    private fun swipeTab(dir: Int) {
        val i = BrowserStore.cur + dir
        if (i !in BrowserStore.tabs.indices) return
        switchTab(i)
        val t = curTab()
        swipeToast?.cancel() // geser beruntun: toast lama diganti, tidak antre
        swipeToast = Toast.makeText(
            this,
            "${i + 1}/${BrowserStore.tabs.size} · " + t.title.ifEmpty { hostOf(t.url).ifEmpty { "Tab baru" } },
            Toast.LENGTH_SHORT,
        ).also { it.show() }
    }

    /**
     * v0.36.30: geser di seluruh bar bawah (tombol, kolom alamat, celah) = pindah tab.
     * Dulu hanya kolom alamat dan hanya kalau gerakannya cukup ngebut (fling); sekarang cukup digeser melewati jarak tertentu.
     * Selama digeser, kolom alamat ikut jari (lebih berat kalau di ujung daftar tab), lalu meluncur keluar, tab ditukar, dan
     * kolom alamat masuk dari sisi seberang. Penukaran tab dikerjakan sesudah jari lepas (bukan di dalam rangkaian sentuhan),
     * dan geseran baru diabaikan selama animasi berjalan supaya WebView tidak dibuat-dibuang beruntun. Tidak aktif saat mengetik alamat.
     */
    private inner class SwipeBar(ctx: android.content.Context) : LinearLayout(ctx) {
        var pill: View? = null
        private var downX = 0f
        private var downY = 0f
        private var dragging = false
        private var tracking = false
        private var busy = false

        /** v0.36.36: sentuhan dimulai di kolom alamat (di luar tombol Temuan) selagi tidak berfokus: ditangani bar, bukan kolom alamat. */
        private var onPill = false
        private var vt: android.view.VelocityTracker? = null
        private val slop = android.view.ViewConfiguration.get(ctx).scaledTouchSlop
        private val dens = ctx.resources.displayMetrics.density

        private fun begin(ev: MotionEvent) {
            downX = ev.x
            downY = ev.y
            dragging = false
            tracking = !busy && !urlBox.hasFocus()
            onPill = tracking && hitsPill(ev)
            vt?.recycle()
            vt = android.view.VelocityTracker.obtain().also { it.addMovement(ev) }
        }

        private fun cleanup() {
            vt?.recycle()
            vt = null
            dragging = false
            tracking = false
            onPill = false
        }

        /** Titik sentuh ada di kolom alamat tapi bukan di tombol Temuan (yang tinggal di dalamnya dan tetap menerima ketukan sendiri). */
        private fun hitsPill(ev: MotionEvent): Boolean {
            val p = pill ?: return false
            val x = ev.x.toInt()
            val y = ev.y.toInt()
            if (x < p.left || x > p.right || y < p.top || y > p.bottom) return false
            if (found.visibility == View.VISIBLE) {
                val r = android.graphics.Rect()
                found.getHitRect(r)
                r.offset(p.left, p.top)
                if (r.contains(x, y)) return false
            }
            return true
        }

        private fun isHorizontal(ev: MotionEvent): Boolean {
            val dx = ev.x - downX
            val dy = ev.y - downY
            return Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    begin(ev)
                    // v0.36.36: di kolom alamat yang belum berfokus, bar mengambil seluruh sentuhan sejak awal: geser = pindah tab,
                    // ketukan bersih = fokus + keyboard (lihat onTouchEvent). Dulu kolom alamat menerima sentuhan dulu, jadi geseran yang
                    // sedikit miring (jari lepas sebelum cukup horizontal) terbaca sebagai ketukan dan kolom alamat berfokus tanpa sengaja.
                    if (onPill) return true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(ev)
                    if (tracking && !dragging && isHorizontal(ev)) {
                        dragging = true
                        parent?.requestDisallowInterceptTouchEvent(true)
                        return true // tombol di bar menerima CANCEL, jadi tidak ada ketukan nyasar
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> cleanup()
            }
            return false
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    begin(ev)
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    vt?.addMovement(ev)
                    if (!dragging && tracking && isHorizontal(ev)) dragging = true
                    if (dragging) {
                        val dx = ev.x - downX
                        val ok = canSwipeTab(if (dx < 0) 1 else -1)
                        pill?.translationX = dx * (if (ok) 0.7f else 0.25f)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    vt?.addMovement(ev)
                    vt?.computeCurrentVelocity(1000)
                    val vx = vt?.xVelocity ?: 0f
                    val dx = ev.x - downX
                    val dy = ev.y - downY
                    val was = dragging
                    val tap = onPill && !was && Math.abs(dx) <= slop && Math.abs(dy) <= slop
                    cleanup()
                    if (was) finish(dx, vx) else if (tap) focusUrl()
                }
                MotionEvent.ACTION_CANCEL -> {
                    val was = dragging
                    cleanup()
                    if (was) bounce()
                }
            }
            return true
        }

        /** Ketukan bersih di kolom alamat: fokus, pilih semua (bawaan kolom), dan tampilkan keyboard. */
        private fun focusUrl() {
            urlBox.isFocusableInTouchMode = true // v0.36.99: fokus hanya lewat ketukan
            urlBox.requestFocus()
            getSystemService(InputMethodManager::class.java)?.showSoftInput(urlBox, InputMethodManager.SHOW_IMPLICIT)
        }

        private fun bounce() {
            pill?.animate()?.translationX(0f)?.setDuration(180)?.setInterpolator(android.view.animation.OvershootInterpolator())?.start()
        }

        private fun finish(dx: Float, vx: Float) {
            val dir = if (dx < 0) 1 else -1
            val far = Math.abs(dx) > 64 * dens || (Math.abs(vx) > 700f && Math.abs(dx) > 16 * dens && (vx < 0) == (dx < 0))
            val p = pill
            if (p == null || !far || !canSwipeTab(dir)) {
                bounce()
                return
            }
            busy = true
            val w = (if (p.width > 0) p.width else (240 * dens).toInt()) * 0.6f
            p.animate().translationX(-dir * w).alpha(0f).setDuration(90).withEndAction {
                if (!isFinishing) swipeTab(dir)
                p.translationX = dir * w
                p.animate().translationX(0f).alpha(1f).setDuration(150)
                    .setInterpolator(android.view.animation.DecelerateInterpolator())
                    .withEndAction { busy = false }
                    .start()
            }.start()
        }
    }

    /** v0.36.21: bersihkan riwayat WebView begitu halaman hasil Kembali cadangan selesai dimuat ([goBackOrLeave]). */
    private var wipeHistory = false

    /** Kembali di halaman; kalau sudah di halaman pertama: tab dari link ditutup (balik ke tab sebelumnya), selain itu minimalkan. */
    private fun goBackOrLeave() {
        when {
            customView != null -> exitFullscreen()
            findBar.visibility == View.VISIBLE -> closeFind()
            onStart && homeOver -> {
                // Beranda ditutup: halaman semula tampil lagi
                showStart(false)
                pageUrl = web.url.orEmpty()
                if (!urlBox.hasFocus()) urlBox.setText(pageUrl)
                refresh()
            }
            web.canGoBack() -> {
                applyAutoplayForHistory(web, -1) // v0.36.169 (audit #10)
                web.goBack()
            }
            curTab().base.isNotEmpty() -> {
                // v0.36.21: riwayat WebView habis tapi halaman sebelumnya masih diingat: muat itu, lalu riwayat dibersihkan
                // setelah selesai dimuat supaya Kembali berikutnya tidak berputar balik ke halaman yang baru ditinggalkan
                val t = curTab()
                val u = t.base.removeAt(t.base.lastIndex)
                wipeHistory = true
                go(u)
            }
            curTab().fromLink && BrowserStore.tabs.size > 1 -> closeTab(BrowserStore.cur, undoable = false)
            else -> minimize()
        }
    }

    private fun switchTab(i: Int) {
        if (i == BrowserStore.cur || i !in BrowserStore.tabs.indices) return
        freezeCurrent(keep = true)
        BrowserStore.cur = i
        openCurrent(null)
        persistTabs()
    }

    /**
     * Tutup tab [i]. Tab terakhir yang ditutup diganti satu tab baru (halaman awal). [undoable]: tab biasa yang punya halaman
     * dicatat di [BrowserStore.closed] supaya bisa diurungkan ([undoCloseTab]); tab penyamaran tidak pernah dicatat.
     */
    private fun closeTab(i: Int, undoable: Boolean = true) {
        val tabs = BrowserStore.tabs
        if (i !in tabs.indices) return
        val gone = tabs[i]
        held.firstOrNull { it.tab === gone }?.let { dropHeld(it) } // v0.36.98
        if (undoable && !gone.incognito && (gone.url.isNotEmpty() || gone.state != null)) {
            if (i == BrowserStore.cur) {
                // WebView-nya sebentar lagi dibuang: simpan halaman dan riwayat Kembali/Maju-nya di tab dulu
                syncTab()
                gone.snap = effectiveBack(gone)
                val b = Bundle()
                web.saveState(b)
                gone.state = b
            }
            BrowserStore.closed.add(BrowserStore.Closed(i, gone, i == BrowserStore.cur))
            while (BrowserStore.closed.size > BrowserStore.MAX_CLOSED) BrowserStore.closed.removeAt(0)
        }
        if (i == BrowserStore.cur) {
            val wasLink = curTab().fromLink
            freezeCurrent(keep = false)
            tabs.removeAt(i)
            if (tabs.isEmpty()) tabs.add(BrowserStore.Tab())
            // tab dari link: kembali ke tab di depannya (pembukanya); selain itu tab yang menggantikan posisinya
            BrowserStore.cur = (if (wasLink) i - 1 else i).coerceIn(0, tabs.lastIndex)
            openCurrent(null)
        } else {
            tabs.removeAt(i)
            if (i < BrowserStore.cur) BrowserStore.cur--
            updateTabCount()
        }
        if (tabs.none { it.incognito }) Incognito.wipe() // tab penyamaran terakhir tertutup: cookie dan data situsnya ikut hilang
        persistTabs()
    }

    /** Urungkan penutupan tab terakhir dari daftar tab: kembali di posisi semula; kalau dulu tab aktif, jadi tab aktif lagi. */
    private fun undoCloseTab() {
        val tabs = BrowserStore.tabs
        val c = BrowserStore.lastClosed() ?: return
        if (tabs.size >= BrowserStore.MAX_TABS) {
            Toast.makeText(this, "Maksimal ${BrowserStore.MAX_TABS} tab", Toast.LENGTH_SHORT).show()
            return
        }
        BrowserStore.closed.removeAt(BrowserStore.closed.lastIndex)
        val at = c.index.coerceIn(0, tabs.size)
        if (c.wasCur) {
            freezeCurrent(keep = true)
            tabs.add(at, c.tab)
            BrowserStore.cur = at
            openCurrent(null)
        } else {
            tabs.add(at, c.tab)
            if (at <= BrowserStore.cur) BrowserStore.cur++
            updateTabCount()
        }
        persistTabs()
    }

    /**
     * Tahan lama di halaman: link atau gambar. v0.36.79: panel bergaya Brave (judul + alamat, lalu daftar aksi): buka di tab baru,
     * buka di tab Privat, salin URL, salin tautan yang bersih (kalau ada pelacaknya), salin teks link, unduh, bagikan, dan
     * "Ambil file" kalau link-nya TeraBox/Drive ([SourceRouter]). Mengembalikan true kalau yang ditahan memang link atau gambar.
     */
    private fun longPress(): Boolean {
        val r = web.hitTestResult
        val url = r.extra?.takeIf { it.startsWith("http", ignoreCase = true) } ?: return false
        val isImage = r.type == WebView.HitTestResult.IMAGE_TYPE
        val isLink = r.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || r.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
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
        web.requestFocusNodeHref(h.obtainMessage())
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
        if (isFinishing) return
        val dp = resources.displayMetrics.density
        val share = if (isImage) null else SourceRouter.match(url)
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        fun add(label: String, act: () -> Unit) {
            labels.add(label)
            acts.add(act)
        }
        if (share != null) add("Ambil file (${share.source.label})") { grabFiles(share) }
        add(if (isImage) "Buka gambar di tab baru" else "Buka di tab baru") { newTab(url, fromLink = true) }
        add("Buka di tab Privat") { openIncognitoTab(url) }
        add(if (isImage) "Salin alamat gambar" else "Salin URL") { copyText(url) }
        val clean = LinkClean.clean(url)
        if (clean != url) add("Salin tautan yang bersih") { copyText(clean) }
        if (!isImage && linkText.isNotBlank()) add("Salin teks link") { copyText(linkText.trim()) }
        add(if (isImage) "Unduh gambar" else "Unduh link") { downloadLink(url) }
        add(if (isImage) "Bagikan alamat gambar" else "Bagikan link") { shareText(url) }
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val dim = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (20 * dp).toInt(), (24 * dp).toInt(), (12 * dp).toInt())
            addView(
                TextView(this@BrowserActivity).apply {
                    setText(linkText.trim().ifEmpty { hostOf(url) }.ifEmpty { url })
                    setTextColor(ink)
                    textSize = 16f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
            addView(
                TextView(this@BrowserActivity).apply {
                    setText(url)
                    setTextColor(dim)
                    textSize = 12f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                },
            )
        }
        MaterialAlertDialogBuilder(this)
            .setCustomTitle(head)
            .setItems(labels.toTypedArray()) { _, i -> acts[i]() }
            .show()
    }

    private fun copyText(t: String) {
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", t))
        Toast.makeText(this, "Disalin", Toast.LENGTH_SHORT).show()
    }

    private fun shareText(t: String) {
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, t),
                "Bagikan",
            ),
        )
    }

    // ---------- saran alamat di kolom URL (v0.36.79) ----------

    private fun hideSuggestions() {
        if (::suggestBox.isInitialized) suggestBox.visibility = View.GONE
    }

    /**
     * Tampilkan saran untuk [raw] yang sedang diketik. Hanya selagi kolom alamat berfokus dan isinya berbeda dari alamat halaman
     * (jadi tidak muncul saat kolom baru diketuk, atau saat aplikasi mengisi alamat sendiri). Susunan dari atas: saran terburuk
     * ... saran terbaik, lalu baris Cari/Buka tepat di atas bar, seperti Brave dengan bar di bawah.
     */
    private fun updateSuggestions(raw: String) {
        if (!::suggestBox.isInitialized) return
        val q = raw.trim()
        if (!urlBox.hasFocus() || q.isEmpty() || q == pageUrl.trim()) {
            hideSuggestions()
            return
        }
        val cands = ArrayList<UrlSuggest.Cand>()
        for (e in BrowserStore.bookmarks(this)) cands.add(UrlSuggest.Cand(e.url, e.title, 'b'))
        for (e in BrowserStore.shortcuts(this)) cands.add(UrlSuggest.Cand(e.url, e.title, 's'))
        for (e in BrowserStore.history(this)) cands.add(UrlSuggest.Cand(e.url, e.title, 'h'))
        for (d in UrlSuggest.POPULAR) cands.add(UrlSuggest.Cand("https://$d", "", 'p'))
        val items = UrlSuggest.suggest(q, cands, 6)
        suggestList.removeAllViews()
        val dp = resources.displayMetrics.density
        val rowH = (56 * dp).toInt()
        for (it0 in items.asReversed()) {
            val host = UrlSuggest.hostOf(it0.url)
            val shownUrl = UrlSuggest.norm(it0.url)
            suggestList.addView(
                suggestRow(
                    it0.title.trim().ifEmpty { host },
                    (if (it0.kind == 'b') "★ " else "") + shownUrl.take(90),
                    { pickSuggestion(it0.url) },
                    {
                        urlBox.setText(it0.url)
                        urlBox.setSelection(urlBox.text.length)
                    },
                ),
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH),
            )
        }
        val goLabel = if (UrlSuggest.looksLikeUrl(q)) "Buka $q" else "Cari \u201C$q\u201D"
        val engine = if (UrlSuggest.looksLikeUrl(q)) "" else BrowserStore.searchEngine(this).name
        suggestList.addView(suggestRow(goLabel, engine, { pickSuggestion(q) }, null), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH))
        val lp = suggestBox.layoutParams as FrameLayout.LayoutParams
        val avail = (content.height * 0.96f).toInt()
        val want = suggestList.childCount * rowH
        lp.height = if (avail > 0) minOf(want, avail) else want
        suggestBox.layoutParams = lp
        suggestBox.visibility = View.VISIBLE
        suggestBox.post { suggestBox.fullScroll(View.FOCUS_DOWN) }
    }

    private fun pickSuggestion(input: String) {
        hideSuggestions()
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(urlBox.windowToken, 0)
        urlBox.clearFocus()
        go(input)
    }

    /** Satu baris saran: judul, alamat kecil di bawahnya, dan (kalau [onFill] ada) panah serong untuk memasukkannya ke kolom alamat. */
    private fun suggestRow(heading: String, sub: String, onPick: () -> Unit, onFill: (() -> Unit)?): View {
        val dp = resources.displayMetrics.density
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.WHITE)
        val dim = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant, Color.GRAY)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                TextView(this@BrowserActivity).apply {
                    setText(heading)
                    setTextColor(ink)
                    textSize = 15f
                    setSingleLine()
                    ellipsize = android.text.TextUtils.TruncateAt.END
                },
            )
            if (sub.isNotEmpty()) {
                addView(
                    TextView(this@BrowserActivity).apply {
                        setText(sub)
                        setTextColor(dim)
                        textSize = 12f
                        setSingleLine()
                        ellipsize = android.text.TextUtils.TruncateAt.END
                    },
                )
            }
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((16 * dp).toInt(), 0, (4 * dp).toInt(), 0)
            isClickable = true
            val tv = android.util.TypedValue()
            if (theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) setBackgroundResource(tv.resourceId)
            setOnClickListener { onPick() }
            addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (onFill != null) {
                addView(
                    ImageButton(this@BrowserActivity).apply {
                        setImageResource(R.drawable.ic_arrow_back)
                        rotation = 45f // panah kiri diputar jadi serong ke kiri-atas
                        setColorFilter(dim)
                        background = null
                        contentDescription = "Masukkan ke kolom alamat"
                        setOnClickListener { onFill() }
                    },
                    LinearLayout.LayoutParams((48 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
        }
    }

    private fun showTabs() {
        syncTab()
        BrowserPanels.showTabs(
            this,
            onPick = { switchTab(it) },
            onClose = { closeTab(it) },
            onNew = { newTab(incognito = false) },
            onNewIncognito = { openIncognitoTab() },
            onCloseIncognito = { confirmExitIncognito() },
            undoLabel = {
                BrowserStore.lastClosed()?.tab?.let { t -> t.title.ifEmpty { hostOf(t.url) }.ifEmpty { "Tab" } }
            },
            onUndo = { undoCloseTab() },
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        // video tidak boleh terus berbunyi saat layar ditinggalkan; cookie disimpan ke disk
        // v0.36.137: dijeda eksplisit dulu; lewat sini juga WebView yang nanti dititipkan di ParkedWeb.view (onDestroy menyusul)
        pauseMedia(web)
        web.onPause()
        fbHomeSeq++; fbHomeArmedUrl = null // v0.36.240: probe tidak boleh menembak selagi halaman dijeda
        CookieManager.getInstance().flush()
        syncTab() // alamat/judul terbaru (halaman satu-layar berganti alamat tanpa onPageFinished)
        persistTabs()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
        // v0.36.157: onPause menyalakan penjaga ([pauseMedia]). v0.36.169 (audit #10): kalau Beranda masih menutupi halaman,
        // penjaganya tetap menyala; [showStart] melepasnya begitu halaman semula tampil lagi.
        if (!onStart) releaseMedia(web)
        // v0.36.148 (audit #1 antrean): onCreate saja tidak cukup. Activity lain yang sempat memasang izinnya lalu hancur melepasnya
        // (current jadi null) selagi activity ini masih hidup; tanpa dipasang lagi di sini AutoUnmute mati sampai activity dibuat ulang.
        AutoUnmute.permit.set(tapOk)
        if (this::web.isInitialized) armFbHomeWatch(web) // v0.36.240: balik dari app lain, feed bisa nyangkut skeleton
    }

    /**
     * v0.36.97: widget cari ([SearchWidgetActivity]) membuka browser dengan FLAG_ACTIVITY_SINGLE_TOP. Kalau browser masih hidup di
     * latar (belum diminimalkan), alamat barunya sampai ke sini (dibuka di tab baru), tanpa menumpuk activity kedua yang berebut
     * [BrowserStore] (WebView, tab, temuan) dengan yang pertama; itu sebabnya pencarian kedua dari widget dulu gagal.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("http") }?.let { openGiven(it) }
    }

    /** v0.36.242: alamat dari widget cari tidak menimpa tab yang sedang berisi halaman. */
    private fun openGiven(url: String) {
        if (curTab().url.isEmpty()) go(url) else newTab(url)
    }

    /** v0.36.98: memori sempit: WebView tab pembuka yang ditahan dibuang dulu (tab-nya tetap bisa dipulihkan dari keadaan bekunya). */
    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level < android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            dropAllHeld()
        }
    }

    override fun onDestroy() {
        AutoUnmute.permit.clear(tapOk) // v0.36.144: tidak menahan activity ini; tidak menghapus izin activity yang lebih baru
        dropAllHeld() // v0.36.98
        if (FrameRef.onMedia === mediaFromFrame) FrameRef.onMedia = null
        exitFullscreen()
        filePicker?.onReceiveValue(null)
        filePicker = null
        probePool.shutdownNow()
        translator.shutdown()
        if (::popupBar.isInitialized) popupBar.removeCallbacks(popupHide)
        qualityDialog?.dismiss()
        qualityDialog = null
        downloadDialog?.dismiss()
        downloadDialog = null
        if (!closing) syncTab()
        (web.parent as? ViewGroup)?.removeView(web)
        if (closing) {
            BrowserStore.reset()
            ParkedWeb.view = null // v0.36.226: dulu bagian BrowserStore.reset()
            web.destroy()
            Incognito.wipe() // ditutup lewat X: sesi penyamaran berakhir
        } else {
            // minimalkan: WebView dititipkan hidup; klien dan konteks activity dilepas supaya activity ini bisa dibuang
            // klien pengaman (seperti [holdWeb]): WebViewClient polos membalas false di onRenderProcessGone = proses app dimatikan sistem
            web.webViewClient = object : WebViewClient() {
                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    if (ParkedWeb.view === view) ParkedWeb.view = null
                    try {
                        view?.destroy()
                    } catch (_: Exception) {
                    }
                    return true
                }
            }
            web.webChromeClient = null
            web.setDownloadListener(null)
            web.setOnLongClickListener(null)
            web.setFindListener(null)
            web.clearMatches()
            (web.context as? MutableContextWrapper)?.baseContext = applicationContext
            ParkedWeb.view = web
        }
        super.onDestroy()
    }

    // ---------- menu, minimalkan, riwayat, setelan (v0.36.5) ----------

    @Suppress("UNUSED_PARAMETER")
    private fun showMenu(anchor: View) {
        val bookmarked = web.url?.let { BrowserStore.isBookmarked(this, it) } == true
        val defs = menuDefs(bookmarked)
        val (used, _) = BrowserStore.menuLayout(this, defs.map { it.id }, MENU_DEFAULT_HIDDEN)
        val byId = defs.associateBy { it.id }
        // item "Sesuaikan menu" selalu ada di ujung dan tidak bisa disembunyikan, supaya jalan kembali ke pengaturan tidak pernah hilang
        val items = used.mapNotNull { byId[it]?.item } +
            BrowserPanels.MenuItem(R.drawable.ic_widgets, "Sesuaikan menu") { customizeMenu(defs) } +
            BrowserPanels.MenuItem(R.drawable.ic_settings, "Sesuaikan bar bawah") { customizeBar() }
        BrowserPanels.showMenu(this, items, onPower = { closeBrowser() })
    }

    /** v0.36.32: satu item menu browser: [id] stabil (disimpan), [name] nama tetap di layar Sesuaikan menu, [item] yang tampil di menu. */
    private class MenuDef(val id: String, val name: String, val item: BrowserPanels.MenuItem)

    /** Urutan di sini = susunan bawaan (halaman 1 lalu halaman 2). Jangan ubah id yang sudah ada: id dipakai di simpanan. */
    private fun menuDefs(bookmarked: Boolean, night: Boolean = BrowserStore.nightMode(this)): List<MenuDef> = listOf(
        MenuDef("tab_baru", "Tab baru", BrowserPanels.MenuItem(R.drawable.ic_add, "Tab baru") { newTab() }),
        MenuDef("terjemah", "Terjemahkan", BrowserPanels.MenuItem(R.drawable.ic_translate, "Terjemahkan", translator.active) { toggleTranslate() }),
        MenuDef("riwayat", "Riwayat", BrowserPanels.MenuItem(R.drawable.ic_history, "Riwayat") { showHistory() }),
        MenuDef("bookmark", "Bookmark", BrowserPanels.MenuItem(R.drawable.ic_bookmark_border, "Bookmark") { showBookmarks() }),
        MenuDef(
            "tambah_bookmark",
            "Tambah bookmark",
            BrowserPanels.MenuItem(
                if (bookmarked) R.drawable.ic_star else R.drawable.ic_star_border,
                if (bookmarked) "Hapus bookmark" else "Tambah bookmark",
                bookmarked,
            ) { toggleBookmark() },
        ),
        // v0.36.47: empat tombol baru, di halaman pertama setelah bookmark
        MenuDef("mesin_cari", "Mesin pencari", BrowserPanels.MenuItem(R.drawable.ic_travel_explore, "Mesin pencari") { showSearchEngine() }),
        MenuDef(
            "malam",
            "Mode malam/siang",
            BrowserPanels.MenuItem(
                if (night) R.drawable.ic_wb_sunny else R.drawable.ic_brightness_2,
                if (night) "Mode siang" else "Mode malam",
                night,
            ) { toggleNight() },
        ),
        MenuDef("hapus_data", "Hapus data", BrowserPanels.MenuItem(R.drawable.ic_delete_forever, "Hapus data") { showClearData() }),
        MenuDef("simpan", "Simpan halaman", BrowserPanels.MenuItem(R.drawable.ic_save, "Simpan") { savePage() }),
        MenuDef("muat_ulang", "Muat ulang", BrowserPanels.MenuItem(R.drawable.ic_refresh, "Muat ulang") { reloadPage() }),
        MenuDef("cari", "Cari di halaman", BrowserPanels.MenuItem(R.drawable.ic_search, "Cari di halaman") { showFind() }),
        MenuDef(
            "zoom",
            "Zoom halaman",
            BrowserPanels.MenuItem(R.drawable.ic_zoom_in, "Zoom halaman", web.settings.textZoom != 100) { showZoom() },
        ),
        MenuDef("sumber", "Lihat sumber", BrowserPanels.MenuItem(R.drawable.ic_code, "Lihat sumber") { showSource() }),
        MenuDef("log", "Log jaringan", BrowserPanels.MenuItem(R.drawable.ic_swap_vert, "Log jaringan") { BrowserTools.showNetLog(this, pageHost) }),
        MenuDef("desktop", "Mode desktop", BrowserPanels.MenuItem(R.drawable.ic_desktop, "Mode desktop", curTab().desktop) { toggleDesktop() }),
        MenuDef("agen", "Agen pengguna", BrowserPanels.MenuItem(R.drawable.ic_phone, "Agen pengguna", curTab().ua != 0) { showUserAgent() }),
        MenuDef("pengintai", "Pengintai media", BrowserPanels.MenuItem(R.drawable.ic_videocam, "Pengintai media", sniffOn) { toggleSniff() }),
        MenuDef("adblock", "Adblock", BrowserPanels.MenuItem(R.drawable.ic_shield, "Adblock", AdBlock.enabled) { showAdblock() }),
        MenuDef("pintasan", "Tambah pintasan", BrowserPanels.MenuItem(R.drawable.ic_apps, "Tambah pintasan") { addShortcut() }),
        MenuDef("folder", "Folder simpan", BrowserPanels.MenuItem(R.drawable.ic_folder, "Folder simpan") { choosePickFolder(null) }),
        MenuDef("setelan", "Setelan unduhan", BrowserPanels.MenuItem(R.drawable.ic_tune, "Setelan unduhan") { showSettings() }),
        MenuDef("antrean", "Antrean unduhan", BrowserPanels.MenuItem(R.drawable.ic_download, "Antrean unduhan") { openHost(queue = true) }),
        // id "layar_utama" dipertahankan (dipakai di simpanan Sesuaikan menu); sejak v0.36.35 isinya Beranda browser (tab kosong), bukan layar utama app
        MenuDef("layar_utama", "Beranda", BrowserPanels.MenuItem(R.drawable.ic_home, "Beranda") { goHome() }),
        // bawaan tersembunyi: baru muncul kalau ditambahkan lewat Sesuaikan menu
        MenuDef("bagikan", "Bagikan", BrowserPanels.MenuItem(R.drawable.ic_share, "Bagikan") { shareUrl() }),
        MenuDef("salin_link", "Salin link", BrowserPanels.MenuItem(R.drawable.ic_content_copy, "Salin link") { copyPageUrl() }),
    )

    private val MENU_DEFAULT_HIDDEN = listOf("bagikan", "salin_link")

    /** Layanan login yang membuka jendela popup lewat skrip; tidak ikut diblokir pemblokir popup ([popupOk]). */
    private val POPUP_AUTH = listOf(
        "accounts.google.com", "appleid.apple.com", "facebook.com", "login.microsoftonline.com", "login.live.com", "github.com",
        "twitter.com", "x.com", "discord.com", "paypal.com", "line.me", "telegram.org", "id.twitch.tv", "tiktok.com",
    )

    // ---------- bar bawah yang bisa disesuaikan (v0.36.99) ----------

    private val MAX_BAR_SLOTS = 4

    /** Semua tombol yang bisa ditaruh di bar bawah: Kembali, Maju, lalu semua item menu. Id disimpan, jangan diubah. */
    private fun barDefs(bookmarked: Boolean = false): List<MenuDef> = listOf(
        MenuDef("kembali", "Kembali", BrowserPanels.MenuItem(R.drawable.ic_arrow_back, "Kembali") { goBackOrLeave() }),
        MenuDef("maju", "Maju", BrowserPanels.MenuItem(R.drawable.ic_arrow_forward, "Maju") {
            if (web.canGoForward()) {
                applyAutoplayForHistory(web, 1) // v0.36.169 (audit #10)
                web.goForward()
            }
        }),
    ) + menuDefs(bookmarked)

    /** Bawaan bar: hanya Kembali dan Maju; item lain (termasuk yang baru di versi berikutnya) tidak tampil sampai ditambahkan user. */
    private fun barDefaultHidden(ids: List<String>) = ids.filter { it != "kembali" && it != "maju" }

    /** Pasang ulang tombol di [barSlots] sesuai susunan simpanan (paling banyak [MAX_BAR_SLOTS], dari kiri). */
    private fun rebuildBar() {
        if (!::barSlots.isInitialized) return
        val ids = barDefs().map { it.id }
        val (used, _) = BrowserStore.barLayout(this, ids, barDefaultHidden(ids))
        val show = used.take(MAX_BAR_SLOTS)
        val dp = resources.displayMetrics.density
        val pad = ((if (show.size >= 3) 8 else 10) * dp).toInt() // makin banyak tombol, makin rapat supaya kolom alamat tetap lebar
        barSlots.removeAllViews()
        barButtons.clear()
        for (id in show) {
            val b = ImageButton(this).apply {
                background = null
                setPadding(pad, pad, pad, pad)
                setOnClickListener {
                    barDefs().firstOrNull { it.id == id }?.item?.onClick?.invoke()
                    postDelayed({ if (!isFinishing && !isDestroyed) updateBarState() }, 350) // status nyala/mati menyusul aksinya
                }
                setOnLongClickListener {
                    barDefs().firstOrNull { it.id == id }?.let { Toast.makeText(this@BrowserActivity, it.name, Toast.LENGTH_SHORT).show() }
                    true
                }
            }
            barButtons[id] = b
            barSlots.addView(b)
        }
        updateBarState()
    }

    /** Ikon, warna nyala, dan pudarnya Maju untuk tombol bar bawah yang tampil. */
    private fun updateBarState() {
        if (!::barSlots.isInitialized || !::web.isInitialized || barButtons.isEmpty()) return
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val primary = MaterialColors.getColor(this, com.google.android.material.R.attr.colorPrimary, Color.BLUE)
        barButtons["maju"]?.let {
            val can = web.canGoForward()
            it.isEnabled = can
            it.alpha = if (can) 1f else 0.35f
        }
        val bm = barButtons.containsKey("tambah_bookmark") && web.url?.let { BrowserStore.isBookmarked(this, it) } == true
        val defs = if (barButtons.keys.all { it == "kembali" || it == "maju" }) null else barDefs(bm).associateBy { it.id }
        for ((id, b) in barButtons) {
            val item = (defs?.get(id) ?: barDefsStatic[id])?.item ?: continue
            b.setImageResource(item.icon)
            b.imageTintList = ColorStateList.valueOf(if (item.active) primary else ink)
            b.contentDescription = item.label
        }
    }

    /** Ikon Kembali dan Maju yang tidak berubah, supaya updateBarState tidak membangun seluruh daftar menu hanya untuk dua tombol itu. */
    private val barDefsStatic: Map<String, MenuDef> by lazy {
        mapOf(
            "kembali" to MenuDef("kembali", "Kembali", BrowserPanels.MenuItem(R.drawable.ic_arrow_back, "Kembali") {}),
            "maju" to MenuDef("maju", "Maju", BrowserPanels.MenuItem(R.drawable.ic_arrow_forward, "Maju") {}),
        )
    }

    /** Layar Sesuaikan bar bawah ([BrowserPanels.showCustomize]): perubahan langsung disimpan dan bar di belakangnya ikut berubah. */
    private fun customizeBar() {
        val defs = barDefs(false)
        val ids = defs.map { it.id }
        val dflt = barDefaultHidden(ids)
        val (used, hidden) = BrowserStore.barLayout(this, ids, dflt)
        BrowserPanels.showCustomize(
            this,
            defs.map { BrowserPanels.MenuEntry(it.id, it.item.icon, it.name) },
            used,
            hidden,
            onChange = { u, h ->
                BrowserStore.saveBarLayout(this, u, h)
                rebuildBar()
            },
            onReset = {
                BrowserStore.resetBarLayout(this)
                rebuildBar()
                BrowserStore.barLayout(this, ids, dflt)
            },
            screenTitle = "Sesuaikan bar bawah",
            note = "Yang tampil di bar: $MAX_BAR_SLOTS item pertama, dari kiri. Tahan tombol di bar untuk melihat namanya; tahan tombol Menu untuk membuka layar ini.",
        )
    }

    /** v0.36.32: layar Sesuaikan menu ([BrowserPanels.showCustomize]); perubahan langsung disimpan dan berlaku di menu berikutnya. */
    private fun customizeMenu(defs: List<MenuDef>) {
        val ids = defs.map { it.id }
        val (used, hidden) = BrowserStore.menuLayout(this, ids, MENU_DEFAULT_HIDDEN)
        BrowserPanels.showCustomize(
            this,
            defs.map { BrowserPanels.MenuEntry(it.id, it.item.icon, it.name) },
            used,
            hidden,
            onChange = { u, h -> BrowserStore.saveMenuLayout(this, u, h) },
            onReset = {
                BrowserStore.resetMenuLayout(this)
                BrowserStore.menuLayout(this, ids, MENU_DEFAULT_HIDDEN)
            },
        )
    }

    private fun shareUrl() {
        val u = web.url.orEmpty()
        if (u.isEmpty()) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, u),
                "Bagikan",
            ),
        )
    }

    private fun copyPageUrl() {
        val u = web.url.orEmpty()
        if (u.isEmpty()) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", u))
        Toast.makeText(this, "Disalin", Toast.LENGTH_SHORT).show()
    }

    /** v0.36.29: sumber HTML halaman aktif ([BrowserTools.showSource]); DOM dipakai kalau pengambilan ulang gagal. */
    private fun showSource() {
        val url = web.url.orEmpty()
        if (url.isEmpty()) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        BrowserTools.showSource(this, url, web.settings.userAgentString.orEmpty(), curTab().incognito) { cb ->
            web.evaluateJavascript("document.documentElement.outerHTML") { cb(BrowserTools.decodeJsString(it)) }
        }
    }

    /**
     * Minimalkan: activity ditutup tapi WebView-nya dititipkan hidup di [ParkedWeb.view] (halaman, Kembali/Maju, gulir,
     * dan temuan tetap). Tombol Browser di Beranda memasangnya lagi tanpa muat ulang. Unduhan tetap jalan di service,
     * kendalinya di tab Antrean. Kalau proses app dimatikan sistem, tab dipulihkan dari simpanan ([BrowserStore.restoreTabs]) dan dimuat ulang dari alamatnya (Kembali/Maju tab selain yang aktif tidak ikut).
     */
    private fun minimize() {
        finish()
    }

    /**
     * v0.36.12: buka layar utama dari menu. Layar utama singleTask, jadi browser ini ikut ditutup dan WebView-nya dititipkan hidup
     * di [ParkedWeb.view] (sama seperti [grabFiles]): tombol Browser di Beranda memasangnya lagi tanpa muat ulang.
     */
    private fun openHost(queue: Boolean) {
        val i = Intent(this, ComposeHostActivity::class.java)
        if (queue) i.putExtra(ComposeHostActivity.EXTRA_OPEN_QUEUE, true)
        startActivity(i)
    }

    /** Tutup sungguhan: WebView dan temuan dibuang (RAM lepas); tab tetap tersimpan, buka berikutnya memulihkan semuanya lalu memuat tab aktif. */
    private fun closeBrowser() {
        closing = true
        finish()
    }

    /** Tandai atau lepas tanda halaman yang sedang dibuka. */
    // ---------- mesin pencari, mode malam, hapus data, simpan halaman (v0.36.47) ----------

    /** Dialog pilih mesin pencari untuk pencarian dari kolom alamat dan halaman awal; berlaku untuk semua tab dan diingat. */
    private fun showSearchEngine() {
        val engines = BrowserStore.searchEngines
        val cur = engines.indexOfFirst { it.name == BrowserStore.searchEngine(this).name }
        MaterialAlertDialogBuilder(this)
            .setTitle("Mesin pencari")
            .setSingleChoiceItems(engines.map { it.name }.toTypedArray(), cur) { d, which ->
                d.dismiss()
                BrowserStore.setSearchEngine(this, engines[which])
                Toast.makeText(this, "Mesin pencari: ${engines[which].name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Mode malam/siang isi halaman ([NightMode]): berlaku langsung di halaman ini, dan di halaman lain begitu dimuat. */
    private fun toggleNight() {
        val on = !BrowserStore.nightMode(this)
        BrowserStore.setNightMode(this, on)
        applyNight(web, on)
        web.evaluateJavascript(NightMode.js(on), null) // halaman yang sudah terbuka berubah sekarang juga
        Toast.makeText(this, if (on) "Mode malam nyala" else "Mode siang", Toast.LENGTH_SHORT).show()
    }

    /**
     * Dialog Hapus data: centang yang mau dihapus, Oke menjalankannya. Penyimpanan web dan Cookie tidak tercentang bawaan: keduanya
     * milik WebView yang dipakai bersama login TeraBox/Drive di app ini, jadi menghapusnya bisa ikut mengeluarkan login itu.
     */
    private fun showClearData() {
        val labels = arrayOf("Cache", "Data formulir", "Riwayat", "Tab yang baru saja ditutup", "Penyimpanan web", "Cookie (Status masuk)")
        val checked = booleanArrayOf(true, true, true, true, false, false)
        MaterialAlertDialogBuilder(this)
            .setTitle("Hapus data")
            .setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
            .setNegativeButton("Batal", null)
            .setPositiveButton("Oke") { _, _ ->
                if (checked.any { it }) clearData(checked)
            }
            .show()
    }

    /** [c] searah dengan daftar di [showClearData]. Cache, penyimpanan web, dan cookie mengikuti profil tab aktif (penyamaran punya profil sendiri). */
    @Suppress("DEPRECATION")
    private fun clearData(c: BooleanArray) {
        val inc = curTab().incognito
        if (c[0]) web.clearCache(true)
        if (c[1]) web.clearFormData()
        if (c[2]) BrowserStore.clear(this)
        if (c[3]) BrowserStore.closed.clear()
        if (c[4]) Incognito.webStorage(inc).deleteAllData()
        if (c[5]) {
            val cm = Incognito.cookies(inc)
            cm.removeAllCookies(null)
            cm.flush()
        }
        Toast.makeText(this, "Data dihapus", Toast.LENGTH_SHORT).show()
    }

    /**
     * Simpan halaman: halaman aktif disimpan jadi satu berkas `.mhtml` (arsip web: teks, gaya, dan gambar jadi satu) di folder simpan
     * (ditanya sekali kalau belum ada, sama seperti unduhan). Bisa dibuka lagi tanpa internet di Chrome dan browser lain.
     */
    private fun savePage(skipRaw: Boolean = false) {
        val url = web.url.orEmpty()
        if (onStart || !url.startsWith("http", ignoreCase = true)) {
            Toast.makeText(this, "Belum ada halaman", Toast.LENGTH_SHORT).show()
            return
        }
        val folder = savedFolder()
        if (folder == null) {
            choosePickFolder { savePage() }
            return
        }
        // v0.36.131: halaman yang isinya berkas teks (.md, .json, .txt, ...) diunduh apa adanya lewat antrean, bukan dibungkus .mhtml
        if (!skipRaw) {
            // v0.36.153 (audit #17): jawaban cek jenis isi datang belakangan; kalau tab sudah pindah, jangan menyimpan halaman yang baru
            val w0 = web
            w0.evaluateJavascript("document.contentType") { raw ->
                if (web !== w0 || w0.url != url) {
                    Toast.makeText(this, "Halaman sudah pindah, simpan dibatalkan", Toast.LENGTH_SHORT).show()
                } else if (InlineFile.isRawText(BrowserTools.decodeJsString(raw))) {
                    Toast.makeText(this, "Ini berkas teks: diunduh apa adanya", Toast.LENGTH_SHORT).show()
                    startDownloadLink(url)
                } else {
                    savePage(skipRaw = true)
                }
            }
            return
        }
        // nama dari judul halaman (tanpa karakter terlarang di nama file); kosong = alamat situsnya
        val base = web.title.orEmpty().ifBlank { hostOf(url) }
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").trim().take(80).trim().ifEmpty { "halaman" }
        val app = applicationContext
        val tmp = File(cacheDir, "page-${System.nanoTime()}.mhtml")
        Toast.makeText(app, "Menyimpan halaman…", Toast.LENGTH_SHORT).show()
        web.saveWebArchive(tmp.absolutePath, false) { saved -> // utas utama; saved = null kalau gagal
            if (saved == null) {
                tmp.delete()
                Toast.makeText(app, "Gagal menyimpan halaman", Toast.LENGTH_SHORT).show()
                return@saveWebArchive
            }
            bg.launch {
                val name = try {
                    val root = DocumentFile.fromTreeUri(app, folder) ?: throw IOException("folder tidak bisa dibuka")
                    var n = "$base.mhtml"
                    var i = 2
                    while (root.findFile(n) != null) n = "$base (${i++}).mhtml"
                    val doc = root.createFile("application/octet-stream", n) ?: throw IOException("berkas tidak bisa dibuat")
                    val out = app.contentResolver.openOutputStream(doc.uri) ?: throw IOException("berkas tidak bisa ditulis")
                    out.use { o -> tmp.inputStream().use { it.copyTo(o) } }
                    doc.name ?: n
                } catch (_: Exception) {
                    null
                } finally {
                    tmp.delete()
                }
                val where = folderName(folder)
                runOnUiThread {
                    Toast.makeText(
                        app,
                        if (name != null) "Tersimpan: $name ($where)" else "Gagal menyimpan ke folder simpan",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun toggleBookmark() {
        val u = web.url?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (u == null) {
            Toast.makeText(this, "Belum ada halaman untuk ditandai", Toast.LENGTH_SHORT).show()
            return
        }
        val now = BrowserStore.toggleBookmark(this, u, web.title)
        Toast.makeText(this, if (now) "Bookmark ditambahkan" else "Bookmark dihapus", Toast.LENGTH_SHORT).show()
    }

    // ---------- tandai iklan (v0.36.60) ----------

    private var pickDialog: android.app.Dialog? = null

    private fun stopPick() {
        pickDialog?.dismiss()
        pickDialog = null
    }

    /** Pesan hasil Tandai iklan lewat dialog (bukan toast: toast bisa tidak tampil di sebagian HP, mis. kalau notifikasi app dimatikan). */
    private fun pickInfo(msg: String) {
        MaterialAlertDialogBuilder(this).setTitle("Tandai iklan").setMessage(msg).setPositiveButton("OK", null).show()
    }

    /**
     * v0.36.63: pemilih iklan lewat jendela transparan di atas area halaman (bukan pendengar sentuh di WebView, yang v0.36.62 tidak
     * pernah terpanggil). Jendela ini menerima ketukan lebih dulu, jadi halaman tidak ikut menerimanya (iklan tidak terbuka). Letak
     * ketukan dihitung dari koordinat layar terhadap WebView, lalu dikirim ke [pickAt]. Tombol Back, atau ketuk di luar area, = batal.
     * Untuk menggulir, gulir dulu sebelum memilih Tandai iklan.
     */
    private fun startPickAd() {
        if (!pageUrl.startsWith("http", ignoreCase = true)) {
            pickInfo("Belum ada halaman untuk ditandai.")
            return
        }
        stopPick()
        val w = web
        val loc = IntArray(2)
        w.getLocationOnScreen(loc)
        val ww = w.width
        val wh = w.height
        if (ww <= 0 || wh <= 0) {
            pickInfo("Halaman belum siap. Coba lagi sebentar lagi.")
            return
        }
        val dp = resources.displayMetrics.density
        val root = android.widget.FrameLayout(this)
        root.setBackgroundColor(0x33FFBE00)
        val bar = android.widget.TextView(this).apply {
            text = "Ketuk iklan yang mau dibuang\nTombol Back = batal"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.BLACK)
            gravity = Gravity.CENTER
            textSize = 14f
            val p = (12 * dp).toInt()
            setPadding(p, p, p, p)
        }
        root.addView(
            bar,
            android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP,
            ),
        )
        val dlg = android.app.Dialog(this)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        root.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val fx = (e.rawX - loc[0]) / ww
                val fy = (e.rawY - loc[1]) / wh
                dlg.dismiss()
                pickDialog = null
                if (fx in 0f..1f && fy in 0f..1f) pickAt(w, fx, fy)
            }
            true
        }
        dlg.setOnCancelListener { pickDialog = null }
        dlg.window?.let { win ->
            win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
            win.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            win.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            win.setGravity(Gravity.TOP or Gravity.START)
            val lp = win.attributes
            lp.x = loc[0]
            lp.y = loc[1]
            lp.width = ww
            lp.height = wh
            win.attributes = lp
        }
        pickDialog = dlg
        dlg.show()
    }

    /** Tanya halaman elemen apa di titik ketukan ([AdRules.pickAtJs]); jawabannya diteruskan ke [onPicked]. */
    private fun pickAt(w: WebView, fx: Float, fy: Float) {
        stopPick()
        w.evaluateJavascript(AdRules.pickAtJs(fx.toDouble(), fy.toDouble())) { raw ->
            val payload = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: Exception) {
                null
            }
            if (payload == null) {
                pickInfo("Tandai iklan gagal: halaman tidak menjawab.")
            } else {
                onPicked(payload)
            }
        }
    }

    /** Ringkas hasil ketukan jadi pilihan: blokir sumbernya (host pihak ketiga) dan/atau sembunyikan kotaknya di situs ini. */
    private fun onPicked(payload: String) {
        if (payload == "x") return // batal
        val o = try {
            JSONObject(payload)
        } catch (_: Exception) {
            pickInfo("Tandai iklan gagal: jawaban halaman tidak terbaca.")
            return
        }
        if (o.optInt("none") == 1) {
            pickInfo("Tidak ada elemen di titik itu. Coba ketuk lagi.")
            return
        }
        o.optString("err").takeIf { it.isNotEmpty() }?.let {
            pickInfo("Tandai iklan gagal: $it")
            return
        }
        val pageHost = AdBlock.hostOf(pageUrl)
        val hosts = LinkedHashSet<String>()
        o.optJSONArray("u")?.let { a ->
            for (i in 0 until a.length()) {
                val h = AdBlock.hostOf(a.optString(i))
                if (h.isNotEmpty() && !AdBlock.sameSite(h, pageHost) && !AdBlock.isNever(h) && AdRules.cleanHost(h) != null) hosts.add(h)
                if (hosts.size >= 6) break
            }
        }
        val sel = o.optString("s")
        val size = "${o.optInt("w")}x${o.optInt("h")}"
        val labels = ArrayList<String>()
        val kinds = ArrayList<Char>()
        if (hosts.isNotEmpty()) {
            labels.add("Blokir sumbernya: " + hosts.joinToString(", "))
            kinds.add('h')
        }
        if (sel.isNotEmpty() && pageHost.isNotEmpty() && AdRules.cleanSel(sel) != null) {
            labels.add("Sembunyikan kotaknya di $pageHost ($size)")
            kinds.add('c')
        }
        if (labels.isEmpty()) {
            pickInfo("Tidak ada yang bisa ditandai di titik itu. Coba ketuk tepat di iklannya.")
            return
        }
        val checked = BooleanArray(labels.size) { true }
        MaterialAlertDialogBuilder(this)
            .setTitle("Buang iklan ini?")
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton("Simpan") { _, _ ->
                var n = 0
                var reload = false
                for (i in kinds.indices) {
                    if (!checked[i]) continue
                    if (kinds[i] == 'h') {
                        n += AdRules.addUser(this, hosts, null)
                        reload = true
                    } else {
                        n += AdRules.addUser(this, emptyList(), pageHost to sel)
                        web.evaluateJavascript(
                            "(function(){try{var q=document.querySelectorAll(" + JSONObject.quote(sel) +
                                ");for(var i=0;i<q.length;i++)q[i].style.setProperty('display','none','important');}catch(e){}})()",
                            null,
                        )
                    }
                }
                Toast.makeText(this, if (n > 0) "Disimpan ($n aturan)" else "Sudah ada di aturan saya", Toast.LENGTH_SHORT).show()
                if (reload && n > 0 && !onStart && web.url != null) web.reload()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /**
     * Daftar "Aturan iklan saya" (v0.36.77: satu daftar untuk semua aturan, termasuk yang diimpor). Ada kolom cari; ketuk satu
     * aturan untuk menghapusnya (daftar dibuka lagi sesudahnya, dengan pencarian yang sama, supaya bisa menghapus beruntun).
     * Tambah = ketik atau tempel aturan sendiri (ekspor ada di baris panel Adblock).
     */
    private fun showMyRules(query: String = "") {
        val all = AdRules.userEntries()
        if (all.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle("Aturan iklan saya")
                .setMessage("Belum ada. Tambah sendiri, impor dari clipboard (Menu > Adblock > Impor aturan), atau Menu > Adblock > Tandai iklan lalu ketuk iklan di halaman.")
                .setPositiveButton("Tambah") { _, _ -> showAddRules() }
                .setNegativeButton("Tutup", null)
                .show()
            return
        }
        val dp = resources.displayMetrics.density
        val shown = ArrayList<AdRules.Entry>()
        val labels = ArrayList<String>()
        val ad = android.widget.ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
        val input = EditText(this).apply {
            hint = "Cari aturan"
            setSingleLine(true)
            setText(query)
        }
        val list = ListView(this).apply { adapter = ad }
        fun refill(q: String) {
            val k = q.trim().lowercase()
            shown.clear()
            shown.addAll(if (k.isEmpty()) all else all.filter { it.label.lowercase().contains(k) })
            labels.clear()
            labels.addAll(shown.map { it.label })
            ad.notifyDataSetChanged()
        }
        refill(query)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (320 * dp).toInt()))
        }
        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle("Aturan iklan saya (${all.size})")
            .setView(box)
            .setPositiveButton("Tambah") { _, _ -> showAddRules() }
            .setNegativeButton("Tutup", null)
            .create()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                refill(s?.toString() ?: "")
            }
        })
        list.setOnItemClickListener { _, _, i, _ ->
            val e = shown.getOrNull(i) ?: return@setOnItemClickListener
            MaterialAlertDialogBuilder(this)
                .setTitle("Hapus aturan ini?")
                .setMessage(e.label)
                .setPositiveButton("Hapus") { _, _ ->
                    AdRules.removeUser(this, e)
                    dlg.dismiss()
                    showMyRules(input.text.toString())
                }
                .setNegativeButton("Batal", null)
                .show()
        }
        dlg.show()
    }

    /** v0.36.77: ketik atau tempel aturan sendiri (satu per baris), atau tempel adrules.json utuh. */
    private fun showAddRules() {
        val dp = resources.displayMetrics.density
        val input = EditText(this).apply {
            hint = "iklan.com"
            minLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (4 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Tambah aturan iklan")
            .setMessage(
                "Satu aturan per baris:\n" +
                    "iklan.com  (blokir sumber)\n" +
                    "/bn/alternative/  (blokir alamat berisi ini)\n" +
                    "situs.com##.selektor  (sembunyikan elemen; tanpa situs = semua situs)\n" +
                    "situs.com|/api/ads  (jawab kosong)\n" +
                    "Boleh juga tempel adrules.json utuh.",
            )
            .setView(box)
            .setPositiveButton("Tambah") { _, _ ->
                val r = AdRules.addText(this, input.text.toString())
                val msg = if (r.error != null) {
                    "Gagal: ${r.error}" + if (r.bad.isNotEmpty()) "\nTidak dikenali:\n" + r.bad.joinToString("\n") else ""
                } else {
                    "Ditambah ${r.added} aturan" + (if (r.dup > 0) ", ${r.dup} sudah ada" else "") + "." +
                        (if (r.full) "\nDaftar penuh, sebagian tidak masuk." else "") +
                        (if (r.bad.isNotEmpty()) "\nTidak dikenali:\n" + r.bad.joinToString("\n") else "") +
                        "\nBerlaku di muatan berikutnya."
                }
                rulesInfo(msg) { showMyRules() }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Pesan lewat dialog (bukan toast, lihat [pickInfo]); [then] dijalankan sesudah OK. */
    private fun rulesInfo(msg: String, then: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Aturan iklan saya")
            .setMessage(msg)
            .setPositiveButton("OK") { _, _ -> then?.invoke() }
            .setOnCancelListener { then?.invoke() }
            .show()
    }

    /** v0.36.77: impor dari clipboard: Gabungkan (tidak menggandakan) atau Ganti semua (daftar sekarang diganti isi clipboard). */
    private fun importRulesFromClipboard(onDone: () -> Unit) {
        val clip = getSystemService(ClipboardManager::class.java)?.primaryClip
        val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(this).toString() else ""
        val pv = AdRules.previewDetail(txt)
        val n = pv?.first
        val skipped = pv?.second ?: 0
        if (n == null) {
            rulesInfo("Clipboard bukan adrules.json yang sah, atau tidak berisi aturan sah. Salin dulu JSON-nya (mis. dari Ekspor atau skrip Termux aturan).")
            return
        }
        val now = AdRules.userCount
        fun run(replace: Boolean) {
            val r = AdRules.importText(this, txt, replace)
            rulesInfo(
                if (r.error != null) {
                    "Gagal mengimpor: ${r.error}"
                } else {
                    (if (replace) "Daftar diganti: ${r.total} aturan." else "Ditambah ${r.added} aturan, ${r.dup} sudah ada (total ${r.total}).") +
                        (if (r.full) "\nDaftar penuh, sebagian tidak masuk." else "") +
                        (if (r.skipped > 0) "\n${r.skipped} host terlalu lebar (mis. co.id, github.io) dilewati." else "") + "\nBerlaku di muatan berikutnya."
                },
            ) { onDone() }
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Impor aturan iklan")
            .setMessage("Clipboard berisi $n aturan sah" + (if (skipped > 0) " ($skipped host terlalu lebar dilewati)" else "") + "; daftar saya sekarang $now.\n\nGabungkan: tambahkan yang belum ada.\nGanti semua: buang daftar sekarang, pakai isi clipboard saja.")
            .setPositiveButton("Gabungkan") { _, _ -> run(false) }
            .setNeutralButton("Ganti semua") { _, _ -> run(true) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** v0.36.67: salin seluruh "Aturan iklan saya" ke clipboard dalam bentuk adrules.json (v0.36.77: cadangan, atau diurus lewat skrip Termux `aturan`). */
    private fun exportUserRules() {
        val js = AdRules.exportJson()
        getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("aturan iklan", js))
        rulesInfo("${AdRules.userCount} aturan disalin ke clipboard (format adrules.json). Tempel ke berkas untuk cadangan, atau di Termux jalankan: aturan")
    }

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
            MaterialAlertDialogBuilder(this)
                .setTitle("Sapuan di halaman ini ($n)")
                .setMessage(if (lines.isEmpty()) "Belum ada elemen yang disapu di halaman ini." else lines.joinToString("\n"))
                .setPositiveButton("Urungkan semua") { _, _ ->
                    web.evaluateJavascript("window.__dumulSweepUndo?window.__dumulSweepUndo():0") { r ->
                        Toast.makeText(this, "${r ?: "0"} elemen dikembalikan (sapuan berhenti sampai halaman dimuat ulang)", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Tutup", null)
                .show()
        }
    }

    /**
     * v0.36.68: Adblock sebagai panel layar penuh ([AdblockPanel]) seperti Bookmark/Riwayat: tiap fitur punya ikon, penjelasan singkat,
     * dan saklar (atau panah kalau membuka layar lain). Saklar tidak memuat ulang satu per satu; halaman dimuat ulang sekali saat panel ditutup.
     */
    private fun showAdblock() {
        val host = AdBlock.hostOf(pageUrl)
        fun allowed() = host.isNotEmpty() && AdBlock.isAllowed(host)
        var needReload = false
        AdblockPanel.show(
            this,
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
                        AdBlock.setEnabled(this, !AdBlock.enabled)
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
                            AdBlock.setAllowed(this, host, !allowed())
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
                        desc = "Sembunyikan kotak iklan yang lolos dari blokir host. Kadang ikut menyembunyikan bagian situs yang bukan iklan.",
                        checked = AdBlock.cosmetic,
                        enabled = on,
                    ) { c ->
                        AdBlock.setCosmetic(this, !AdBlock.cosmetic)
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
                        AdBlock.setSweep(this, !AdBlock.sweep)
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
                        AdBlock.setStrictVideo(this, !AdBlock.strictVideo)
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
                        AdBlock.setWorkerGuard(this, !AdBlock.workerGuard)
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
                        AdBlock.setDiagNet(this, !AdBlock.diagNet)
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
                        AdBlock.setNavGuard(this, !AdBlock.navGuard)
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
                        MaterialAlertDialogBuilder(this)
                            .setTitle("Bentuk jawaban")
                            .setSingleChoiceItems(modeInfo, AdBlock.emptyMode) { d, which ->
                                if (which != AdBlock.emptyMode) {
                                    AdBlock.setEmptyMode(this, which)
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
                            newTab(u, fromLink = true)
                        },
                    )
                }
                here.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_swap_vert,
                        title = "Log jaringan",
                        desc = "Semua permintaan halaman ini; yang diblokir merah. Ketuk satu permintaan (mis. mp4 iklan) untuk memblokir hostnya atau alamatnya.",
                    ) { BrowserTools.showNetLog(this, pageHost) },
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
                    ) { showMyRules() },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_refresh,
                        title = "Impor aturan dari clipboard",
                        desc = "Tambahkan adrules.json dari clipboard ke Aturan iklan saya (tanpa menggandakan), atau ganti seluruhnya. Tidak lewat internet; berlaku di muatan berikutnya.",
                    ) { c -> importRulesFromClipboard { c.refresh() } },
                )
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_open_in_new,
                        title = "Ekspor aturan ke clipboard",
                        desc = "Salin seluruh Aturan iklan saya sebagai adrules.json, untuk cadangan atau skrip Termux aturan.",
                    ) { exportUserRules() },
                )
                // v0.36.44: daftar host iklan yang jauh lebih luas, diunduh sekali dari internet (bawaan hanya ~170 host)
                rules.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = if (AdBlock.extraCount > 0) "Perbarui daftar host iklan" else "Unduh daftar host iklan lengkap",
                        desc = "Daftar host iklan yang jauh lebih luas dari bawaan (sekitar 170 host): Peter Lowe dan ABPindo.",
                        value = if (AdBlock.extraCount > 0) "${AdBlock.extraCount}" else null,
                    ) { c ->
                        Toast.makeText(this, "Mengunduh daftar iklan…", Toast.LENGTH_SHORT).show()
                        AdBlock.updateExtra(this) { n, err ->
                            Toast.makeText(
                                this,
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
                        FrameRef.setHideAv1(this, !FrameRef.hideAv1)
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
                        Privacy.setBlock3p(this, !Privacy.block3p)
                        Incognito.cookies(curTab().incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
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
                        Privacy.setOptOut(this, !Privacy.optOut)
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
                        Privacy.setStripParams(this, !Privacy.stripParams)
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
                        Privacy.setFarble(this, !Privacy.farble)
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
                        value = Prefs.dlTrustCount(this).toString(),
                    ) { c ->
                        if (Prefs.dlTrustCount(this) > 0) {
                            Prefs.clearDlTrust(this)
                            Toast.makeText(this, "Daftar dikosongkan", Toast.LENGTH_SHORT).show()
                        }
                        c.refresh()
                    },
                )
                val wv = Privacy.webViewVersion(this)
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
            onDismiss = { if (needReload && !onStart && web.url != null) web.reload() },
        )
    }

    /**
     * v0.36.49: diagnosa iklan melayang. Ping dulu ke frame anak yang punya pemburu, tunggu sebentar, lalu ambil laporan struktur
     * halaman ([AdBlock.diagJs]) dan tambah iframe/host jaringan dari [NetLog]; hasilnya disalin ke papan klip.
     */
    private fun adReport() {
        val w = web
        w.evaluateJavascript(AdBlock.diagPingJs(), null)
        w.postDelayed({
            if (w !== web || isFinishing) return@postDelayed
            w.evaluateJavascript(AdBlock.diagJs()) { raw ->
                val sb = StringBuilder()
                sb.append("Halaman: ").append(w.url).append('\n')
                sb.append("--- watchdog beranda FB ---\n").append(FbSkeleton.report()).append('\n')
                sb.append(BrowserTools.decodeJsString(raw) ?: "(JS tidak membalas)").append('\n')
                sb.append("--- navigasi halaman utama (terbaru; g=ketukan r=lompatan server L=pada tautan) ---\n").append(AdBlock.navReport()).append('\n')
                val snap = NetLog.snapshot()
                sb.append("--- iframe/dokumen non-utama (jaringan) ---\n")
                val docs = snap.filter { !it.main && it.type == "dok" }
                if (docs.isEmpty()) sb.append("(tidak ada)\n")
                docs.takeLast(15).forEach { sb.append(if (it.blocked) "[X] " else "").append(it.url.take(140)).append('\n') }
                sb.append("--- host pihak ketiga ---\n")
                val third = snap.filter { !it.main }.groupBy { AdBlock.hostOf(it.url) }
                    .filterKeys { it.isNotEmpty() && !AdBlock.sameSite(it, pageHost) }
                third.entries.sortedByDescending { it.value.size }.take(25).forEach { (h, l) ->
                    sb.append(h).append(" x").append(l.size).append(if (l.any { it.blocked }) " [X]" else "").append('\n')
                }
                getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("diagnosa", sb.toString().take(6000)))
                Toast.makeText(this, "Laporan disalin, tempel ke chat", Toast.LENGTH_LONG).show()
            }
        }, 900)
    }

    /** Tambah halaman yang sedang dibuka ke pintasan halaman tab baru. */
    private fun addShortcut() {
        val u = web.url?.takeIf { it.startsWith("http", ignoreCase = true) }
        if (u == null) {
            Toast.makeText(this, "Belum ada halaman untuk dijadikan pintasan", Toast.LENGTH_SHORT).show()
            return
        }
        val ok = BrowserStore.addShortcut(this, u, web.title)
        Toast.makeText(
            this,
            if (ok) "Pintasan ditambahkan" else "Sudah ada di pintasan, atau penuh (maks ${BrowserStore.MAX_SC})",
            Toast.LENGTH_SHORT,
        ).show()
    }

    /** Bookmark dan Riwayat: satu panel layar penuh ([BrowserPanels.showLibrary]); ketuk = buka di tab ini. */
    private fun showBookmarks() = BrowserPanels.showLibrary(this, startOnBookmarks = true) { go(it) }

    private fun showHistory() = BrowserPanels.showLibrary(this, startOnBookmarks = false) { go(it) }

    private fun showSettings() {
        val dp = resources.displayMetrics.density
        val pad = (24 * dp).toInt()
        val label = TextView(this).apply { textSize = 16f }
        val seek = SeekBar(this).apply {
            max = DirectLanes.MAX - 1
            progress = DirectLanes.chosen(this@BrowserActivity) - 1
        }
        val note = TextView(this).apply {
            textSize = 13f
            alpha = 0.7f
            setPadding(0, (12 * dp).toInt(), 0, 0)
        }
        fun renderLabel(n: Int) {
            label.text = "File diunduh bersamaan: $n"
            val per = if (Prefs.parallelOn(this)) Prefs.parallelCount(this) else 1
            note.text = "Berapa file link langsung (mp4, zip, HLS/.m3u8) yang jalan sekaligus. Berlaku juga untuk Lanjutkan, " +
                "coba ulang, dan Cek link: jalurnya dipilih saat file masuk antrean. Google Drive dan TeraBox tidak ikut; " +
                "keduanya tetap satu file per sumber.\n\n" +
                "Koneksi per file diatur terpisah di Lainnya > Mode unduh. Sekarang: " +
                (if (per > 1) "paralel, $per koneksi per file" else "satu koneksi per file") + ". " +
                "Total koneksi = $n file x $per koneksi = ${n * per}. " +
                "Angka besar bisa membuat server menolak (error 403 atau 429) atau menurunkan kecepatan.\n\n" +
                "Berlaku mulai file berikutnya."
        }
        renderLabel(seek.progress + 1)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                renderLabel(p + 1)
                if (fromUser) DirectLanes.choose(this@BrowserActivity, p + 1)
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (16 * dp).toInt(), pad, 0)
            addView(label)
            addView(seek)
            addView(note)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Setelan unduhan browser")
            .setView(box)
            .setPositiveButton("Selesai", null)
            .show()
    }

    /** Teks kolom alamat -> alamat: sudah berskema dipakai apa adanya, mirip domain ditambah https://, selain itu dicari. */
    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://", true) || t.startsWith("https://", true) -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> BrowserStore.searchUrl(this, t) // v0.36.47: mesin pencari pilihan user (menu Mesin pencari), bawaan DuckDuckGo
        }
        showStart(false)
        restoreSeq++ // v0.36.98: user memuat alamat lain: pengawas pemulihan tidak berlaku
        fbHomeSeq++; fbHomeArmedUrl = null
        restoreDone = true
        curTab().url = url // langsung, supaya tab yang diminimalkan sebelum onPageStarted tidak dikira tab baru
        applyAutoplay(web, url) // v0.36.158: alamat diketik langsung: host sudah diketahui sebelum dimuat
        verticalGate.pageStarted(UrlSuggest.isVerticalFeed(url), !MediaPolicy.requiresGesture(AdBlock.hostOf(url), url)) // v0.36.241
        web.loadUrl(url)
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val r = request ?: return null
            val uri = r.url
            val u = uri.toString()
            val main = r.isForMainFrame
            // v0.36.113: hot path (jalan untuk SETIAP subresource, di utas WebView): jenis media dihitung SEKALI (dulu dua kali, tiap kali
            // parse HttpUrl penuh) dan host diambil dari Uri yang sudah ada (dulu Uri.parse ulang di adblock, dua kali per permintaan)
            val sniff = sniffOn
            val kind = if (sniff) MediaSniffer.classify(u) else null
            val host = if (main) "" else AdBlock.hostOfUri(uri)
            // v0.36.44: permintaan yang dikenali pengintai sebagai media (saat pengintai nyala) tidak diblokir daftar unduhan
            val blockedByAd = !main && AdBlock.shouldBlock(u, pageHost, kind != null, sub = true, host = host)
            val emptied = !blockedByAd && !main && AdBlock.answersEmpty(u, pageHost, host) // v0.36.71: permintaan iklan milik situs sendiri
            NetLog.add(r.method.orEmpty(), u, main, blockedByAd || emptied) // v0.36.29: log jaringan
            // v0.36.17: adblock lebih dulu, jadi iklan tidak pernah sampai ke pengintai media (halaman utama tidak pernah diblokir di sini)
            if (blockedByAd) {
                AdBlock.blockedOnPage.incrementAndGet()
                return AdBlock.blockedResponse(u)
            }
            if (emptied) {
                AdBlock.blockedOnPage.incrementAndGet()
                return AdBlock.answerEmpty()
            }
            if (!sniff) return null // pengintai mati (bawaan): tidak ada yang dicatat atau diukur
            // v0.36.111: generasi halaman saat permintaan ini terlihat. Balasan yang baru sampai di utas utama setelah halaman berganti
            // (onPageStarted memanggil resetDisguised) dibuang, jadi temuan halaman lama tidak masuk daftar halaman baru.
            // Permintaan main-frame tidak diperiksa: justru ia yang membuka halaman baru, dan urutannya dengan onPageStarted tidak dijamin.
            val gen = disguiseGen
            // v0.36.25: trek DASH Facebook (potongan dengan bytestart/byteend) dicatat sebagai satu trek utuh, bukan ratusan temuan
            val fb = FbDash.track(u)
            if (fb != null) {
                val fref = r.requestHeaders?.get("Referer").orEmpty().ifEmpty { pageUrl }
                runOnUiThread { if (view === web && (main || gen == disguiseGen)) addFbTrack(fb, fref) }
                return null
            }
            if (kind != null) {
                // v0.36.113: alamat yang sudah masuk daftar halaman ini tidak diposting lagi ke utas utama (pemutar meminta Range ke file yang
                // sama berkali-kali). Ditandai di utas utama, setelah addHit benar-benar menerimanya; dikosongkan di resetDisguised.
                if (main || !postedHits.contains(u)) {
                    val ref = r.requestHeaders?.get("Referer").orEmpty().ifEmpty { pageUrl }
                    // view === web: balasan susulan dari WebView tab lain (sudah berganti) tidak boleh masuk daftar tab ini
                    runOnUiThread {
                        // v0.36.118: main-frame juga dijaga: lolos kalau generasinya masih sama, atau kalau WebView memang sedang membuka
                        // alamat ini (onPageStarted-nya sudah lebih dulu naik generasi); permintaan main-frame halaman yang ditinggalkan dibuang
                        if (view === web && (gen == disguiseGen || (main && FrameGuard.mainRequestCurrent(u, listOf(web.url, web.originalUrl))))) {
                            addHit(u, kind, ref)
                            if (sniffOn) postedHits.add(u)
                        }
                    }
                }
            } else if (!main && r.method == "GET" && view === web && !disguiseDone) {
                // v0.36.56: playlist HLS yang disamarkan (.css, .txt, dst.): calon dicatat; potongan/kunci HLS memicu pemeriksaan
                // v0.36.113: sesudah pemeriksaan halaman ini selesai ([disguiseDone]) catatan calon tidak dibaca lagi sampai halaman baru,
                // jadi tidak dikerjakan; ekstensi dihitung sekali; satu pemeriksaan tertunda cukup (dulu satu runnable per potongan HLS)
                val e = DisguisedHls.extOf(u)
                if (e != null) {
                    if (DisguisedHls.isSegmentLikeExt(e)) {
                        if (disguisePending.compareAndSet(false, true)) {
                            runOnUiThread {
                                disguisePending.set(false)
                                if (view === web && gen == disguiseGen) checkDisguised()
                            }
                        }
                    } else if (DisguisedHls.isCandidateExt(e)) {
                        DisguisedHls.note(u, r.requestHeaders?.get("Referer").orEmpty().ifEmpty { pageUrl }, e)
                    }
                }
            }
            return null // tidak mengubah request: halaman jalan seperti biasa
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            // skema selain http(s) (intent:, market:, dll.) tidak dibuka: situs tidak boleh melempar user keluar ke app lain
            val s = request?.url?.scheme?.lowercase()
            if (s != "http" && s != "https") {
                // v0.36.88: dicatat ke Diagnosa (dulu ditolak diam-diam)
                AdBlock.noteNav(request?.url?.toString().orEmpty(), request?.hasGesture() == true, request?.isRedirect == true, false, "SKEMA-TOLAK")
                return true
            }
            // v0.36.17: halaman melempar ke host iklan (redirect, popunder): ditahan. Alamat dari kolom alamat (loadUrl) tidak lewat sini
            if (request != null && request.isForMainFrame) {
                val u = request.url.toString()
                if (AdBlock.shouldBlock(u, pageHost)) {
                    AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, false, "BLOK")
                    AdBlock.blockedOnPage.incrementAndGet()
                    return true
                }
                // v0.36.82: buang parameter pelacak (utm_*, fbclid, ...) dari tautan sebelum dimuat; bukan untuk situs yang diizinkan
                if (request.method == "GET" && !AdBlock.isAllowed(AdBlock.hostOf(u))) {
                    val clean = Privacy.strip(u)
                    if (clean != null) {
                        view?.loadUrl(clean)
                        return true
                    }
                }
                // v0.36.50: ketukan pada video/halaman yang membuat skrip mengganti halaman utama ke situs lain ([AdBlock.shouldHoldNav])
                val hit = view?.hitTestResult
                val onLink = hit != null &&
                    (hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE || hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) &&
                    hit.extra?.startsWith("http", ignoreCase = true) == true
                val hold = AdBlock.shouldHoldNav(u, pageHost, onLink, request.hasGesture(), request.isRedirect)
                AdBlock.noteNav(u, request.hasGesture(), request.isRedirect, onLink, if (hold) "TAHAN" else "ok")
                if (hold) {
                    AdBlock.blockedOnPage.incrementAndGet()
                    lastBlockedPopup = u
                    // v0.36.47: tanpa toast (tiap ketukan di video memunculkannya); yang ditahan tetap bisa dibuka dari Menu > Adblock
                    // v0.36.80: plus spanduk Buka (hilang sendiri; X mendiamkan host itu di halaman ini)
                    showPopupBar(u)
                    return true
                }
            }
            return false
        }

        /**
         * v0.36.19: proses render WebView mati (biasanya dimatikan sistem karena memori sempit, apalagi saat halaman berat seperti
         * verifikasi Cloudflare dibiarkan lama). Tanpa penanganan ini seluruh app ikut mati. Di sini WebView yang mati dibuang dan
         * tab aktif dimuat ulang dari alamatnya.
         */
        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
            if (view !== web) return true
            view?.post {
                if (view !== web || isFinishing) return@post
                val t = curTab()
                val back = effectiveBack(t)
                t.base.clear()
                t.base.addAll(back) // riwayat WebView yang mati diingat supaya Kembali tetap jalan di WebView baru
                freezeCurrent(keep = false)
                openCurrent(null)
                Toast.makeText(this@BrowserActivity, "Halaman dimatikan sistem (memori sempit), dimuat ulang", Toast.LENGTH_SHORT).show()
            }
            return true
        }

        /** v0.36.28: pasang CSS penyembunyi iklan ([AdBlock.cosmeticJs]); aman dipanggil berulang, hanya sekali per dokumen. */
        private fun hideAds(view: WebView?, url: String?) {
            val js = AdBlock.cosmeticJs(url.orEmpty()) ?: return
            view?.evaluateJavascript(js, null)
        }

        /** v0.36.47: mode malam ([NightMode]) dipasang di tiap halaman yang dimuat selagi saklarnya nyala. */
        private fun applyNight(view: WebView?) {
            if (BrowserStore.nightMode(this@BrowserActivity)) view?.evaluateJavascript(NightMode.js(true), null)
        }

        override fun onPageCommitVisible(view: WebView?, url: String?) {
            hideAds(view, url)
            applyNight(view)
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (pickDialog != null) stopPick() // v0.36.62: halaman baru: pemilih iklan batal
            view?.let { AdBlock.installFrames(it) } // pengaturan bisa berubah dari tab lain: segarkan untuk halaman berikutnya
            view?.let { v ->
                Privacy.install(v) // v0.36.82
                Incognito.cookies(curTab().incognito).setAcceptThirdPartyCookies(v, Privacy.accept3p(AdBlock.hostOf(url.orEmpty())))
                applyAutoplay(v, url) // v0.36.158
                verticalGate.pageStarted(UrlSuggest.isVerticalFeed(url), !MediaPolicy.requiresGesture(AdBlock.hostOf(url.orEmpty()), url)) // v0.36.241
            }
            hideAds(view, url)
            applyNight(view)
            if (url?.startsWith("http") == true) view?.evaluateJavascript(InlineFile.HOOK_JS, null) // v0.36.132: catat Blob buatan halaman (tombol Export/Download)
            AdBlock.blockedOnPage.set(0)
            popupMuted.clear() // v0.36.80: halaman baru: spanduk popup lama dan daftar diamnya tidak berlaku
            hidePopupBar()
            translator.reset() // halaman baru: terjemahan halaman sebelumnya tidak berlaku
            NetLog.off = curTab().incognito
            NetLog.clear() // v0.36.29: log jaringan per halaman
            pageUrl = url.orEmpty()
            if (pageUrl.isNotEmpty()) curTab().url = pageUrl
            // v0.36.39: zoom tersimpan situs ini dipasang sebelum halaman digambar (100 kalau belum pernah diatur)
            view?.let { v ->
                val z = BrowserStore.zoomFor(this@BrowserActivity, hostOf(pageUrl))
                if (v.settings.textZoom != z) v.settings.textZoom = z
            }
            // temuan halaman sebelumnya sudah basi (link bertanda tangan, bukan video halaman ini)
            hits.clear()
        resetDisguised()
            fbTracks.clear()
            dismissed.clear()
            refresh()
            if (!urlBox.hasFocus()) urlBox.setText(url)
        }

        // halaman satu-layar (SPA) berganti alamat tanpa onPageStarted; TeraBox begitu saat membuka share
        override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
            // v0.36.239: masuk/keluar rute feed vertikal itu navigasi SPA tanpa onPageStarted; kebijakan autoplay
            // harus ikut alamat baru di sini, kalau tidak pelonggaran reel tidak pernah terpasang dari feed.
            view?.let { applyAutoplay(it, url) }
            // v0.36.241: tapi membalik setelan di tengah dokumen terbukti tidak mempan (reel diam sesudah 2-3 video,
            // muat ulang menyembuhkan). Masuk rute vertikal dari dokumen ketat = muat segar sekali supaya setelan
            // longgar terpasang sebelum dokumen dimuat; geser antar-reel tidak memicu (lihat [VerticalEntry]).
            if (view === web && url != null) {
                val vertical = UrlSuggest.isVerticalFeed(url)
                val needsFresh = vertical && MediaPolicy.requiresGesture(AdBlock.hostOf(url), null) // FB/IG saja; YouTube longgar semua rute
                if (verticalGate.history(vertical, needsFresh) && !isReload && !onStart && !homeOver &&
                    !isFinishing && !isDestroyed && url.startsWith("http")
                ) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val loop = verticalFiredTab === curTab() && verticalFiredUrl == url && now - verticalFiredAt < 15_000
                    if (!loop) {
                        verticalFiredTab = curTab(); verticalFiredUrl = url; verticalFiredAt = now
                        curTab().url = url // alamat SPA belum tentu ada di tab; freshLoad memuat dari alamat tab
                        restoreBack = effectiveBack(curTab()) // jangan timpa riwayat Kembali dengan restoreBack basi
                        freshLoad(web)
                    }
                }
            }
            if (view === web) armFbHomeWatch(web) // v0.36.240: pintu SPA/Kembali ke beranda; rute lain membatalkan watchdog
            updateGrab(url)
            updateNav()
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            if (view === web) { restoreDone = true; armFbHomeWatch(web) } // v0.36.98/v0.36.240
            hideAds(view, url) // cadangan kalau pemasangan lebih awal kena dokumen lama
            applyNight(view)
            if (url?.startsWith("http") == true) view?.evaluateJavascript(InlineFile.HOOK_JS, null) // v0.36.132: cadangan kalau onPageStarted kena dokumen lama
            (view?.parent as? SwipeRefreshLayout)?.isRefreshing = false
            if (wipeHistory && view === web) {
                wipeHistory = false
                view?.clearHistory()
            }
            updateNav()
            if (!url.isNullOrEmpty() && url.startsWith("http")) {
                if (!curTab().incognito) { // penyamaran: tidak ada riwayat dan halaman terakhir tidak dicatat
                    SniffHeaders.setLastPage(this@BrowserActivity, url)
                    BrowserStore.record(this@BrowserActivity, url, view?.title)
                }
                curTab().apply {
                    this.url = url
                    view?.title?.takeIf { it.isNotEmpty() }?.let { title = it }
                }
                persistTabs()
            }
            if (sniffOn) scanDom(null)
        }
    }

    /**
     * v0.36.25: satu trek DASH Facebook terlihat. Trek video jadi satu temuan ([SniffKind.FBDASH]) dengan alamat seluruh trek;
     * trek suara hanya dicatat dan dipasangkan saat diunduh ([fbAudioFor]), karena suaranya bisa baru terlihat sesudah videonya.
     */
    private fun addFbTrack(t: FbDash.Found, referer: String) {
        if (!sniffOn) return
        val key = MediaSniffer.keyOf(t.url)
        if (fbTracks.any { it.key == key }) return
        fbTracks.add(FbTrack(key, t.url, t.audio, t.label, (fbTracks.maxOfOrNull { it.seq } ?: 0) + 1))
        while (fbTracks.size > MAX_FB_TRACKS) fbTracks.removeAt(0)
        if (t.audio) return
        addHit(t.url, SniffKind.FBDASH, referer)
        hits[key]?.let { if (it.title.isEmpty()) it.title = fbTitle(t.label) }
    }

    /** Judul halaman tanpa embel-embel situs, ditambah kualitas: "Judul (720p)". Dipakai di daftar dan sebagai nama file. */
    private fun fbTitle(label: String): String {
        val page = web.title.orEmpty().trim()
            .removeSuffix("| Facebook").removeSuffix("- Facebook").trim()
            .ifEmpty { "Facebook" }
        return "$page ($label)"
    }

    /** Trek suara yang paling dekat urutan terlihatnya dengan trek video [h], atau null (belum terlihat atau video tanpa suara). */
    private fun fbAudioFor(h: Hit): String? {
        val v = fbTracks.firstOrNull { !it.audio && it.key == h.key } ?: return null
        return fbTracks.filter { it.audio }.minByOrNull { Math.abs(it.seq - v.seq) }?.url
    }

    /** Nama temuan untuk daftar dan spanduk: judul untuk FBDASH, selain itu ujung alamatnya. */
    private fun hitName(h: Hit): String =
        if (h.kind == SniffKind.FBDASH && h.title.isNotEmpty()) h.title else MediaSniffer.displayName(h.url)

    // v0.36.56: playlist HLS yang disamarkan ([DisguisedHls]); hanya dari utas utama
    @Volatile
    private var disguiseDone = false // v0.36.113: dibaca juga dari utas intercept WebView (lewati pencatatan calon kalau halaman ini sudah diperiksa)
    @Volatile
    private var disguiseGen = 0 // v0.36.111: dibaca juga dari utas intercept WebView; hanya utas utama yang menaikkan

    /** v0.36.102: jatah pengukuran ([probe]) dan unduhan tanpa dialog ([downloadLink]) per halaman; diisi ulang tiap halaman dimulai. */
    private var probeBudget = MAX_PROBES
    private var autoStarts = 0

    /** v0.36.113: alamat media yang sudah diterima [addHit] di halaman ini (dibaca utas intercept, ditulis utas utama); lihat [Client.shouldInterceptRequest]. */
    private val postedHits: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** v0.36.115: penjadwal pemindaian video iklan di [addHit]; utas utama saja. */
    private val adScanGate = ScanGate(1000L)

    /** v0.36.113: sudah ada satu [checkDisguised] yang menunggu di antrean utas utama. */
    private val disguisePending = java.util.concurrent.atomic.AtomicBoolean(false)

    private fun resetDisguised() {
        probeBudget = MAX_PROBES
        autoStarts = 0
        disguiseDone = false
        disguiseGen++
        postedHits.clear() // selalu dipanggil bersama hits.clear(): halaman/tab/pengintai berganti, semua alamat boleh masuk lagi
        DisguisedHls.reset()
        adVideoKeys.clear()
        stopPick() // v0.36.63
    }

    // v0.36.57: video iklan (spanduk video berulang tanpa suara): dikenali dari elemennya, lalu disembunyikan dari Temuan dan spanduk
    private val adVideoKeys = HashSet<String>()

    /**
     * Pindai elemen `<video>` di halaman utama dan iframe satu-situs (iklan sering di iframe about:blank buatan skrip) mencari yang
     * berciri iklan ([AD_JS]); alamatnya dicatat dan temuan yang cocok disembunyikan. [then] dipanggil setelah selesai.
     */
    private fun markAdVideos(then: (() -> Unit)? = null) {
        val gen = disguiseGen
        web.evaluateJavascript(AD_JS) { raw ->
            try {
                val text = JSONTokener(raw ?: "null").nextValue() as? String
                if (text != null && gen == disguiseGen) {
                    val arr = JSONArray(text)
                    var changed = false
                    for (i in 0 until arr.length()) {
                        val key = MediaSniffer.keyOf(arr.getString(i))
                        adVideoKeys.add(key)
                        val h = hits[key]
                        if (h != null && !h.hidden) {
                            h.hidden = true
                            changed = true
                        }
                    }
                    if (changed) refresh()
                }
            } catch (_: Exception) {
                // hasil skrip tidak terbaca: daftar tetap seperti semula
            }
            then?.invoke()
        }
    }

    /** Terlihat potongan/kunci HLS: kalau halaman belum punya temuan HLS, periksa calon playlist samaran (sekali per halaman). */
    private fun checkDisguised() {
        if (disguiseDone || !sniffOn) return
        disguiseDone = true
        if (hits.values.any { it.kind == SniffKind.HLS }) return
        val groups = DisguisedHls.snapshot()
        if (groups.first.isEmpty() && groups.second.isEmpty()) return
        val gen = disguiseGen
        // header (cookie) diambil di sini, utas utama
        val hd = HashMap<String, Map<String, String>>()
        for (c in groups.first + groups.second) hd[c.url] = headersFor(c.url, c.referer)
        try {
            probePool.execute {
                DisguisedHls.checkAll(
                    probeClient, groups,
                    { hd[it.url].orEmpty() },
                    { gen == disguiseGen && !isFinishing && !isDestroyed },
                ) { c ->
                    runOnUiThread {
                        if (gen == disguiseGen && !isFinishing && !isDestroyed) addHit(c.url, SniffKind.HLS, c.referer)
                    }
                }
            }
        } catch (_: Exception) {
        }
    }

    /** v0.36.58: temuan dari laporan frame ([FrameRef.onMedia]): elemen `<video>`/`<audio>` yang diputar atau playlist berjenis mpegurl. */
    private val mediaFromFrame: (WebView, String, Char, String, Boolean) -> Unit = { view, url, k, origin, isMain ->
        // v0.36.118: laporan frame utama dari halaman yang sudah ditinggalkan (tiba setelah halaman baru mulai) dibuang
        if (sniffOn && view === web && (!isMain || FrameGuard.mainFrameReportCurrent(origin, view.url))) {
            val kind = MediaSniffer.classify(url) ?: when (k) {
                'a' -> SniffKind.AUDIO
                'h' -> SniffKind.HLS
                else -> SniffKind.VIDEO
            }
            addHit(url, kind, "$origin/")
        }
    }

    private fun addHit(url: String, kind: SniffKind, referer: String) {
        if (!sniffOn) return
        val key = MediaSniffer.keyOf(url)
        if (hits.containsKey(key)) return
        val h = Hit(url, kind, referer, key, ++hitSeq)
        if (key in adVideoKeys) h.hidden = true // v0.36.57: sudah dikenali sebagai video iklan
        hits[key] = h
        while (hits.size > MAX_HITS) {
            // v0.36.116: temuan yang terbuang juga dikeluarkan dari postedHits, kalau tidak alamat itu tak bisa masuk lagi di halaman ini
            val gone = hits.remove(hits.keys.first()) ?: break
            postedHits.remove(gone.url)
            postedHits.remove(gone.key)
        }
        if (postedHits.size > MAX_POSTED) postedHits.clear() // batas per halaman; terburuknya alamat diposting ulang sekali
        if (kind == SniffKind.VIDEO && !h.hidden) {
            // elemennya baru dipasang skrip iklan: cek sebentar lagi, dan sekali lagi kalau pemuatannya lambat
            // v0.36.115: temuan yang datang berdekatan berbagi satu pasang pemindaian (tiap pemindaian membaca seluruh DOM halaman),
            // dulu tiap temuan menjadwalkan dua sendiri-sendiri
            val gen = disguiseGen
            if (adScanGate.allow(android.os.SystemClock.uptimeMillis(), gen)) {
                for (d in longArrayOf(800L, 3500L)) {
                    web.postDelayed({ if (gen == disguiseGen && !isFinishing && !isDestroyed) markAdVideos() }, d)
                }
            }
        }
        if (kind.direct && kind != SniffKind.HLS) {
            // header diambil di sini (utas utama), pengukurannya di latar
            probe(h, headersFor(url, referer))
        } else {
            h.probed = true // stream (HLS/DASH): tidak diukur, playlist-nya cuma beberapa KB (jangan sampai disembunyikan sebagai "terlalu kecil")
        }
        refresh()
    }

    /** Ukur [h] dengan satu permintaan `Range: bytes=0-0`. Balasan halaman web atau file sangat kecil (iklan, pelacak) disembunyikan. */
    private fun probe(h: Hit, headers: Map<String, String>) {
        if (--probeBudget < 0) {
            h.probed = true // jatah halaman ini habis: tampil dengan ukuran tak diketahui, tanpa permintaan
            return
        }
        val gen = disguiseGen // v0.36.115: utas utama; antrean probe 2 utas bisa tertinggal di belakang halaman yang sudah berganti
        try {
            probePool.execute {
                // temuan halaman lama sudah dibuang bersama daftarnya (resetDisguised selalu berpasangan dengan hits.clear()):
                // tidak perlu permintaan jaringan (membawa cookie) untuk hasil yang tidak akan dilihat siapa pun
                if (gen != disguiseGen || isFinishing || isDestroyed) return@execute
                var size = 0L
                var bad = false
                try {
                    val req = Request.Builder().url(h.url)
                        .apply { for ((n, v) in headers) header(n, v) }
                        .header("Accept-Encoding", "identity")
                        .header("Range", "bytes=0-0")
                        .build()
                    probeClient.newCall(req).execute().use { r ->
                        if (r.header("Content-Type").orEmpty().lowercase().startsWith("text/html")) bad = true
                        size = if (r.code == 206) {
                            r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: 0L
                        } else {
                            r.body?.contentLength()?.coerceAtLeast(0L) ?: 0L
                        }
                    }
                } catch (_: Exception) {
                    // gagal mengukur: temuan tetap tampil dengan ukuran tak diketahui
                }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    h.size = size
                    h.probed = true
                    if ((bad || size in 1 until MIN_SIZE) && h.kind != SniffKind.FBDASH) h.hidden = true // FB: tetap tampil, supaya galat (mis. 403) kelihatan saat Unduh
                    refresh()
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // activity sedang ditutup
        }
    }

    private fun refresh() {
        updateNav()
        updateButton()
        updateBanner()
        updateGrab(pageUrl)
    }

    /** Tawarkan "Ambil file" kalau [url] link share yang dikenal dan belum ditutup user. */
    private fun updateGrab(url: String?) {
        val m = SourceRouter.match(url)?.takeIf { it.key !in BrowserStore.grabDismissed }
        grabMatch = m
        if (m == null) {
            grab.visibility = View.GONE
            return
        }
        grabText.text = "Link ${m.source.label} di halaman ini"
        grab.visibility = View.VISIBLE
    }

    /**
     * Oper link ke Beranda persis seperti menu Bagikan (ACTION_SEND, langsung Cek). Layar utama singleTask, jadi browser ini
     * ikut ditutup dan WebView-nya dititipkan hidup di [ParkedWeb.view]: kembali ke browser tanpa muat ulang.
     */
    private fun grabFiles(m: SourceRouter.Match? = grabMatch) {
        if (m == null) return
        startActivity(
            Intent(this, ComposeHostActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, m.link),
        )
    }

    private fun updateButton() {
        val n = if (sniffOn) hits.values.count { !it.hidden } else 0
        fun color(attr: Int, fallback: Int) = MaterialColors.getColor(this, attr, fallback)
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
        found.contentDescription = if (sniffOn) "Pengintai media nyala, $n temuan" else "Pengintai media mati, ketuk untuk menyalakan"
        found.visibility = if (onStart) View.GONE else View.VISIBLE
    }

    /** Ketuk tombol mengambang: pengintai mati -> nyalakan; nyala -> daftar temuan. */
    private fun onFoundTap() {
        if (!sniffOn) setSniff(true) else openList()
    }

    private fun toggleSniff() = setSniff(!sniffOn)

    /** Nyalakan/matikan pengintai untuk tab aktif saja. Mati = daftar temuan, spanduk Unduh, dan pengukuran ukuran dibuang. */
    private fun setSniff(on: Boolean) {
        if (sniffOn == on) return
        sniffOn = on
        curTab().sniff = on
        hits.clear()
        resetDisguised()
        fbTracks.clear()
        dismissed.clear()
        if (on) {
            Toast.makeText(this, "Pengintai media nyala di tab ini. Putar videonya; kalau belum muncul, muat ulang halaman.", Toast.LENGTH_LONG).show()
            scanDom(null) // video yang sudah ada di halaman
        } else {
            Toast.makeText(this, "Pengintai media mati", Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    /** Spanduk untuk temuan terbesar yang sudah selesai diukur dan belum ditutup; ukuran tak diketahui dihitung terkecil. */
    private fun updateBanner() {
        val best = hits.values
            .filter { it.kind.direct && it.probed && !it.hidden && it.key !in dismissed }
            .maxWithOrNull(compareBy<Hit>({ it.size.coerceAtLeast(0L) }, { if (it.kind == SniffKind.HLS) -it.seq else it.seq })) // HLS tak punya ukuran: yang paling awal (biasanya playlist master) menang, bukan playlist anak yang menyusul
        bannerHit = best
        if (best == null) {
            banner.visibility = View.GONE
            return
        }
        bannerText.text = "[${best.kind.label}] ${hitName(best)}" +
            if (best.size > 0) " · ${formatSize(best.size)}" else ""
        banner.visibility = View.VISIBLE
    }

    /**
     * Elemen `<video>`/`<audio>` di halaman: ada situs yang alamatnya tidak berekstensi, atau sumbernya dipasang lewat skrip.
     * Yang `blob:` dilewati (potongan di memori, tidak punya alamat yang bisa diunduh). [then] dipanggil setelah selesai.
     */
    private fun scanDom(then: (() -> Unit)?) {
        // v0.36.118: hasil pemindaian halaman/tab lama (halaman berganti selagi skrip jalan) tidak boleh masuk daftar yang sekarang
        val gen = disguiseGen
        val scanned = web
        scanned.evaluateJavascript(SCAN_JS) { raw ->
            try {
                val text = JSONTokener(raw ?: "null").nextValue() as? String
                if (text != null && gen == disguiseGen && scanned === web) {
                    val arr = JSONArray(text)
                    for (i in 0 until arr.length()) {
                        val pair = arr.getJSONArray(i)
                        val u = pair.getString(0)
                        val kind = MediaSniffer.classify(u)
                            ?: if (pair.getString(1) == "a") SniffKind.AUDIO else SniffKind.VIDEO
                        addHit(u, kind, pageUrl)
                    }
                }
            } catch (_: Exception) {
                // hasil skrip tidak terbaca: daftar dari pengintai request tetap dipakai
            }
            then?.invoke()
        }
    }

    private fun openList() {
        // pindai elemen media dulu supaya daftar yang tampil paling baru
        markAdVideos { scanDom { showList() } }
    }

    private fun showList() {
        if (isFinishing) return
        // terbesar dulu (yang ukurannya diketahui), lalu sisanya dari yang terbaru
        val visible = hits.values.filter { !it.hidden }.reversed()
        val list = visible.filter { it.size > 0 }.sortedByDescending { it.size } + visible.filter { it.size <= 0 }
        if (list.isEmpty()) {
            Toast.makeText(this, "Belum ada video atau audio terdeteksi. Putar dulu videonya (atau muat ulang halaman), lalu coba lagi.", Toast.LENGTH_LONG).show()
            return
        }
        val adapter = HitListAdapter(
            this,
            list,
            { "[${it.kind.label}] ${hitName(it)}" },
        ) { h, t ->
            val sz = if (h.size > 0) " · ${formatSize(h.size)}" else ""
            val ms = t?.durationMs ?: 0L
            val dur = if (ms > 0L) " · ${HitThumbs.durText(ms)}" else ""
            val cost = if (HitThumbs.SHOW_COST && t != null && t.bytes > 0L) " · gambar ${formatSize(t.bytes)}" else ""
            val why = if (HitThumbs.SHOW_COST && t != null && t.bitmap == null && t.why.isNotEmpty()) " · tanpa gambar: ${t.why}" else ""
            val note = when {
                h.queued -> "  ✓ di antrean"
                !h.kind.direct -> "  (belum bisa diunduh)"
                else -> ""
            }
            "${hostOf(h.url)}$sz$dur$cost$why$note"
        }
        // ketuk = centang; yang sudah di antrean tidak ikut tercentang. Tombol Unduh memasukkan semua yang tercentang ke antrean
        val checked = BooleanArray(list.size)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Temuan (${list.size})")
            .setAdapter(adapter, null)
            .setPositiveButton("Unduh", null)
            .setNeutralButton("Semua", null)
            .setNegativeButton("Tutup", null)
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
                go.text = if (n > 0) "Unduh ($n)" else "Unduh"
                go.isEnabled = n > 0
            }
            loadThumbs(list, adapter)
            go.setOnClickListener {
                val picked = list.filterIndexed { i, _ -> checked[i] }
                dialog.dismiss()
                val direct = picked.filter { it.kind.direct }
                val streams = picked.filter { !it.kind.direct }
                if (streams.isNotEmpty()) {
                    // HLS/DASH: alamatnya playlist, bukan file; belum bisa diunduh di sini
                    getSystemService(ClipboardManager::class.java)
                        ?.setPrimaryClip(ClipData.newPlainText("stream", streams.first().url))
                    Toast.makeText(this, "Streaming ${streams.first().kind.label} belum bisa diunduh. Alamatnya disalin.", Toast.LENGTH_LONG).show()
                }
                if (direct.isNotEmpty()) enqueueHits(direct)
            }
            // "Semua": centang semua yang bisa diunduh dan belum di antrean (bisa dibalik); dialog tidak ditutup
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
                val eligible = list.indices.filter { list[it].kind.direct && list[it].kind != SniffKind.HLS && !list[it].queued } // HLS satu per satu: tiap playlist master punya dialog kualitas sendiri
                val allOn = eligible.isNotEmpty() && eligible.all { checked[it] }
                for (i in eligible) {
                    checked[i] = !allOn
                    dialog.listView.setItemChecked(i, !allOn)
                }
                val n = checked.count { it }
                go.text = if (n > 0) "Unduh ($n)" else "Unduh"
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

    private fun loadThumbs(list: List<Hit>, adapter: BaseAdapter) {
        val gen = ++thumbGen
        HitThumbs.forgetFailed() // v0.36.65: yang gagal dicoba lagi tiap daftar dibuka
        WebGet.attach(applicationContext, web.settings.userAgentString) // v0.36.53: cadangan lewat WebView tersembunyi kalau permintaan biasa 403
        for (h in list) {
            if (h.kind != SniffKind.VIDEO && h.kind != SniffKind.FBDASH && h.kind != SniffKind.HLS) continue
            if (HitThumbs.peek(h.key) != null) continue
            val headers = headersFor(h.url, h.referer) // utas utama: cookie paling baru
            try {
                probePool.execute {
                    if (gen != thumbGen || isFinishing || isDestroyed) return@execute
                    HitThumbs.load(probeClient, h.key, h.url, headers, h.kind == SniffKind.HLS)
                    runOnUiThread {
                        if (gen == thumbGen && !isFinishing && !isDestroyed) adapter.notifyDataSetChanged()
                    }
                }
            } catch (_: java.util.concurrent.RejectedExecutionException) {
                // activity sedang ditutup
            }
        }
    }

    // ---------- antrean langsung dari browser (v0.36.4) ----------

    private fun headersFor(url: String, referer: String): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = web.settings.userAgentString
        val ref = referer.ifEmpty { pageUrl }
        if (ref.isNotEmpty()) headers["Referer"] = ref
        headers.putAll(FrameRef.headersFor(url, pageUrl)) // v0.36.48: iframe lintas situs: Referer/Origin milik frame player, bukan halaman utama
        Incognito.cookies(curTab().incognito).getCookie(url)?.takeIf { it.isNotEmpty() }?.let { headers["Cookie"] = it }
        return headers
    }

    /** Folder simpan yang izinnya masih berlaku (dipakai bersama mode folder di Beranda: [Prefs.lastFolder]), atau null. */
    private fun savedFolder(): Uri? {
        val u = Prefs.lastFolder(this)?.let { Uri.parse(it) } ?: return null
        val ok = contentResolver.persistedUriPermissions.any { it.uri == u && it.isWritePermission } &&
            // v0.36.91: folder yang dipindah, diganti nama, atau dihapus tetap punya izin lama, tapi tidak bisa ditulisi lagi
            runCatching { DocumentFile.fromTreeUri(this, u)?.let { it.exists() && it.canWrite() } == true }.getOrDefault(false)
        return if (ok) u else null
    }

    private fun folderName(uri: Uri): String =
        runCatching { DocumentFile.fromTreeUri(this, uri)?.name }.getOrNull().orEmpty().ifEmpty { "folder terpilih" }

    /** Buka pemilih folder; [then] dijalankan kalau user memilih. */
    private fun choosePickFolder(then: (() -> Unit)?) {
        if (savedFolder() == null && Prefs.lastFolder(this) != null) {
            Toast.makeText(this, R.string.folder_saved_gone, Toast.LENGTH_LONG).show() // v0.36.91: kasih tahu kenapa ditanya lagi
        }
        afterFolder = then
        try {
            pickFolder.launch(savedFolder() ?: Prefs.lastFolder(this)?.let { Uri.parse(it) })
        } catch (_: Exception) {
            afterFolder = null
            Toast.makeText(this, "Tidak bisa membuka pemilih folder", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Alamat unduhan biasa dari halaman (bukan temuan pengintai). v0.36.101: media (video, audio, HLS) tetap langsung masuk
     * antrean; file lain (APK, ZIP, PDF, dll.) ditanya dulu, kecuali situs halamannya sudah diberi "Jangan tanya lagi".
     * Alamat non-http(s) (blob:, data:, content:, dll.) ditolak: tidak bisa diunduh dari luar halamannya.
     */
    private fun downloadLink(url: String, disposition: String? = null, mime: String? = null, length: Long = -1L) {
        val scheme = Uri.parse(url).scheme?.lowercase().orEmpty()
        if (scheme == "blob" || scheme == "data") {
            downloadInline(url, scheme, disposition, mime, length) // v0.36.131: tombol Export di halaman (berkas dibuat di browser)
            return
        }
        if (scheme != "http" && scheme != "https") {
            Toast.makeText(this, "Alamat unduhan jenis ini tidak didukung", Toast.LENGTH_SHORT).show()
            return
        }
        val incog = curTab().incognito
        val site = Site.of(hostOf(pageUrl))
        val direct = MediaSniffer.isMediaDownload(url, mime, disposition) || (!incog && Prefs.dlTrusted(this, site))
        // v0.36.102: batas unduhan tanpa tanya per halaman; lewat itu (skrip yang menembakkan unduhan terus-menerus) ditanya juga
        if (direct && ++autoStarts <= MAX_AUTO_STARTS) {
            startDownloadLink(url)
            return
        }
        confirmDownload(url, disposition, mime, length, site, incog)
    }

    /**
     * v0.36.131: unduhan `blob:` / `data:` (tombol Export di situs web: CSV, JSON, Markdown, dll.). Tidak ada alamat jaringan untuk
     * diantrekan: isinya dibaca dari halaman (blob, maksimal [InlineFile.BLOB_MAX_BYTES]) atau dari alamatnya (data), lalu langsung
     * ditulis ke folder simpan. Aturan tanya-dulu dan batas unduhan otomatis per halaman sama dengan unduhan biasa.
     */
    private fun downloadInline(url: String, scheme: String, disposition: String?, mime: String?, length: Long) {
        val name = InlineFile.nameFor(disposition, mime)
        val incog = curTab().incognito
        val site = Site.of(hostOf(pageUrl))
        // v0.36.153 (audit #17): blob hanya hidup di halaman asalnya, jadi WebView-nya dicatat sekarang (dialog tanya bisa lama dijawab,
        // tab bisa pindah di antaranya)
        val origin = web
        val go: () -> Unit = { if (scheme == "data") saveDataUrl(url, name) else saveBlob(origin, url, name) }
        if (!incog && Prefs.dlTrusted(this, site) && ++autoStarts <= MAX_AUTO_STARTS) {
            go()
            return
        }
        confirmDownload(url, disposition, mime, length, site, incog, nameOverride = name, start = go)
    }

    /**
     * v0.36.152 (audit #4): slot `window.__dumulBlob` di halaman cuma satu, jadi hanya satu unduhan blob boleh berjalan; yang datang
     * selagi ada yang berjalan menunggu di antrean ini dan dimulai begitu yang berjalan selesai. Dulu dua unduhan berdekatan saling
     * menimpa slot: isi atau nama bisa tertukar.
     * v0.36.153 (audit #4, #17): tiap unduhan membawa WebView asalnya dan token sendiri ([InlineFile.blobJs]). Unduhan yang waktunya
     * habis lalu selesai belakangan tidak bisa menimpa isi unduhan berikutnya, dan unduhan yang halaman asalnya sudah ditinggalkan
     * (tab pindah) dibatalkan, bukan dibaca dari halaman tab lain.
     */
    private class BlobJob(val web: WebView, val url: String, val name: String)

    private var blobBusy = false
    private var blobSeq = 0
    private val blobQueue = ArrayDeque<BlobJob>()

    /** Ambil isi blob dari halaman [w] ([InlineFile.blobJs]), tunggu sampai siap (diperiksa tiap 250 md, paling lama 20 detik), lalu simpan. */
    private fun saveBlob(w: WebView, url: String, name: String) {
        if (blobBusy) {
            blobQueue.addLast(BlobJob(w, url, name))
            Toast.makeText(this, "Berkas lain masih diambil, yang ini menunggu giliran", Toast.LENGTH_SHORT).show()
            return
        }
        if (w !== web) { // tab sudah pindah: blob ini milik halaman yang tidak lagi tampil
            Toast.makeText(this, "Halaman sudah pindah, unduhan berkas dari halaman itu dibatalkan", Toast.LENGTH_LONG).show()
            nextBlob()
            return
        }
        blobBusy = true
        val token = "j${++blobSeq}"
        Toast.makeText(this, "Mengambil berkas dari halaman…", Toast.LENGTH_SHORT).show()
        w.evaluateJavascript(InlineFile.blobJs(url, token), null)
        val h = android.os.Handler(android.os.Looper.getMainLooper())
        var tries = 0
        var finished = false
        // Selesai (berhasil, gagal, atau kehabisan waktu): kosongkan slot dan token, lalu mulai unduhan blob berikutnya kalau ada
        fun clear() {
            if (finished) return
            finished = true
            runCatching { w.evaluateJavascript(InlineFile.CLEAR_JS, null) }
            blobBusy = false
            nextBlob()
        }
        fun poll() {
            if (finished) return
            if (isFinishing || isDestroyed) {
                finished = true
                blobBusy = false
                blobQueue.clear()
                return
            }
            if (w !== web) { // pindah tab selagi menunggu: jangan baca slot WebView yang sudah bukan yang tampil
                clear()
                Toast.makeText(this, "Halaman sudah pindah, unduhan berkas dibatalkan", Toast.LENGTH_LONG).show()
                return
            }
            w.evaluateJavascript("(function(){var v=window.__dumulBlob;return typeof v==='string'?v:''})()") { raw ->
                if (finished) return@evaluateJavascript
                val v = BrowserTools.decodeJsString(raw).orEmpty()
                when {
                    v.isEmpty() -> {
                        if (++tries < 80) {
                            h.postDelayed({ poll() }, 250)
                        } else {
                            clear()
                            Toast.makeText(this, "Berkas dari halaman tidak kunjung siap (halaman sudah pindah?)", Toast.LENGTH_LONG).show()
                        }
                    }
                    v.startsWith("BIG:") -> {
                        clear()
                        Toast.makeText(
                            this,
                            "Berkas terlalu besar untuk diambil dari halaman (batas ${InlineFile.BLOB_MAX_BYTES / (1024 * 1024)} MB)",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                    v.startsWith("ERR:") -> {
                        clear()
                        Toast.makeText(this, "Gagal mengambil berkas dari halaman: ${v.removePrefix("ERR:").take(80)}", Toast.LENGTH_LONG).show()
                    }
                    else -> {
                        // v0.36.132: nama dari atribut download tautannya (dicatat HOOK_JS) mengalahkan nama tebakan "unduhan.xxx"
                        w.evaluateJavascript("(function(){var n=window.__dumulBlobName;return typeof n==='string'?n:''})()") { rawName ->
                            clear()
                            val mimeOfData = InlineFile.parseDataUrl(v)?.mime
                            val better = InlineFile.nameFromAttr(BrowserTools.decodeJsString(rawName), mimeOfData)
                            saveDataUrl(v, if (name.startsWith("unduhan") && better != null) better else name)
                        }
                    }
                }
            }
        }
        h.postDelayed({ poll() }, 150)
    }

    /** Mulai unduhan blob berikutnya di antrean (kalau ada); yang halaman asalnya sudah ditinggalkan dibatalkan oleh [saveBlob]. */
    private fun nextBlob() {
        blobQueue.removeFirstOrNull()?.let { saveBlob(it.web, it.url, it.name) }
    }

    /** Uraikan alamat `data:` lalu tulis isinya ke folder simpan lewat [saveBytes]. */
    private fun saveDataUrl(url: String, name: String) {
        val d = InlineFile.parseDataUrl(url)
        if (d == null) {
            Toast.makeText(this, "Alamat data tidak terbaca", Toast.LENGTH_SHORT).show()
            return
        }
        if (InlineFile.dataTooBig(d)) {
            Toast.makeText(this, "Berkas data terlalu besar (batas ${InlineFile.BLOB_MAX_BYTES / (1024 * 1024)} MB)", Toast.LENGTH_LONG).show()
            return
        }
        bg.launch {
            val bytes = try {
                if (d.base64) android.util.Base64.decode(d.payload, android.util.Base64.DEFAULT) else InlineFile.percentBytes(d.payload)
            } catch (_: Exception) {
                null
            }
            if (bytes == null) {
                runOnUiThread { Toast.makeText(applicationContext, "Isi berkas tidak terbaca", Toast.LENGTH_SHORT).show() }
            } else {
                saveBytes(name, bytes)
            }
        }
    }

    /** Tulis [bytes] ke folder simpan (ditanya sekali kalau belum ada). Nama yang sudah ada diberi " (2)", " (3)". Dipanggil dari utas mana saja. */
    private fun saveBytes(name: String, bytes: ByteArray) {
        runOnUiThread {
            val folder = savedFolder()
            if (folder == null) {
                choosePickFolder { saveBytes(name, bytes) }
                return@runOnUiThread
            }
            val app = applicationContext
            bg.launch {
                val saved = try {
                    val root = DocumentFile.fromTreeUri(app, folder) ?: throw IOException("folder tidak bisa dibuka")
                    val base = name.substringBeforeLast('.', name)
                    val ext = if (name.contains('.')) "." + name.substringAfterLast('.') else ""
                    var n = name
                    var i = 2
                    while (root.findFile(n) != null) n = "$base (${i++})$ext"
                    val doc = root.createFile("application/octet-stream", n) ?: throw IOException("berkas tidak bisa dibuat")
                    val out = app.contentResolver.openOutputStream(doc.uri) ?: throw IOException("berkas tidak bisa ditulis")
                    out.use { it.write(bytes) }
                    doc.name ?: n
                } catch (_: Exception) {
                    null
                }
                val where = folderName(folder)
                runOnUiThread {
                    Toast.makeText(
                        app,
                        if (saved != null) "Tersimpan: $saved ($where)" else "Gagal menyimpan ke folder simpan",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun startDownloadLink(url: String) {
        val key = MediaSniffer.keyOf(url)
        val kind = if (MediaSniffer.classify(url) == SniffKind.HLS) SniffKind.HLS else SniffKind.VIDEO
        val h = hits[key] ?: Hit(url, kind, pageUrl, key, ++hitSeq)
        enqueueHits(listOf(h))
    }

    /** v0.36.101: dialog tanya sebelum file non-media dari halaman diunduh. Satu dialog sekali waktu: halaman yang memicu banyak unduhan tidak menumpuk dialog. */
    private fun confirmDownload(
        url: String,
        disposition: String?,
        mime: String?,
        length: Long,
        site: String,
        incog: Boolean,
        nameOverride: String? = null, // v0.36.131: unduhan blob:/data: (alamatnya tidak bernama)
        start: (() -> Unit)? = null,
    ) {
        if (isFinishing || isDestroyed || downloadDialog?.isShowing == true) return
        val dp = resources.displayMetrics.density
        val name = nameOverride ?: MediaSniffer.dispositionName(disposition) ?: MediaSniffer.displayName(url)
        val pageHost = hostOf(pageUrl)
        val fileHost = hostOf(url).ifEmpty { if (nameOverride != null) pageHost else "" }
        val type = mime?.substringBefore(';')?.trim().orEmpty().takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            ?: name.substringAfterLast('.', "").takeIf { it.isNotEmpty() && it.length <= 8 }?.uppercase()
        val msg = buildString {
            append(name)
            append("\n\nDari: ").append(fileHost.ifEmpty { "(tidak diketahui)" })
            if (pageHost.isNotEmpty() && !Site.same(pageHost, fileHost)) append("\nHalaman: ").append(pageHost)
            if (type != null) append("\nJenis: ").append(type)
            if (length > 0) append("\nUkuran: ").append(formatSize(length))
        }
        // tab penyamaran: tidak ada "Jangan tanya lagi", karena daftarnya disimpan permanen dan akan membocorkan situs yang dibuka
        val remember = if (!incog && site.isNotEmpty()) {
            android.widget.CheckBox(this).apply { text = "Jangan tanya lagi untuk $site" }
        } else {
            null
        }
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle("Unduh file ini?")
            .setMessage(msg)
            .setPositiveButton("Unduh") { _, _ ->
                if (remember?.isChecked == true) Prefs.trustDownloads(this, site)
                if (start != null) start() else startDownloadLink(url)
            }
            .setNegativeButton("Batal", null)
        if (remember != null) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((20 * dp).toInt(), 0, (20 * dp).toInt(), 0)
                addView(remember)
            }
            builder.setView(box)
        }
        val dialog = builder.create()
        dialog.setOnDismissListener { if (downloadDialog === dialog) downloadDialog = null }
        downloadDialog = dialog
        dialog.show()
    }

    /**
     * Masukkan temuan ke antrean unduhan app (folder simpan, satu per satu di latar). Browser tetap terbuka: progres dan
     * Jeda/Batal lewat notifikasi dan tab Antrean. Cek link (satu permintaan Range) dilakukan di latar untuk nama dan ukuran asli.
     */
    private fun enqueueHits(list: List<Hit>) {
        val folder = savedFolder()
        if (folder == null) {
            choosePickFolder { enqueueHits(list) }
            return
        }
        val todo = list.filter { !it.queued }
        if (todo.isEmpty()) {
            Toast.makeText(this, "Sudah di antrean", Toast.LENGTH_SHORT).show()
            return
        }
        val app = applicationContext
        val incog = curTab().incognito // tab penyamaran: header (cookie) hanya di memori, dan unduhan tidak dicatat di Sesi
        // header diambil sekarang (utas utama): cookie paling baru, dan tersimpan untuk Cek, unduh, dan Lanjutkan
        // v0.36.25: temuan Facebook: alamat yang diantrekan memuat alamat suaranya ([DashMark]); dipasangkan sekarang (utas utama)
        val fbLinks = HashMap<String, String>()
        for (h in todo) {
            SniffHeaders.put(app, h.url, headersFor(h.url, h.referer), memoryOnly = incog)
            h.queued = true
            dismissed.add(h.key)
            if (h.kind == SniffKind.FBDASH) {
                val audio = fbAudioFor(h)
                if (audio == null) {
                    Toast.makeText(app, "Trek suara belum terlihat: hanya videonya yang diunduh (tanpa suara). Putar videonya lebih lama lalu coba lagi kalau perlu suara.", Toast.LENGTH_LONG).show()
                }
                fbLinks[h.key] = DashMark.make(h.url, audio, h.title)
            }
        }
        refresh()
        val keep = Prefs.keepFolders(app)
        val wifi = Prefs.wifiOnly(app)
        bg.launch {
            val extractor = DirectExtractor { SniffHeaders.get(app, it) }
            for (h in todo) {
                try {
                    var link = fbLinks[h.key] ?: h.url
                    if (h.kind == SniffKind.HLS) {
                        // v0.36.7: playlist HLS: pilih kualitas dulu; alamat yang diantrekan adalah alamat kualitas itu (berpenanda)
                        val picked = chooseHls(app, h, extractor, incog)
                        if (picked == null) {
                            withContext(Dispatchers.Main) {
                                h.queued = false // user membatalkan: boleh dicoba lagi
                                refreshIfAlive()
                            }
                            continue
                        }
                        link = picked
                    }
                    val info = extractor.fetch(link)
                    withContext(Dispatchers.Main) { queueOne(app, folder, link, info, keep, wifi, incog) }
                } catch (e: Exception) {
                    withContext(Dispatchers.Main) {
                        h.queued = false // boleh dicoba lagi
                        refreshIfAlive()
                        Toast.makeText(app, "${hitName(h)}: ${e.message ?: "gagal dicek"}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /**
     * v0.36.7: alamat HLS yang akan di-Cek untuk [h]. Playlist master: user memilih kualitas lewat [askQuality] (kalau hanya satu
     * yang bisa diunduh, langsung dipakai). Playlist media: apa adanya. Null = user membatalkan. Galat dilempar ke pemanggil.
     */
    private suspend fun chooseHls(app: android.content.Context, h: Hit, extractor: DirectExtractor, incog: Boolean): String? {
        val choices = extractor.hlsChoices(h.url) ?: return HlsMark.mark(h.url)
        val picked = if (choices.size == 1) choices[0] else askQuality(h, choices) ?: return null
        // playlist kualitas dan segmennya butuh Referer dan cookie yang sama dengan playlist master
        SniffHeaders.put(app, picked.variant.url, SniffHeaders.get(app, h.url), memoryOnly = incog)
        return HlsMark.mark(picked.variant.url)
    }

    /**
     * v0.36.7: dialog pilih kualitas (terbaik di atas, sudah terpilih). Null = Batal atau dialog tertutup. Kalau browser sedang
     * ditutup atau diminimalkan (tidak ada layar untuk dialog), dipakai kualitas terbaik saja daripada unduhannya hilang.
     */
    private suspend fun askQuality(h: Hit, choices: List<HlsChoice>): HlsChoice? = withContext(Dispatchers.Main) {
        if (isFinishing || isDestroyed) return@withContext choices.first()
        suspendCancellableCoroutine<HlsChoice?> { cont ->
            var chosen = 0
            val labels = choices.map { it.label() }.toTypedArray()
            val dialog = MaterialAlertDialogBuilder(this@BrowserActivity)
                .setTitle("Pilih kualitas · ${MediaSniffer.displayName(h.url)}")
                .setSingleChoiceItems(labels, 0) { _, i -> chosen = i }
                .setPositiveButton("Unduh") { _, _ -> if (cont.isActive) cont.resume(choices[chosen]) }
                .setNegativeButton("Batal", null)
                .setOnDismissListener { if (cont.isActive) cont.resume(null) } // Batal, ketuk di luar, atau activity ditutup
                .create()
            qualityDialog = dialog
            cont.invokeOnCancellation { runCatching { dialog.dismiss() } }
            dialog.show()
        }
    }

    private fun refreshIfAlive() {
        if (!isFinishing && !isDestroyed) refresh()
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
                Toast.makeText(app, R.string.queue_duplicate, Toast.LENGTH_SHORT).show()
                return
            }
            is DownloadLauncher.Outcome.Queued ->
                Toast.makeText(app, app.getString(R.string.queue_added, out.waiting) + ": ${res.label}", Toast.LENGTH_SHORT).show()
            is DownloadLauncher.Outcome.Started ->
                Toast.makeText(app, "Mulai mengunduh: ${res.label}", Toast.LENGTH_SHORT).show()
        }
        if (res.serviceDenied) {
            Toast.makeText(app, "Buka DumulBungkus untuk memulai unduhan di antrean", Toast.LENGTH_LONG).show()
        }
    }

    private fun hostOf(url: String): String =
        try {
            java.net.URI(url).host.orEmpty()
        } catch (_: Exception) {
            ""
        }

    companion object {
        const val EXTRA_URL = "url"
        private const val MAX_HITS = 100
        private const val MAX_POSTED = 600 // v0.36.116: batas postedHits per halaman

        /** v0.36.102: pengukuran Range paling banyak per halaman (sisanya tampil tanpa ukuran). */
        private const val MAX_PROBES = 30

        /** v0.36.102: unduhan dari halaman yang boleh jalan tanpa dialog per halaman (media dan situs tepercaya). */
        private const val MAX_AUTO_STARTS = 10
        private const val MAX_FB_TRACKS = 60

        /** Temuan yang ukurannya diketahui dan lebih kecil dari ini disembunyikan (piksel pelacak, klip iklan, efek suara). */
        private const val MIN_SIZE = 256L * 1024 // v0.36.57: dari 64 KB; klip iklan 100-200 KB lolos ambang lama

        /**
         * v0.36.57: alamat `<video>` berciri iklan: berulang (loop) dan tanpa suara, tanpa kontrol, dan (di iframe satu-situs, atau di
         * halaman utama kalau juga autoplay). Menelusuri iframe yang bisa dibaca (about:blank dan satu situs); yang lintas situs tidak.
         * Hasil: JSON `["alamat", ...]`.
         */
        private const val AD_JS =
            "(function(){var o=[];function W(d,n){try{var v=d.querySelectorAll('video');for(var i=0;i<v.length;i++){var e=v[i];" +
                "if(!(e.loop&&(e.muted||e.defaultMuted)&&!e.controls&&(n>0||e.autoplay)))continue;" +
                "var u=e.currentSrc||e.src||'';if(!/^https?:/i.test(u)){var s=e.querySelector('source');u=s?s.src:'';}" +
                "if(/^https?:/i.test(u))o.push(u);}" +
                "var f=d.querySelectorAll('iframe');for(var j=0;j<f.length&&n<4;j++){try{var c=f[j].contentDocument;if(c)W(c,n+1);}catch(x){}}" +
                "}catch(x){}}W(document,0);return JSON.stringify(o);})()"

        /** Hasil: JSON `[["alamat","v"|"a"], ...]` untuk elemen media di halaman utama (iframe lintas situs tidak terbaca). */
        private const val SCAN_JS =
            "(function(){var r=[];function add(u,t){if(u&&/^https?:/i.test(u))r.push([u,t]);}" +
                "document.querySelectorAll('video,audio').forEach(function(m){var t=m.tagName.toLowerCase()==='audio'?'a':'v';" +
                "add(m.currentSrc,t);add(m.src,t);" +
                "m.querySelectorAll('source').forEach(function(s){add(s.src,t);});});" +
                "return JSON.stringify(r);})()"
    }
}
