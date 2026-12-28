package app.dumulbungkus.browser.tools

import app.dumulbungkus.browser.shell.UrlSuggest
import app.dumulbungkus.browser.sniff.PopupAuth
import app.dumulbungkus.browser.sniff.SniffKind
import app.dumulbungkus.browser.tab.FbTrack
import app.dumulbungkus.browser.tab.SniffHit

/**
 * v0.36.254 (pecah BrowserActivity, cicilan aman): tiga potongan logika murni (tanpa WebView, Context, dan jaringan)
 * dipindah apa adanya dari [BrowserActivity] supaya bisa dites. Perilaku tidak berubah.
 */

/** Susunan daftar Kembali satu tab (alamat web saja, tanpa kembar berurutan). */
internal object BackTrail {
    /**
     * Tambahkan [url] ke [out] kalau berupa alamat web (`http...`) dan bukan kembaran langsung dari item terakhir [out].
     * Yang sama tapi tidak berurutan (A, B, A) tetap masuk. Mengembalikan true kalau ditambahkan.
     */
    fun offer(out: MutableList<String>, url: String?): Boolean {
        if (url == null || !url.startsWith("http") || out.lastOrNull() == url) return false
        out.add(url)
        return true
    }
}

/** v0.36.371: Kembali dari rute reel/shorts langsung ke halaman sebelum rangkaian reel (satu ketukan = satu langkah keluar, bukan satu reel). */
internal object BackJump {
    /**
     * Berapa langkah mundur (minimal 1) dari [cur] di [urls] (riwayat WebView, indeks 0..cur). Kalau [cur] rute vertikal dan ada
     * halaman bukan-vertikal sebelum rangkaiannya, lompat ke situ; geseran reel di FB/IG itu navigasi SPA jadi tanpa muat ulang.
     * Seluruh riwayat reel (dibuka langsung) atau halaman biasa = 1, seperti Kembali biasa.
     */
    fun stepsOutOfVertical(urls: List<String?>, cur: Int): Int {
        if (cur !in urls.indices || !UrlSuggest.isVerticalFeed(urls[cur])) return 1
        var i = cur
        while (i >= 0 && UrlSuggest.isVerticalFeed(urls[i])) i--
        return if (i < 0) 1 else cur - i
    }
}

/** Nama dasar berkas "Simpan halaman" (tanpa ekstensi). */
internal object SaveName {
    const val MAX_LENGTH = 80
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    /**
     * Judul halaman ([title]; kosong atau spasi saja = [host]) tanpa karakter terlarang di nama file (tiap rentetannya jadi satu
     * spasi), dipotong [MAX_LENGTH] karakter, lalu dirapikan. Hasil kosong jadi [fallback] (dari resource pemanggil).
     */
    fun of(title: String?, host: String, fallback: String): String =
        title.orEmpty().ifBlank { host }
            .replace(forbidden, " ").trim().take(MAX_LENGTH).trim().ifEmpty { fallback }
}

/**
 * Host dari alamat lewat `java.net.URI`. Sengaja BUKAN [UrlSuggest.hostOf] (potongan string, huruf kecil, tanpa `www.`) dan bukan
 * `AdBlock.hostOf`: hasil ketiganya beda untuk alamat yang sama, jadi jangan disatukan tanpa menguji pemakainya satu per satu.
 */
