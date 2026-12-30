package app.dumulbungkus.extract

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.TextView
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.storage.TemaStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject

/** Penyimpanan cookie login, hanya di HP ini (SharedPreferences privat milik app). */
object CookieStore {
    private const val PREF = "dumulbungkus"
    private const val KEY = "cookie"
    private const val KEY_SNAP = "cookie_snap" // cookie per alamat, persis seperti yang dilihat WebView

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    fun save(ctx: Context, cookie: String) {
        val e = prefs(ctx).edit().putString(KEY, cookie)
        if (cookie.isEmpty()) e.remove(KEY_SNAP) // sesi dihapus: salinan per alamat ikut dibuang
        e.apply()
    }

    fun load(ctx: Context): String = prefs(ctx).getString(KEY, "") ?: ""

    /** Untuk cadangan: cookie gabungan dan salinan per alamat (kosong kalau belum login). */
    fun exportRaw(ctx: Context): Pair<String, String> =
        load(ctx) to (prefs(ctx).getString(KEY_SNAP, null) ?: "")

    /**
     * Untuk cadangan: pasang login dari berkas, menimpa login TeraBox yang tersimpan. Cookie WebView lama dibuang dulu
     * (kalau tidak, cookie akun lama menang atas yang dipulihkan), lalu yang baru dipasang ke WebView.
     */
    fun importRaw(ctx: Context, cookie: String, snap: String) {
        // snapshot impor hanya boleh memuat alamat keluarga TeraBox: kunci domain lain dibuang, bukan ditanam
        val cleanSnap = try {
            val o = JSONObject(snap)
            val keep = JSONObject()
            for (url in o.keys()) if (TeraBoxCookies.isFamilyUrl(url)) keep.put(url, o.getString(url))
            if (keep.length() == 0) "" else keep.toString()
        } catch (e: Exception) {
            ""
        }
        val e = prefs(ctx).edit().putString(KEY, cookie)
        if (cleanSnap.isEmpty()) e.remove(KEY_SNAP) else e.putString(KEY_SNAP, cleanSnap)
        e.apply()
        clearTeraBoxWeb()
        restoreToWebView(ctx)
    }

    /** Keluar dari TeraBox: buang cookie dan penyimpanan WebView serta cookie yang tersimpan di app. */
    fun signOut(ctx: Context) {
        clearTeraBoxWeb()
        save(ctx, "")
    }

    /** v0.36.242: hanya cookie dan penyimpanan domain TeraBox; login situs lain di browser tidak ikut hilang. */
    private fun clearTeraBoxWeb() {
        val cm = CookieManager.getInstance()
        val storage = WebStorage.getInstance()
        for (root in TeraBoxCookies.ROOTS) {
            for (url in TeraBoxCookies.urls(root)) {
                for (c in TeraBoxCookies.expire(cm.getCookie(url).orEmpty(), root)) cm.setCookie(url, c)
                storage.deleteOrigin(url)
            }
        }
        cm.flush()
    }

    /**
     * Simpan cookie WebView per alamat. Beda dari string gabungan di atas: cookie bernama sama
     * di domain berbeda (mis. ndus) tidak saling menimpa, jadi bisa dikembalikan apa adanya.
     */
    fun saveSnapshot(ctx: Context, urls: List<String>) {
        val cm = CookieManager.getInstance()
        val o = try {
            JSONObject(prefs(ctx).getString(KEY_SNAP, null) ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }
        var changed = false
        // kunci lama di luar keluarga TeraBox ikut dibuang: snapshot tidak boleh menanam cookie domain lain
        for (url in o.keys().asSequence().toList()) {
            if (!TeraBoxCookies.isFamilyUrl(url)) {
                o.remove(url)
                changed = true
            }
        }
        for (u in urls) {
            if (!TeraBoxCookies.isFamilyUrl(u)) continue
            val raw = cm.getCookie(u)
            if (!raw.isNullOrBlank()) {
                o.put(u, raw)
                changed = true
            }
        }
        if (changed) prefs(ctx).edit().putString(KEY_SNAP, o.toString()).apply()
    }

    /**
     * Cookie sesi (tanpa masa berlaku, termasuk tanda "sudah login/verifikasi") bisa hilang dari WebView
     * saat proses app mati, mis. setelah force close. Kembalikan yang tersimpan, hanya yang belum
     * ada di WebView, supaya halaman share tidak minta login dan verifikasi dari nol.
     */
    fun restoreToWebView(ctx: Context) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        val snap = prefs(ctx).getString(KEY_SNAP, null)
        if (snap != null) {
            try {
                val o = JSONObject(snap)
                for (url in o.keys()) restoreInto(cm, url, o.getString(url))
                cm.flush()
                bridgeLogin(cm, ctx)
                return
            } catch (e: Exception) {
                // salinan rusak: pakai cara lama di bawah
            }
        }
        val stored = load(ctx)
        if (stored.isBlank()) return
        for ((url, root) in listOf(
            "https://www.terabox.com" to "terabox.com",
            "https://www.1024terabox.com" to "1024terabox.com",
            "https://dm.1024tera.com" to "1024tera.com",
        )) restoreInto(cm, url, stored, root)
        cm.flush()
        bridgeLogin(cm, ctx)
    }

