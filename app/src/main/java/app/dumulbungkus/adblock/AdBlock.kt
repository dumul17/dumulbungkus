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
import app.dumulbungkus.adblock.AdScripts.COSMETIC_JS
import app.dumulbungkus.adblock.AdScripts.DIAGNET_JS
import app.dumulbungkus.adblock.AdScripts.DIAG_JS
import app.dumulbungkus.adblock.AdScripts.FB_APPBAR_JS
import app.dumulbungkus.adblock.AdScripts.FB_BOX_JS
import app.dumulbungkus.adblock.AdScripts.NETFAIL_JS
import app.dumulbungkus.adblock.AdScripts.PUSH_JS
import app.dumulbungkus.adblock.AdScripts.SWEEP_JS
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
}
