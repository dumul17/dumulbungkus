package app.dumulbungkus.browser.tools

import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsControllerCompat
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.browser.shell.BrowserPanels
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.download.Entry
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL

/**
 * v0.36.29: dua alat pengembang di menu browser, seperti di Via.
 * - [NetLog]: catatan permintaan jaringan halaman yang sedang dibuka (diisi dari shouldInterceptRequest, dibuang tiap halaman baru).
 * - [showNetLog]: panel layar penuh daftar permintaan itu (Cari, ketuk = Salin alamat / Blokir host / Blokir alamat, Salin semua, Bersihkan).
 * - [showSource]: panel layar penuh sumber HTML halaman (diambil ulang lewat HTTP dengan cookie WebView; kalau gagal, DOM saat ini).
 */
object NetLog {
    class Entry(val method: String, val url: String, val main: Boolean, val blocked: Boolean, val type: String, val at: Long = System.currentTimeMillis(), val shadow: Int = -1) // v0.36.73: waktu catat, untuk salinan log bertanda waktu; v0.36.396: skor bayangan terkemas ([AdBlock.shadowScore]), -1 = tidak dinilai

    private const val MAX = 400

    // v0.36.113: ArrayDeque: buang yang tertua O(1) (dulu ArrayList.removeAt(0) menggeser 400 elemen di tiap permintaan)
    private val items = java.util.ArrayDeque<Entry>(MAX + 1)

    /** True saat tab aktif tab penyamaran: permintaannya tidak dicatat sama sekali (alamat penyamaran tidak boleh tertinggal di log). */
    @Volatile var off = false

    private fun typeOf(url: String, main: Boolean): String {
        if (main) return "dok"
        // v0.36.113: ekstensi diambil langsung dari alamat mentah (satu substring kecil, tanpa menyalin dan meng-lowercase seluruh alamat)
        var end = url.length
        val f = url.indexOf('#')
        if (f >= 0) end = f
        val q = url.indexOf('?')
        if (q in 0 until end) end = q
        val dot = url.lastIndexOf('.', end - 1)
        val ext = if (dot < 0) "" else url.substring(dot + 1, end).lowercase()
        return when (ext) {
            "js", "mjs" -> "js"
            "css" -> "css"
            "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "bmp" -> "gambar"
            "woff", "woff2", "ttf", "otf" -> "font"
            "mp4", "m3u8", "mpd", "webm", "m4s", "ts", "mp3", "m4a", "aac" -> "media"
            "json" -> "json"
            "html", "htm" -> "dok"
            else -> "lain"
        }
    }

    /** Dipanggil dari utas WebView; aman dari utas mana pun. v0.36.425: mengembalikan entri yang dicatat (null kalau [off]), supaya jenisnya tidak dihitung dua kali. */
    fun add(method: String, url: String, main: Boolean, blocked: Boolean, shadow: Int = -1): Entry? {
        if (off) return null
        val e = Entry(method, url, main, blocked, typeOf(url, main), shadow = shadow) // v0.36.113: dibuat di luar kunci; kunci hanya untuk antrean
        synchronized(this) {
            if (items.size >= MAX) items.pollFirst()
            items.addLast(e)
        }
        return e
    }

    @Synchronized
    fun clear() = items.clear()

    @Synchronized
    fun snapshot(): List<Entry> = ArrayList(items)
}

object BrowserTools {
    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private const val SRC_BYTES = 600_000
    private const val SRC_CHARS = 300_000