internal object PageHost {
    fun of(url: String): String =
        try {
            java.net.URI(url).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
}

/**
 * v0.36.265 (pecah BrowserActivity, cicilan aman kedua): lima potongan pembukuan murni (tanpa WebView, Context, dan jaringan)
 * dipindah apa adanya dari [BrowserActivity] supaya bisa dites. Perilaku tidak berubah.
 */

/** Batas geser antar tab. */
internal object TabRange {
    /** true kalau tab di [cur] + [dir] masih ada di antara [size] tab. Di ujung tidak berputar. */
    fun canMove(cur: Int, size: Int, dir: Int): Boolean = (cur + dir) in 0 until size
}

/** Susunan awal tombol bar browser. */
internal object BarDefaults {
    /** Bawaan bar: hanya Kembali dan Maju; id lain (termasuk yang baru di versi berikutnya) tersembunyi sampai ditambahkan user. */
    fun hidden(ids: List<String>): List<String> = ids.filter { it != "kembali" && it != "maju" }
}

/** Daftar trek DASH Facebook yang pernah terlihat di halaman ini. */
internal object FbTrackBook {
    /**
     * Catat trek baru di [tracks] kecuali [key]-nya sudah ada (mengembalikan null). Urutan [FbTrack.seq] melanjutkan yang
     * terbesar yang masih ada, lalu yang paling lama dibuang sampai tinggal [max]. Mengembalikan trek yang baru dicatat.
     */
    fun offer(tracks: MutableList<FbTrack>, url: String, key: String, audio: Boolean, label: String, max: Int): FbTrack? {
        if (tracks.any { it.key == key }) return null
        val t = FbTrack(key, url, audio, label, (tracks.maxOfOrNull { it.seq } ?: 0) + 1)
        tracks.add(t)
        while (tracks.size > max) tracks.removeAt(0)
        return t
    }
}

/** Batas jumlah temuan per halaman. */
internal object HitBook {
    /**
     * Buang temuan paling lama dari [hits] sampai tinggal [maxHits]; alamat dan kunci yang terbuang ikut dikeluarkan dari
     * [posted], kalau tidak alamat itu tak bisa masuk lagi di halaman ini. Kalau [posted] lebih dari [maxPosted] isinya dikosongkan
     * (terburuknya satu alamat diposting ulang sekali).
     */
    fun trim(hits: MutableMap<String, SniffHit>, posted: MutableSet<String>, maxHits: Int, maxPosted: Int) {
        while (hits.size > maxHits) {
            val gone = hits.remove(hits.keys.first()) ?: break
            posted.remove(gone.url)
            posted.remove(gone.key)
        }
        if (posted.size > maxPosted) posted.clear()
    }
}

/** Header yang dititipkan ke pengunduh untuk satu alamat temuan. */
internal object RequestHeaders {
    /**
     * v0.36.685: cookie halaman asal boleh melengkapi cookie alamat tujuan hanya bila keduanya
     * sesama situs (eTLD+1, dinilai [sameSite]) dan tidak turun HTTPS ke HTTP. Cookie sesi yang
     * host-only di halaman asal (mis. Accounts Center) tidak dikembalikan `getCookie` untuk
     * subdomain unduhannya, padahal saringan pengiriman ([app.dumulbungkus.core.OwnedHeaders])
     * memang mengizinkan cookie sesama situs; tanpa tangkapan asal ini GET asli ditolak server.
     */
    fun cookieAsalBoleh(targetUrl: String, originUrl: String, sameSite: (String, String) -> Boolean): Boolean {
        val targetHost = PageHost.of(targetUrl)
        val originHost = PageHost.of(originUrl)
        if (targetHost.isEmpty() || originHost.isEmpty()) return false
        val downgrade = originUrl.startsWith("https://", ignoreCase = true) &&
            !targetUrl.startsWith("https://", ignoreCase = true)
        return !downgrade && sameSite(targetHost, originHost)
    }

    /**
     * Gabung string cookie urut prioritas (tujuan dulu, lalu asal). Isi tiap sumber dibiarkan
     * utuh dan urutannya tidak diubah: urutan cookie browser menaruh path paling spesifik di
     * depan, jadi duplikat nama dalam satu string tidak boleh dirapikan jadi yang terakhir
     * menang. Sumber berikutnya hanya menambahkan nama yang belum ada dari sumber sebelumnya.
     * Cookie `__Host-` dari halaman asal dilewati karena awalan itu mengikatnya ke host asal;
     * cookie `__Host-` milik tujuan sendiri tetap utuh. Hasil kosong = null (tidak ada header
     * Cookie). Nilai cookie tidak pernah dicatat di log.
     */
    fun cookieGabungan(priorityRaws: List<String?>): String? {
        val seen = HashSet<String>()
        val out = ArrayList<String>()
        for ((index, raw) in priorityRaws.withIndex()) {
            val baru = raw.orEmpty().split(";").map { it.trim() }
                .filter { pair ->
                    val name = pair.substringBefore('=').trim()
                    pair.indexOf('=') > 0 && name.isNotEmpty() && name !in seen &&
                        !(index > 0 && name.startsWith("__Host-"))
                }
            out += baru
            seen += baru.map { it.substringBefore('=').trim() }
        }
        return out.joinToString("; ").ifEmpty { null }
    }

