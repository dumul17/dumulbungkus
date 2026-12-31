package app.dumulbungkus.adblock

import android.webkit.WebView
import app.dumulbungkus.adblock.AdDiagScripts.DIAGNET_JS
import app.dumulbungkus.adblock.AdFbScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdFbScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdNetScripts.NETFAIL_JS
import app.dumulbungkus.adblock.AdNetScripts.PUSH_JS
import app.dumulbungkus.adblock.AdCosmeticScripts.SWEEP_JS
import app.dumulbungkus.adblock.BlockPolicy.HOST_PATH
import app.dumulbungkus.adblock.BlockPolicy.PATH_HINTS
import app.dumulbungkus.adblock.BlockPolicy.TRACK_TAILS
import app.dumulbungkus.script.ScriptEntry
import app.dumulbungkus.script.ScriptRegistry
import org.json.JSONArray
import org.json.JSONObject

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
        val wsGuard: Boolean

        /** v0.36.430 (patch 6): saklar blokir analitik/RUM/replay ([AdPrefs.rumGuard]). */
        val rumGuard: Boolean
        fun allowed(): Set<String>

        /** v0.36.433 (patch B): pengecualian sembunyi per situs ([AdPrefs.keep]); identitas peta berubah tiap pengecualian berganti. */
        fun keep(): Map<String, Set<String>>

        /** v0.36.447: situs bertanda spam popup ([AdPrefs.activeWod]); identitas himpunan berubah hanya kalau isinya berubah. */
        fun wod(): Set<String>
        fun bundledHosts(): Set<String>
        fun extraHosts(): Set<String>
        fun ruleHosts(): Set<String>
        /** v0.36.408 (2c): potongan path aturan repo+pengguna ([AdRules.allPaths]); identitas daftar berubah tiap aturan berganti. */
        fun rulePaths(): List<String>

        /** v0.36.454: scriptlet pengguna ([AdRules.allScriptlets]); identitas daftar berubah tiap aturan berganti. */
        fun scriptlets(): List<String> = emptyList()

        /** v0.36.502: saklar opt-in iklan YouTube ([AdPrefs.youtubeAds], bawaan mati). */
        val youtubeAds: Boolean get() = false
        /** v0.36.771: cermin skor JS hanya memblokir di mode tes. */
        val scoreAktif: Boolean get() = false
        /** v0.36.772: aturan tangan JS hanya di mode standar. */
        val aturanTangan: Boolean get() = true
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

    /** v0.36.402: akhiran dua tingkat umum (`co.id`, `com.au`, ...) untuk aproksimasi satu-situs di JS; dipakai bersama TLD dua huruf. */
    internal val NF_SLD = listOf("ac", "co", "com", "edu", "go", "gov", "ne", "net", "or", "org", "sch")

    /** Akhiran dua tingkat khusus `.id` saja: di ccTLD lain label ini bukan suffix publik (`web.uk` satu situs), jadi tidak boleh ikut NF_SLD umum. */
    internal val NF_SLD_ID = listOf("biz", "desa", "mil", "my", "ponpes", "web")

    internal fun jsonList(l: Collection<String>): String =
        l.joinToString(",", "[", "]") { "\"" + it.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" }

    /**
     * v0.36.402 (adblock adaptif 2a): aturan yang dicerminkan ke penggagal transport di JS, dibangkitkan dari konstanta pemiliknya
     * (bukan salinan tangan, supaya tidak drift): label pelacak ([BlockPolicy.TRACK_LABELS]), daftar NEVER ([ListParser]; gerbang HANYA
     * untuk label dan skor), kata+bobot skor ([AdScore]), berkas iklan situs sendiri ([BlockPolicy.OWN_AD_TAIL]/[BlockPolicy.OWN_AD_PART]),
     * platform multi-tenant dan akhiran dua tingkat untuk aproksimasi `Site`. Urutan daftar diurut supaya JSON stabil.
     */
    internal fun rulesJson(scoreAktif: Boolean = true, tangan: Boolean = true): String {
        val w = listOf(AdScore.W_FIRST, AdScore.W_INNER, AdScore.W_DOMAIN, AdScore.W_PATH_STRONG, AdScore.W_PATH, AdScore.CAP_PATH, AdScore.W_QUERY, AdScore.CAP_QUERY, AdScore.W_POST, AdScore.MEDIA_DROP)
        val sc = "{\"host\":" + jsonList(AdScore.HOST_LIST.sorted()) + ",\"ps\":" + jsonList(AdScore.PATH_STRONG_LIST.sorted()) +
            ",\"p\":" + jsonList(AdScore.PATH_LIST.sorted()) + ",\"q\":" + jsonList(AdScore.QUERY_LIST.sorted()) +
            ",\"m\":" + jsonList(AdScore.MEDIA_LIST.sorted()) + ",\"w\":" + w.joinToString(",", "[", "]") + ",\"block\":" + (if (scoreAktif) AdScore.BLOCK else 101) + "}"
        return "{\"lab\":" + jsonList(if (tangan) BlockPolicy.TRACK_LABELS.sorted() else emptyList()) +
            ",\"nev\":[" + jsonList(ListParser.NEVER.sorted()) + "," + jsonList(ListParser.NEVER_EXACT.sorted()) + "]" +
            ",\"sc\":" + sc +
            ",\"rum\":" + jsonList(if (tangan) BlockPolicy.RUM_HOSTS.sorted() else emptyList()) +
            ",\"own\":[" + jsonList(if (tangan) BlockPolicy.OWN_AD_TAIL.sorted() else emptyList()) + "," + jsonList(if (tangan) BlockPolicy.OWN_AD_PART.sorted() else emptyList()) + "]" +
            ",\"qp\":" + (if (tangan) BlockPolicy.QUERY_PAIRS else emptyList()).joinToString(",", "[", "]") { jsonList(listOf(it.first, it.second)) } +
            ",\"plat\":" + jsonList(BlockPolicy.platforms().sorted()) + ",\"sld\":" + jsonList(NF_SLD) + ",\"sldId\":" + jsonList(NF_SLD_ID) + "}"
    }

    private val nfRulesJson: String by lazy { rulesJson(true, true) }
    private val nfRulesJsonStandar: String by lazy { rulesJson(false, true) }
    private val nfRulesJsonTes: String by lazy { rulesJson(true, false) }

    /**
     * v0.36.408 (adblock adaptif 2c): aturan PATH dari repo dan pengguna ([AdRules.allPaths]) untuk penggagal transport. Berubah tiap aturan
     * diubah (beda dari [rulesJson] yang konstanta), jadi disisipkan terpisah dan identitas daftarnya ikut kunci cache [netFailJs].
     * Sudah huruf kecil, tanpa spasi/`?`/`#` ([AdRules.cleanPath]); diurut supaya JSON stabil.
     */
    internal fun rulePathsJson(paths: List<String>): String = jsonList(paths.sorted())

    /**
     * Perakit murni [NETFAIL_JS] + [Scriptlets.JS]. `__RPATHS__` diganti TERAKHIR di antara penanda [NETFAIL_JS]: isinya dari pengguna, jadi teks yang kebetulan menyerupai penanda lain
     * (`__HOSTS__`, dst.) tidak boleh ikut diganti oleh penggantian sesudahnya. JSON host-path dan ekor path diterima sebagai parameter
     * (bukan dibaca dari [nfPathJson], yang memakai `JSONArray` dan tidak bisa dipanggil di unit test JVM).
     */
    internal fun assembleNetFail(
        hostsJson: String, hostPathJson: String, tailsJson: String, rulePathsJson: String,
        scriptletsJson: String = "[]", // v0.36.447: tanpa situs bertanda = nol aturan (dulu WOD di semua situs)
        scoreAktif: Boolean = true,
        tangan: Boolean = true,
    ): String =
        NETFAIL_JS.replace("__HOSTS__", hostsJson)
            .replace("__HP__", if (tangan) hostPathJson else "[]")
            .replace("__TAILS__", if (tangan) tailsJson else "[[],[]]")
            .replace("__RULES__", if (!tangan) nfRulesJsonTes else if (scoreAktif) nfRulesJson else nfRulesJsonStandar)
            .replace("__RPATHS__", rulePathsJson) +
            // v0.36.442: mesin scriptlet ([Scriptlets]) ditempel SESUDAH semua penggantian di atas (dan memakai `__dumulChal` dari awal NETFAIL_JS), jadi
            // teks pengguna di path aturan tidak bisa menyentuh penandanya dan daftar entri skrip frame tidak bertambah
            Scriptlets.JS.replace("__SLET__", scriptletsJson)

    // cadangan skrip penggagal fetch: dibangun ulang hanya kalau salah satu daftarnya diganti (dibaca dari utas utama)
    private var nfHosts: Set<String>? = null
    private var nfExtra: Set<String>? = null
    private var nfRules: Set<String>? = null
    private var nfRulePaths: List<String>? = null
    private var nfWod: Set<String>? = null
    private var nfSlets: List<String>? = null
    private var nfYoutube: Boolean? = null
    private var nfScore: Boolean? = null
    private var nfTangan: Boolean? = null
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
        val rp = env.rulePaths()
        val wd = env.wod() // v0.36.447: situs bertanda spam popup; hanya mesin scriptlet yang membacanya
        val us = env.scriptlets() // v0.36.454: scriptlet pengguna; juga hanya dibaca mesin scriptlet
        val yt = env.youtubeAds // v0.36.502: saklar opt-in iklan YouTube; juga hanya dibaca mesin scriptlet
        val sc = env.scoreAktif
        val tg = env.aturanTangan
        if (h !== nfHosts || ex !== nfExtra || ru !== nfRules || rp !== nfRulePaths || wd !== nfWod || us !== nfSlets || yt !== nfYoutube || sc !== nfScore || tg !== nfTangan) {
            val arr = JSONArray()
            for (x in netFailHosts(h, ru, ex)) arr.put(x)
            nfJs = assembleNetFail(arr.toString(), nfPathJson.first, nfPathJson.second, rulePathsJson(rp), Scriptlets.json(Scriptlets.merge(Scriptlets.adaptive(wd) + Scriptlets.youtubeAds(yt), Scriptlets.userRules(us))), sc, tg)
            nfHosts = h
            nfExtra = ex
            nfRules = ru
            nfRulePaths = rp
            nfWod = wd
            nfSlets = us
            nfYoutube = yt
            nfScore = sc
            nfTangan = tg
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
        net: String, allowJson: String, cosmetic: Boolean, diagNet: Boolean, sweep: Boolean, workerGuard: Boolean, wsGuard: Boolean = false, rumGuard: Boolean = false,
        keepJson: String = "", aturanTangan: Boolean = true,
    ): List<ScriptEntry> {
        val any = setOf("*")
        // v0.36.433: pengecualian sembunyi hanya ditulis kalau ada (kosong = awalan sama persis dengan sebelumnya)
        val pre = "window.__dumulAdAllow=$allowJson;" + (if (keepJson.isEmpty()) "" else "window.__dumulKeep=$keepJson;" + AdCosmeticScripts.KEEP_FN_JS)
        val out = ArrayList<ScriptEntry>(FRAME_NAMES.size)
        out.add(ScriptEntry(FRAME_NETFAIL, pre + "window.__dumulWG=" + workerGuard + ";" + (if (wsGuard) "window.__dumulWSG=true;" else "") + (if (rumGuard) "window.__dumulRUM=true;" else "") + net, any)) // v0.36.81: fetch ke host iklan gagal sungguhan
        if (cosmetic) {
            out.add(ScriptEntry(FRAME_PUSH, pre + PUSH_JS.replace("__TYPING__", if (aturanTangan) "true" else "false"), any, PUSH_STOP))
            if (aturanTangan) out.add(ScriptEntry(FRAME_FB_BOX, pre + FB_BOX_JS, any, FB_BOX_STOP)) // v0.36.72: kotak kosong sisa iklan di Facebook
            if (aturanTangan) out.add(ScriptEntry(FRAME_FB_APPBAR, pre + FB_APPBAR_JS, any, FB_APPBAR_STOP)) // v0.36.93: ajakan "Buka aplikasi" Facebook
        }
        if (diagNet) out.add(ScriptEntry(FRAME_DIAGNET, DIAGNET_JS, any)) // v0.36.85: pencatat panggilan JS (diagnostik)
        if (sweep) out.add(ScriptEntry(FRAME_SWEEP, pre + SWEEP_JS.replace("__PENANDA__", if (aturanTangan) "true" else "false"), any, SWEEP_STOP)) // v0.36.67: penyapu punya saklar sendiri, tidak bergantung saklar CSS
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
        val wsGuard = env.wsGuard
        val rumGuard = env.rumGuard
        val flags = (if (cosmetic) 1 else 0) or (if (diagNet) 2 else 0) or (if (sweep) 4 else 0) or (if (workerGuard) 8 else 0) or (if (wsGuard) 16 else 0) or (if (rumGuard) 32 else 0) or (if (env.aturanTangan) 64 else 0)
        val kp = env.keep()
        val c = frameCache
        if (c != null && c.net === net && c.allow === a && c.keep === kp && c.flags == flags) return c.out
        val out = buildFrameEntries(net, JSONArray(a.sorted()).toString(), cosmetic, diagNet, sweep, workerGuard, wsGuard, rumGuard, keepJson(kp), env.aturanTangan)
        frameCache = FrameCache(net, a, kp, flags, out)
        return out
    }

    /** v0.36.433: pengecualian sebagai objek JSON {host:[kunci]} untuk awalan skrip; kosong ("") kalau tidak ada. */
    internal fun keepJson(m: Map<String, Set<String>>): String {
        if (m.isEmpty()) return ""
        val o = JSONObject()
        for ((h, ks) in m.toSortedMap()) o.put(h, JSONArray(ks.sorted()))
        return o.toString()
    }

    /** v0.36.115: hasil [frameEntries] terakhir beserta masukannya; objek tak berubah, diganti utuh. */
    private class FrameCache(val net: String, val allow: Set<String>, val keep: Map<String, Set<String>>, val flags: Int, val out: List<ScriptEntry>)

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
