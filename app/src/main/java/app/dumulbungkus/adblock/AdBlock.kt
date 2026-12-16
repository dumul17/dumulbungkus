package app.dumulbungkus.adblock

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.storage.BrowserPrefs
import app.dumulbungkus.browser.MediaSniffer
import app.dumulbungkus.browser.NetLog
import app.dumulbungkus.R
import app.dumulbungkus.browser.ScriptEntry
import app.dumulbungkus.browser.ScriptRegistry
import app.dumulbungkus.extract.SourceRouter
import org.json.JSONArray
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.17: adblock ringan untuk browser mini ([BrowserActivity]), berdasarkan daftar host ([R.raw.adhosts]), bukan EasyList.
 *
 * - Yang diblokir: permintaan sumber daya (skrip, gambar, iframe, XHR) ke host iklan atau pelacak, dibalas kosong lewat
 *   `shouldInterceptRequest`; navigasi halaman utama yang dilempar situs ke host iklan (redirect, popunder); dan popup baru
 *   ke host iklan. Alamat yang diketik atau diketuk user sendiri ([BrowserActivity.go]) tidak pernah diblokir.
 * - Cocok juga dengan semua subdomain host di daftar. Host yang satu situs dengan halaman yang sedang dibuka tidak diblokir.
 * - v0.36.28: selain memblokir permintaan, elemen iklan yang tersisa (slot kosong, banner dari situs sendiri) disembunyikan dengan
 *   CSS `display:none` ([cosmeticJs], aturan dari [R.raw.adcss]: `##selektor` untuk semua situs, `situs.com##selektor` per situs).
 *   Punya saklar sendiri ([setCosmetic]) karena lebih mungkin salah sembunyi daripada blokir host. Halaman link share yang dikenal
 *   ekstraktor ([SourceRouter]) tidak disentuh.
 * - Bisa dimatikan total ([setEnabled]) atau per situs ([setAllowed]) lewat menu browser, untuk situs yang rusak karenanya.
 * - Iklan yang diblokir tidak pernah masuk daftar Temuan, karena pemblokiran terjadi sebelum pengintai media.
 *
 * - v0.36.44: daftar tambahan yang diunduh di app ([updateExtra], bawaan Peter Lowe, disimpan di filesDir) dipakai bersama daftar bawaan.
 *   Aman dari bentrok: host penting ([NEVER]) dibuang dari daftar unduhan, dan permintaan yang dikenali pengintai sebagai media
 *   ([shouldBlock] parameter media) hanya diblokir oleh daftar bawaan yang disaring tangan, tidak oleh daftar unduhan.
 *
 * Pengaturan disimpan di SharedPreferences yang sama dengan riwayat browser. Hanya dibaca/diubah dari utas utama; [shouldBlock]
 * aman dipanggil dari utas WebView karena hanya membaca nilai yang `@Volatile`.
 */
object AdBlock {
    private const val KEY_ON = "adblock"
    private const val KEY_ALLOW = "adblock_allow"
    private const val KEY_CSS = "adblock_css"
    private const val KEY_GUARD = "adblock_nav_guard"
    private const val KEY_SWEEP = "adblock_sweep"
    private const val KEY_EMPTY = "adblock_empty_mode"
    private const val KEY_STRICT = "adblock_strict_video"
    private const val KEY_DIAGNET = "adblock_diag_net"
    private const val KEY_WGUARD = "adblock_worker_guard"

    @Volatile
    private var hosts: Set<String> = emptySet()

    /** v0.36.44: host dari daftar unduhan ([updateExtra]); kosong kalau belum pernah diperbarui. */
    @Volatile
    private var extra: Set<String> = emptySet()

    val extraCount: Int get() = extra.size

    @Volatile
    var enabled = true
        private set

    @Volatile
    private var allow: Set<String> = emptySet()

    /** v0.36.28: sembunyikan elemen iklan dengan CSS (saklar sendiri; ikut mati kalau [enabled] mati). */
    @Volatile
    var cosmetic = true
        private set

    /**
     * v0.36.67: sapu iklan otomatis ([SWEEP_JS]): menyembunyikan elemen yang berciri iklan walau tidak ada di daftar mana pun
     * (iframe pihak ketiga berukuran baku iklan, penanda iklan baku, label "Ad"/"Sponsored", lapisan layar penuh tanpa isi).
     * Saklar sendiri dan BAWAANNYA MATI, karena lebih mungkin salah sembunyi daripada daftar. Hanya halaman utama, murni tampilan.
     */
    @Volatile
    var sweep = false
        private set

    /**
     * v0.36.71: cara menjawab permintaan iklan milik situs itu sendiri ([AdRules.emptyHit]), mis. `pornhub.com/_xa/ads` (preroll).
     * 0 = mati (bawaan), 1 = 204, 2 = 404, 3 = JSON `[]`, 4 = JSON `{}`. Bentuk jawaban yang diterima pemutar situs berbeda-beda,
     * jadi dibuat bisa diganti dari panel Adblock.
     */
    @Volatile
    var emptyMode = 0
        private set

    /**
     * v0.36.84: blokir SDK iklan video Google IMA (`imasdk.googleapis.com`) di halaman pihak lain. Bawaan MATI: SDK yang sama
     * dipakai banyak pemutar video untuk memuat video itu sendiri, jadi memblokirnya bisa membuat pemutar macet. Nyalakan kalau
     * preroll yang mengganggu. Ikut mati kalau situsnya diizinkan lewat "Izinkan iklan di situs ini".
     */
    @Volatile
    var strictVideo = false
        private set

    /**
     * v0.36.85: pencatat panggilan JS untuk diagnosis ([DIAGNET_JS]): Worker, SharedWorker, sendBeacon, XHR, fetch, WebSocket, src/href
     * yang diset skrip. Dicatat ke log jaringan sebagai baris "JS ..." (lewat console). Bawaan MATI, murni untuk mencari tahu
     * permintaan yang tidak pernah sampai ke [shouldInterceptRequest].
     */
    @Volatile
    var diagNet = false
        private set

    /**
     * v0.36.86: fetch di dalam Web Worker (blob:) ikut digagalkan untuk host iklan, seperti [NETFAIL_JS] untuk halaman. Permintaan
     * dari worker SUDAH diblokir di jaringan, tapi balasan 200 kosongnya membuat fetch-nya "berhasil" di mata skrip (alat tes
     * menghitungnya bocor). Cara kerja: `new Worker(blob:...)` dibungkus blob kecil yang memuat penggagal fetch lalu `importScripts`
     * blob aslinya. Worker modul dan worker non-blob tidak disentuh. Bawaan MATI (eksperimental).
     */
    @Volatile
    var workerGuard = false
        private set

    /** v0.36.50: tahan pengalihan halaman utama dari skrip tepat setelah ketukan yang bukan pada tautan ([shouldHoldNav]). */
    @Volatile
    var navGuard = true
        private set

    /** Selektor untuk semua situs dan per situs (kunci = domain, cocok juga dengan subdomainnya). */
    @Volatile
    private var cssGlobal: List<String> = emptyList()