    /**
     * User-Agent, lalu Referer ([referer], kosong = [pageUrl], keduanya kosong = tanpa Referer), lalu [frame] (Referer/Origin milik frame
     * player, menimpa Referer di tempatnya), lalu Cookie kalau [cookie] tidak kosong. Urutan kunci dijaga.
     */
    fun compose(userAgent: String, referer: String, pageUrl: String, frame: Map<String, String>, cookie: String?): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        headers["User-Agent"] = userAgent
        val ref = referer.ifEmpty { pageUrl }
        if (ref.isNotEmpty()) headers["Referer"] = ref
        headers.putAll(frame)
        cookie?.takeIf { it.isNotEmpty() }?.let { headers["Cookie"] = it }
        return headers
    }
}

/**
 * v0.36.266 (pecah BrowserActivity, cicilan aman ketiga): dua potongan murni lagi dipindah apa adanya dari [BrowserActivity]
 * supaya bisa dites. Perilaku tidak berubah.
 */

/**
 * Jatah per halaman: pengukuran temuan ([BrowserActivity.probe]) dan unduhan tanpa dialog ([BrowserActivity.downloadLink]).
 * Diisi ulang tiap halaman dimulai ([reset]). Utas utama saja.
 */
internal class PageQuota(private val maxProbes: Int, private val maxAutoStarts: Int) {
    private var probes = maxProbes
    private var starts = 0

    /** Isi ulang kedua jatah. */
    fun reset() {
        probes = maxProbes
        starts = 0
    }

    /** Ambil satu jatah pengukuran; false kalau sudah habis (tiap panggilan tetap dihitung). */
    fun takeProbe(): Boolean = --probes >= 0

    /** Ambil satu jatah unduhan tanpa dialog; false kalau sudah lewat batas (tiap panggilan tetap dihitung). */
    fun takeAutoStart(): Boolean = ++starts <= maxAutoStarts
}

/** Jenis temuan dari laporan frame. */
internal object FrameMediaKind {
    /** [classified] (hasil [MediaSniffer.classify]) menang; kalau null, huruf laporan [k]: `a` = audio, `h` = HLS, selain itu video. */
    fun of(classified: SniffKind?, k: Char): SniffKind = classified ?: when (k) {
        'a' -> SniffKind.AUDIO
        'h' -> SniffKind.HLS
        else -> SniffKind.VIDEO
    }
}

/**
 * v0.36.267 (pecah BrowserActivity, cicilan aman keempat): tiga potongan keputusan kecil dipindah apa adanya dari
 * [BrowserActivity] supaya bisa dites. Perilaku tidak berubah.
 */

/** Jenis sasaran ketukan ([android.webkit.WebView.HitTestResult]). */
internal object TapTarget {
    /** Tautan teks atau gambar bertautan. */
    fun isAnchor(type: Int): Boolean =
        type == android.webkit.WebView.HitTestResult.SRC_ANCHOR_TYPE || type == android.webkit.WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE

    /**
     * v0.36.621 r2: ketukan teks `mailto:`/`tel:` dilaporkan WebView sebagai EMAIL/PHONE_TYPE,
     * bukan SRC_ANCHOR, dan [extra] tanpa skema (alamat/nomor saja). Cocokkan [raw] tanpa skema
     * (query/fragment/parameter dibuang) dengan [extra]; skrip yang melempar alamat lain tidak cocok.
     */
    fun schemeTap(type: Int, extra: String?, raw: String): Boolean {
        val e = extra?.trim().orEmpty()
        if (e.isEmpty()) return false
        val skema = when (type) {
            android.webkit.WebView.HitTestResult.EMAIL_TYPE -> "mailto:"
            android.webkit.WebView.HitTestResult.PHONE_TYPE -> "tel:"
            else -> return false
        }
        if (!raw.startsWith(skema, ignoreCase = true)) return false
        val isi = raw.substring(skema.length).substringBefore('?').substringBefore('#').substringBefore(';').trim()
        return isi.equals(e, ignoreCase = true)
    }

    /** Tautan sungguhan: jenis [isAnchor] dan [extra] berupa alamat `http...` (huruf besar-kecil tidak dibedakan). */
    fun onHttpLink(type: Int, extra: String?): Boolean = isAnchor(type) && extra?.startsWith("http", ignoreCase = true) == true

