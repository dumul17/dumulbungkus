package app.dumulbungkus

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.res.ColorStateList
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.ui.ComposeHostActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONArray
import org.json.JSONTokener

/**
 * v0.36.0: browser mini dengan pelacak sumber daya. Hanya satu halaman (tanpa tab, bookmark, atau riwayat sendiri), tugasnya satu:
 * mengintip request halaman, mencatat yang berupa video/audio ([MediaSniffer]), lalu menyerahkan pilihan user ke alur unduh biasa.
 *
 * Penyerahan memakai jalur Bagikan yang sudah ada (ACTION_SEND ke [ComposeHostActivity]): link terisi dan langsung dicek, lalu
 * user memilih lokasi simpan seperti biasa. Header halaman (User-Agent, Referer, Cookie) dititipkan lewat [SniffHeaders] dan
 * dipakai [DirectExtractor]. Stream HLS/DASH terdeteksi tapi belum bisa diunduh: ketukannya menyalin alamatnya.
 *
 * Cookie WebView dipakai bersama dengan layar login TeraBox (satu penyimpanan per app), jadi login situs tetap ada antar sesi.
 */
class BrowserActivity : AppCompatActivity() {

    private class Hit(val url: String, val kind: SniffKind, val referer: String)

    private lateinit var web: WebView
    private lateinit var urlBox: EditText
    private lateinit var loadBar: ProgressBar
    private lateinit var found: MaterialButton

    // diubah dari thread WebView (shouldInterceptRequest) hanya lewat runOnUiThread; dibaca di thread utama
    private val hits = LinkedHashMap<String, Hit>()

    @Volatile
    private var pageUrl = ""

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ink = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val tint = ColorStateList.valueOf(ink)
        val dp = resources.displayMetrics.density

        fun iconButton(res: Int, desc: String, onClick: () -> Unit) = ImageButton(this).apply {
            setImageResource(res)
            imageTintList = tint
            contentDescription = desc
            background = null
            setPadding((12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt(), (12 * dp).toInt())
            setOnClickListener { onClick() }
        }

        urlBox = EditText(this).apply {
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
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_arrow_back, "Kembali") {
                if (web.canGoBack()) web.goBack() else finish()
            })
            addView(urlBox, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(iconButton(R.drawable.ic_close, "Tutup browser") { finish() })
        }

        loadBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = android.view.View.GONE
        }

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.javaScriptCanOpenWindowsAutomatically = false // tanpa popup
            // "; wv" membuat sebagian situs menganggap ini WebView dan menyajikan halaman lain / menolak
            settings.userAgentString = WebSettings.getDefaultUserAgent(this@BrowserActivity).replace("; wv", "")
            webViewClient = Client()
            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    loadBar.progress = newProgress
                    loadBar.visibility = if (newProgress in 1..99) android.view.View.VISIBLE else android.view.View.GONE
                }
            }
            // tautan yang memang unduhan (Content-Disposition: attachment, dll.) diperlakukan seperti temuan
            setDownloadListener { url, _, _, _, _ -> handoff(url, pageUrl) }
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true)
        }

        found = MaterialButton(this).apply {
            setOnClickListener { openList() }
        }
        updateButton()

        val content = FrameLayout(this).apply {
            addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(
                found,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    gravity = Gravity.BOTTOM or Gravity.END
                    setMargins(0, 0, (16 * dp).toInt(), (16 * dp).toInt())
                },
            )
        }
        setContentView(
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                fitsSystemWindows = true
                addView(bar)
                addView(loadBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (3 * dp).toInt()))
                addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            },
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    if (web.canGoBack()) {
                        web.goBack()
                    } else {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            },
        )

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState)
        } else {
            val start = intent.getStringExtra(EXTRA_URL)?.takeIf { it.startsWith("http") }
                ?: SniffHeaders.lastPage(this).takeIf { it.startsWith("http") }
                ?: HOME
            go(start)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    override fun onPause() {
        // video tidak boleh terus berbunyi saat layar ditinggalkan; cookie disimpan ke disk
        web.onPause()
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        web.onResume()
    }

    override fun onDestroy() {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
        super.onDestroy()
    }

    /** Teks kolom alamat -> alamat: sudah berskema dipakai apa adanya, mirip domain ditambah https://, selain itu dicari. */
    private fun go(input: String) {
        val t = input.trim()
        if (t.isEmpty()) return
        val url = when {
            t.startsWith("http://", true) || t.startsWith("https://", true) -> t
            !t.contains(' ') && t.contains('.') -> "https://$t"
            else -> "https://duckduckgo.com/?q=" + java.net.URLEncoder.encode(t, "UTF-8")
        }
        web.loadUrl(url)
    }

    private inner class Client : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val r = request ?: return null
            val u = r.url.toString()
            val kind = MediaSniffer.classify(u)
            if (kind != null) {
                val ref = r.requestHeaders?.get("Referer").orEmpty().ifEmpty { pageUrl }
                runOnUiThread { addHit(u, kind, ref) }
            }
            return null // tidak mengubah request: halaman jalan seperti biasa
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            // skema selain http(s) (intent:, market:, dll.) tidak dibuka: situs tidak boleh melempar user keluar ke app lain
            val s = request?.url?.scheme?.lowercase()
            return s != "http" && s != "https"
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            pageUrl = url.orEmpty()
            // temuan halaman sebelumnya sudah basi (link bertanda tangan, bukan video halaman ini)
            hits.clear()
            updateButton()
            if (!urlBox.hasFocus()) urlBox.setText(url)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            if (!url.isNullOrEmpty() && url.startsWith("http")) SniffHeaders.setLastPage(this@BrowserActivity, url)
            scanDom(null)
        }
    }

    private fun addHit(url: String, kind: SniffKind, referer: String) {
        val key = MediaSniffer.keyOf(url)
        if (hits.containsKey(key)) return
        hits[key] = Hit(url, kind, referer)
        while (hits.size > MAX_HITS) hits.remove(hits.keys.first())
        updateButton()
    }

    private fun updateButton() {
        found.text = "Temuan (${hits.size})"
        found.alpha = if (hits.isEmpty()) 0.6f else 1f
    }

    /**
     * Elemen `<video>`/`<audio>` di halaman: ada situs yang alamatnya tidak berekstensi, atau sumbernya dipasang lewat skrip.
     * Yang `blob:` dilewati (potongan di memori, tidak punya alamat yang bisa diunduh). [then] dipanggil setelah selesai.
     */
    private fun scanDom(then: (() -> Unit)?) {
        web.evaluateJavascript(SCAN_JS) { raw ->
            try {
                val text = JSONTokener(raw ?: "null").nextValue() as? String
                if (text != null) {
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
        scanDom { showList() }
    }

    private fun showList() {
        if (isFinishing) return
        val list = hits.values.reversed() // terbaru di atas
        if (list.isEmpty()) {
            Toast.makeText(this, "Belum ada video atau audio terdeteksi. Putar dulu videonya, lalu coba lagi.", Toast.LENGTH_LONG).show()
            return
        }
        val items = list.map { "[${it.kind.label}] ${MediaSniffer.displayName(it.url)}\n${hostOf(it.url)}" }.toTypedArray()
        MaterialAlertDialogBuilder(this)
            .setTitle("Temuan (${list.size})")
            .setItems(items) { _, i -> pick(list[i]) }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun pick(h: Hit) {
        if (!h.kind.direct) {
            // HLS/DASH: alamatnya playlist, bukan file; belum bisa diunduh di sini
            getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("stream", h.url))
            Toast.makeText(this, "Ini streaming ${h.kind.label}, belum bisa diunduh di sini. Alamatnya disalin.", Toast.LENGTH_LONG).show()
            return
        }
        handoff(h.url, h.referer)
    }

    /** Titipkan header lalu serahkan alamat ke layar utama lewat jalur Bagikan (isi kolom + Cek otomatis). */
    private fun handoff(url: String, referer: String) {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = web.settings.userAgentString
        val ref = referer.ifEmpty { pageUrl }
        if (ref.isNotEmpty()) headers["Referer"] = ref
        CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotEmpty() }?.let { headers["Cookie"] = it }
        SniffHeaders.put(this, url, headers)
        if (pageUrl.startsWith("http")) SniffHeaders.setLastPage(this, pageUrl)
        startActivity(
            Intent(this, ComposeHostActivity::class.java)
                .setAction(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, url)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        )
        finish()
    }

    private fun hostOf(url: String): String =
        try {
            java.net.URI(url).host.orEmpty()
        } catch (_: Exception) {
            ""
        }

    companion object {
        const val EXTRA_URL = "url"
        private const val HOME = "https://duckduckgo.com/"
        private const val MAX_HITS = 100

        /** Hasil: JSON `[["alamat","v"|"a"], ...]` untuk elemen media di halaman utama (iframe lintas situs tidak terbaca). */
        private const val SCAN_JS =
            "(function(){var r=[];function add(u,t){if(u&&/^https?:/i.test(u))r.push([u,t]);}" +
                "document.querySelectorAll('video,audio').forEach(function(m){var t=m.tagName.toLowerCase()==='audio'?'a':'v';" +
                "add(m.currentSrc,t);add(m.src,t);" +
                "m.querySelectorAll('source').forEach(function(s){add(s.src,t);});});" +
                "return JSON.stringify(r);})()"
    }
}