    @Volatile
    private var cssSite: Map<String, List<String>> = emptyMap()

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        val p = BrowserPrefs.sp(ctx)
        enabled = p.getBoolean(KEY_ON, true)
        cosmetic = p.getBoolean(KEY_CSS, true)
        navGuard = p.getBoolean(KEY_GUARD, true)
        sweep = p.getBoolean(KEY_SWEEP, false)
        strictVideo = p.getBoolean(KEY_STRICT, false)
        diagNet = p.getBoolean(KEY_DIAGNET, false)
        workerGuard = p.getBoolean(KEY_WGUARD, false)
        emptyMode = p.getInt(KEY_EMPTY, 0).coerceIn(0, 4)
        allow = try {
            val a = JSONArray(p.getString(KEY_ALLOW, null) ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        if (hosts.isEmpty()) {
            hosts = try {
                ctx.resources.openRawResource(R.raw.adhosts).bufferedReader().useLines { lines ->
                    lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
                }
            } catch (_: Exception) {
                emptySet() // daftar tidak terbaca: adblock diam, browser tetap jalan
            }
        }
        AdRules.load(ctx)
        // v0.36.108: daftar unduhan dibaca di latar (bisa ratusan ribu baris); halaman pertama yang terbuka sebelum selesai
        // hanya memakai daftar bawaan, sesudahnya penuh. Satu pembaca saja pada satu waktu.
        if (extra.isEmpty() && !extraTried && loadingExtra.compareAndSet(false, true)) {
            extraTried = true // v0.36.109: daftar memang kosong (belum pernah diunduh) = tidak dibaca lagi tiap load()
            val app = ctx.applicationContext
            Thread {
                try {
                    val read = readExtra(app)
                    if (extra.isEmpty()) extra = read // pembaruan yang selesai lebih dulu tidak ditimpa
                } finally {
                    loadingExtra.set(false)
                }
            }.start()
        }
        if (cssGlobal.isEmpty() && cssSite.isEmpty()) loadCss(ctx)
    }

    // ---------- daftar tambahan yang diunduh (v0.36.44) ----------

    private const val EXTRA_FILE = "adhosts-extra.txt"
    private const val EXTRA_URL = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext"
    private const val EXTRA_MAX = 200_000

    /** v0.36.92: daftar domain ABPindo (sintaks Adblock Plus; hanya aturan `||host^` polos yang dipakai, lihat [parseAbpHostLine]). */
    private const val ABPINDO_FILE = "adhosts-abpindo.txt"
    private const val ABPINDO_URL = "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt"

    /** Domain yang tidak boleh diblokir daftar unduhan (beserta semua subdomainnya): TeraBox, Google, dan CDN umum. */
    private val NEVER = listOf(
        "terabox.com", "1024tera.com", "teraboxapp.com", "4funbox.com", "mirrobox.com", "nephobox.com", "momerybox.com",
        "tibibox.com", "1024terabox.com", "terasharelink.com", "google.com", "googleusercontent.com", "gstatic.com",
        "googlevideo.com", "youtube.com", "ytimg.com", "facebook.com", "fbcdn.net", "github.com", "githubusercontent.com",
        "jsdelivr.net", "cloudflare.com", "cdnjs.cloudflare.com",
    )

    /** Domain induk CDN besar: hanya dirinya sendiri yang dibuang (subdomain spesifik di daftar iklan tetap dipakai). */
    private val NEVER_EXACT = setOf("cloudfront.net", "amazonaws.com", "fastly.net", "akamaihd.net", "akamaized.net", "azureedge.net")

    private val WHITESPACE = Regex("\\s+")

    /**
     * Satu baris format hosts ("0.0.0.0 host", "127.0.0.1 host", atau host saja) jadi host, atau null kalau tidak layak dipakai.
     * v0.36.121: internal (bukan private) supaya parser-nya bisa diuji unit test; perilaku tidak berubah.
     */
    internal fun parseHostLine(raw: String): String? {
        val line = raw.trimStart('\uFEFF').substringBefore('#').trim().lowercase() // v0.36.122: BOM di awal berkas tidak menggugurkan baris pertama
        if (line.isEmpty()) return null
        val parts = line.split(WHITESPACE)
        val host = (if (parts.size >= 2 && (parts[0].first().isDigit() || parts[0].contains(':'))) parts[1] else parts[0]).removePrefix("www.")
        if (host == "localhost" || !host.contains('.') || host.contains('/') || host.contains(':')) return null
        if (host in NEVER_EXACT || NEVER.any { host == it || host.endsWith(".$it") }) return null
        // v0.36.107: satu baris `co.id` atau `github.io` dari daftar unduhan (atau yang rusak) tidak boleh mematikan semua subdomainnya
        if (!HostList.valid(host)) return null
        return host
    }

    /** v0.36.92: gabungan semua berkas daftar unduhan (Peter Lowe + ABPindo); yang belum pernah diunduh dilewati. */
    private fun readExtra(ctx: Context): Set<String> {
        val all = HashSet<String>()
        for (src in EXTRA_SOURCES) {
            try {
                val f = File(ctx.filesDir, src.file)
                if (f.exists()) f.bufferedReader().useLines { l -> l.mapNotNull { parseHostLine(it) }.forEach { all.add(it) } }
            } catch (_: Exception) {
            }
        }
        return all
    }

    /**
     * v0.36.92: satu baris ABP (`||host^`, `||host^$third-party`, `||host^$popup`) jadi host, atau null. Hanya aturan domain polos:
     * yang punya path, wildcard, pengecualian (`@@`), `domain=`, atau jenis permintaan tertentu ($script, $image, ...) dilewati,
     * karena app ini memblokir per host, bukan per jenis permintaan. Penyaring [NEVER] ikut lewat [parseHostLine].
     * v0.36.121: internal (bukan private) supaya parser-nya bisa diuji unit test; perilaku tidak berubah.
     */
    internal fun parseAbpHostLine(raw: String): String? {
        val line = raw.trimStart('\uFEFF').trim()
        if (!line.startsWith("||")) return null
        val end = line.indexOf('^')
        if (end < 3) return null
        val host = line.substring(2, end).lowercase()
        val rest = line.substring(end + 1)
        if (rest.isNotEmpty()) {
            if (!rest.startsWith("$")) return null // ada path setelah ^: aturan path, bukan host
            if (rest.substring(1).split(',').any { it.trim().lowercase() !in ABP_OPTS_OK }) return null
        }
        if (!ABP_HOST.matches(host)) return null
        return parseHostLine(host)
    }

    private val ABP_OPTS_OK = setOf("third-party", "3p", "popup")
    private val ABP_HOST = Regex("[a-z0-9][a-z0-9.-]*\\.[a-z0-9-]+")

    /** v0.36.92: satu sumber daftar host unduhan: berkas sendiri di filesDir, pembaca baris sendiri, dan batas bawah jumlah host. */
    private class ExtraSource(val name: String, val url: String, val file: String, val min: Int, val parse: (String) -> String?)

    private val EXTRA_SOURCES = listOf(
        ExtraSource("Peter Lowe", EXTRA_URL, EXTRA_FILE, 500) { parseHostLine(it) },
        ExtraSource("ABPindo", ABPINDO_URL, ABPINDO_FILE, 300) { parseAbpHostLine(it) },
    )

    /** v0.36.92: catatan sumber yang gagal pada pembaruan terakhir yang tetap berhasil sebagian (null = semua beres). */
    @Volatile
    var updateWarning: String? = null

    /**
     * Unduh daftar host iklan ([EXTRA_SOURCES]: Peter Lowe dan ABPindo) dan pakai mulai sekarang. Jalan di utas latar; [onDone] dipanggil
     * di utas utama dengan jumlah host gabungan (berhasil) atau pesan galat. v0.36.92: tiap sumber berdiri sendiri; yang gagal tidak
     * menghapus daftar lamanya, dan selama satu sumber berhasil hasilnya tetap dipakai ([updateWarning] mencatat yang gagal).
     */
    fun updateExtra(ctx: Context, onDone: (Int?, String?) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        // v0.36.107: dua ketukan beruntun tidak boleh menjalankan dua pembaruan yang menulis berkas yang sama
        if (!updating.compareAndSet(false, true)) {
            main.post { onDone(null, "pembaruan sedang berjalan") }
            return
        }
        Thread {
            try {
                val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
                val errors = ArrayList<String>()
                var okAny = false
                for (src in EXTRA_SOURCES) {
                    try {
                        saveHosts(app, src, fetchHosts(client, src))
                        okAny = true
                    } catch (e: Exception) {
                        errors.add("${src.name}: ${e.message ?: "gagal"}")
                    }
                }
                if (okAny) {
                    extra = readExtra(app)
                    updateWarning = errors.takeIf { it.isNotEmpty() }?.joinToString("; ")
                    main.post { onDone(extra.size, null) }
                } else {
                    main.post { onDone(null, errors.joinToString("; ")) }
                }
            } catch (t: Throwable) {
                main.post { onDone(null, t.message ?: t.javaClass.simpleName) }
            } finally {
                updating.set(false)
            }
        }.start()
    }

    private val updating = java.util.concurrent.atomic.AtomicBoolean(false)
    private val loadingExtra = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var extraTried = false

    private fun fetchHosts(client: OkHttpClient, src: ExtraSource): Set<String> {
        client.newCall(Request.Builder().url(src.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val set = HashSet<String>()
            val body = r.body ?: throw java.io.IOException("kosong")
            // v0.36.107: daftar tidak dibaca tanpa batas (server salah atau diganti pihak lain bisa mengirim berkas raksasa)
            if (body.contentLength() > HostList.MAX_BYTES) throw java.io.IOException("daftar terlalu besar")
            HostList.capped(body.byteStream()).bufferedReader().useLines { lines ->
                for (l in lines) {
                    src.parse(l)?.let { set.add(it) }
                    if (set.size >= EXTRA_MAX) break
                }
            }
            if (set.size < src.min) throw java.io.IOException("daftar terlalu pendek (${set.size})")
            return set
        }
    }

    private fun saveHosts(app: Context, src: ExtraSource, set: Set<String>) {
        val tmp = File.createTempFile("${src.file}.", ".tmp", app.filesDir) // v0.36.107: nama unik per pembaruan
        try {
            tmp.bufferedWriter().use { w -> for (h in set.sorted()) w.appendLine(h) }
            if (!tmp.renameTo(File(app.filesDir, src.file))) throw java.io.IOException("gagal menyimpan")
        } finally {
            if (tmp.exists()) tmp.delete() // sisa kalau gagal; setelah rename sudah tidak ada
        }
    }

    /**
     * Baca [R.raw.adcss]: satu aturan per baris, `!` = komentar. `##selektor` berlaku di semua situs,
     * `a.com,b.com##selektor` hanya di situs itu. Hanya CSS biasa; aturan ala ABP yang butuh skrip (`:has-text`, `:xpath`, dst.)
     * dilewati. Tidak terbaca = tidak ada yang disembunyikan, browser tetap jalan.
     */
    private fun loadCss(ctx: Context) {
        try {
            val g = ArrayList<String>()
            val s = HashMap<String, MutableList<String>>()
            ctx.resources.openRawResource(R.raw.adcss).bufferedReader().useLines { lines ->
                for (raw in lines) {
                    val (domains, sel) = parseCssLine(raw) ?: continue
                    if (domains.isEmpty()) g.add(sel) else for (d in domains) s.getOrPut(d) { ArrayList<String>() }.add(sel)
                }
            }
            cssGlobal = g
            cssSite = s
        } catch (_: Exception) {
        }
    }

    /**
     * v0.36.121: satu baris [R.raw.adcss] jadi (daftar domain, selektor); domain kosong = semua situs. Null kalau barisnya
     * kosong, komentar `!`, bukan aturan `##`, selektornya kosong/berkurung kurawal, atau butuh skrip ([UNSUPPORTED]).
     * Diekstrak apa adanya dari [loadCss] supaya parser-nya bisa diuji unit test; perilaku tidak berubah.
     */
    internal fun parseCssLine(raw: String): Pair<List<String>, String>? {
        val line = raw.trim()
        if (line.isEmpty() || line.startsWith("!")) return null
        val i = line.indexOf("##")
        if (i < 0) return null
        val sel = line.substring(i + 2).trim()
        if (sel.isEmpty() || sel.contains('{') || sel.contains('}')) return null
        if (UNSUPPORTED.any { sel.contains(it) }) return null
        val domains = line.substring(0, i).split(',')
            .map { it.trim().lowercase().removePrefix("www.") }
            .filter { it.isNotEmpty() }
        return domains to sel
    }

    private val UNSUPPORTED = listOf(":-abp-", ":has-text(", ":xpath(", ":matches-", ":style(", ":remove(", ":contains(")

    /** v0.36.60: host penting yang tidak boleh diblokir aturan apa pun (daftar unduhan, repo, maupun pengguna). */
    fun isNever(host: String): Boolean = host in NEVER_EXACT || NEVER.any { host == it || host.endsWith(".$it") }

    /** Host tanpa "www." dan huruf kecil; kosong kalau alamatnya tidak punya host. */
    fun hostOf(url: String): String = hostOfUri(Uri.parse(url))

    /** v0.36.113: sama dengan [hostOf] untuk Uri yang sudah ada (mis. `WebResourceRequest.url`): tanpa Uri.parse ulang per permintaan. */
    fun hostOfUri(u: Uri): String = u.host.orEmpty().lowercase().removeSuffix(".").removePrefix("www.")

    /** v0.36.xx: satu situs = eTLD+1 yang sama ([Site]); transitif dan simetris, dan tidak tergantung nama subdomain halaman. */
    fun sameSite(a: String, b: String) = Site.same(a, b)

    /**
     * v0.36.59: potongan path yang khas jaringan iklan spanduk yang domainnya terus berganti (agtcmuohbt.in, playhubconnect.com, ...).
     * Dipakai hanya untuk permintaan ke situs lain dari halaman yang dibuka ([shouldBlock]).
     */
    private val PATH_HINTS = listOf(
        "/bn/alternative/", "/static/video/bn/", "/profile.min.js", "/adx/get/",
        "/solid.gif", "/chicken.gif", "/whob.gif", "/whoa.gif",
        "/ads/system/context.js", "/ads/system/adsbyyandex.js", // v0.36.81: Yandex Direct (host-nya juga melayani situs biasa)
    )

    /**
     * v0.36.81: berkas iklan baku yang dilayani situs ITU SENDIRI (bukan host iklan), jadi tidak kena daftar host maupun
     * [PATH_HINTS] (pihak ketiga saja). Hanya ujung path yang cocok persis, atau potongan nama spanduk iklan yang khas.
     * Situs yang rusak karenanya: Menu > Adblock > izinkan iklan di situs itu.
     */
    private val OWN_AD_TAIL = listOf("/pagead.js", "/adsbygoogle.js", "/widget/ads.js")
    private val OWN_AD_PART = listOf("_ads_banner.", "/ads_banner.")

    /**
     * v0.36.119: pencocok satu lintasan untuk [OWN_AD_PART] (contains) + [OWN_AD_TAIL] (endsWith)
     * (dibangun sekali; polanya tetap). Hasilnya sama persis dengan contains/endsWith per pola yang lama.
     */
    private val ownAdMatcher = PathMatcher(OWN_AD_PART, OWN_AD_TAIL)

    /** [p] = [LowPath.of]: berkas iklan baku milik situs sendiri. */
    private fun ownAdPath(p: LowPath.View): Boolean = ownAdMatcher.matches(p.text, p.end)

    /** [p] = [LowPath.of]: potongan path jaringan iklan (pihak ketiga) atau ujung path pelacak (v0.36.83). */
    private fun pathHit(p: LowPath.View): Boolean = pathMatcher.matches(p.text, p.end)

    // >>> v0.36.83 (pemblokiran pihak ketiga di luar daftar host)
    /**
     * v0.36.83: ujung path pelacak/iklan baku (cocok di AKHIR path, bukan potongan, supaya `/analytics/tr` tidak ikut menangkap
     * `/analytics/trends`). Hanya untuk permintaan ke situs LAIN dari halaman yang dibuka. Matomo/Piwik ikut: situs sering memuatnya
     * dari host sendiri-sendiri, jadi tidak bisa ditangkap daftar host.
     */
    private val TRACK_TAILS = listOf(
        "/analytics/collect", "/analytics/beacon", "/analytics/tr",
        "/ads/banner.js", "/pagead/gpt.js",
        "/matomo.js", "/matomo.php", "/piwik.js", "/piwik.php",
    )

    /** v0.36.119: pencocok satu lintasan [PATH_HINTS] (contains) + [TRACK_TAILS] (endsWith). */
    private val pathMatcher = PathMatcher(PATH_HINTS, TRACK_TAILS)

    /**
     * v0.36.83: pelacak yang hidup di host yang JUGA melayani produk biasa (jadi tidak masuk daftar host), diblokir per path:
     * Facebook Pixel (`connect.facebook.net/.../fbevents.js`, `facebook.com/tr`), Pinterest Tag (`s.pinimg.com/ct/`), Reddit Pixel
     * (`redditstatic.com/ads/`). SDK Facebook (`sdk.js`), gambar Pinterest, dan Reddit sendiri tidak tersentuh. [prefix] = path harus
     * diawali [pat] (termasuk query); kalau tidak, [pat] cukup ada di path.
     */
    private class HostPath(val host: String, val pat: String, val prefix: Boolean)

    private val HOST_PATH = listOf(
        HostPath("connect.facebook.net", "/fbevents.js", false),
        HostPath("facebook.com", "/tr/", true),
        HostPath("facebook.com", "/tr?", true),
        HostPath("s.pinimg.com", "/ct/", true),
        HostPath("redditstatic.com", "/ads/", true),
    )

    private fun hostPathHit(url: String, h: String): Boolean {
        var low: String? = null
        for (e in HOST_PATH) {
            if (!Site.under(h, e.host)) continue // v0.36.113: tanpa string sambungan per entri per permintaan
            val r = low ?: ("/" + url.substringAfter("://").substringAfter('/', "").substringBefore('#')).lowercase().also { low = it }
            if (if (e.prefix) r.startsWith(e.pat) else r.substringBefore('?').contains(e.pat)) return true
        }
        return false
    }

    /** Subdomain berawalan nama pelacak/iklan baku (`ads.x.com`, `track.x.com`, `pixel.x.com`, ...); harus subdomain, bukan `ads.com`. */
    private val TRACK_LABELS = setOf("ads", "adserver", "track", "tracking", "tracker", "pixel", "telemetry", "analytics")

    private fun trackLabel(h: String): Boolean {
        val i = h.indexOf('.')
        if (i < 3 || i > 9) return false // v0.36.113: label terpendek "ads" (3), terpanjang "telemetry"/"analytics" (9): selain itu pasti bukan
        return h.substring(0, i) in TRACK_LABELS && Site.isSub(h) && !isNever(h)
    }
    // <<< v0.36.83

    /**
     * true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. [media]: pengintai mengenali
     * permintaan ini sebagai media (video, playlist): hanya daftar bawaan yang boleh memblokirnya, supaya Temuan tidak kehilangan
     * video gara-gara daftar unduhan yang luas. [sub]: permintaan sumber daya halaman (bukan navigasi/popup); hanya itu yang kena
     * heuristik nama subdomain ([trackLabel]), supaya tautan yang diketuk ke mis. tracking.kurir.com tidak diblokir.
     */
    fun shouldBlock(url: String, pageHost: String, media: Boolean = false, sub: Boolean = false, host: String? = null): Boolean {
        if (!enabled) return false
        // v0.36.113: hot path: path huruf kecil dan host dihitung sekali per permintaan ([host] dari pemanggil kalau sudah ada)
        // v0.36.119: tanpa alokasi string baru kalau alamatnya sudah huruf kecil ([LowPath])
        val low = LowPath.of(url)
        // v0.36.81: berkas iklan baku milik situs sendiri (tidak lewat pemeriksaan "satu situs" di bawah)
        // hanya sumber daya halaman ([sub]): tautan yang diketuk user (navigasi/popup) ke path semacam ini tidak ditahan
        if (sub && ownAdPath(low) && (pageHost.isEmpty() || !isAllowed(pageHost))) return true
        val h = host ?: hostOf(url)
        // v0.36.59: pola path jaringan iklan yang berganti-ganti domain (hanya pihak ketiga); berlaku juga untuk media
        if (pathHit(low) || AdRules.pathHitLow(low.text, low.end)) {
            if (h.isNotEmpty() && (pageHost.isEmpty() || (!sameSite(h, pageHost) && !isAllowed(pageHost)))) return true
        }
        // v0.36.84: SDK iklan video IMA (mode ketat, hanya pihak ketiga)
        if (strictVideo && (h == "imasdk.googleapis.com" || h.endsWith(".imasdk.googleapis.com")) &&
            (pageHost.isEmpty() || (!sameSite(h, pageHost) && !isAllowed(pageHost)))
        ) return true
        // v0.36.83: pelacak per path di host campuran, dan subdomain bernama ads./track./pixel./...; hanya pihak ketiga
        if (h.isNotEmpty() && (hostPathHit(url, h) || (sub && !media && trackLabel(h))) &&
            (pageHost.isEmpty() || (!sameSite(h, pageHost) && !isAllowed(pageHost)))
        ) return true
        // v0.36.60: aturan dari repo ([AdRules]) dan dari pengguna ("Tandai iklan"): berlaku juga untuk media, karena disaring tangan
        // v0.36.113: tiga daftar host dicek dalam SATU penelusuran induk domain (dulu tiga kali)
        if (h.isEmpty() || !hostListed(h, media)) return false
        if (pageHost.isNotEmpty()) {
            if (sameSite(h, pageHost)) return false // situsnya sendiri
            if (isAllowed(pageHost)) return false
        }
        return true
    }

    /**
     * v0.36.113: [h] atau salah satu induk domainnya ada di aturan ([AdRules]), daftar bawaan [hosts], atau (kecuali [media]) daftar
     * unduhan [extra]. Sama dengan tiga [inSet] terpisah yang di-OR, tapi satu penelusuran dan satu rangkaian substring.
     */
    private fun hostListed(h: String, media: Boolean): Boolean {
        val a = AdRules.allHosts()
        val b = hosts
        val c: Set<String> = if (media) emptySet() else extra
        if (a.isEmpty() && b.isEmpty() && c.isEmpty()) return false
        var x = h
        while (true) {
            if (x in a || x in b || x in c) return true
            val i = x.indexOf('.')
            if (i < 0) return false
            val rest = x.substring(i + 1)
            if (rest.indexOf('.') < 0) return false // berhenti sebelum tingkat teratas, seperti inSet
            x = rest
        }
    }

    /** Balasan kosong untuk permintaan yang diblokir (objek baru tiap kali: aliran datanya sekali pakai). */
    fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    private val MEDIA_EXT = setOf("mp4", "m3u8", "mpd", "webm", "m4s", "ts", "mp3", "m4a", "aac", "mov", "mkv")

    /**
     * v0.36.70: balasan untuk permintaan yang diblokir. Media (video preroll, segmen) dibalas 404, bukan 200 kosong: pemutar situs
     * yang menunggu iklan prerollnya (mis. pre_videos di Pornhub) langsung tahu iklannya gagal dan lanjut ke video asli,
     * tidak menggantung di buffer. Selain media tetap [emptyResponse].
     */
    fun blockedResponse(url: String): WebResourceResponse {
        val ext = url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase()
        if (ext !in MEDIA_EXT) return emptyResponse()
        return WebResourceResponse("text/plain", "UTF-8", 404, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Iklan diizinkan di situs [host] (atau induk domainnya yang ada di daftar izin). */
    fun isAllowed(host: String): Boolean {
        var h = host
        while (true) {
            if (h in allow) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    /** Izinkan ([on] = true) atau blokir lagi iklan di situs [host]. */
    fun setAllowed(ctx: Context, host: String, on: Boolean) {
        val next = allow.toMutableSet()
        if (on) next.add(host) else next.removeAll { host == it || host.endsWith(".$it") }
        allow = next
        val a = JSONArray()
        for (h in next.sorted()) a.put(h)
        BrowserPrefs.sp(ctx).edit().putString(KEY_ALLOW, a.toString()).apply()
    }

    fun setEmptyMode(ctx: Context, mode: Int) {
        emptyMode = mode.coerceIn(0, 4)
        BrowserPrefs.sp(ctx).edit().putInt(KEY_EMPTY, emptyMode).apply()
    }

    /** v0.36.71: permintaan milik situs sendiri yang harus dijawab kosong ([emptyMode] bukan 0, situs tidak diizinkan, aturan cocok). */
    fun answersEmpty(url: String, pageHost: String, host: String? = null): Boolean {
        if (!enabled || emptyMode == 0 || pageHost.isEmpty() || isAllowed(pageHost)) return false
        if (!sameSite(host ?: hostOf(url), pageHost)) return false
        return AdRules.emptyHit(pageHost, url)
    }

    /** Jawaban untuk [answersEmpty] sesuai [emptyMode]. */
    fun answerEmpty(): WebResourceResponse =
        when (emptyMode) {
            1 -> WebResourceResponse("text/plain", "UTF-8", 204, "No Content", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            2 -> WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", emptyMap(), ByteArrayInputStream(ByteArray(0)))
            3 -> WebResourceResponse("application/json", "UTF-8", 200, "OK", emptyMap(), ByteArrayInputStream("[]".toByteArray()))
            else -> WebResourceResponse("application/json", "UTF-8", 200, "OK", emptyMap(), ByteArrayInputStream("{}".toByteArray()))
        }

    fun setNavGuard(ctx: Context, on: Boolean) {
        navGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_GUARD, on).apply()
    }

    fun setSweep(ctx: Context, on: Boolean) {
        sweep = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_SWEEP, on).apply()
    }

    fun setStrictVideo(ctx: Context, on: Boolean) {
        strictVideo = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_STRICT, on).apply()
    }

    fun setWorkerGuard(ctx: Context, on: Boolean) {
        workerGuard = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_WGUARD, on).apply()
    }

    fun setDiagNet(ctx: Context, on: Boolean) {
        diagNet = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_DIAGNET, on).apply()
    }

    private var swInstalled = false

    /**
     * v0.36.85: permintaan yang dibuat Service Worker tidak lewat [WebViewClient.shouldInterceptRequest] halaman, jadi iklan
     * dan pelacak dari sana lolos dan tidak tercatat. Pencegat khusus ini memakai aturan [shouldBlock] yang sama dan mencatat
     * ke [NetLog] dengan awalan "SW". Satu kali per proses; tanpa dukungan WebView-nya tidak berbuat apa-apa.
     */
    fun installServiceWorker() {
        if (swInstalled) return
        swInstalled = true
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) ||
                !WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)
            ) return
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? {
                    val u = request.url.toString()
                    val ref = request.requestHeaders?.get("Referer").orEmpty()
                    val ph = if (ref.isNotEmpty()) hostOf(ref) else ""
                    val block = shouldBlock(u, ph, MediaSniffer.classify(u) != null, sub = true)
                    NetLog.add("SW " + request.method.orEmpty(), u, false, block)
                    return if (block) blockedResponse(u) else null
                }
            })
        } catch (_: Throwable) {
        }
    }

    fun setCosmetic(ctx: Context, on: Boolean) {
        cosmetic = on
        BrowserPrefs.sp(ctx).edit().putBoolean(KEY_CSS, on).apply()
    }

    /**
     * Skrip yang memasang CSS penyembunyi iklan di halaman [pageUrl], atau null kalau tidak perlu: adblock atau saklar CSS mati,
     * situs diizinkan, link share yang dikenal ekstraktor, atau tidak ada aturan untuk situs ini. Dijalankan dari
     * `evaluateJavascript` (aman dipasang berulang: sekali per dokumen). Hanya halaman utama, tidak masuk ke iframe.
     */
    fun cosmeticJs(pageUrl: String): String? {
        if (!enabled || !pageUrl.startsWith("http", ignoreCase = true)) return null
        val host = hostOf(pageUrl)
        if (host.isEmpty() || isAllowed(host) || SourceRouter.match(pageUrl) != null) return null
        val sweepJs = if (sweep) SWEEP_JS else "" // v0.36.67
        if (!cosmetic) return sweepJs.ifEmpty { null }
        // v0.36.115: halaman yang sama minta skrip ini tiga kali berturut-turut (onPageStarted, onPageCommitVisible, onPageFinished);
        // hasil terakhir dipakai ulang selama host, saklar sapuan, dan semua sumber aturan masih objek yang sama.
        // `rid` dibaca SEBELUM aturan dipakai: kalau aturan berganti di tengah jalan, hasilnya tercatat dengan penanda lama dan
        // dibangun ulang di panggilan berikutnya (tidak pernah ada hasil lama di bawah penanda baru).
        val rid = AdRules.snapshotId()
        val g = cssGlobal
        val s = cssSite
        val c = cosmCache
        if (c != null && c.host == host && c.sweep == sweep && c.rules === rid && c.global === g && c.site === s) return c.out
        val sel = ArrayList<String>(g)
        for ((d, l) in s) if (host == d || host.endsWith(".$d")) sel.addAll(l)
        sel.addAll(AdRules.css(host)) // v0.36.60: aturan dari repo dan dari "Tandai iklan"
        val out = if (sel.isEmpty()) {
            PUSH_JS + FB_BOX_JS + FB_APPBAR_JS + sweepJs // tidak ada aturan CSS untuk situs ini, pemburu tetap jalan
        } else {
            // satu aturan per selektor: selektor yang salah tulis hanya menggugurkan dirinya, bukan seluruh daftar
            val css = sel.joinToString("") { "$it{display:none!important}" }
            COSMETIC_JS.replace("__CSS__", JSONObject.quote(css)) + PUSH_JS + FB_BOX_JS + FB_APPBAR_JS + sweepJs
        }
        cosmCache = CosmCache(host, sweep, rid, g, s, out)
        return out
    }

    /** v0.36.115: hasil [cosmeticJs] terakhir beserta masukan yang membentuknya; objek tak berubah, diganti utuh (aman dari utas mana pun). */
    private class CosmCache(
        val host: String,
        val sweep: Boolean,
        val rules: Any,
        val global: List<String>,
        val site: Map<String, List<String>>,
        val out: String,
    )

    @Volatile
    private var cosmCache: CosmCache? = null

    // ---------- pemburu di semua frame (v0.36.48) ----------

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
     * v0.36.81: balasan 200 kosong dari [shouldInterceptRequest] membuat `fetch(url, {mode:'no-cors'})` BERHASIL di mata halaman,
     * padahal permintaannya sudah kita tahan. Alat tes adblock (adblock.turtlecute.org, superadblocktest.com) menghitung
     * "diblokir" hanya kalau fetch GAGAL, jadi semua host terhitung lolos. Skrip ini (hanya frame teratas) membuat fetch ke host
     * di daftar gagal dengan TypeError("Failed to fetch"), persis perilaku adblock lain. Mengikuti aturan yang sama dengan
     * [shouldBlock]: situs sendiri dan situs yang diizinkan tidak disentuh, berkas media dilewati. Daftar tambahan unduhan ikut
     * kalau tidak lebih dari [NETFAIL_EXTRA_MAX] host (supaya skrip tidak membengkak).
     */
    private fun netFailJs(): String {
        val h = hosts
        val ex = extra
        val ru = AdRules.allHosts()
        if (h !== nfHosts || ex !== nfExtra || ru !== nfRules) {
            val all = HashSet<String>(h.size + ru.size + 64)
            all.addAll(h)
            all.addAll(ru)
            if (ex.size <= NETFAIL_EXTRA_MAX) all.addAll(ex)
            val arr = JSONArray()
            for (x in all.sorted()) arr.put(x)
            nfJs = NETFAIL_JS.replace("__HOSTS__", arr.toString())
                .replace("__HP__", nfPathJson.first)
                .replace("__TAILS__", nfPathJson.second)
            nfHosts = h
            nfExtra = ex
            nfRules = ru
        }
        return nfJs
    }

    private const val DIAGNET_JS = """
(function () {
  try {
    if (window.__dumulDiagNet) return;
    window.__dumulDiagNet = 1;
    var seen = {}, n = 0;
    var abs = function (u) { try { return new URL(String(u), location.href).href; } catch (e) { return String(u); } };
    var log = function (k, u, extra) {
      try {
        var s = (u && u.url) ? u.url : u;
        var a = abs(s);
        var key = k + '|' + a;
        if (seen[key] || n > 300) return;
        seen[key] = 1;
        n++;
        console.debug('__dumul|' + k + (window.top === window ? '' : ' (frame)') + '|' + a.slice(0, 300) + (extra ? '|' + extra : ''));
      } catch (e) {}
    };
    var peek = function (k, u) {
      try {
        var s = abs(u);
        if (s.indexOf('blob:') === 0 || s.indexOf('data:') === 0) {
          fetch(s).then(function (r) { return r.text(); }).then(function (t) {
            log(k + ' isi', s.slice(0, 40), t.replace(/\s+/g, ' ').slice(0, 300));
          }).catch(function () {});
        }
      } catch (e) {}
    };
    ['Worker', 'SharedWorker'].forEach(function (nm) {
      var O = window[nm];
      if (typeof O !== 'function') return;
      var W = function (u, o) { log(nm, u); peek(nm, u); return new O(u, o); };
      W.prototype = O.prototype;
      window[nm] = W;
    });
    try {
      var sw = navigator.serviceWorker, oR = sw && sw.register;
      if (oR) sw.register = function (u) { log('SW.register', u); return oR.apply(this, arguments); };
    } catch (e) {}
    try {
      var oB = navigator.sendBeacon;
      if (oB) navigator.sendBeacon = function (u) { log('beacon', u); return oB.apply(this, arguments); };
    } catch (e) {}
    try {
      var oO = XMLHttpRequest.prototype.open;
      XMLHttpRequest.prototype.open = function (m, u) { log('XHR ' + m, u); return oO.apply(this, arguments); };
    } catch (e) {}
    try {
      var oF = window.fetch;
      if (oF) window.fetch = function (i) { log('fetch', i); return oF.apply(this, arguments); };
    } catch (e) {}
    ['WebSocket', 'EventSource'].forEach(function (nm) {
      var O = window[nm];
      if (typeof O !== 'function') return;
      var W = function (u, p) { log(nm, u); return p === undefined ? new O(u) : new O(u, p); };
      W.prototype = O.prototype;
      window[nm] = W;
    });
    var hook = function (C, prop) {
      try {
        var P = window[C] && window[C].prototype;
        var d = P && Object.getOwnPropertyDescriptor(P, prop);
        if (!d || !d.set) return;
        Object.defineProperty(P, prop, {
          configurable: true, enumerable: d.enumerable, get: d.get,
          set: function (v) { log(C + '.' + prop, v); return d.set.call(this, v); }
        });
      } catch (e) {}
    };
    log('doc', location.href);
    try {
      var scan = function (el) {
        try {
          if (!el || el.nodeType !== 1) return;
          var list = [el];
          if (el.querySelectorAll) list = list.concat(Array.prototype.slice.call(el.querySelectorAll('a[href],img[src],iframe[src],script[src],link[href],[ping],source[src],video[src]'), 0, 60));
          list.forEach(function (x) {
            var t = String(x.tagName).toLowerCase();
            var u = x.getAttribute && (x.getAttribute('href') || x.getAttribute('src') || x.getAttribute('ping'));
            if (!u) return;
            var h = '';
            try { h = new URL(u, location.href).host; } catch (e) {}
            if (t === 'a' && h === location.host) return;
            log('node <' + t + '>', u, String(x.className || '').slice(0, 60) + (x.hasAttribute && x.hasAttribute('ping') ? ' ping' : ''));
          });
        } catch (e) {}
      };
      new MutationObserver(function (ms) {
        ms.forEach(function (m) { Array.prototype.forEach.call(m.addedNodes, scan); });
      }).observe(document, { childList: true, subtree: true });
    } catch (e) {}
    hook('HTMLImageElement', 'src'); hook('HTMLScriptElement', 'src'); hook('HTMLIFrameElement', 'src');
    hook('HTMLLinkElement', 'href'); hook('HTMLEmbedElement', 'src'); hook('HTMLObjectElement', 'data');
    try {
      var oS = Element.prototype.setAttribute;
      Element.prototype.setAttribute = function (a, v) {
        try {
          var l = String(a).toLowerCase();
          if (l === 'src' || l === 'href' || l === 'data' || l === 'ping') log('<' + String(this.tagName).toLowerCase() + '>.' + l, v);
        } catch (e) {}
        return oS.apply(this, arguments);
      };
    } catch (e) {}
  } catch (e) {}
})();
"""

    private const val NETFAIL_JS = """
(function () {
  try {
    if (window.__dumulNetFail || window.top !== window) return;
    var ph = (location.hostname || '').toLowerCase();
    if (ph.indexOf('www.') === 0) ph = ph.slice(4);
    var allow = window.__dumulAdAllow || [];
    for (var i = 0; i < allow.length; i++) {
      if (ph === allow[i] || ph.endsWith('.' + allow[i])) return;
    }
    var of = window.fetch;
    if (typeof of !== 'function') return;
    window.__dumulNetFail = true;
    var hs = new Set(__HOSTS__);
    var hp = __HP__, tails = __TAILS__;
    var MEDIA = {mp4:1,m3u8:1,mpd:1,webm:1,m4s:1,ts:1,mp3:1,m4a:1,aac:1,mov:1,mkv:1};
    var bad = function (u) {
      try {
        var x = new URL(u, location.href);
        if (x.protocol !== 'http:' && x.protocol !== 'https:') return false;
        var h = x.hostname.toLowerCase();
        if (h.indexOf('www.') === 0) h = h.slice(4);
        if (!h || !ph || h === ph || h.endsWith('.' + ph) || ph.endsWith('.' + h)) return false;
        if (MEDIA[x.pathname.split('.').pop().toLowerCase()]) return false;
        var pl = x.pathname.toLowerCase(), pr = (x.pathname + x.search).toLowerCase(), h0 = h;
        for (var a = 0; a < hp.length; a++) {
          var e = hp[a];
          if (h0 === e[0] || h0.endsWith('.' + e[0])) {
            if (e[2] ? pr.indexOf(e[1]) === 0 : pl.indexOf(e[1]) >= 0) return true;
          }
        }
        for (var b = 0; b < tails[0].length; b++) if (pl.endsWith(tails[0][b])) return true;
        for (var c = 0; c < tails[1].length; c++) if (pl.indexOf(tails[1][c]) >= 0) return true;
        while (true) {
          if (hs.has(h)) return true;
          var k = h.indexOf('.');
          if (k < 0) return false;
          h = h.slice(k + 1);
          if (h.indexOf('.') < 0) return false;
        }
      } catch (e) { return false; }
    };
    window.fetch = function (input, init) {
      try {
        var u = typeof input === 'string' ? input : ((input && input.url) || String(input));
        if (bad(u)) return Promise.reject(new TypeError('Failed to fetch'));
      } catch (e) {}
      return of.apply(this, arguments);
    };
    // v0.36.86: worker blob: dibungkus supaya fetch-nya juga digagalkan ([workerGuard])
    if (window.__dumulWG && typeof Worker === 'function' && window.Blob && URL.createObjectURL) {
      var shimUrl = null, kept = {};
      var mkShim = function () {
        if (shimUrl) return shimUrl;
        var src = '(function(){try{var of=self.fetch;if(typeof of!=="function")return;var ph=' + JSON.stringify(ph) +
          ',hs=new Set(' + JSON.stringify(Array.from(hs)) + '),hp=' + JSON.stringify(hp) + ',tails=' + JSON.stringify(tails) + ',MEDIA=' + JSON.stringify(MEDIA) + ',bad=' + bad.toString() +
          ';self.fetch=function(i,n){try{var u=typeof i==="string"?i:((i&&i.url)||String(i));' +
          'if(bad(u))return Promise.reject(new TypeError("Failed to fetch"));}catch(e){}return of.apply(this,arguments);};}catch(e){}})();';
        shimUrl = URL.createObjectURL(new Blob([src], { type: 'text/javascript' }));
        return shimUrl;
      };
      var OW = window.Worker;
      var W = function (u, o) {
        try {
          var s = String(u);
          if (s.indexOf('blob:') === 0 && !(o && o.type === 'module')) {
            var wrap = URL.createObjectURL(new Blob(['importScripts(' + JSON.stringify(mkShim()) + ',' + JSON.stringify(s) + ');'], { type: 'text/javascript' }));
            kept[s] = 1;
            return o === undefined ? new OW(wrap) : new OW(wrap, o);
          }
        } catch (e) {}
        return o === undefined ? new OW(u) : new OW(u, o);
      };
      W.prototype = OW.prototype;
      window.Worker = W;
      // blob asli harus tetap hidup sampai importScripts di worker jalan; pencabutan ditunda
      var oRev = URL.revokeObjectURL;
      URL.revokeObjectURL = function (u) {
        if (kept[u]) {
          var a = arguments, t = this;
          setTimeout(function () { try { oRev.apply(t, a); } catch (e) {} }, 20000);
          return;
        }
        return oRev.apply(this, arguments);
      };
    }
  } catch (e) {}
})();
"""

    /**
     * v0.36.95: tombol pembungkus teks ikut hilang (dulu naik berhenti di tombol itu sendiri, jadi sisa kotak biru).
     * v0.36.94: pembungkus ikut hilang (naik sampai 10 tingkat, selama teks dan tombolnya sama), teks terbelah di beberapa span dan aria-label ikut dikenali.
     * v0.36.93: sembunyikan ajakan "Buka aplikasi" / "Open app" milik Facebook web (facebook.com, m.facebook.com, dst.): tombol biru di
     * pojok kanan atas layar Reels dan spanduk bawah di feed. Kelas CSS Facebook acak, jadi dicari lewat TEKS tombolnya (persis salah satu
     * dari "Buka aplikasi", "Open app", dst.), lalu naik ke pembungkus yang isinya HANYA teks itu (paling banyak 4 tingkat, tinggi < 25% layar,
     * bukan header/nav/main), dan disembunyikan (display:none). Baris header (tombol kembali, judul, ikon cari) ikut aman karena punya teks/isi
     * lain. Tidak menyentuh jaringan. Hanya frame teratas; ikut saklar CSS dan izin per situs. Diurungkan: `window.__dumulFbApp.undo()`.
     */
    private const val FB_APPBAR_JS = """
(function () {
  if (window.top !== window || window.__dumulFbApp) return;
  var host = (location.hostname || '').toLowerCase();
  if (!/(^|\.)facebook\.com${'$'}/.test(host)) return;
  var allow = window.__dumulAdAllow || [];
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulFbApp = { n: 0, saved: [], log: [] };
  var LABEL = /^(buka( di)?( aplikasi| app)( facebook)?|gunakan aplikasi( facebook)?|pakai aplikasi( facebook)?|open( in)?( the)?( facebook)? app|use( the)? app|get( the)?( facebook)? app)${'$'}/i;
  var NOCLIMB = /^(header|nav|main|body|html|footer|form|ul|ol|li|article|section)${'$'}/i;
  function txt(e) { return (e.textContent || '').replace(/\s+/g, ' ').trim(); }
  function hide(el) {
    if (!el || el.__dumulFbApp || el === document.body || el === document.documentElement) return;
    el.__dumulFbApp = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    el.style.setProperty('display', 'none', 'important');
    S.n++;
    if (S.log.length < 20) S.log.push(el.tagName.toLowerCase());
  }
  var INTER = 'a,button,[role="button"],[tabindex],input,select,textarea';
  function ninter(e) { try { return e.querySelectorAll(INTER).length + (e.matches(INTER) ? 1 : 0); } catch (x) { return 99; } }
  // dari elemen yang teksnya persis label, naik ke pembungkus yang isinya cuma tombol itu (teks sama, tombol/tautan sama, tidak tinggi)
  function climb(el) {
    var top = el, k = 0, p, r;
    while (k < 10 && (p = top.parentElement) && !NOCLIMB.test(p.tagName) && p !== document.body) {
      if (txt(p) !== txt(el)) break;
      if (ninter(p) > ninter(top) + (p.matches(INTER) ? 1 : 0)) break; // pembungkus boleh tombolnya sendiri, bukan tombol lain
      try {
        r = p.getBoundingClientRect();
        if (r.height > window.innerHeight * 0.25) break;
        if (p.querySelector('video,audio,canvas,img[src]:not([src^="data:"])')) break;
      } catch (e) { break; }
      top = p; k++;
    }
    return top;
  }
  // dari simpul teks: cari elemen terkecil di atasnya (maks 4 tingkat) yang teks seluruhnya = label (teks bisa terbelah di beberapa span)
  function target(node) {
    var el = node.parentElement, k = 0;
    while (el && k < 4 && !NOCLIMB.test(el.tagName)) {
      if (LABEL.test(txt(el))) return climb(el);
      el = el.parentElement; k++;
    }
    return null;
  }
  function scan() {
    try {
      var root = document.body || document.documentElement;
      var w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
      var n, list = [], t;
      while ((n = w.nextNode())) {
        t = (n.nodeValue || '').trim();
        if (t.length > 1 && t.length < 30 && /(aplikasi|app)${'$'}/i.test(t)) list.push(n);
        else if (t.length > 1 && t.length < 12 && /^(buka|open|use|get|gunakan|pakai)${'$'}/i.test(t)) list.push(n);
        if (list.length > 10) break;
      }
      for (var i = 0; i < list.length; i++) {
        var pe = list[i].parentElement;
        if (!pe || pe.__dumulFbApp) continue;
        hide(target(list[i]));
      }
      // tombol tanpa simpul teks sendiri (label di aria-label)
      var al = root.querySelectorAll('[aria-label]'), c = 0;
      for (var j = 0; j < al.length && c < 6; j++) {
        if (al[j].__dumulFbApp) continue;
        if (LABEL.test((al[j].getAttribute('aria-label') || '').trim())) { c++; hide(climb(al[j])); }
      }
    } catch (e) {}
  }
  var timer = 0;
  function later() { if (timer) return; timer = setTimeout(function () { timer = 0; scan(); }, 400); }
  S.undo = function () {
    try { if (S.mo) S.mo.disconnect(); } catch (e) {}
    for (var i = 0; i < S.saved.length; i++) {
      var a = S.saved[i];
      try { a[0].style.removeProperty('display'); if (a[1]) a[0].style.setProperty('display', a[1], a[2]); a[0].__dumulFbApp = 0; } catch (e) {}
    }
    S.saved = []; S.n = 0;
  };
  try {
    S.mo = new MutationObserver(later);
    var start = function () { S.mo.observe(document.documentElement, { childList: true, subtree: true }); scan(); };
    if (document.documentElement) start(); else document.addEventListener('DOMContentLoaded', start);
  } catch (e) {}
})();
"""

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
    private fun frameEntries(): List<ScriptEntry> {
        if (!enabled) return emptyList()
        // v0.36.115: dibangun hanya kalau salah satu masukannya berganti (daftar host, daftar izin, atau saklar); selain itu daftar yang
        // SAMA dikembalikan, jadi pembanding isi di [installFrames] selesai di pemeriksaan identitas tanpa membandingkan puluhan KB.
        val net = netFailJs()
        val a = allow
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
     * konfigurasinya sama dengan yang terpasang. Tanpa DOCUMENT_START_SCRIPT, pemburu tetap jalan di halaman utama lewat [cosmeticJs].
     * v0.36.180: lewat [ScriptRegistry]. Kalau ADA entri yang beda, semua entri AdBlock dilepas lalu dipasang ulang berurutan, supaya
     * urutan pasang (penggagal fetch sebelum pencatat diagnostik) tidak bergeser oleh satu entri yang diganti.
     */
    fun installFrames(w: WebView) {
        if (!ScriptRegistry.supported()) return
        try {
            val want = frameEntries()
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

    // Lembar gaya konstruktif dulu (tidak kena CSP style-src halaman), elemen <style> sebagai cadangan.
    private const val COSMETIC_JS = """
(function () {
  if (window.__dumulAdCss) return;
  var css = __CSS__;
  try {
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(css);
    document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sheet]);
    window.__dumulAdCss = true;
    return;
  } catch (e) {}
  var id = '__dumulAdCss';
  function put() {
    try {
      var d = document, r = d.head || d.documentElement;
      if (!r || d.getElementById(id)) return;
      var s = d.createElement('style');
      s.id = id;
      s.textContent = css;
      r.appendChild(s);
    } catch (e) {}
  }
  put();
  try {
    if (document.documentElement) {
      window.__dumulAdCss = true;
      new MutationObserver(put).observe(document.documentElement, { childList: true });
    }
  } catch (e) {}
})();
"""

    /**
     * v0.36.67: sapu iklan otomatis (saklar [sweep], bawaan mati). Hanya di frame teratas, murni `display:none` (bisa diurungkan:
     * `window.__dumulSweepUndo()`), dan tidak pernah menyentuh elemen yang memuat video/audio/formulir/pemutar. Yang dikenali:
     * (1) penanda iklan baku (ins.adsbygoogle, id google_ads_/div-gpt-ad, atribut data-ad-*), (2) iframe pihak ketiga berukuran
     * baku iklan (300x250, 728x90, 320x50, dst.; iframe tanpa alamat hanya kalau id/kelasnya berbau iklan), (3) label "Ad" /
     * "Sponsored" / "Iklan" berdiri sendiri di dalam kotak kecil yang memuat tautan, gambar, atau iframe, (4) lapisan melayang
     * layar penuh tanpa teks (penangkap ketukan) dan spanduk melayang berisi iframe/gambar saja. Pemindaian dibatasi: jeda minimal
     * 1,5 dtk antar pindai, paling banyak 40 kali per halaman. Catatan temuan di `window.__dumulSweep.log`.
     */
    private const val SWEEP_JS = """
(function () {
  if (window.top !== window || window.__dumulSweep) return;
  var host = (location.hostname || '').toLowerCase().replace(/^www\./, '');
  var allow = window.__dumulAdAllow || [];
  var SKIP = /(^|\.)(terabox\.com|1024tera\.com|1024terabox\.com|teraboxapp\.com|drive\.google\.com|docs\.google\.com|youtube\.com|whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|reddit\.com|twitch\.tv|github\.com)$/;
  if (!host || SKIP.test(host)) return;
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulSweep = { n: 0, log: [], off: false, saved: [], runs: 0 };
  var SIZES = [[300,250],[336,280],[728,90],[970,90],[970,250],[320,50],[320,100],[300,600],[160,600],[120,600],[468,60],[300,50],[250,250],[300,100],[980,120]];
  var KEEP = /(youtube|youtu\.be|vimeo|dailymotion|twitch|player|embed|stream|video|tiktok|facebook|instagram|disqus|recaptcha|hcaptcha|turnstile|challenges|maps|spotify|soundcloud|paypal|stripe|login|oauth|accounts\.|captcha|chat|widget)/i;
  var ADWORD = /(^|[^a-z])(ad|ads|adv|advert|banner|sponsor|promo)(?![a-z])/i;
  var LABEL = /^(ad|ads|advertisement|advertisements|sponsored|sponsor|promoted|iklan|promosi|adchoices|ad choices)${'$'}/i;
  function isAdSize(w, h) {
    for (var i = 0; i < SIZES.length; i++) {
      if (Math.abs(w - SIZES[i][0]) <= 2 && Math.abs(h - SIZES[i][1]) <= 2) return true;
    }
    return false;
  }
  function base(h) { var p = h.split('.'); return p.length > 2 ? p.slice(-2).join('.') : h; }
  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  function keepInside(el, strict) {
    try {
      if (el.querySelector('video,audio,object,embed,input,select,textarea,form,canvas' + (strict ? ',button' : ''))) return true;
      var fr = el.querySelectorAll('iframe');
      for (var i = 0; i < fr.length; i++) { if (KEEP.test(fr[i].getAttribute('src') || '')) return true; }
    } catch (e) {}
    return false;
  }
  function hide(el, why) {
    if (!el || el.__dumulSw || el === document.body || el === document.documentElement) return;
    el.__dumulSw = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display')]);
    el.style.setProperty('display', 'none', 'important');
    S.n++;
    if (S.log.length < 60) S.log.push(why + ': ' + describe(el));
  }
  function climb(el, vw, vh) {
    var p = el.parentElement, n = 0;
    while (p && n < 2 && p !== document.body && p !== document.documentElement && p.children.length === 1 && (p.textContent || '').trim().length < 20) {
      var r = p.getBoundingClientRect();
      if (r.width > vw * 0.98 && r.height > vh * 0.6) break;
      el = p; p = p.parentElement; n++;
    }
    return el;
  }
  function scan() {
    if (S.off || !document.body) return;
    var vw = window.innerWidth || 1, vh = window.innerHeight || 1, i, el, r, q;
    try {
      q = document.querySelectorAll('ins.adsbygoogle,[id^="google_ads_"],[id^="div-gpt-ad"],[id^="aswift_"],[data-ad-slot],[data-ad-client],[data-ad-unit],[data-google-query-id]');
      for (i = 0; i < q.length; i++) hide(q[i], 'penanda');
    } catch (e) {}
    try {
      q = document.getElementsByTagName('iframe');
      for (i = 0; i < q.length; i++) {
        el = q[i];
        if (el.__dumulSw) continue;
        r = el.getBoundingClientRect();
        var w = Math.round(r.width), h = Math.round(r.height);
        if (!isAdSize(w, h)) continue;
        var src = el.getAttribute('src') || '', sh = '';
        try { sh = new URL(src, location.href).hostname.toLowerCase().replace(/^www\./, ''); } catch (e) {}
        if (sh) {
          if (base(sh) === base(host) || KEEP.test(src)) continue;
        } else if (!ADWORD.test((el.id || '') + ' ' + (el.name || '') + ' ' + (typeof el.className === 'string' ? el.className : ''))) {
          continue;
        }
        hide(climb(el, vw, vh), 'iframe ' + w + 'x' + h);
      }
    } catch (e) {}
    try {
      q = document.querySelectorAll('span,small,label,p,div,a,b,i');
      var lim = Math.min(q.length, 4000);
      for (i = 0; i < lim; i++) {
        el = q[i];
        if (el.children.length !== 0 || el.__dumulSw) continue;
        var t = (el.textContent || '').trim();
        if (t.length === 0 || t.length > 16 || !LABEL.test(t)) continue;
        var box = el, up = el.parentElement, k = 0;
        while (up && k < 3 && up !== document.body && up !== document.documentElement) {
          var ur = up.getBoundingClientRect();
          if (ur.width * ur.height > vw * vh * 0.3 || keepInside(up, false) || (up.textContent || '').trim().length > 300) break;
          box = up; up = up.parentElement; k++;
        }
        if (box === el) continue;
        if (!box.querySelector('a[href],iframe,img')) continue;
        hide(box, 'label');
      }
    } catch (e) {}
    try {
      var pts = [[0.5,0.5],[0.1,0.1],[0.9,0.1],[0.1,0.9],[0.9,0.9],[0.5,0.97],[0.5,0.03]];
      for (var pi = 0; pi < pts.length; pi++) {
        var stack = document.elementsFromPoint(pts[pi][0] * vw, pts[pi][1] * vh);
        for (var si = 0; si < stack.length && si < 3; si++) {
          var cur = stack[si], hops = 0;
          while (cur && hops < 4 && cur !== document.body && cur !== document.documentElement) {
            hops++;
            if (cur.__dumulSw) break;
            var cs = getComputedStyle(cur);
            var z = parseInt(cs.zIndex, 10);
            if ((cs.position === 'fixed' || cs.position === 'absolute') && z >= 1000) {
              var cr = cur.getBoundingClientRect();
              var txt = (cur.textContent || '').trim().length;
              if (cr.width >= vw * 0.8 && cr.height >= vh * 0.7 && txt < 20 && !keepInside(cur, false)) {
                hide(cur, 'lapisan');
                break;
              }
              if (cs.position === 'fixed' && cr.width >= vw * 0.9 && cr.height >= 40 && cr.height <= 250 && txt < 80 && !keepInside(cur, true) && cur.querySelector('iframe,img')) {
                hide(cur, 'spanduk melayang');
                break;
              }
            }
            cur = cur.parentElement;
          }
        }
      }
    } catch (e) {}
  }
  var timer = 0, last = 0;
  function sched() {
    if (S.off || S.runs >= 40 || timer) return;
    var wait = Math.max(300, 1500 - (Date.now() - last));
    timer = setTimeout(function () { timer = 0; last = Date.now(); S.runs++; scan(); }, wait);
  }
  window.__dumulSweepUndo = function () {
    S.off = true;
    var n = 0;
    for (var i = 0; i < S.saved.length; i++) {
      var a = S.saved[i];
      try {
        a[0].style.removeProperty('display');
        if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
        a[0].__dumulSw = 0;
        n++;
      } catch (e) {}
    }
    S.saved = []; S.log = []; S.n = 0;
    return n;
  };
  [1000, 3000, 7000, 12000].forEach(function (ms) { setTimeout(sched, ms); });
  function watch() {
    try { new MutationObserver(sched).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { watch(); sched(); });
  else { watch(); sched(); }
})();
"""

    /**
     * v0.36.72: rapikan kotak kosong sisa iklan di Facebook (facebook.com, m.facebook.com, dst.). [SWEEP_JS] sengaja melewati
     * Facebook, dan CSS biasa tidak bisa menembak kelas acaknya, jadi di sini dicari BENTUKNYA: (1) kotak melayang (fixed/sticky) selebar
     * layar tanpa teks, gambar, tombol, tautan, atau gambar latar; (2) kotak selebar layar di dalam feed, tinggi >= 60 px, berlatar
     * berwarna, tanpa teks/media sama sekali. Kotak baru disembunyikan (display:none) kalau terlihat kosong di dua pindai berjarak
     * >= 2,4 dtk, dan dikembalikan sendiri kalau kemudian terisi. Tidak menyentuh jaringan; bisa diurungkan: `window.__dumulFbBoxUndo()`.
     * Catatan temuan di `window.__dumulFbBox.log`. Hanya frame teratas; ikut saklar CSS dan izin per situs.
     *
     * v0.36.75 (feed m.facebook.com ikut hilang): pemburu ini terlalu berani waktu feed masih memuat. Sekarang: tunggu halaman
     * selesai dimuat (readyState complete), kotak harus kosong >= 6 dtk (bukan 2,4), tidak menyentuh kotak yang beranimasi
     * (kerangka pemuat) atau aria-busy, tidak menyentuh kotak yang memuat feed/artikel, naik paling banyak 2 tingkat,
     * kotak tidak boleh lebih tinggi dari 60% layar, paling banyak 4 kotak sekaligus, dan jaring pengaman: kalau setelah
     * menyembunyikan sesuatu titik tengah layar jadi kosong (hanya body), semuanya dikembalikan dan pemburu dimatikan.
     *
     * v0.36.76 (kotak kosong bekas elemen yang disembunyikan CSS tidak hilang): pemindai lama hanya memeriksa div tanpa anak,
     * dan [filled] ikut menghitung isi yang sudah `display:none`, jadi pembungkus yang semua anaknya sudah disembunyikan
     * dianggap "terisi" dan lolos. Sekarang ada lintasan "bekas sembunyi": pembungkus yang anak-anaknya semua tidak punya kotak
     * (display:none) dan tidak punya isi TERLIHAT (`vis`, mengabaikan subpohon yang tersembunyi) disembunyikan juga bersama
     * pembungkus kosong di atasnya (paling banyak 3 tingkat), asal berlatar warna atau berbingkai, selebar >= 85% layar,
     * tinggi 16 px sampai 60% layar. Cukup kosong dua pindai berjarak >= 1,5 dtk; dikembalikan sendiri kalau kemudian muncul isi terlihat.
     */
    private const val FB_BOX_JS = """
(function () {
  if (window.top !== window || window.__dumulFbBox) return;
  var host = (location.hostname || '').toLowerCase();
  if (!/(^|\.)facebook\.com${'$'}/.test(host)) return;
  var allow = window.__dumulAdAllow || [];
  for (var a = 0; a < allow.length; a++) {
    if (host === allow[a] || host.slice(-allow[a].length - 1) === '.' + allow[a]) return;
  }
  var S = window.__dumulFbBox = { n: 0, nl: 0, log: [], off: false, saved: [], runs: 0, seen: new WeakMap() };
  var DWELL = 6000, MAXN = 4, CLIMB = 2, DWELL_LO = 1500, MAXL = 40;
  var FEEDROOT = '[role="feed"],[data-pagelet*="eed"],[data-type="vscroller"]';
  var NOVIS = /^(script|style|template|noscript|link|meta|head|title)$/i;
  var FEEDSEL = '[role="feed"],[role="article"],article,[data-pagelet*="eed"],[data-type="vscroller"]';
  function busy(el) {
    try {
      var n = el, k = 0, cs;
      for (; n && n !== document.body && k < 8; n = n.parentElement, k++) {
        cs = getComputedStyle(n);
        if (cs.animationName && cs.animationName !== 'none') return true;
        if (n.getAttribute && n.getAttribute('aria-busy') === 'true') return true;
      }
      if (el.querySelector('[aria-busy="true"],[role="progressbar"]')) return true;
      var d = el.querySelectorAll('*'), lim = Math.min(d.length, 40);
      for (var i = 0; i < lim; i++) {
        cs = getComputedStyle(d[i]);
        if (cs.animationName && cs.animationName !== 'none') return true;
      }
    } catch (e) { return true; }
    return false;
  }
  var MEDIA = 'img,video,audio,canvas,svg,iframe,input,select,textarea,button,a[href],[role="button"],[role="img"]';
  function bg(el) {
    try { var b = getComputedStyle(el).backgroundImage; return !!b && b !== 'none'; } catch (e) { return true; }
  }
  function painted(el) {
    try {
      var c = getComputedStyle(el).backgroundColor;
      return !!c && c !== 'transparent' && !/^rgba\(.*,\s*0\)${'$'}/.test(c);
    } catch (e) { return false; }
  }
  function filled(el) {
    try {
      if ((el.textContent || '').trim().length > 0) return true;
      if (el.matches(MEDIA) || el.querySelector(MEDIA)) return true;
      if (bg(el)) return true;
      var d = el.querySelectorAll('*');
      if (d.length > 40) return true;
      for (var i = 0; i < d.length; i++) { if (bg(d[i])) return true; }
    } catch (e) { return true; }
    return false;
  }
  // isi TERLIHAT: teks, media, atau gambar latar di bagian yang tidak display:none / visibility:hidden (subpohon tersembunyi dilewati)
  function vis(el) {
    try {
      var st = [el], n = 0, e, cs, c;
      while (st.length) {
        e = st.pop();
        if (++n > 250) return true;
        if (e !== el) {
          cs = getComputedStyle(e);
          if (cs.display === 'none' || cs.visibility === 'hidden') continue;
          if (e.matches(MEDIA) || bg(e)) return true;
        }
        for (c = e.firstChild; c; c = c.nextSibling) {
          if (c.nodeType === 3) { if ((c.nodeValue || '').trim()) return true; }
          else if (c.nodeType === 1 && !NOVIS.test(c.tagName)) st.push(c);
        }
      }
    } catch (x) { return true; }
    return false;
  }
  function framed(el) {
    try {
      if (painted(el)) return true;
      var cs = getComputedStyle(el);
      return (parseFloat(cs.borderTopWidth) > 0 && cs.borderTopStyle !== 'none') || (parseFloat(cs.borderBottomWidth) > 0 && cs.borderBottomStyle !== 'none');
    } catch (e) { return false; }
  }
  function describe(el) {
    var s = el.tagName.toLowerCase();
    if (el.id) s += '#' + String(el.id).slice(0, 30);
    var c = (typeof el.className === 'string' ? el.className : '').trim().split(/\s+/)[0];
    if (c) s += '.' + c.slice(0, 30);
    return s;
  }
  function hide(el, why, lo) {
    if (!el || el.__dumulFb || el === document.body || el === document.documentElement) return;
    el.__dumulFb = 1;
    S.saved.push([el, el.style.getPropertyValue('display'), el.style.getPropertyPriority('display'), lo ? 1 : 0]);
    el.style.setProperty('display', 'none', 'important');
    if (lo) S.nl++; else S.n++;
    if (S.log.length < 60) S.log.push(why + ': ' + describe(el));
  }
  function restore(i) {
    var a = S.saved[i];
    try {
      a[0].style.removeProperty('display');
      if (a[1]) a[0].style.setProperty('display', a[1], a[2]);
      a[0].__dumulFb = 0;
      S.seen.delete(a[0]);
    } catch (e) {}
  }
  var again = false;
  function candidate(el, why, lo) {
    if (!el || el.__dumulFb || (lo ? S.nl >= MAXL : S.n >= MAXN)) return;
    try {
      var rr = el.getBoundingClientRect();
      if (rr.height > (window.innerHeight || 1) * 0.6) return;
      if (lo) { if (el.matches(FEEDROOT)) return; }
      else if (el.matches(FEEDSEL) || el.querySelector(FEEDSEL)) return;
    } catch (e) { return; }
    if (busy(el)) { S.seen.delete(el); again = true; return; }
    var now = Date.now(), t = S.seen.get(el);
    if (!t || now - t > 20000) { S.seen.set(el, now); again = true; return; }
    if (now - t >= (lo ? DWELL_LO : DWELL)) hide(el, why, lo); else again = true;
  }
  function scan() {
    if (S.off || !document.body) return;
    var vw = window.innerWidth || 1, vh = window.innerHeight || 1, i, el, r;
    again = false;
    if (document.readyState !== 'complete') { again = true; return; }
    // kotak yang sudah disembunyikan tapi kemudian terisi: kembalikan
    for (i = S.saved.length - 1; i >= 0; i--) {
      try {
        var en = S.saved[i];
        if (en[3] ? vis(en[0]) : filled(en[0])) { restore(i); S.saved.splice(i, 1); if (en[3]) S.nl--; else S.n--; }
      } catch (e) {}
    }
    // jaring pengaman: sudah ada yang disembunyikan tapi tengah layar kosong (hanya body/html) -> kembalikan semua, matikan pemburu
    try {
      if (S.n + S.nl > 0) {
        var mid = document.elementsFromPoint(vw * 0.5, vh * 0.5)[0];
        if (!mid || mid === document.body || mid === document.documentElement) {
          var nn = window.__dumulFbBoxUndo();
          S.log.push('jaring pengaman: tengah layar kosong, ' + nn + ' kotak dikembalikan, pemburu mati');
          return;
        }
      }
    } catch (e) {}
    try {
      var pts = [[0.5, 0.98], [0.5, 0.92], [0.5, 0.5], [0.5, 0.08], [0.5, 0.02]];
      for (var pi = 0; pi < pts.length; pi++) {
        var stack = document.elementsFromPoint(pts[pi][0] * vw, pts[pi][1] * vh);
        for (var si = 0; si < stack.length && si < 4; si++) {
          var cur = stack[si], hops = 0;
          while (cur && hops < 5 && cur !== document.body && cur !== document.documentElement) {
            hops++;
            if (cur.__dumulFb) break;
            var cs = getComputedStyle(cur);
            if (cs.position === 'fixed' || cs.position === 'sticky') {
              var cr = cur.getBoundingClientRect();
              if (cr.width >= vw * 0.9 && cr.height >= 30 && cr.height <= 320 && !filled(cur)) candidate(cur, 'melayang kosong');
              break;
            }
            cur = cur.parentElement;
          }
        }
      }
    } catch (e) {}
    try {
      var q = document.querySelectorAll('div'), lim = Math.min(q.length, 3000);
      for (i = 0; i < lim; i++) {
        el = q[i];
        if (el.firstElementChild || el.__dumulFb) continue;
        r = el.getBoundingClientRect();
        if (r.width < vw * 0.9 || r.height < 60 || r.height > vh * 0.9) continue;
        if (filled(el)) continue;
        var box = el, up = el.parentElement, k = 0, paint = painted(el);
        while (up && k < CLIMB && up !== document.body && up !== document.documentElement && !filled(up)) {
          if (up.getBoundingClientRect().height > vh * 0.9) break;
          if (painted(up)) paint = true;
          box = up; up = up.parentElement; k++;
        }
        if (paint) candidate(box, 'kotak kosong');
      }
    } catch (e) {}
    // bekas sembunyi: pembungkus yang semua anaknya sudah tidak punya kotak (display:none, mis. kena aturan CSS) dan tanpa isi terlihat
    try {
      var q2 = document.querySelectorAll('div,section,li,article'), lim2 = Math.min(q2.length, 4000);
      for (i = 0; i < lim2; i++) {
        el = q2[i];
        var fc = el.firstElementChild;
        if (!fc || el.__dumulFb || fc.getClientRects().length) continue;
        r = el.getBoundingClientRect();
        if (r.width < vw * 0.85 || r.height < 16 || r.height > vh * 0.6) continue;
        if (vis(el)) continue;
        var top = el, up2 = el.parentElement, k2 = 0, fr = framed(el);
        while (up2 && k2 < 3 && up2 !== document.body && up2 !== document.documentElement && !up2.__dumulFb) {
          if (up2.getBoundingClientRect().height > vh * 0.6 || vis(up2)) break;
          if (framed(up2)) fr = true;
          top = up2; up2 = up2.parentElement; k2++;
        }
        if (fr) candidate(top, 'bekas sembunyi', true);
      }
    } catch (e) {}
  }
  var timer = 0, last = 0;
  function sched(ms) {
    if (S.off || S.runs >= 300 || timer) return;
    var wait = Math.max(ms || 0, 1000 - (Date.now() - last), 300);
    timer = setTimeout(function () {
      timer = 0; last = Date.now(); S.runs++; scan();
      if (again) sched(2600);
    }, wait);
  }
  window.__dumulFbBoxUndo = function () {
    S.off = true;
    var n = S.saved.length;
    for (var i = 0; i < S.saved.length; i++) restore(i);
    S.saved = []; S.log = []; S.n = 0; S.nl = 0;
    return n;
  };
  [1500, 4000, 9000].forEach(function (ms) { setTimeout(function () { sched(0); }, ms); });
  function watch() {
    try { new MutationObserver(function () { sched(0); }).observe(document.documentElement, { childList: true, subtree: true }); } catch (e) {}
    try { window.addEventListener('scroll', function () { sched(0); }, { passive: true }); } catch (e) {}
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', function () { watch(); sched(0); });
  else { watch(); sched(0); }
})();
"""

    /**
     * v0.36.47: pemburu spanduk melayang ("in-page push" / chat palsu: "Erika is typing... Join me!" + tombol Continue + label Ad).
     * Iklan jenis ini sering datang dari skrip yang domainnya berganti-ganti, jadi daftar host dan selektor CSS tidak kena. Di sini
     * dikenali dari isinya: elemen melayang (fixed/sticky/absolute) yang memuat teks "... is typing" dan sesuatu yang bisa diketuk,
     * atau label "Ad" berdiri sendiri di elemen melayang, lalu disembunyikan. Murni tampilan (display:none), tidak menyentuh
     * jaringan, jadi tidak mempengaruhi pengintai media. Ikut saklar CSS dan izin per situs; situs chat dikecualikan.
     *
     * v0.36.48: tiga lubang ditutup. (1) Iklan di dalam iframe lintas situs: skrip ini sekarang dipasang di awal dokumen SEMUA frame
     * ([installFrames]); frame iklan menyembunyikan isinya sendiri dan melapor ke induknya lewat postMessage, induk menyembunyikan
     * iframe beserta pembungkus melayangnya. (2) Tombol bukan button/a: cukup elemen ber-`cursor:pointer`, `[onclick]`, atau
     * `[role=button]`. (3) Shadow DOM: akarnya ikut dipindai, dan shadow root tertutup dipaksa terbuka (`attachShadow` dibungkus)
     * selagi skrip jalan di awal dokumen. Spasi non-breaking (NBSP) di "is typing" juga dikenali.
     *
     * v0.36.49: pengamat juga dipasang di tiap shadow root (isinya sering diisi belakangan), mengamati perubahan teks, memindai dari
     * `<html>` (bukan hanya `<body>`), memindai iframe satu situs yang skripnya tidak terpasang di dalamnya, dan ada pindai berkala
     * tiap 3 detik sebagai jaring pengaman. Tiap frame mencatat temuan ke `window.__dumulAdLog` (anak frame meneruskan ke induk
     * lewat postMessage) untuk [diagJs].
     */
    private const val PUSH_JS = """
(function () {
  if (window.__dumulAdPush) return;
  window.__dumulAdPush = true;
  var CHAT = /(^|\.)(whatsapp\.com|messenger\.com|facebook\.com|instagram\.com|telegram\.org|discord\.com|slack\.com|teams\.microsoft\.com|linkedin\.com|x\.com|twitter\.com|reddit\.com|twitch\.tv|youtube\.com|youtube-nocookie\.com)$/; // v0.36.244: label Sponsored di pemutar YouTube = iklan video, bukan spanduk
  var isTop = window.top === window;
  var allow = window.__dumulAdAllow || [];
  function allowed(h) {
    h = (h || '').toLowerCase().replace(/^www\./, '');
    for (var i = 0; i < allow.length; i++) {
      if (h === allow[i] || h.slice(-allow[i].length - 1) === '.' + allow[i]) return true;
    }
    return false;
  }
  try {
    var th = location.hostname, ao = location.ancestorOrigins;
    if (!isTop && ao && ao.length) th = new URL(ao[ao.length - 1]).hostname; // situs induk paling atas
    if (CHAT.test(th) || allowed(th)) return;
  } catch (e) {}
  var typing = /\bis\s+typing\b/i, badge = /^\s*(ad|ads|advertisement|sponsored)\s*$/i;
  var last = 0, timer = 0, budget = 0, obs = null, LOG = window.__dumulAdLog = [];
  var off = false, iv = 0; // v0.36.182 (1d): [off] dinyalakan __dumulAdPushStop; sesudahnya tidak ada pindai baru
  function desc(e) {
    try {
      var c = typeof e.className === 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
      return e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + c;
    } catch (x) { return '?'; }
  }
  // catatan untuk Diagnosa iklan: frame anak meneruskannya ke induk lewat postMessage sampai ke dokumen utama
  function log(m) {
    m = String(m).slice(0, 160);
    if (LOG.length < 40 && LOG.indexOf(m) < 0) LOG.push(m);
    if (!isTop) { try { parent.postMessage({ __dumulAdLog: m }, '*'); } catch (e) {} }
  }
  function watch(root) {
    try { obs.observe(root, { childList: true, subtree: true, characterData: true }); } catch (e) {}
  }
  // shadow root tertutup dipaksa terbuka supaya bisa dipindai, dan langsung diawasi (isinya sering diisi belakangan)
  try {
    var attach = Element.prototype.attachShadow;
    Element.prototype.attachShadow = function (o) {
      var c = {};
      for (var k in o) c[k] = o[k];
      c.mode = 'open';
      var r = attach.call(this, c);
      try { if (obs) { r.__dumulW = true; watch(r); } } catch (e) {}
      return r;
    };
  } catch (e) {}
  function clickable(root) {
    if (root.querySelector('button,a,[role="button"],[onclick],input[type="button"],input[type="submit"]')) return true;
    var all = root.querySelectorAll('*');
    for (var i = 0; i < all.length && i < 60; i++) {
      if (getComputedStyle(all[i]).cursor === 'pointer') return true;
    }
    return false;
  }
  // elemen melayang terbesar di sekitar [n] yang teksnya masih pendek (kotak iklan, bukan pembungkus seluruh halaman)
  function box(n, absOk) {
    var root = null;
    for (; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      if ((n.innerText || '').length >= 400) break;
      var p = getComputedStyle(n).position;
      if (p === 'fixed' || p === 'sticky' || (absOk && p === 'absolute')) root = n;
    }
    return root;
  }
  function hide(el) {
    el.__dumulHid = true;
    el.style.setProperty('display', 'none', 'important');
    log('hid ' + desc(el) + (isTop ? '' : ' @frame'));
  }
  function check(t) {
    var s = (t.nodeValue || '').replace(/[\s\u00a0\u200b]+/g, ' ');
    if (!s || s.length > 80) return;
    var typ = typing.test(s);
    if (!typ && !badge.test(s)) return;
    var doc = t.ownerDocument;
    if (doc !== document) {
      // teks di iframe satu situs yang skripnya tidak terpasang di dalamnya: sembunyikan iframe-nya dari sini
      var fe = doc.defaultView && doc.defaultView.frameElement;
      if (typ && fe && !fe.__dumulHid && doc.body && (doc.body.innerText || '').length < 400 && clickable(doc.body)) hide(box(fe, true) || fe);
      return;
    }
    if (typ) log('typing di ' + (isTop ? 'dokumen utama' : 'frame ' + location.hostname) + ': ' + desc(t.parentNode));
    // frame anak yang isinya cuma kotak iklan kecil: sembunyikan isinya dan minta induknya menyembunyikan iframe-nya
    // (induk lintas situs tidak bisa disentuh dari sini, jadi lewat postMessage)
    if (!isTop && typ) {
      if (document.documentElement.__dumulHid) return;
      if ((document.body.innerText || '').length < 400 && clickable(document.body)) {
        hide(document.documentElement);
        try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (e) {}
      }
      return;
    }
    var root = box(t.parentNode, typ);
    if (!root) { if (typ) log('tidak ada pembungkus melayang untuk ' + desc(t.parentNode)); return; }
    if (root.__dumulHid) return;
    // v0.36.244: kotak berisi video = pemutar (label iklan ada di dalamnya); menyembunyikannya membuat layar hitam, audio tetap jalan
    if (root.tagName === 'VIDEO' || root.querySelector('video')) { log('lewati pemutar ' + desc(root)); return; }
    if (typ && !clickable(root)) { log('tidak ada tombol di ' + desc(root)); return; }
    hide(root);
  }
  // v0.36.47: kotak melayang ber-z-index nyaris maksimum yang isinya cuma iframe kosong (about:blank/srcdoc, isi ditulis skrip).
  // Tidak ada teks \"typing\" untuk dikenali, jadi dikenali dari bentuknya: kecil, melayang, tanpa teks sendiri, tanpa video di dalam.
  function bigFrame(f) {
    if (!isTop || f.ownerDocument !== document || document.fullscreenElement) return;
    if ((f.getAttribute('src') || 'about:blank') !== 'about:blank') return; // iframe beralamat: urusan daftar host
    var anc = null;
    for (var n = f; n && n !== document.body && n !== document.documentElement; n = n.parentNode || n.host) {
      if (n.nodeType !== 1) continue;
      var c = getComputedStyle(n);
      if ((c.position === 'fixed' || c.position === 'sticky') && parseInt(c.zIndex, 10) >= 2147483000) anc = n;
    }
    if (!anc || anc.__dumulHid) return;
    var r = anc.getBoundingClientRect();
    if (r.width < 100 || r.width > 480 || r.height < 60 || r.height > 300) return;
    if ((anc.innerText || '').replace(/\s+/g, '').length > 20) return;
    try {
      var d = f.contentDocument;
      if (d && d.querySelector('video,canvas')) return;
    } catch (e) {}
    hide(anc);
  }
  function visit(root) {
    var w = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode()) && budget-- > 0) {
      if (n.nodeType === 3) { check(n); continue; }
      if (n.shadowRoot) {
        if (!n.shadowRoot.__dumulW) { n.shadowRoot.__dumulW = true; watch(n.shadowRoot); }
        visit(n.shadowRoot);
      } else if (n.nodeName === 'IFRAME') {
        bigFrame(n);
        try {
          var d = n.contentDocument;
          if (d && d.documentElement && !(d.defaultView && d.defaultView.__dumulAdPush)) visit(d.documentElement);
        } catch (e) {}
      }
    }
  }
  function scan() {
    timer = 0;
    last = Date.now();
    if (!document.documentElement) return;
    budget = 8000;
    visit(document.documentElement);
  }
  function sched() {
    if (off || timer) return;
    timer = setTimeout(scan, Math.max(300, 1500 - (Date.now() - last)));
  }
  window.addEventListener('message', function (e) {
    var d = e.data;
    if (!d || typeof d !== 'object') return;
    if (d.__dumulAdLog) { log(d.__dumulAdLog); return; }
    var fr = document.getElementsByTagName('iframe'), i;
    if (d.__dumulAdPing) {
      log('pong ' + location.hostname + (isTop ? ' (utama)' : ' (frame)'));
      for (i = 0; i < fr.length; i++) { try { fr[i].contentWindow.postMessage({ __dumulAdPing: 1 }, '*'); } catch (x) {} }
      return;
    }
    if (d.__dumulAd !== 1) return;
    // anak frame melapor: sembunyikan iframe yang memuatnya (beserta pembungkus melayangnya), lalu teruskan ke atas
    for (i = 0; i < fr.length; i++) {
      if (fr[i].contentWindow !== e.source) continue;
      hide(box(fr[i], true) || fr[i]);
      if (!isTop) { try { parent.postMessage({ __dumulAd: 1 }, '*'); } catch (x) {} }
      return;
    }
  });
  try {
    obs = new MutationObserver(sched);
    obs.observe(document, { childList: true, subtree: true, characterData: true }); // dokumen, bukan <html>: di awal dokumen <html> bisa belum ada
  } catch (e) {}
  iv = setInterval(function () { if (!document.hidden) sched(); }, 3000); // jaring pengaman: perubahan yang tidak terpantau pengamat
  // v0.36.182 (1d): hentikan pemburu di dokumen yang sudah berjalan (interval, pengamat, pindai tertunda). Elemen yang sudah disembunyikan tetap.
  window.__dumulAdPushStop = function () {
    off = true;
    try { if (obs) obs.disconnect(); } catch (e) {}
    obs = null;
    try { clearInterval(iv); } catch (e) {}
    try { if (timer) clearTimeout(timer); } catch (e) {}
    timer = 0;
  };
  sched();
})();
"""

    // ---------- pengalihan halaman utama dari skrip (v0.36.50) ----------

    /** Layanan login/pembayaran/CDN yang lazim melempar halaman utama lewat skrip: tidak pernah ditahan (sebagai tujuan maupun asal). */
    private val TRUSTED_NAV = listOf(
        "accounts.google.com", "appleid.apple.com", "apple.com", "login.microsoftonline.com", "login.live.com", "microsoft.com",
        "twitter.com", "x.com", "discord.com", "paypal.com", "line.me", "telegram.org", "twitch.tv", "tiktok.com", "stripe.com",
    )

    private fun trusted(h: String) = NEVER.any { h == it || h.endsWith(".$it") } || TRUSTED_NAV.any { h == it || h.endsWith(".$it") }

    /**
     * v0.36.50: iklan "klik di mana saja": ketukan pada video/halaman membuat skrip situs mengganti halaman utama ke situs lain
     * (`location.href = ...`) tanpa popup, jadi daftar host dan pemblokir popup tidak kena. Ciri yang bisa dibedakan dari tautan sungguhan:
     * ada ketukan ([gesture]) tapi bukan pada tautan ([onLink] = hasil hitTest SRC_ANCHOR/SRC_IMAGE_ANCHOR), dan tujuannya situs lain.
     * Lompatan lanjutan dari server ([redirect]), tujuan/asal layanan login, link share yang dikenal ekstraktor, dan situs yang
     * diizinkan tidak ditahan. Hanya tautan berupa `<a>` yang ditutup transparan di atas video yang lolos dari sini; itu urusan daftar
     * host dan aturan CSS.
     */
    fun shouldHoldNav(url: String, pageHost: String, onLink: Boolean, gesture: Boolean, redirect: Boolean): Boolean {
        if (!enabled || !navGuard || onLink || redirect || !gesture) return false
        val h = hostOf(url)
        if (h.isEmpty() || pageHost.isEmpty() || sameSite(h, pageHost) || isAllowed(pageHost)) return false
        if (SourceRouter.match(url) != null) return false
        return !(trusted(h) || trusted(pageHost))
    }

    private val navs = ArrayList<Pair<Long, String>>()

    /** Catat satu navigasi halaman utama untuk laporan Diagnosa ([navReport]); tidak dikosongkan saat halaman berganti. */
    @Synchronized
    fun noteNav(url: String, gesture: Boolean, redirect: Boolean, onLink: Boolean, verdict: String) {
        if (navs.size >= 14) navs.removeAt(0)
        val u = url.substringBefore('#').let { if (it.length > 120) it.take(120) + "..." else it }
        val flags = (if (gesture) "g" else "-") + (if (redirect) "r" else "-") + (if (onLink) "L" else "-")
        navs.add(Pair(System.currentTimeMillis(), "$flags $verdict $u"))
    }

    /** g = ada ketukan, r = lompatan server, L = ketukan pada tautan; "TAHAN" = ditahan, "BLOK" = host iklan. */
    @Synchronized
    fun navReport(): String {
        if (navs.isEmpty()) return "(belum ada)"
        val now = System.currentTimeMillis()
        return navs.joinToString("\n") { "-" + ((now - it.first) / 1000) + "s " + it.second }
    }

    // ---------- diagnosa iklan melayang (v0.36.49) ----------

    /** Ping ke semua frame yang punya pemburu; mereka menjawab ke catatan `__dumulAdLog` yang dibaca [diagJs] sesudahnya. */
    fun diagPingJs(): String = "window.postMessage({__dumulAdPing:1},'*');"

    /** Skrip laporan struktur halaman (teks "typing", iframe, elemen melayang, shadow DOM, catatan pemburu); hasilnya teks. */
    fun diagJs(): String = DIAG_JS

    private const val DIAG_JS = """
(function () {
  var out = [], budget = 20000, shadows = 0, frames = [], floats = [], typing = [], imgs = [], links = [];
  function site(h) { return (h || '').split('.').slice(-2).join('.'); }
  function shown(e) { var p = cs(e); return p && p.display !== 'none' && p.visibility !== 'hidden' && e.getClientRects().length > 0; }
  function cs(e) { try { return getComputedStyle(e); } catch (x) { return null; } }
  function rect(e) {
    var r = e.getBoundingClientRect();
    return Math.round(r.left) + ',' + Math.round(r.top) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height);
  }
  function desc(e) {
    var c = typeof e.className === 'string' && e.className ? '.' + e.className.trim().split(/\s+/).slice(0, 2).join('.') : '';
    return e.tagName.toLowerCase() + (e.id ? '#' + e.id : '') + c;
  }
  function floatAnc(e) {
    for (var n = e; n && n.nodeType === 1; n = n.parentNode || n.host) {
      var p = cs(n);
      if (p && (p.position === 'fixed' || p.position === 'sticky' || p.position === 'absolute')) return n;
    }
    return null;
  }
  function path(e) {
    var a = [];
    for (var n = e, i = 0; n && n.nodeType && i < 5; n = n.parentNode || n.host, i++) if (n.nodeType === 1) a.push(desc(n));
    return a.join(' < ');
  }
  function walk(root) {
    var w = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT), n;
    while ((n = w.nextNode()) && budget-- > 0) {
      if (n.nodeType === 3) {
        var s = n.nodeValue.replace(/[\s\u00a0]+/g, ' ');
        if (s.length < 120 && /typing|join me|alone today/i.test(s) && typing.length < 6) {
          var p = n.parentNode, f = p && floatAnc(p);
          typing.push('"' + s.trim().slice(0, 40) + '" [' + path(p) + ']' + (n.getRootNode() !== document ? ' (shadow)' : '') +
            (f ? ' float=' + desc(f) + ' ' + cs(f).position + ' ' + rect(f) : ' tanpa-float') +
            ' tampil=' + (p.getClientRects().length > 0));
        }
        continue;
      }
      if (n.shadowRoot) { shadows++; walk(n.shadowRoot); }
      if (n.tagName === 'IFRAME' && frames.length < 12) {
        var ok = 'lintas-situs';
        try { if (n.contentDocument) ok = 'satu-situs' + (n.contentWindow.__dumulAdPush ? ' +pemburu' : ''); } catch (x) {}
        var fa = floatAnc(n);
        var isi = '';
        try {
          var cd = n.contentDocument;
          if (cd && cd.body) isi = ' isi=[\"' + (cd.body.innerText || '').replace(/\s+/g, ' ').trim().slice(0, 40) + '\" a=' + cd.querySelectorAll('a').length + ' img=' + cd.querySelectorAll('img').length + ' video=' + cd.querySelectorAll('video').length + ' canvas=' + cd.querySelectorAll('canvas').length + ']';
        } catch (x) {}
        frames.push((n.getAttribute('src') || (n.hasAttribute('srcdoc') ? 'srcdoc' : 'about:blank')).slice(0, 90) + ' ' + rect(n) + ' ' + ok +
          isi + (fa ? ' float=' + desc(fa) + ' ' + cs(fa).position : '') + (n.__dumulHid || (fa && fa.__dumulHid) ? ' DISEMBUNYIKAN' : ''));
      }
      if (n.tagName === 'IMG' && imgs.length < 8) {
        var ri = n.getBoundingClientRect();
        if (ri.width >= 200 && ri.height >= 100 && shown(n)) {
          var ai = n.closest ? n.closest('a[href]') : null;
          imgs.push((n.currentSrc || n.src || '').slice(0, 100) + ' ' + rect(n) + (ai ? ' -> ' + ai.href.slice(0, 70) : ''));
        }
      }
      if (n.tagName === 'A' && links.length < 8 && n.href) {
        var rl = n.getBoundingClientRect(), hh = '';
        try { hh = new URL(n.href).hostname; } catch (x) {}
        if (rl.width >= 150 && rl.height >= 80 && (n.innerText || '').trim().length < 5 && hh && site(hh) !== site(location.hostname) && shown(n)) {
          links.push(rect(n) + ' ' + n.href.slice(0, 90) + ' target=' + n.target + ' rel=' + n.rel);
        }
      }
      var p2 = cs(n);
      if (p2 && (p2.position === 'fixed' || p2.position === 'sticky') && p2.display !== 'none' && floats.length < 12) {
        var r = n.getBoundingClientRect();
        if (r.width > 60 && r.height > 30) floats.push(desc(n) + ' ' + p2.position + ' z' + p2.zIndex + ' ' + rect(n) + (n.shadowRoot ? ' [shadow]' : '') +
          ' "' + (n.innerText || '').replace(/\s+/g, ' ').slice(0, 30) + '"');
      }
    }
  }
  walk(document.documentElement);
  var patched = false;
  try { patched = !/native code/.test(Function.prototype.toString.call(Element.prototype.attachShadow)); } catch (x) {}
  out.push('pemburu=' + (window.__dumulAdPush ? 'ya' : 'TIDAK') + ' attachShadowDibungkus=' + patched + ' allow=' + JSON.stringify(window.__dumulAdAllow || []));
  out.push('shadowOpen=' + shadows + ' elemen~' + (20000 - budget));
  out.push('--- teks typing/join me ---'); typing.length ? out.push.apply(out, typing) : out.push('(tidak ada di dokumen utama/shadow terbuka)');
  out.push('--- iframe ---'); frames.length ? out.push.apply(out, frames) : out.push('(tidak ada)');
  out.push('--- elemen fixed/sticky (>60x30) ---'); floats.length ? out.push.apply(out, floats) : out.push('(tidak ada)');
  out.push('--- gambar besar (>=200x100) ---'); imgs.length ? out.push.apply(out, imgs) : out.push('(tidak ada)');
  out.push('--- tautan besar tanpa teks ke situs lain ---'); links.length ? out.push.apply(out, links) : out.push('(tidak ada)');
  out.push('--- catatan pemburu (frame lain ikut melapor) ---'); (window.__dumulAdLog || []).length ? out.push.apply(out, window.__dumulAdLog) : out.push('(kosong)');
  return out.join('\n');
})()
"""
}
