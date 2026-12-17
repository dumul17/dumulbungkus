package app.dumulbungkus.adblock

import android.webkit.WebView
import app.dumulbungkus.adblock.AdScripts.DIAGNET_JS
import app.dumulbungkus.adblock.AdScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdScripts.NETFAIL_JS
import app.dumulbungkus.adblock.AdScripts.PUSH_JS
import app.dumulbungkus.adblock.AdScripts.SWEEP_JS
import app.dumulbungkus.adblock.BlockPolicy.HOST_PATH
import app.dumulbungkus.adblock.BlockPolicy.PATH_HINTS
import app.dumulbungkus.adblock.BlockPolicy.TRACK_TAILS
import app.dumulbungkus.browser.ScriptEntry
import app.dumulbungkus.browser.ScriptRegistry
import org.json.JSONArray

/**
 * v0.36.300: rakitan skrip awal-dokumen adblock untuk semua frame (penggagal fetch, pemburu spanduk, penyapu, diagnostik),
 * dipindah dari [AdBlock]. Daftar host, izin, dan saklar tetap milik AdBlock, dibaca lewat [Env].
 */
internal object AdFrames {
    interface Env {
        val enabled: Boolean
        val cosmetic: Boolean
        val diagNet: Boolean
        val sweep: Boolean
        val workerGuard: Boolean
        fun allowed(): Set<String>
        fun bundledHosts(): Set<String>
        fun extraHosts(): Set<String>
        fun ruleHosts(): Set<String>
    }

    private const val NETFAIL_EXTRA_MAX = 6000

    /**
     * v0.36.87: aturan PATH yang sama dengan sisi Kotlin ([HOST_PATH], [TRACK_TAILS], [PATH_HINTS]) untuk skrip penggagal fetch.
     * Tanpa ini, fetch ke mis. `facebook.com/tr/?...` diblokir di jaringan tapi dibalas 200 kosong, jadi di mata skrip BERHASIL
     * (alat tes menghitungnya bocor) karena hostnya sendiri tidak ada di daftar host. Pasangan: ([host, pola, awalan?] ..., [ujung path ..., potongan path ...]).
     */
    private val nfPathJson: Pair<String, String> by lazy {
        val hp = JSONArray()
        for (e in HOST_PATH) hp.put(JSONArray().put(e.host).put(e.pat).put(e.prefix))
        val tails = JSONArray()
        for (t in TRACK_TAILS) tails.put(t)
        val hints = JSONArray()
        for (t in PATH_HINTS) hints.put(t)
        Pair(hp.toString(), JSONArray().put(tails).put(hints).toString())
    }

    // cadangan skrip penggagal fetch: dibangun ulang hanya kalau salah satu daftarnya diganti (dibaca dari utas utama)
    private var nfHosts: Set<String>? = null
    private var nfExtra: Set<String>? = null
    private var nfRules: Set<String>? = null
    private var nfJs = ""

    /**
     * v0.36.81: balasan 200 kosong dari `shouldInterceptRequest` membuat `fetch(url, {mode:'no-cors'})` BERHASIL di mata halaman,
     * padahal permintaannya sudah kita tahan. Alat tes adblock (adblock.turtlecute.org, superadblocktest.com) menghitung
     * "diblokir" hanya kalau fetch GAGAL, jadi semua host terhitung lolos. Skrip ini (hanya frame teratas) membuat fetch ke host
     * di daftar gagal dengan TypeError("Failed to fetch"), persis perilaku adblock lain. Mengikuti aturan yang sama dengan
     * [AdBlock.shouldBlock]: situs sendiri dan situs yang diizinkan tidak disentuh, berkas media dilewati. Daftar tambahan unduhan ikut
     * kalau tidak lebih dari [NETFAIL_EXTRA_MAX] host (supaya skrip tidak membengkak).
     */
    private fun netFailJs(env: Env): String {
        val h = env.bundledHosts()
        val ex = env.extraHosts()
        val ru = env.ruleHosts()
        if (h !== nfHosts || ex !== nfExtra || ru !== nfRules) {
            val arr = JSONArray()
            for (x in netFailHosts(h, ru, ex)) arr.put(x)
            nfJs = NETFAIL_JS.replace("__HOSTS__", arr.toString())
                .replace("__HP__", nfPathJson.first)
                .replace("__TAILS__", nfPathJson.second)
            nfHosts = h
            nfExtra = ex
            nfRules = ru
        }
        return nfJs
    }