    /**
     * v0.36.366 (bug ndus): login dibuat di satu domain TeraBox, tapi link share bisa di domain lain yang tidak berbagi cookie
     * (mis. 1024terabox.com). Domain yang belum punya ndus diberi ndus yang tersimpan; yang sudah punya tidak ditimpa.
     */
    private fun bridgeLogin(cm: CookieManager, ctx: Context) {
        val snap = prefs(ctx).getString(KEY_SNAP, null)
        val fromSnap = try {
            snap?.let { s -> JSONObject(s).let { o -> o.keys().asSequence().filter { TeraBoxCookies.isFamilyUrl(it) }.mapNotNull { TeraBoxCookies.ndusOf(o.optString(it)) }.firstOrNull() } }
        } catch (e: Exception) {
            null
        }
        val ndus = fromSnap ?: TeraBoxCookies.ndusOf(load(ctx)) ?: return
        for (root in TeraBoxCookies.ROOTS) {
            val url = "https://www.$root"
            if (TeraBoxCookies.ndusOf(cm.getCookie(url)) == null) cm.setCookie(url, TeraBoxCookies.bridgeCookie(ndus, root))
        }
        cm.flush()
    }

    private fun restoreInto(cm: CookieManager, url: String, raw: String, rootDomain: String? = null) {
        // hanya alamat keluarga TeraBox yang dipulihkan; root dari whitelist, bukan dua label terakhir host
        if (!TeraBoxCookies.isFamilyUrl(url)) return
        val host = android.net.Uri.parse(url).host ?: return
        val root = TeraBoxCookies.rootOf(host) ?: return
        if (rootDomain != null && rootDomain != root) return
        val have = cm.getCookie(url).orEmpty().split(";").map { it.trim().substringBefore('=') }.toSet()
        for (pair in raw.split(";")) {
            val p = pair.trim()
            val name = p.substringBefore('=')
            if (p.indexOf('=') <= 0 || name in have) continue
            cm.setCookie(url, "$p; Domain=.$root; Path=/; Secure")
        }
    }
}

/**
 * Layar login: buka situs TeraBox di WebView, user login sendiri,
 * lalu tekan "simpan" untuk mengambil cookie-nya.
 * Catatan: login Google biasanya diblokir di WebView, pakai login email/password.
 *
 * v0.36.27: tampilan diseragamkan dengan browser. Baris tombol di bawah diganti spanduk melayang [WebBanner]
 * (teks + "Simpan" + menu titik tiga berisi Halaman login, Link share, Hapus sesi) dan ada garis kemajuan muat di atas.
 */
class LoginActivity : AppCompatActivity() {

    // v0.36.478: uiMode mengikuti palet aktif, sama seperti browser; lihat TemaStore.konteksIkutPalet.
    override fun attachBaseContext(newBase: android.content.Context) {
        super.attachBaseContext(TemaStore.konteksIkutPalet(newBase))
    }

    private lateinit var web: WebView
    private lateinit var loadBar: ProgressBar
    private var failedOnce = false
    private var startUrl: String = LOGIN_URL
    private var hintedJson = false