    /**
     * v0.36.599: ketukan pada tautan aplikasi (`tg:`/`intent:`/`magnet:`): bukti user sendiri yang memilih keluar ke app,
     * jadi fallback https-nya bukan pengalihan skrip. Skrip yang memanggil `location='intent://...'` sesudah
     * ketukan bukan-tautan tidak punya bukti ini (extra kosong/bukan anchor).
     */
    fun onAppLink(type: Int, extra: String?): Boolean = isAnchor(type) &&
        (extra?.startsWith("tg:", ignoreCase = true) == true || extra?.startsWith("intent:", ignoreCase = true) == true ||
            extra?.startsWith("magnet:", ignoreCase = true) == true)

    /**
     * v0.36.618: ketukan anchor http hanya bukti pilihan user untuk tujuan SE-SITUS dengan anchor itu.
     * Lapangan 2026-12-25 (sebokep): ketukan tautan satu situs, skrip window.open ke kykay lintas situs,
     * vonis lama POPUP-TAB karena onLink generik, lalu hop trip.com lolos sebelum rantai ditahan.
     * Anchor A tidak memberi izin skrip membuka/menavigasi B lintas situs; target=_blank sungguhan
     * anchor dan tujuannya se-situs, jadi tetap lolos. [anchorUrl] = href asli (gambar bertautan
     * lewat requestFocusNodeHref), bukan extra gambar.
     */
    fun genuineLink(type: Int, anchorUrl: String?, targetUrl: String, hostOf: (String) -> String, sameSite: (String, String) -> Boolean): Boolean {
        if (!onHttpLink(type, anchorUrl)) return false
        val a = hostOf(anchorUrl.orEmpty())
        val b = hostOf(targetUrl)
        return a.isNotEmpty() && b.isNotEmpty() && sameSite(a, b)
    }
}

/** Referer permintaan sub-sumber daya. */
internal object PageReferer {
    /** Header `Referer` dari [headers] kalau ada dan tidak kosong, kalau tidak [pageUrl]. */
    fun of(headers: Map<String, String>?, pageUrl: String): String = headers?.get("Referer").orEmpty().ifEmpty { pageUrl }
}

/** Anti-loop muat segar: tab dan alamat yang sama tidak dimuat segar lagi dalam [windowMs]. Utas utama saja. */
internal class FreshLoadGuard(private val windowMs: Long) {
    private var tab: Any? = null
    private var url: String? = null
    private var at = 0L

    /** true = boleh (dan dicatat sebagai terakhir); false = kembaran dari tab dan alamat yang sama dalam [windowMs]. */
    fun allow(tab: Any, url: String, now: Long): Boolean {
        if (this.tab === tab && this.url == url && now - at < windowMs) return false
        this.tab = tab
        this.url = url
        at = now
        return true
    }
}

/**
 * v0.36.578 (M5): rem penambah jatah pindai kosmetik saat rute SPA berganti. Cap pindai (30/40/300)
 * habis di halaman SPA berumur panjang dan tidak ada onPageStarted untuk rute berikut, jadi runtuh
 * slot/sapuan/pencatat mati diam-diam. Rute baru boleh menambah jatah hanya kalau: tab yang sama
 * dengan catatan terakhir (atau tab baru, dibandingkan ke alamat muat awal [baseUrl]), rute
 * (query ikut; fragmen hanya kalau berbentuk rute `#/` atau `#!`, jangkar biasa bukan rute baru) benar-benar berubah, dan jeda
 * [minIntervalMs] sejak penambahan terakhir lewat — situs yang pushState bergantian sambil bermutasi
 * tidak bisa membuat pindai jalan tanpa henti. Navigasi yang ditahan jeda tetap dicatat rutenya,
 * jadi tidak menagih penambahan belakangan lewat perubahan hash. Utas utama saja.
 */
internal class SpaCapReset(private val minIntervalMs: Long = 10_000L) {
    private var tab: Any? = null
    private var route: String? = null
    private var at: Long? = null

    /** Dokumen baru dimuat di [tab] pada [url]: catatan rute/jeda mulai dari sini, cap JS juga segar. */
    fun seed(tab: Any, url: String?) {
        this.tab = tab
        route = routeOf(url)
        at = null
    }

    /** true = rute SPA baru, jatah pindai boleh ditambah (dan dicatat). */
    fun allow(tab: Any, url: String?, baseUrl: String?, now: Long): Boolean {
        val r = routeOf(url) ?: return false
        if (this.tab !== tab) {
            this.tab = tab
            route = routeOf(baseUrl)
            at = null
        }
        if (r == route) return false
        route = r
        val last = at
        if (last != null && now - last < minIntervalMs) return false
        at = now
        return true
    }