    /** Host yang ditanam ke penggagal fetch, urut: bawaan + aturan, ditambah daftar unduhan kalau tidak lebih dari [NETFAIL_EXTRA_MAX]. */
    internal fun netFailHosts(bundled: Set<String>, rules: Set<String>, extra: Set<String>): List<String> {
        val all = HashSet<String>(bundled.size + rules.size + 64)
        all.addAll(bundled)
        all.addAll(rules)
        if (extra.size <= NETFAIL_EXTRA_MAX) all.addAll(extra)
        return all.sorted()
    }

    // v0.36.180 (Fase 1c): skrip komposit dipecah jadi entri registry per skrip. Urutan di FRAME_NAMES = urutan pasang.
    internal const val FRAME_NETFAIL = "adblock-netfail"
    internal const val FRAME_PUSH = "adblock-push"
    internal const val FRAME_FB_BOX = "adblock-fb-box"
    internal const val FRAME_FB_APPBAR = "adblock-fb-appbar"
    internal const val FRAME_DIAGNET = "adblock-diagnet"
    internal const val FRAME_SWEEP = "adblock-sweep"
    /** v0.36.182 (1d): skrip henti per entri, dijalankan di dokumen terbuka ([ScriptRegistry.stop]). Penyapu dan kotak FB memakai undo-nya (juga mengembalikan elemen). */
    internal const val PUSH_STOP = "window.__dumulAdPushStop&&window.__dumulAdPushStop();"
    internal const val FB_BOX_STOP = "window.__dumulFbBoxUndo&&window.__dumulFbBoxUndo();"
    internal const val FB_APPBAR_STOP = "(function(){var s=window.__dumulFbApp;if(s&&s.undo)s.undo();})();"
    internal const val SWEEP_STOP = "window.__dumulSweepUndo&&window.__dumulSweepUndo();"

    internal val FRAME_NAMES = listOf(FRAME_NETFAIL, FRAME_PUSH, FRAME_FB_BOX, FRAME_FB_APPBAR, FRAME_DIAGNET, FRAME_SWEEP)

    /**
     * v0.36.180: entri skrip awal-dokumen semua frame, urut seperti [FRAME_NAMES]. Dulu satu skrip komposit; tiap bagian sudah
     * berupa IIFE dengan penjaga `window.__dumul*` sendiri, jadi cukup dipisah. Yang membaca daftar izin ([allowJson]) mendapat
     * awalan `window.__dumulAdAllow=...;` sendiri (nilainya sama untuk semuanya); penjaga Worker `__dumulWG` hanya dibaca
     * [NETFAIL_JS]. Penggagal fetch selalu ada; sisanya mengikuti saklar. Murni (tanpa Android) supaya bisa diuji unit.
     */
    internal fun buildFrameEntries(
        net: String, allowJson: String, cosmetic: Boolean, diagNet: Boolean, sweep: Boolean, workerGuard: Boolean,
    ): List<ScriptEntry> {
        val any = setOf("*")
        val pre = "window.__dumulAdAllow=$allowJson;"
        val out = ArrayList<ScriptEntry>(FRAME_NAMES.size)
        out.add(ScriptEntry(FRAME_NETFAIL, pre + "window.__dumulWG=" + workerGuard + ";" + net, any)) // v0.36.81: fetch ke host iklan gagal sungguhan
        if (cosmetic) {
            out.add(ScriptEntry(FRAME_PUSH, pre + PUSH_JS, any, PUSH_STOP))
            out.add(ScriptEntry(FRAME_FB_BOX, pre + FB_BOX_JS, any, FB_BOX_STOP)) // v0.36.72: kotak kosong sisa iklan di Facebook
            out.add(ScriptEntry(FRAME_FB_APPBAR, pre + FB_APPBAR_JS, any, FB_APPBAR_STOP)) // v0.36.93: ajakan "Buka aplikasi" Facebook
        }
        if (diagNet) out.add(ScriptEntry(FRAME_DIAGNET, DIAGNET_JS, any)) // v0.36.85: pencatat panggilan JS (diagnostik)
        if (sweep) out.add(ScriptEntry(FRAME_SWEEP, pre + SWEEP_JS, any, SWEEP_STOP)) // v0.36.67: penyapu punya saklar sendiri, tidak bergantung saklar CSS
        return out
    }

