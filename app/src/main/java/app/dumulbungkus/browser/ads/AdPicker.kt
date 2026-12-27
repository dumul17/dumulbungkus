package app.dumulbungkus.browser.ads

import android.app.Activity
import android.graphics.Color
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdRules
import app.dumulbungkus.adblock.PickChoice
import app.dumulbungkus.adblock.PickSidik
import app.dumulbungkus.browser.tab.TabContext
import app.dumulbungkus.browser.tools.KonteksBasi
import app.dumulbungkus.browser.tools.NetLog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import org.json.JSONTokener

/**
 * v0.36.259 (pecah BrowserActivity): Tandai iklan (v0.36.60), dipindah apa adanya dari [BrowserActivity]. State activity
 * hanya dibaca lewat lambda [web], [pageUrl], dan [onStart]. Perilaku dan skrip tidak berubah.
 */
internal class AdPicker(
    private val activity: Activity,
    private val web: () -> WebView,
    private val pageUrl: () -> String,
    private val onStart: () -> Boolean,
    private val context: () -> TabContext = { TabContext(false, 0) },
) {
    private var pickDialog: android.app.Dialog? = null

    /** v0.36.566: naik tiap pemilih dibatalkan/dimulai ulang; callback ketukan lama jadi basi dan dibuang. */
    private var generasi = 0

    fun stop() {
        generasi++
        pickDialog?.dismiss()
        pickDialog = null
    }

    /** Pesan hasil Tandai iklan lewat dialog (bukan toast: toast bisa tidak tampil di sebagian HP, mis. kalau notifikasi app dimatikan). */
    fun info(msg: String) {
        if (activity.isFinishing || activity.isDestroyed) return // v0.36.566: dialog ke activity mati = BadToken
        MaterialAlertDialogBuilder(activity).setTitle(activity.getString(R.string.br_pick_ad)).setMessage(msg).setPositiveButton(activity.getString(R.string.br_ok), null).show()
    }

    /**
     * v0.36.63: pemilih iklan lewat jendela transparan di atas area halaman (bukan pendengar sentuh di WebView, yang v0.36.62 tidak
     * pernah terpanggil). Jendela ini menerima ketukan lebih dulu, jadi halaman tidak ikut menerimanya (iklan tidak terbuka). Letak
     * ketukan dihitung dari koordinat layar terhadap WebView, lalu dikirim ke [pickAt]. Tombol Back, atau ketuk di luar area, = batal.
     * Untuk menggulir, gulir dulu sebelum memilih Tandai iklan.
     */
    fun start() {
        if (!pageUrl().startsWith("http", ignoreCase = true)) {
            info(activity.getString(R.string.br_pick_no_page))
            return
        }
        stop()
        val w = web()
        val loc = IntArray(2)
        w.getLocationOnScreen(loc)
        val ww = w.width
        val wh = w.height
        if (ww <= 0 || wh <= 0) {
            info(activity.getString(R.string.br_pick_not_ready))
            return
        }
        val dp = activity.resources.displayMetrics.density
        val root = android.widget.FrameLayout(activity)
        root.setBackgroundColor(0x33FFBE00)
        val bar = android.widget.TextView(activity).apply {
            text = activity.getString(R.string.br_pick_tap_hint)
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
        val dlg = android.app.Dialog(activity)
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dlg.setContentView(root)
        dlg.setCanceledOnTouchOutside(true)
        root.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val fx = (e.rawX - loc[0]) / ww
                val fy = (e.rawY - loc[1]) / wh
                dlg.dismiss()
                pickDialog = null
                if (fx in 0f..1f && fy in 0f..1f) pickAt(w, fx, fy, context().incognito)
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
    private fun pickAt(w: WebView, fx: Float, fy: Float, incognito: Boolean) {
        stop()
        // v0.36.566: konteks ditangkap saat ketuk; jawaban yang tiba sesudah pindah tab/halaman
        // atau sesudah pemilih dibatalkan dibuang, aturannya tidak ditempel ke situs yang salah
        val gen = generasi
        val hostKetuk = AdBlock.hostOf(pageUrl())
        w.evaluateJavascript(AdRules.pickAtJs(fx.toDouble(), fy.toDouble())) { raw ->
            if (!KonteksBasi.pickerSegar(gen, generasi, web() === w, hostKetuk, AdBlock.hostOf(pageUrl()), activity.isFinishing || activity.isDestroyed)) return@evaluateJavascript
            val payload = try {
                JSONTokener(raw ?: "null").nextValue() as? String
            } catch (_: Exception) {
                null
            }
            if (payload == null) {
                info(activity.getString(R.string.br_pick_fail_no_answer))
            } else {
                onPicked(payload, w, hostKetuk, incognito)
            }
        }
    }

    /** Ringkas hasil ketukan jadi pilihan: blokir sumbernya (host pihak ketiga) dan/atau sembunyikan kotaknya di situs ini. */
    private fun onPicked(payload: String, w: WebView, pageHost: String, incognito: Boolean) {
        if (payload == "x") return // batal
        val o = try {
            JSONObject(payload)
        } catch (_: Exception) {
            info(activity.getString(R.string.br_pick_fail_unreadable))
            return
        }
        if (o.optInt("none") == 1) {
            info(activity.getString(R.string.br_pick_none))
            return
        }
        o.optString("err").takeIf { it.isNotEmpty() }?.let {
            info(activity.getString(R.string.br_pick_fail, it))
            return
        }
        val hosts = LinkedHashSet<String>()
        val twins = LinkedHashSet<String>()
        val paths = LinkedHashSet<String>()
        o.optJSONArray("u")?.let { a ->
            for (i in 0 until a.length()) {
                val u = a.optString(i)
                val h = AdBlock.hostOf(u)
                // aturan path hanya berlaku untuk pihak ketiga, jadi alamat milik situs sendiri tidak ditawarkan
                if (h.isEmpty() || AdBlock.sameSite(h, pageHost) || AdBlock.isNever(h)) continue
                if (paths.size < 4) PickChoice.imagePath(u)?.let { paths.add(it) }
                if (hosts.size + twins.size < 6 && AdRules.cleanHost(h) != null) {
                    if (PickChoice.isTwin(h, pageHost)) twins.add(h) else hosts.add(h)
                }
            }
        }
        // v0.36.515: awalan path bersama keluarga banner sehalaman menggantikan path berkas penuh
        var pathCount = 0
        var familyHost = "" // v0.36.517: host gambar keluarga, untuk sidik bayangan
        val pageImgs = o.optJSONArray("imgs")?.let { a -> List(a.length()) { a.optString(it) } } ?: emptyList()
        o.optJSONArray("u")?.let { a ->
            for (i in 0 until a.length()) {
                val u = a.optString(i)
                val h = AdBlock.hostOf(u)
                if (h.isEmpty() || AdBlock.sameSite(h, pageHost) || AdBlock.isNever(h)) continue
                PickChoice.prefixPath(u, pageImgs)?.let { (pre, n) -> paths.clear(); paths.add(pre); pathCount = n; familyHost = h }
                if (pathCount > 0) break
            }
        }
        val sel = o.optString("s")
        val size = "${o.optInt("w")}x${o.optInt("h")}"
        val labels = ArrayList<String>()
        val kinds = ArrayList<Char>()
        if (hosts.isNotEmpty()) {
            labels.add(activity.getString(R.string.br_pick_block_source, hosts.joinToString(", ")))
            kinds.add('h')
        }
        if (twins.isNotEmpty()) {
            labels.add(activity.getString(R.string.br_pick_block_twin, twins.joinToString(", ")))
            kinds.add('t')
        }
        if (paths.isNotEmpty()) {
            labels.add(
                if (pathCount > 0) activity.getString(R.string.br_pick_block_path_family, paths.joinToString(", "), pathCount)
                else activity.getString(R.string.br_pick_block_path, paths.joinToString(", ")),
            )
            kinds.add('p')
        }
        if (sel.isNotEmpty() && pageHost.isNotEmpty() && AdRules.cleanSel(sel) != null) {
            labels.add(activity.getString(R.string.br_pick_hide_box, pageHost, size))
            kinds.add('c')
        }
        if (labels.isEmpty()) {
            info(activity.getString(R.string.br_pick_nothing))
            return
        }
        val checked = BooleanArray(labels.size) { kinds[it] != 't' } // sumber kembaran harus dicentang sendiri
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_pick_remove_title))
            .setMultiChoiceItems(labels.toTypedArray(), checked) { _, i, on -> checked[i] = on }
            .setPositiveButton(activity.getString(R.string.br_pick_save)) { _, _ ->
                // v0.36.656 (M5): aturan dari tab penyamaran disimpan permanen; wajib disetujui eksplisit dulu
                if (incognito && checked.any { it }) {
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(activity.getString(R.string.br_ad_permanent_title))
                        .setMessage(activity.getString(R.string.br_ad_permanent_pick_msg))
                        .setPositiveButton(activity.getString(R.string.br_ad_permanent_save)) { _, _ -> savePicked(checked, kinds, hosts, twins, paths, pathCount, familyHost, o, sel, pageHost, w) }
                        .setNegativeButton(activity.getString(R.string.br_cancel), null)
                        .show()
                } else {
                    savePicked(checked, kinds, hosts, twins, paths, pathCount, familyHost, o, sel, pageHost, w)
                }
            }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
            .show()
    }

    private fun savePicked(
        checked: BooleanArray, kinds: List<Char>, hosts: Set<String>, twins: Set<String>, paths: Set<String>,
        pathCount: Int, familyHost: String, o: JSONObject, sel: String, pageHost: String, w: WebView,
    ) {
        var n = 0
        var reload = false
        for (i in kinds.indices) {
            if (!checked[i]) continue
            if (kinds[i] != 'c') {
                n += when (kinds[i]) {
                    'p' -> AdRules.addUser(activity, emptyList(), null, paths)
                        .also { saveSidik(familyHost, paths.first(), o.optInt("w"), o.optInt("h"), pageHost, pathCount) }
                    't' -> AdRules.addUser(activity, twins, null)
                    else -> AdRules.addUser(activity, hosts, null)
                }
                reload = true
            } else {
                n += AdRules.addUser(activity, emptyList(), pageHost to sel)
                if (web() === w && AdBlock.hostOf(pageUrl()) == pageHost) web().evaluateJavascript(
                    "(function(){try{var q=document.querySelectorAll(" + JSONObject.quote(sel) +
                        ");for(var i=0;i<q.length;i++)q[i].style.setProperty('display','none','important');}catch(e){}})()",
                    null,
                )
            }
        }
        BrowserToast.makeText(activity, if (n > 0) activity.getString(R.string.br_pick_saved, n) else activity.getString(R.string.br_pick_already), Toast.LENGTH_SHORT).show()
        if (reload && n > 0 && !onStart() && web() === w && AdBlock.hostOf(pageUrl()) == pageHost && web().url != null) web().reload()
    }

    /** v0.36.517: hanya keluarga (awalan bersama) yang tersimpan sebagai aturan; tab penyamaran tidak mencatat. */
    private fun saveSidik(host: String, prefix: String, w: Int, h: Int, pageHost: String, family: Int) {
        if (NetLog.off || host.isEmpty() || pageHost.isEmpty() || family <= 0 || prefix !in AdRules.allPaths()) return
        PickSidik.add(activity, PickSidik.Sidik(host, prefix, w, h, pageHost, System.currentTimeMillis(), family))
    }
}