    private fun routeOf(url: String?): String? {
        val u = url.orEmpty()
        if (!u.startsWith("http://", ignoreCase = true) && !u.startsWith("https://", ignoreCase = true)) return null
        // r2: router berbasis hash (`#/…`, `#!…`) juga rute SPA; jangkar biasa (`#komentar`) dibuang
        val frag = u.substringAfter('#', "")
        return if (frag.startsWith("/") || frag.startsWith("!")) u else u.substringBefore('#')
    }
}

/**
 * v0.36.370: rem lingkaran "proses render mati -> muat ulang -> mati lagi" per tab. Kunci per tab saja (bukan alamat: SPA
 * mengganti alamat antar-kematian). Kematian pertama dimuat ulang dengan toast, kedua sampai sebelum [max] dimuat ulang diam-diam,
 * ke-[max] dalam [windowMs] dihentikan (tidak dimuat ulang lagi). Sesudah berhenti hitungan mulai dari nol. Utas utama saja.
 */
internal class RenderDeathBrake(private val windowMs: Long = 60_000L, private val max: Int = 3) {
    enum class Verdict { RELOAD_TOAST, RELOAD_QUIET, STOP }

    private var tab: Any? = null
    private val at = ArrayList<Long>()

    fun died(tab: Any, now: Long): Verdict {
        if (this.tab !== tab) { this.tab = tab; at.clear() }
        at.removeAll { now - it >= windowMs }
        at.add(now)
        if (at.size >= max) { at.clear(); return Verdict.STOP }
        return if (at.size == 1) Verdict.RELOAD_TOAST else Verdict.RELOAD_QUIET
    }
}

/**
 * v0.36.435: popup perantara satu situs yang menyelipkan tujuan sebenarnya di query (missav `/pop?url=https%3A%2F%2Fgo.myavlive.com%2F...`).
 * Alamat perantaranya lolos karena satu situs dengan halaman, padahal tujuannya iklan; hasilnya tab kosong sesudah tujuan kena BLOK.
 * Murni (tanpa Android): hanya membongkar nilai query, vonisnya tetap milik [PopupVerdict] lewat [PopupWindows].
 */
internal object PopupWrap {
    private const val MAX = 4

    /**
     * Nilai query [url] yang sesudah dibuka SATU lapis (percent-decode) berupa alamat http(s) utuh berhost, urut kemunculan, maksimal
     * [MAX]. Nilai yang masih berbentuk `https%3A...` sesudah satu lapis (dienkode dua kali) sengaja tidak dibuka lagi. Fragmen diabaikan.
     */
    fun inner(url: String): List<String> = pairs(url).map { it.second }

    /**
     * v0.36.444: seperti [inner] tapi dengan nama parameternya (huruf kecil) di samping nilainya, karena nama itu pagar utama [Debounce].
     * [plusIsSpace] = `+` di nilai dibaca spasi (bawaan, perilaku 435 tidak berubah); [Debounce] memakai false supaya tujuan yang akan
     * DIMUAT tidak rusak (`c++` tidak jadi `c  `), sedangkan penilaian host di [inner] tidak terpengaruh.
     */
    fun pairs(url: String, plusIsSpace: Boolean = true): List<Pair<String, String>> {
        val noFrag = url.substringBefore('#')
        val q = noFrag.indexOf('?')
        if (q < 0) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        for (part in noFrag.substring(q + 1).split('&')) {
            if (out.size >= MAX) break
            val raw = part.substringAfter('=', "")
            if (raw.isEmpty()) continue
            val v = try {
                java.net.URLDecoder.decode(if (plusIsSpace) raw else raw.replace("+", "%2B"), "UTF-8")
            } catch (_: IllegalArgumentException) {
                continue
            }
            if (isWebUrl(v)) out.add(part.substringBefore('=').lowercase() to v)
        }
        return out
    }

    /**
     * Tujuan terbungkus yang ikut dinilai: kosong kecuali popup BUKAN pada tautan sungguhan dan perantaranya satu situs dengan halaman
     * ([wrapperSameSite]). Perantara layanan login ([PopupAuth]) tidak dibongkar: `redirect_uri`/`continue` mereka memang lintas situs.
     */
    fun targets(url: String, onLink: Boolean, wrapperSameSite: Boolean): List<String> =
        if (onLink || !wrapperSameSite) emptyList() else inner(url)