    private fun fullScreen(dlg: Dialog, l: BrowserPanels.Look) {
        dlg.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(l.surface))
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
            w.statusBarColor = l.surface
            w.navigationBarColor = l.surface
            val light = MaterialColors.isColorLight(l.surface)
            val c = WindowInsetsControllerCompat(w, w.decorView)
            c.isAppearanceLightStatusBars = light
            c.isAppearanceLightNavigationBars = light
        }
    }

    private fun copy(a: AppCompatActivity, text: String, msg: String? = null) {
        a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("browser", text))
        BrowserToast.makeText(a, msg ?: a.getString(R.string.br_browser_copied), Toast.LENGTH_SHORT).show()
    }

    private fun divider(a: AppCompatActivity, l: BrowserPanels.Look) = View(a).apply {
        setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40))
    }

    /** Kepala panel: panah kembali, judul, lalu tombol teks di kanan. */
    private fun header(
        a: AppCompatActivity,
        l: BrowserPanels.Look,
        dlg: Dialog,
        title: TextView,
        vararg actions: TextView,
    ): View {
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(4), l.px(4), l.px(8), l.px(4))
        }
        val back = l.icon(R.drawable.ic_arrow_back).apply {
            contentDescription = a.getString(R.string.br_browser_back)
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(back, l.lp(l.px(48), l.px(48)))
        title.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            typeface = Typeface.DEFAULT_BOLD
        }
        head.addView(title, l.lp(0, WRAP, 1f).apply { leftMargin = l.px(8) })
        for (b in actions) {
            b.setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(b)
            head.addView(b, l.lp(WRAP, WRAP))
        }
        return head
    }

    // ---------- log jaringan ----------

    /**
     * v0.36.69: potongan path yang aman dijadikan aturan blokir dari satu permintaan, atau null. Syarat: paling sedikit dua tingkat
     * ("/iklan/video.mp4", bukan "/video.mp4" yang bisa kena banyak situs), tanpa query, dan muat dalam batas [AdRules.cleanPath]
     * (kalau terlalu panjang, dipotong dari depan di batas "/").
     */
    private fun pathCandidate(url: String): String? {
        var p = "/" + url.substringAfter("://").substringAfter('/', "")
        p = p.substringBefore('?').substringBefore('#').lowercase()
        if (p.length > 80) {
            val i = p.indexOf('/', p.length - 80)
            if (i < 0) return null
            p = p.substring(i)
        }
        if (p.count { it == '/' } < 2) return null
        return AdRules.cleanPath(p)
    }

    /** v0.36.69: ketuk satu baris Log jaringan: salin alamat, blokir hostnya, atau blokir alamat itu (mis. mp4 iklan). */
    private fun entryActions(a: AppCompatActivity, e: NetLog.Entry, pageHost: String) {
        val h = AdBlock.hostOf(e.url)
        val host = if (e.main || h.isEmpty() || (pageHost.isNotEmpty() && AdBlock.sameSite(h, pageHost))) null else AdRules.cleanHost(h)
        val path = if (host != null) pathCandidate(e.url) else null
        val labels = ArrayList<String>()
        val acts = ArrayList<() -> Unit>()
        labels.add(a.getString(R.string.br_netlog_copy_address))
        acts.add { copy(a, e.url) }
        if (host != null) {
            labels.add(a.getString(R.string.br_netlog_block_host, host))
            acts.add { saveRule(a, listOf(host), emptyList()) }
        }
        if (path != null) {
            labels.add(a.getString(R.string.br_netlog_block_path, path))
            acts.add { saveRule(a, emptyList(), listOf(path)) }
        }
        // v0.36.71: permintaan milik situs sendiri tidak bisa diblokir hostnya, tapi alamat persisnya bisa dijawab kosong (butuh saklar "Jawab kosong" di Adblock)
        val ownPath = if (!e.main && h.isNotEmpty() && pageHost.isNotEmpty() && AdBlock.sameSite(h, pageHost)) {
            ("/" + e.url.substringAfter("://").substringAfter('/', "")).substringBefore('?').substringBefore('#').lowercase()
        } else {
            null
        }
        val site = pageHost.removePrefix("www.")
        if (ownPath != null && AdRules.cleanPath(ownPath) != null && !AdBlock.isNever(site)) {
            labels.add(a.getString(R.string.br_netlog_empty_reply, ownPath, site))
            acts.add {
                val n = AdRules.addUser(a, emptyList(), null, emptyList(), site to ownPath)
                BrowserToast.makeText(
                    a,
                    if (n > 0) a.getString(R.string.br_netlog_empty_saved) else a.getString(R.string.br_netlog_rule_exists),
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
        val note = when {
            e.main -> a.getString(R.string.br_netlog_main_no_block)
            host == null && labels.size == 1 -> a.getString(R.string.br_netlog_own_no_block)
            else -> null
        }
        val dlg = MaterialAlertDialogBuilder(a).setTitle(e.url.substringAfter("://").take(70))
        if (note != null) {
            // daftar pilihan dan pesan tidak dipakai bersamaan: tinggal satu aksi (salin), jadi jadikan tombol
            dlg.setMessage(note).setPositiveButton(a.getString(R.string.br_netlog_copy_address)) { _, _ -> copy(a, e.url) }.setNegativeButton(a.getString(R.string.br_browser_close), null)
        } else {
            dlg.setItems(labels.toTypedArray()) { _, i -> acts[i]() }.setNegativeButton(a.getString(R.string.br_browser_cancel), null)
        }
        dlg.show()
    }

    private fun saveRule(a: AppCompatActivity, hosts: List<String>, paths: List<String>) {
        val n = AdRules.addUser(a, hosts, null, paths)
        BrowserToast.makeText(
            a,
            if (n > 0) a.getString(R.string.br_netlog_rule_saved) else a.getString(R.string.br_netlog_rule_exists),
            Toast.LENGTH_LONG,
        ).show()
    }

    fun showNetLog(a: AppCompatActivity, pageHost: String = "") {
        val l = BrowserPanels.Look(a)
        val dlg = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        var query = ""
        val title = l.text(a.getString(R.string.br_menu_net_log), 17f)
        val clearBtn = l.text(a.getString(R.string.br_netlog_clear), 14f)
        val copyBtn = l.text(a.getString(R.string.br_netlog_copy), 14f)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(l.surface)
            isFocusable = true
            isFocusableInTouchMode = true
        }
        root.addView(header(a, l, dlg, title, copyBtn, clearBtn), l.lp(MATCH, WRAP))
        root.addView(divider(a, l), l.lp(MATCH, 1))
        val search = EditText(a).apply {
            hint = a.getString(R.string.br_netlog_search_hint)
            setSingleLine()
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(l.ink)
            setHintTextColor(ColorUtils.setAlphaComponent(l.ink, 128))
            background = GradientDrawable().apply {
                cornerRadius = 24 * l.dp
                setColor(l.variant)
            }
            setPadding(l.px(18), l.px(12), l.px(18), l.px(12))
        }
        root.addView(search, l.lp(MATCH, WRAP).apply { setMargins(l.px(12), l.px(12), l.px(12), l.px(8)) })
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply { addView(list, ViewGroup.LayoutParams(MATCH, WRAP)) }
        root.addView(scroll, l.lp(MATCH, 0, 1f))

        fun shown(): List<NetLog.Entry> {
            val q = query.trim().lowercase()
            val all = NetLog.snapshot().asReversed() // terbaru di atas
            return if (q.isEmpty()) all else all.filter { it.url.lowercase().contains(q) }
        }

        fun render() {
            val rows = shown()
            title.text = a.getString(R.string.br_netlog_title_count, rows.size)
            list.removeAllViews()
            if (rows.isEmpty()) {
                list.addView(
                    l.text(if (query.isBlank()) a.getString(R.string.br_netlog_empty) else a.getString(R.string.br_browser_no_results), 15f).apply {
                        alpha = 0.6f
                        gravity = Gravity.CENTER
                        setPadding(0, l.px(48), 0, 0)
                    },
                    l.lp(MATCH, WRAP),
                )
                return
            }
            val t0 = NetLog.snapshot().firstOrNull()?.at // v0.36.113: sekali per render (dulu satu salinan log penuh per BARIS = O(n^2))
            for (e in rows) {
                val color = if (e.blocked) 0xFFE57373.toInt() else l.ink
                val r = LinearLayout(a).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(l.px(16), l.px(8), l.px(16), l.px(8))
                    l.pressable(this)
                    setOnClickListener { entryActions(a, e, pageHost) }
                }
                val tag = buildString {
                    append(e.method).append(" · ").append(e.type).append(" · ").append(String.format(java.util.Locale.US, "+%.2fs", (e.at - (t0 ?: e.at)) / 1000.0))
                    if (e.blocked) append(a.getString(R.string.br_netlog_blocked_tag))
                    if (e.shadow >= 0) { // v0.36.396: skor bayangan; belum vonis, jadi tidak dicat merah
                        append(a.getString(R.string.br_netlog_score_tag, AdBlock.shadowScoreOf(e.shadow)))
                        if (!e.blocked && AdBlock.shadowWouldBlock(e.shadow)) append(" · shadow")
                    }
                }
                r.addView(l.text(tag, 11f, color).apply { alpha = 0.75f })
                r.addView(
                    l.text(e.url, 13f, color).apply {
                        maxLines = 3
                        ellipsize = TextUtils.TruncateAt.END
                        if (e.main) typeface = Typeface.DEFAULT_BOLD
                    },
                )
                list.addView(r, l.lp(MATCH, WRAP))
            }
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                render()
            }
        })
        clearBtn.setOnClickListener {
            NetLog.clear()
            render()
        }
        copyBtn.setOnClickListener {
            val rows = shown()
            if (rows.isEmpty()) return@setOnClickListener
            // v0.36.73: tiap baris diawali selisih waktu (detik) sejak permintaan pertama yang tercatat di halaman ini, mis. "+1.42s [BLOK] GET ..."
            val t0 = NetLog.snapshot().firstOrNull()?.at ?: 0L
            copy(
                a,
                rows.asReversed().joinToString("\n") {
                    String.format(java.util.Locale.US, "+%.2fs ", (it.at - t0) / 1000.0) + (if (it.blocked) "[BLOK] " else "") + (if (it.shadow >= 0) "[SKOR${AdBlock.shadowScoreOf(it.shadow)}] " else "") + "${it.method} ${it.url}"
                },
                a.getString(R.string.br_netlog_copied_count, rows.size),
            )
        }
        render()
        dlg.setContentView(root)
        fullScreen(dlg, l)
        dlg.show()
    }

    // ---------- lihat sumber ----------

    /** Ambil sumber asli halaman lewat HTTP (cookie WebView ikut). Mengembalikan null kalau gagal atau bukan teks. Jalankan di utas latar. */
    private fun fetchSource(url: String, ua: String, incognito: Boolean): String? {
        var c: HttpURLConnection? = null
        return try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", ua)
                setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                setRequestProperty("Accept-Language", "id,en;q=0.8")
                Incognito.cookies(incognito).getCookie(url)?.takeIf { it.isNotEmpty() }?.let { setRequestProperty("Cookie", it) }
            }
            if (c.responseCode != 200) return null
            val type = c.contentType.orEmpty().lowercase()
            val isText = type.isEmpty() || type.startsWith("text/") || "json" in type || "xml" in type || "javascript" in type
            if (!isText) return null
            val cs = Regex("charset=([\\w-]+)").find(type)?.groupValues?.get(1)
            val buf = java.io.ByteArrayOutputStream()
            c.inputStream.use { ins ->
                val tmp = ByteArray(8192)
                while (buf.size() < SRC_BYTES) {
                    val n = ins.read(tmp)
                    if (n < 0) break
                    buf.write(tmp, 0, n)
                }
            }
            val cset = try {
                if (cs != null) charset(cs) else Charsets.UTF_8
            } catch (_: Exception) {
                Charsets.UTF_8
            }
            String(buf.toByteArray(), cset)
        } catch (_: Exception) {
            null
        } finally {
            c?.disconnect()
        }
    }

    /** [dom] dipanggil kalau pengambilan gagal: harus memberi DOM halaman saat ini lewat callback (boleh null). */
    fun showSource(a: AppCompatActivity, url: String, ua: String, incognito: Boolean = false, dom: ((String?) -> Unit) -> Unit) {
        val l = BrowserPanels.Look(a)
        val dlg = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        var wrap = true
        val host = try {
            java.net.URI(url).host.orEmpty().removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
        val title = l.text(if (host.isEmpty()) a.getString(R.string.br_source_title) else a.getString(R.string.br_source_title_host, host), 17f)
        val wrapBtn = l.text(a.getString(R.string.br_source_wrap), 14f)
        val copyBtn = l.text(a.getString(R.string.br_netlog_copy), 14f)
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(l.surface)
        }
        root.addView(header(a, l, dlg, title, wrapBtn, copyBtn), l.lp(MATCH, WRAP))
        root.addView(divider(a, l), l.lp(MATCH, 1))
        val note = l.text(a.getString(R.string.br_source_fetching), 12f).apply {
            alpha = 0.7f
            setPadding(l.px(16), l.px(6), l.px(16), l.px(6))
        }
        root.addView(note, l.lp(MATCH, WRAP))

        val body = FrameLayout(a)
        root.addView(body, l.lp(MATCH, 0, 1f))
        val tv = l.text("", 11f).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(l.px(12), l.px(8), l.px(12), l.px(24))
        }

        fun place() {
            (tv.parent as? ViewGroup)?.removeView(tv)
            body.removeAllViews()
            val v = ScrollView(a)
            if (wrap) {
                v.addView(tv, ViewGroup.LayoutParams(MATCH, WRAP))
            } else {
                val h = HorizontalScrollView(a)
                h.addView(tv, ViewGroup.LayoutParams(WRAP, WRAP))
                v.addView(h, ViewGroup.LayoutParams(MATCH, WRAP))
                v.isFillViewport = true
            }
            body.addView(v, FrameLayout.LayoutParams(MATCH, MATCH))
            wrapBtn.alpha = if (wrap) 1f else 0.55f
        }
        place()
        wrapBtn.setOnClickListener {
            wrap = !wrap
            place()
        }
        copyBtn.setOnClickListener { if (tv.text.isNotEmpty()) copy(a, tv.text.toString()) }

        var closed = false
        dlg.setOnDismissListener { closed = true }

        fun show(text: String?, label: String) {
            if (closed) return
            if (text == null) {
                note.text = a.getString(R.string.br_source_fetch_fail)
                return
            }
            val cut = text.length > SRC_CHARS
            tv.text = if (cut) text.substring(0, SRC_CHARS) else text
            note.text = label + if (cut) a.getString(R.string.br_source_truncated, SRC_CHARS / 1000) else ""
        }

        if (!url.startsWith("http")) {
            dom { d -> a.runOnUiThread { show(d, a.getString(R.string.br_source_dom)) } }
        } else {
            Thread {
                val src = fetchSource(url, ua, incognito)
                a.runOnUiThread {
                    if (src != null) {
                        show(src, a.getString(R.string.br_source_original))
                    } else {
                        note.text = a.getString(R.string.br_source_fallback_dom)
                        dom { d -> a.runOnUiThread { show(d, a.getString(R.string.br_source_dom_not_original)) } }
                    }
                }
            }.start()
        }

        dlg.setContentView(root)
        fullScreen(dlg, l)
        dlg.show()
    }

    /** Hasil evaluateJavascript berupa string JSON ("..."): dibuka jadi teks biasa. */
    fun decodeJsString(raw: String?): String? {
        if (raw == null || raw == "null") return null
        return try {
            JSONTokener(raw).nextValue() as? String
        } catch (_: Exception) {
            null
        }
    }
}