    /** Entri skrip frame untuk setelan sekarang; kosong kalau adblock mati. */
    private fun frameEntries(env: Env): List<ScriptEntry> {
        if (!env.enabled) return emptyList()
        // v0.36.115: dibangun hanya kalau salah satu masukannya berganti (daftar host, daftar izin, atau saklar); selain itu daftar yang
        // SAMA dikembalikan, jadi pembanding isi di [install] selesai di pemeriksaan identitas tanpa membandingkan puluhan KB.
        val net = netFailJs(env)
        val a = env.allowed()
        val cosmetic = env.cosmetic
        val diagNet = env.diagNet
        val sweep = env.sweep
        val workerGuard = env.workerGuard
        val flags = (if (cosmetic) 1 else 0) or (if (diagNet) 2 else 0) or (if (sweep) 4 else 0) or (if (workerGuard) 8 else 0)
        val c = frameCache
        if (c != null && c.net === net && c.allow === a && c.flags == flags) return c.out
        val out = buildFrameEntries(net, JSONArray(a.sorted()).toString(), cosmetic, diagNet, sweep, workerGuard)
        frameCache = FrameCache(net, a, flags, out)
        return out
    }

    /** v0.36.115: hasil [frameEntries] terakhir beserta masukannya; objek tak berubah, diganti utuh. */
    private class FrameCache(val net: String, val allow: Set<String>, val flags: Int, val out: List<ScriptEntry>)

    @Volatile
    private var frameCache: FrameCache? = null

    /**
     * Pasang pemburu spanduk di awal dokumen SEMUA frame [w], termasuk iframe lintas situs (yang tidak terjangkau `evaluateJavascript`).
     * Dipanggil saat WebView dibuat, tiap halaman mulai dimuat, dan setelah pengaturan adblock berubah; tidak melakukan apa-apa kalau
     * konfigurasinya sama dengan yang terpasang. Tanpa DOCUMENT_START_SCRIPT, pemburu tetap jalan di halaman utama lewat [AdBlock.cosmeticJs].
     * v0.36.180: lewat [ScriptRegistry]. Kalau ADA entri yang beda, semua entri AdBlock dilepas lalu dipasang ulang berurutan, supaya
     * urutan pasang (penggagal fetch sebelum pencatat diagnostik) tidak bergeser oleh satu entri yang diganti.
     */
    fun install(w: WebView, env: Env) {
        if (!ScriptRegistry.supported()) return
        try {
            val want = frameEntries(env)
            val stale = FRAME_NAMES.filter { n -> !ScriptRegistry.matches(w, n, want.firstOrNull { it.name == n }) }
            if (stale.isEmpty()) return
            // v0.36.182 (1d): yang berubah atau tidak lagi diminta juga dihentikan di halaman yang sedang terbuka (bukan cuma dokumen berikutnya);
            // yang isinya tetap tidak disentuh walau ikut dipasang ulang demi urutan.
            for (n in stale) ScriptRegistry.stop(w, n)
            for (n in FRAME_NAMES) ScriptRegistry.remove(w, n)
            for (e in want) ScriptRegistry.install(w, e)
        } catch (_: Exception) {
        }
    }
}
