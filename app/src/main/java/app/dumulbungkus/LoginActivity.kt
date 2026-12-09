package app.dumulbungkus

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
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
        val e = prefs(ctx).edit().putString(KEY, cookie)
        if (snap.isEmpty()) e.remove(KEY_SNAP) else e.putString(KEY_SNAP, snap)
        e.apply()
        val cm = CookieManager.getInstance()
        cm.removeAllCookies {
            cm.flush()
            WebStorage.getInstance().deleteAllData()
            restoreToWebView(ctx)
        }
    }

    /** Keluar dari TeraBox: buang cookie dan penyimpanan WebView serta cookie yang tersimpan di app. */
    fun signOut(ctx: Context) {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        WebStorage.getInstance().deleteAllData()
        save(ctx, "")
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
        for (u in urls) {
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
    }

    private fun restoreInto(cm: CookieManager, url: String, raw: String, rootDomain: String? = null) {
        val host = android.net.Uri.parse(url).host ?: return
        val root = rootDomain ?: host.split('.').takeLast(2).joinToString(".")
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
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var web: WebView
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

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // pakai tampilan desktop supaya tombol Log in terlihat (versi mobile menyembunyikannya)
            settings.userAgentString = DESKTOP_UA
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.setSupportZoom(true)
            settings.builtInZoomControls = true
            settings.displayZoomControls = false
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    // link share kadang membalas kode error (JSON) tanpa form login sama sekali
                    view?.evaluateJavascript(
                        "(function(){var t=(document.body&&document.body.innerText||'').trim();" +
                            "return t.charAt(0)==='{'&&t.indexOf('errno')>0;})()",
                    ) { r ->
                        if (r == "true" && !hintedJson) {
                            hintedJson = true
                            Toast.makeText(
                                this@LoginActivity,
                                "Halaman ini hanya membalas kode error. Tekan \"Halaman login\" untuk login dulu.",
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

        // v0.35.67: kontrol dipadatkan. WebView dapat ruang paling besar; saat keyboard terbuka hanya tombol simpan yang
        // tersisa (baris tombol lain disembunyikan). Hapus sesi minta konfirmasi karena sekarang berdampingan dengan tombol lain.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()

        fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            setAllCaps(false)
            textSize = 12f
            minHeight = 0
            minimumHeight = px(40)
            setPadding(px(4), 0, px(4), 0)
            setOnClickListener { onClick() }
        }

        val saveButton = Button(this).apply {
            text = "Saya sudah login, simpan"
            minimumHeight = px(48)
            setOnClickListener { saveCookies() }
        }

        val loginPage = smallButton("Halaman login") { web.loadUrl(LOGIN_URL) }
        val sharePage = smallButton("Link share") { web.loadUrl(startUrl) }.apply { isEnabled = startUrl != LOGIN_URL }
        val resetButton = smallButton("Hapus sesi") {
            AlertDialog.Builder(this@LoginActivity)
                .setTitle("Hapus sesi lama?")
                .setMessage("Login TeraBox yang tersimpan dihapus, lalu login dimulai dari awal.")
                .setPositiveButton("Hapus") { _, _ -> clearSession() }
                .setNegativeButton("Batal", null)
                .show()
        }

        val wrap = LinearLayout.LayoutParams.WRAP_CONTENT
        val navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (b in listOf(loginPage, sharePage, resetButton)) addView(b, LinearLayout.LayoutParams(0, wrap, 1f))
        }

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(px(8), px(2), px(8), px(4))
            addView(navRow)
            addView(saveButton)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(
                web,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f,
                ),
            )
            addView(controls)
        }
        // keyboard terbuka = tinggi layar turun jauh dari yang pernah terlihat: sembunyikan baris tombol kedua
        var maxH = 0
        root.viewTreeObserver.addOnGlobalLayoutListener {
            val h = root.height
            if (h > maxH) maxH = h
            val keyboard = maxH > 0 && h < maxH * 0.8f
            val want = if (keyboard) View.GONE else View.VISIBLE
            if (navRow.visibility != want) navRow.visibility = want
        }
        setContentView(root)

        web.loadUrl(startUrl)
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
        Toast.makeText(this, "Sesi lama dihapus. Silakan login lagi.", Toast.LENGTH_LONG).show()
        web.loadUrl(LOGIN_URL) // login dulu di halaman utama; link share dibuka lewat tombol "Link share"
    }

    private fun saveCookies() {
        val cm = CookieManager.getInstance()
        cm.flush()

        val urls = listOfNotNull(
            "https://www.terabox.com",
            "https://terabox.com",
            "https://www.1024terabox.com",
            "https://1024terabox.com",
            "https://www.1024tera.com",
            "https://dm.1024tera.com",
            web.url,
        )

        val merged = linkedMapOf<String, String>()
        for (u in urls) {
            val raw = cm.getCookie(u) ?: continue
            for (pair in raw.split(";")) {
                val p = pair.trim()
                val i = p.indexOf('=')
                if (i > 0) merged[p.substring(0, i)] = p.substring(i + 1)
            }
        }

        if (merged.isEmpty()) {
            Toast.makeText(this, "Belum ada cookie. Login dulu.", Toast.LENGTH_LONG).show()
            return
        }
        if (!merged.containsKey("ndus") && !failedOnce) {
            failedOnce = true
            Toast.makeText(
                this,
                "Tanda login (ndus) belum terdeteksi. Pastikan sudah login, atau tekan simpan lagi untuk tetap menyimpan.",
                Toast.LENGTH_LONG,
            ).show()
            return
        }

        CookieStore.save(this, merged.entries.joinToString("; ") { "${it.key}=${it.value}" })
        CookieStore.saveSnapshot(this, urls)
        Toast.makeText(this, "Login tersimpan", Toast.LENGTH_SHORT).show()
        setResult(RESULT_OK) // v0.35.66: pemanggil "Login ulang" mengulang Cek/Lanjutkan sesudah ini
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
