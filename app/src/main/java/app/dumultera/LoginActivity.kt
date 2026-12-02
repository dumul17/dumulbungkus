package app.dumultera

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/** Penyimpanan cookie login, hanya di HP ini (SharedPreferences privat milik app). */
object CookieStore {
    private const val PREF = "dumultera"
    private const val KEY = "cookie"

    fun save(ctx: Context, cookie: String) {
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, cookie).apply()
    }

    fun load(ctx: Context): String =
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "") ?: ""
}

/**
 * Layar login: buka situs TeraBox di WebView, user login sendiri,
 * lalu tekan "simpan" untuk mengambil cookie-nya.
 * Catatan: login Google biasanya diblokir di WebView, pakai login email/password.
 */
class LoginActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private var failedOnce = false
    private var startUrl: String = "https://www.terabox.com/main"

    private companion object {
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
            webViewClient = WebViewClient()
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        val saveButton = Button(this).apply {
            text = "Saya sudah login, simpan"
            setOnClickListener { saveCookies() }
        }

        val resetButton = Button(this).apply {
            text = "Hapus sesi lama (login dari awal)"
            setOnClickListener { clearSession() }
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
            addView(saveButton)
            addView(resetButton)
        }
        setContentView(root)

        // buka link TeraBox yang dikirim dari layar utama (halaman share punya tombol Log in),
        // kalau kosong buka halaman utama yang akan meminta login
        startUrl = intent.getStringExtra("url")?.takeIf { it.startsWith("http") }
            ?: "https://www.terabox.com/main"
        web.loadUrl(startUrl)
    }

    /**
     * Buang sisa sesi lama (cookie, cache, penyimpanan WebView, dan cookie yang sudah tersimpan),
     * lalu mulai login dari awal. Berguna kalau jaringan berubah (Wi-Fi/data, VPN) sejak login terakhir.
     */
    private fun clearSession() {
        val cm = CookieManager.getInstance()
        cm.removeAllCookies(null)
        cm.flush()
        WebStorage.getInstance().deleteAllData()
        web.clearCache(true)
        web.clearHistory()
        CookieStore.save(this, "")
        failedOnce = false
        Toast.makeText(this, "Sesi lama dihapus. Silakan login lagi.", Toast.LENGTH_LONG).show()
        web.loadUrl(startUrl)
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
        Toast.makeText(this, "Login tersimpan", Toast.LENGTH_SHORT).show()
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else super.onBackPressed()
    }
}