    private companion object {
        const val LOGIN_URL = "https://www.terabox.com/main"
        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/138.0.0.0 Safari/537.36"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TemaStore.muat(this) // v0.36.476: layar pertama proses; toast kaca membaca palet aktif
        if (TemaStore.stokOg447) theme.applyStyle(R.style.ThemeOverlay_DumulBungkus_Og447, true)

        loadBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
        }
        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.saveFormData = false // v0.36.397: kredensial hanya boleh disimpan vault, bukan WebView
            // pakai tampilan desktop supaya tombol Log in terlihat (versi mobile menyembunyikannya)
            settings.userAgentString = DESKTOP_UA
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadBar.progress = newProgress
                    loadBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                }
            }
            webViewClient = object : WebViewClient() {
                // v0.36.103: tanpa ini sistem mematikan proses app saat proses render WebView mati (memori sempit)
                override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                    LoginToast.makeText(this@LoginActivity, getString(R.string.err_login_web_gone), Toast.LENGTH_LONG).show()
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    // link share kadang membalas kode error (JSON) tanpa form login sama sekali
                    view?.evaluateJavascript(
                        "(function(){var t=(document.body&&document.body.innerText||'').trim();" +
                            "return t.charAt(0)==='{'&&t.indexOf('errno')>0;})()",
                    ) { r ->
                        if (r == "true" && !hintedJson) {
                            hintedJson = true
                            LoginToast.makeText(
                                this@LoginActivity,
                                "Halaman ini hanya membalas kode error. Buka menu titik tiga, pilih \"Halaman login\" untuk login dulu.",
                                Toast.LENGTH_LONG,
                            ).show()
                        }
                    }
                }
            }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }
        CookieStore.restoreToWebView(this)

        // link TeraBox dari layar utama (halaman share punya tombol Log in); kosong = halaman utama
        startUrl = intent.getStringExtra("url")?.takeIf { it.startsWith("http") } ?: LOGIN_URL

        // v0.36.27: kontrol dipindah ke spanduk melayang yang sama dengan browser. WebView dapat seluruh layar; Hapus sesi tetap
        // minta konfirmasi (sekarang ada di menu titik tiga, dekat tombol lain).
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val dp = resources.displayMetrics.density

        val banner = WebBanner(this, "Simpan") { saveCookies() }
        banner.setText(getString(R.string.err_login_terabox_banner))
        banner.addIcon(R.drawable.ic_more_vert, "Menu") { showMenu(it) }

        val content = FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            addView(banner.view, banner.params())
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(loadBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))
            addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        setContentView(root)

        web.loadUrl(startUrl)
    }

    /** Menu titik tiga di spanduk: pindah halaman atau hapus sesi (yang terakhir minta konfirmasi dulu). */
    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, "Halaman login")
        menu.menu.add(0, 2, 1, "Link share").isEnabled = startUrl != LOGIN_URL
        menu.menu.add(0, 3, 2, "Hapus sesi")
        menu.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> web.loadUrl(LOGIN_URL)
                2 -> web.loadUrl(startUrl)
                3 -> MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.err_login_clear_title)
                    .setMessage(R.string.err_login_clear_msg)
                    .setPositiveButton("Hapus") { _, _ -> clearSession() }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            true
        }
        menu.show()
    }

    /**
     * Buang sisa sesi lama (cookie, cache, penyimpanan WebView, dan cookie yang sudah tersimpan),
     * lalu mulai login dari awal. Berguna kalau jaringan berubah (Wi-Fi/data, VPN) sejak login terakhir.
     */
    private fun clearSession() {
        CookieStore.signOut(this)
        web.clearCache(true)
        web.clearHistory()
        failedOnce = false
        LoginToast.makeText(this, getString(R.string.err_login_cleared), Toast.LENGTH_LONG).show()
        web.loadUrl(LOGIN_URL) // login dulu di halaman utama; link share dibuka lewat tombol "Link share"
    }

    private fun saveCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()

        val urls = TeraBoxCookies.OFFICIAL_PRIORITY.reversed() + listOfNotNull(web.url)

        // resmi di depan menang; halaman terakhir hanya mengisi nama yang belum ada dan hanya bila keluarga TeraBox
        val mergedText = TeraBoxCookies.merge((TeraBoxCookies.OFFICIAL_PRIORITY + listOfNotNull(web.url)).map { if (TeraBoxCookies.isFamilyUrl(it)) cm.getCookie(it) else null })
        val merged = mergedText.split(";").mapNotNull {
            val p = it.trim()
            val i = p.indexOf('=')
            if (i > 0) p.substring(0, i) to p.substring(i + 1) else null
        }.toMap()

        if (merged.isEmpty()) {
            LoginToast.makeText(this, getString(R.string.err_login_no_cookie), Toast.LENGTH_LONG).show()
            return
        }
        if (!merged.containsKey("ndus") && !failedOnce) {
            failedOnce = true
            LoginToast.makeText(
                this,
                "Tanda login (ndus) belum terdeteksi. Pastikan sudah login, atau tekan simpan lagi untuk tetap menyimpan.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        CookieStore.save(this, mergedText)
        CookieStore.saveSnapshot(this, urls)
        LoginToast.makeText(this, getString(R.string.err_login_saved), Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK) // v0.35.66: pemanggil "Login ulang" mengulang Cek/Lanjutkan sesudah ini
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        // v0.36.103: dulu WebView tidak pernah dibuang: halaman login dan prosesnya menggantung sampai app mati
        if (::web.isInitialized) {
            runCatching { web.stopLoading() }
            runCatching { (web.parent as? android.view.ViewGroup)?.removeView(web) }
            runCatching { web.destroy() }
        }
        super.onDestroy()
    }
}

/**
 * v0.36.473: toast kaca untuk layar login (kembaran `ui.GlassToast` dan `browser.shell.BrowserToast`, sengaja disalin kecil di sini:
 * aturan arah package melarang extract memanggil ui atau browser). Tampilan kustom hanya saat app di depan; di latar belakang
 * Android 11+ membuang toast View kustom, jadi jatuh ke toast teks biasa.
 */
private object LoginToast {
    @Suppress("DEPRECATION")
    fun makeText(ctx: Context, text: CharSequence, duration: Int): Toast {
        val app = ctx.applicationContext
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        if (info.importance != ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return Toast.makeText(app, text, duration)
        val dm = app.resources.displayMetrics
        fun dp(v: Int) = (v * dm.density).toInt()
        val pal = ActivePalette.current
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            pal.toastGradient,
        ).apply {
            cornerRadius = dp(22).toFloat()
            setStroke(dp(1), pal.rimBottomInt)
        }
        val tv = TextView(app).apply {
            this.text = text
            setTextColor(pal.onSurface.toInt())
            textSize = 14f
            maxLines = 5
            maxWidth = (dm.widthPixels * 0.88f).toInt()
            setPadding(dp(18), dp(12), dp(18), dp(12))
            background = bg
        }
        return Toast(app).apply {
            this.duration = duration
            view = tv
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL, 0, dp(112))
        }
    }
}
