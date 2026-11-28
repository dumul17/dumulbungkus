package app.dumultera

import android.annotation.SuppressLint
import android.content.Context
import android.os.Bundle
import android.webkit.CookieManager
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

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // hilangkan penanda "wv" supaya dikenali sebagai browser biasa
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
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
        }
        setContentView(root)

        web.loadUrl("https://www.terabox.com/")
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