    private fun isWebUrl(s: String): Boolean {
        val rest = when {
            s.startsWith("https://", ignoreCase = true) -> s.substring(8)
            s.startsWith("http://", ignoreCase = true) -> s.substring(7)
            else -> return false
        }
        val host = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        return host.isNotEmpty() && !host.startsWith(".") && !host.startsWith(":") && !host.startsWith("@")
    }
}

/**
 * v0.36.444 (debounce): ketukan pada tautan yang menuju perantara pelacak (`l.facebook.com/l.php?u=<tujuan>`, `google.com/url?q=<tujuan>`,
 * `youtube.com/redirect?q=<tujuan>`, `duckduckgo.com/l/?uddg=<tujuan>`) dilompati: tujuannya dimuat langsung, perantara tidak pernah dimuat.
 * Di sini hanya tata bahasa alamatnya (murni, tanpa Android); pagar konteks (ketukan pada tautan, GET, bukan lompatan server, saklar,
 * izin situs, beda situs, vonis iklan, link share) dinilai [app.dumulbungkus.browser.page.NavGuard].
 *
 * Sempit sengaja: tepat SATU parameter bernama lazim perantara yang nilainya alamat http(s) utuh (satu lapis percent-decode), tanpa
 * parameter auth/pembayaran, jalurnya bukan segmen auth/pembayaran/bagikan/terjemah/cari, dan host perantara bukan layanan login/bayar.
 * Daftar nama ini tata bahasa perantara, bukan daftar iklan. Yang tidak terjangkau (shortener yang menyembunyikan tujuan, ouo/safelinku/
 * sfl.gl) tetap lewat timer-nya.
 */
internal object Debounce {
    /** Nama parameter yang lazim membawa tujuan di perantara. Nama di luar daftar tidak pernah dilompati, apa pun isinya. */
    private val PROXY_NAMES = setOf("q", "u", "url", "uddg", "to", "target", "dest", "destination", "redirect", "redir", "out", "goto", "link", "href", "r")

    /** Ada satu saja di alamat: batal walau ada kandidat sah. Itu alamat pulang sesudah login/bayar, bukan perantara pelacak. */
    private val AUTH_NAMES = setOf(
        "redirect_uri", "continue", "next", "return_to", "return_url", "cancel_url", "success_url", "callback", "relaystate", "samlrequest",
        "samlresponse", "code",
    )

    /**
     * Segmen jalur yang membatalkan. Auth/pembayaran sesuai inventaris; `share`/`sharer`/`sharing`/`intent`/`translate`/`search`/`submit`
     * ditambah karena `u=`/`url=`/`q=` di sana berarti "yang dibagikan/diterjemahkan/dicari", bukan tujuan lompatan.
     */
    private val BAD_SEGMENTS = setOf(
        "oauth", "oauth2", "login", "signin", "dialog", "authorize", "auth", "checkout", "pay", "payment", "billing",
        "share", "sharer", "sharing", "intent", "translate", "search", "submit",
    )

    /** Host (persis atau subdomainnya) yang tidak pernah jadi perantara pelacak. facebook/instagram/youtube/google/duckduckgo sengaja tidak di sini. */
    private val SAFE_HOSTS = listOf(
        "accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com", "paypal.com", "stripe.com", "github.com",
    )

    private const val MAX_URL = 4096

    /** Tujuan yang akan dimuat langsung untuk perantara [url], atau null kalau bukan perantara yang boleh dilompati. */
    fun candidate(url: String): String? {
        if (url.length > MAX_URL) return null
        val rest = when {
            url.startsWith("https://", ignoreCase = true) -> url.substring(8)
            url.startsWith("http://", ignoreCase = true) -> url.substring(7)
            else -> return null
        }
        val noFrag = url.substringBefore('#')
        val q = noFrag.indexOf('?')
        if (q < 0) return null

        val names = noFrag.substring(q + 1).split('&').map { decodeName(it.substringBefore('=')) }
        if (names.any { it in AUTH_NAMES } || ("state" in names && "client_id" in names)) return null

        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        val host = authority.substringAfterLast('@').substringBefore(':').lowercase().removeSuffix(".").removePrefix("www.")
        if (host.isEmpty() || SAFE_HOSTS.any { host == it || host.endsWith(".$it") }) return null
        val path = rest.substring(authority.length).substringBefore('?').substringBefore('#')
        for (seg in path.lowercase().split('/')) {
            if (seg.isNotEmpty() && (seg in BAD_SEGMENTS || seg.substringBefore('.') in BAD_SEGMENTS)) return null
        }

        val cands = PopupWrap.pairs(url, plusIsSpace = false).filter { it.first in PROXY_NAMES }
        if (cands.size != 1) return null
        val dest = cands[0].second
        return if (dest.length > MAX_URL || dest == url) null else dest
    }

    private fun decodeName(raw: String): String = try {
        java.net.URLDecoder.decode(raw, "UTF-8").lowercase()
    } catch (_: IllegalArgumentException) {
        raw.lowercase()
    }
}

/**
 * v0.36.445: bentuk alamat redirector/smartlink iklan `/4/<hex32>` (`vertueuse.org/4/c9b8...`, `araplhn.org/4/f309...?refer=...`): host
 * berganti-ganti, jalurnya tetap. Dari bukti lapangan saja (log sfile dan suryatunnel, dua hari), sempit sengaja: jalur PERSIS dua segmen,
 * `/4/` + tepat 32 hex (A-F juga), sesudahnya hanya query/fragmen. Tidak ada syarat query atau nama parameter. Slash ekor, segmen ekstra,
 * panjang hex lain, `/44/`, `/v4/`, `/blog/4/...`, dan bentuk persen-encoded tidak cocok (mentah saja). Melebarkan sekarang = menebak;
 * label Diagnosa [POPUP_LABEL]/[NAV_LABEL] yang membuat varian berikutnya terlihat.
 *
 * Murni (tanpa Android): hanya tata bahasa + pagar konteks; vonisnya TAHAN + spanduk Buka (bukan blokir keras), eksekusinya milik
 * [app.dumulbungkus.browser.shell.PopupWindows] dan [app.dumulbungkus.browser.page.NavGuard]. Tanpa state dan tanpa memori host.
 */
internal object AdShape {
    /** Label Diagnosa popup yang ditahan karena bentuk (vonis lain, mis. SCRIPT, kalah supaya buktinya terukur). */
    const val POPUP_LABEL = "POPUP-POLA"

    /** Label Diagnosa navigasi utama (atau tujuan debounce) yang ditahan karena bentuk. */
    const val NAV_LABEL = "TAHAN-POLA"

    private const val MAX_URL = 4096
    private const val HEX_LEN = 32

    /** [url] berbentuk `http(s)://<host>/4/<hex32>` dengan hanya query/fragmen sesudahnya. Murah: dipanggil di popup dan navigasi utama saja. */
    fun redirector(url: String): Boolean {
        if (url.length > MAX_URL) return false
        val rest = when {
            url.startsWith("https://", ignoreCase = true) -> url.substring(8)
            url.startsWith("http://", ignoreCase = true) -> url.substring(7)
            else -> return false
        }
        val authority = rest.takeWhile { it != '/' && it != '?' && it != '#' }
        if (authority.isEmpty() || authority.startsWith(".") || authority.startsWith(":") || authority.startsWith("@")) return false
        val path = rest.substring(authority.length).substringBefore('?').substringBefore('#')
        if (path.length != 3 + HEX_LEN || !path.startsWith("/4/")) return false
        for (i in 3 until path.length) {
            val c = path[i]
            if (c !in '0'..'9' && c !in 'a'..'f' && c !in 'A'..'F') return false
        }
        return true
    }

    /**
     * Ditahan karena bentuk: [enabled] (saklar pemanggil), halaman asal diketahui, [url] berbentuk [redirector], dan pagar konteks:
     * tujuan beda situs dari asal, asal dan tujuan tidak diizinkan per situs, tujuan bukan NEVER ([isNever]), bukan layanan login
     * tepercaya ([trustedNav] + [PopupAuth.HOSTS]). Tautan satu situs dengan asal tidak disentuh (urusan situsnya sendiri).
     * Bacaan datang lewat lambda supaya urutan dan hubung-singkatnya bisa dites tanpa Android.
     */
    fun held(
        url: String,
        pageHost: String,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        isNever: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
    ): Boolean {
        if (!enabled || pageHost.isEmpty() || !redirector(url)) return false
        val h = hostOf(url)
        if (h.isEmpty() || sameSite(h, pageHost) || isAllowed(pageHost) || isAllowed(h) || isNever(h) || trustedNav(h)) return false
        return PopupAuth.HOSTS.none { h == it || h.endsWith(".$it") }
    }
}

/**
 * v0.36.437 (popup B): tab yang baru lahir dari popup (penanda `Tab.popupBornAt`) dan hop pertamanya kena BLOK (lompatan server tanpa
 * gestur) ditutup sendiri, balik ke tab pembuka. Semua pagar ada di sini supaya jadi baris test, bukan logika tersebar di Activity.
 * Hanya BLOK (bukan TAHAN) dan hanya hop server; lompatan JS dan SKEMA-TOLAK sengaja di luar lingkup.
 */
internal object PopupBorn {
    /** Umur maksimum penanda; lewat dari ini tab dianggap milik user. Keputusan rasa: hop server yang sehat selesai jauh di bawah ini. */
    const val MAX_AGE_MS = 15_000L

    /** [ageMs] = sekarang - waktu lahir; negatif (jam mundur) dianggap tidak sah. */
    fun shouldClose(
        popupBorn: Boolean,
        isRedirect: Boolean,
        hasGesture: Boolean,
        canGoBack: Boolean,
        baseEmpty: Boolean,
        tabCount: Int,
        stillCurrent: Boolean,
        ageMs: Long,
    ): Boolean = popupBorn && isRedirect && !hasGesture && !canGoBack && baseEmpty && tabCount > 1 && stillCurrent && ageMs in 0..MAX_AGE_MS

    /** Bukti tab ini sudah jadi tab beneran, penanda dicabut: gestur user, atau navigasi utama yang bukan lompatan server. */
    fun settledBy(isRedirect: Boolean, hasGesture: Boolean): Boolean = hasGesture || !isRedirect
}

/**
 * v0.36.566: callback async (popup, Tandai iklan) hanya sah untuk konteks yang ditangkap saat mulai.
 * Tab/halaman bergeser atau pemilih dibatalkan (generasi naik) = jawaban basi, dibuang diam-diam
 * daripada ditempel ke situs/tab yang salah.
 */
internal object KonteksBasi {
    fun pickerSegar(generasiKetuk: Int, generasiKini: Int, webSama: Boolean, hostKetuk: String, hostKini: String, activityMati: Boolean): Boolean =
        !activityMati && generasiKetuk == generasiKini && webSama && hostKetuk.isNotEmpty() && hostKetuk == hostKini

    /**
     * v0.36.574 (BV1): callback async dari tab penyamaran hanya sah selama sesi penyamaran yang sama
     * masih hidup. Generasi naik tiap wipe, jadi popup yang alamatnya tiba sesudah sesi berakhir
     * (atau sesudah sesi baru lahir) dibuang, tidak menghidupkan lagi alamat sesi lama. Tab biasa
     * tidak terpengaruh wipe penyamaran.
     */
    fun sesiSegar(incognito: Boolean, generasiTangkap: Int, generasiKini: Int): Boolean =
        !incognito || generasiTangkap == generasiKini
}

/** Nasib popup yang sudah punya alamat; [label] = baris di Diagnosa. */
internal enum class PopupVerdict(val label: String) {
    AD("POPUP-IKLAN"),
    SCRIPT("POPUP-SKRIP"),
    TAB("POPUP-TAB"),
    ;

    companion object {
        /**
         * [siteAllowed], [sameSiteOrLogin], dan [spamSite] hanya ditanya kalau syarat di depannya lolos.
         * v0.36.658: di situs bertanda spam popup, anchor lintas situs tidak lagi bukti pilihan user
         * (anchor overlay transparan di atas player href-nya langsung ke iklan); tujuan se-situs/login
         * tetap lolos lewat [sameSiteOrLogin], situs diizinkan tetap lolos lewat [siteAllowed].
         */
        fun of(
            ad: Boolean,
            adblockOn: Boolean,
            onLink: Boolean,
            siteAllowed: () -> Boolean,
            sameSiteOrLogin: () -> Boolean,
            spamSite: () -> Boolean = { false },
        ): PopupVerdict = when {
            ad -> AD
            adblockOn && !siteAllowed() && !sameSiteOrLogin() && (!onLink || spamSite()) -> SCRIPT
            else -> TAB
        }
    }
}
