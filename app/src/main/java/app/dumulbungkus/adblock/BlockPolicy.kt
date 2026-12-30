package app.dumulbungkus.adblock

import app.dumulbungkus.core.Site

/**
 * v0.36.298: keputusan blokir permintaan (jalur panas `shouldBlock`) dipindah apa adanya dari [AdBlock], bersama data polanya
 * (potongan path iklan, ujung path pelacak, pelacak per host campuran, label subdomain). Pintu publiknya tetap
 * [AdBlock.shouldBlock]. Di sini tanpa Android dan tanpa state: saklar dan bacaan yang berubah-ubah (izin per situs, aturan repo/
 * pengguna, daftar host bawaan/unduhan) datang lewat [Env] yang dipanggil malas, sesuai urutan dan hubung-singkat aslinya, supaya
 * keputusannya bisa dikunci test. Catatan: [enabled] dan [strictVideo] dibaca sekali di awal panggilan (aslinya `strictVideo`
 * dibaca di tengah); keduanya `@Volatile` yang hanya berubah dari utas utama, jadi hasilnya sama.
 *
 * v0.36.429 (adblock adaptif, patch 3): satu-satunya tempat vonis ini membaca [AdScore] adalah [scoreBlocks], dipanggil di ujung
 * [decide] hanya untuk sumber daya halaman (`sub`) yang bukan media dan belum kena aturan lain. Aturannya sama dengan cermin di
 * transport JS (NETFAIL_JS): skor >= [AdScore.BLOCK], pihak ketiga, bukan satu situs, bukan situs yang diizinkan, bukan NEVER.
 */
internal object BlockPolicy {
    /** Bacaan yang disuntik [AdBlock]. */
    interface Env {
        fun hostOf(url: String): String
        fun isAllowed(host: String): Boolean
        fun isNever(host: String): Boolean

        /** [AdRules.pathHitLow]: aturan path dari repo/pengguna. */
        fun rulesPathHit(text: String, end: Int): Boolean

        /** Host dari aturan ([AdRules.allHosts]). */
        fun ruleHosts(): Set<String>

        /** Daftar host bawaan yang disaring tangan. */
        fun bundledHosts(): Set<String>

        /** Daftar host unduhan; hanya dibaca kalau bukan media. */
        fun extraHosts(): Set<String>

        /** v0.36.771: skor adaptif hanya memblokir di mode tes; mode standar skor cuma indikator. */
        fun scoreAktif(): Boolean

        /** v0.36.772: aturan tangan network hanya di mode standar; mode tes adaptif dari nol. */
        fun aturanTanganAktif(): Boolean
    }

    /**
     * v0.36.59: potongan path yang khas jaringan iklan spanduk yang domainnya terus berganti (agtcmuohbt.in, playhubconnect.com, ...).
     * Dipakai hanya untuk permintaan ke situs lain dari halaman yang dibuka ([shouldBlock]).
     */
    internal val PATH_HINTS = listOf(
        "/bn/alternative/", "/static/video/bn/", "/profile.min.js", "/adx/get/",
        "/solid.gif", "/chicken.gif", "/whob.gif", "/whoa.gif",
        "/ads/system/context.js", "/ads/system/adsbyyandex.js", // v0.36.81: Yandex Direct (host-nya juga melayani situs biasa)
        "/smartpop/", // v0.36.538: iframe smartpop (go.mayzaent.com di missav.live)
    )

    /**
     * v0.36.81: berkas iklan baku yang dilayani situs ITU SENDIRI (bukan host iklan), jadi tidak kena daftar host maupun
     * [PATH_HINTS] (pihak ketiga saja). Hanya ujung path yang cocok persis, atau potongan nama spanduk iklan yang khas.
     * Situs yang rusak karenanya: Menu > Adblock > izinkan iklan di situs itu.
     */
    internal val OWN_AD_TAIL = listOf("/pagead.js", "/adsbygoogle.js", "/widget/ads.js")
    internal val OWN_AD_PART = listOf("_ads_banner.", "/ads_banner.")

    /**
     * v0.36.119: pencocok satu lintasan untuk [OWN_AD_PART] (contains) + [OWN_AD_TAIL] (endsWith)
     * (dibangun sekali; polanya tetap). Hasilnya sama persis dengan contains/endsWith per pola yang lama.
     */
    private val ownAdMatcher = PathMatcher(OWN_AD_PART, OWN_AD_TAIL)

    /**
     * v0.36.430 (adblock adaptif, patch 6): domain layanan pelaporan error, RUM/APM, rekaman sesi, dan analitik produk/atribusi pihak ketiga.
     * Hanya dibaca kalau saklar [AdPrefs.rumGuard] nyala (bawaan MATI); cocok untuk domain itu dan semua subdomainnya. Sengaja daftar kecil
     * yang disaring tangan per layanan (bukan daftar tracker besar, bukan tebakan perilaku): tiap entri adalah domain yang kerjanya memang hanya
     * menerima telemetri atau memuat agen telemetri. Dicerminkan ke JS lewat [AdFrames.rulesJson] supaya fetch/XHR/beacon ikut gagal sungguhan.
     */
    internal val RUM_HOSTS: Set<String> = setOf(
        // pelaporan error
        "sentry.io", "sentry-cdn.com", "bugsnag.com", "rollbar.com", "raygun.io", "airbrake.io", "trackjs.com", "instabug.com", "honeybadger.io",
        // RUM / APM
        "datadoghq.com", "datadoghq.eu", "datadoghq-browser-agent.com", "browser-intake-datadoghq.com", "browser-intake-datadoghq.eu",
        "newrelic.com", "nr-data.net", "pingdom.net", "go-mpulse.net", "speedcurve.com", "appdynamics.com", "eum-appdynamics.com",
        // rekaman sesi / peta panas
        "logrocket.com", "logrocket.io", "lr-ingest.io", "lr-in.com", "lr-in-prod.com", "hotjar.com", "hotjar.io", "fullstory.com",
        "mouseflow.com", "smartlook.com", "smartlook.cloud", "clarity.ms", "inspectlet.com", "luckyorange.com", "luckyorange.net", "crazyegg.com",
        // analitik produk / atribusi
        "mixpanel.com", "mxpnl.com", "pendo.io", "branch.io", "impactradius.com", "impactradius-event.com",
    )

    /** v0.36.541: mode tes daftar host ([AdPrefs.listTest]): daftar bawaan/unduhan dibaca kosong, aturan pengguna tidak lewat sini. */
    internal fun listOrEmpty(listTest: Boolean, hosts: Set<String>): Set<String> = if (listTest) emptySet() else hosts

    /** [h] atau induk domainnya (berhenti sebelum tingkat teratas) ada di [RUM_HOSTS]. */
    private fun rumHit(h: String): Boolean {
        var x = h
        while (true) {
            if (x in RUM_HOSTS) return true
            val i = x.indexOf('.')
            if (i < 0) return false
            x = x.substring(i + 1)
            if (x.indexOf('.') < 0) return false
        }
    }

    /**
     * v0.36.430: vonis saklar RUM. Sumber daya halaman ([sub]) non-media ke host [RUM_HOSTS] dari situs lain; halaman tidak diketahui, situs
     * yang diizinkan, dan NEVER menekan, sama dengan cermin JS.
     */
    private fun rumBlocks(h: String, pageHost: String, env: Env): Boolean =
        pageHost.isNotEmpty() && rumHit(h) && !Site.same(h, pageHost) && !env.isAllowed(pageHost) && !env.isNever(h)

    /** v0.36.402: daftar platform multi-tenant ([Site.PLATFORMS]) untuk aproksimasi satu-situs di JS ([AdFrames.rulesJson]); lewat sini supaya AdFrames tidak mengimpor core. */
    internal fun platforms(): Set<String> = Site.PLATFORMS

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
    internal val TRACK_TAILS = listOf(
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
    internal class HostPath(val host: String, val pat: String, val prefix: Boolean)

    internal val HOST_PATH = listOf(
        HostPath("connect.facebook.net", "/fbevents.js", false),
        HostPath("facebook.com", "/tr/", true),
        HostPath("facebook.com", "/tr?", true),
        HostPath("s.pinimg.com", "/ct/", true),
        HostPath("redditstatic.com", "/ads/", true),
        HostPath("google.com", "/g/collect", true), // v0.36.510: GA4 lewat google.com (host-nya tidak boleh diblokir utuh)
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

    /** v0.36.510: pasangan nama parameter khas server iklan (Revive/OpenX); keduanya harus ada. */
    internal val QUERY_PAIRS = listOf("zoneid" to "bannerid", "bannerid" to "campaignid")

    private fun queryPairHit(url: String): Boolean {
        val from = url.indexOf('?')
        if (from < 0) return false
        val q = "&" + url.substring(from + 1).substringBefore('#')
        return QUERY_PAIRS.any { (a, b) -> q.contains("&$a=", ignoreCase = true) && q.contains("&$b=", ignoreCase = true) }
    }

    /** Subdomain berawalan nama pelacak/iklan baku (`ads.x.com`, `track.x.com`, `pixel.x.com`, ...); harus subdomain, bukan `ads.com`. */
    internal val TRACK_LABELS = setOf("ads", "adserver", "track", "tracking", "tracker", "pixel", "telemetry", "analytics")

    private fun trackLabel(h: String, env: Env): Boolean {
        val i = h.indexOf('.')
        if (i < 3 || i > 9) return false // v0.36.113: label terpendek "ads" (3), terpanjang "telemetry"/"analytics" (9): selain itu pasti bukan
        return h.substring(0, i) in TRACK_LABELS && Site.isSub(h) && !env.isNever(h)
    }
    // <<< v0.36.83

    /**
     * true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. [media]: pengintai mengenali
     * permintaan ini sebagai media (video, playlist): hanya daftar bawaan yang boleh memblokirnya, supaya Temuan tidak kehilangan
     * video gara-gara daftar unduhan yang luas. [sub]: permintaan sumber daya halaman (bukan navigasi/popup); hanya itu yang kena
     * heuristik nama subdomain ([trackLabel]), supaya tautan yang diketuk ke mis. tracking.kurir.com tidak diblokir.
     * [method]: metode HTTP permintaan (POST menguatkan skor di [AdScore.of]); hanya dibaca [scoreBlocks].
     * [rum]: saklar blokir analitik/RUM/replay ([AdPrefs.rumGuard], bawaan mati), hanya dibaca [rumBlocks].
     */
    fun decide(
        url: String,
        pageHost: String,
        media: Boolean,
        sub: Boolean,
        host: String?,
        enabled: Boolean,
        strictVideo: Boolean,
        env: Env,
        method: String = "GET",
        rum: Boolean = false,
    ): Boolean {
        if (!enabled) return false
        // v0.36.113: hot path: path huruf kecil dan host dihitung sekali per permintaan ([host] dari pemanggil kalau sudah ada)
        // v0.36.119: tanpa alokasi string baru kalau alamatnya sudah huruf kecil ([LowPath])
        val low = LowPath.of(url)
        // v0.36.81: berkas iklan baku milik situs sendiri (tidak lewat pemeriksaan "satu situs" di bawah)
        // hanya sumber daya halaman ([sub]): tautan yang diketuk user (navigasi/popup) ke path semacam ini tidak ditahan
        if (env.aturanTanganAktif() && sub && ownAdPath(low) && (pageHost.isEmpty() || !env.isAllowed(pageHost))) return true
        val h = host ?: env.hostOf(url)
        // v0.36.59: pola path jaringan iklan yang berganti-ganti domain (hanya pihak ketiga); berlaku juga untuk media
        if ((env.aturanTanganAktif() && pathHit(low)) || env.rulesPathHit(low.text, low.end)) {
            if (h.isNotEmpty() && (pageHost.isEmpty() || (!Site.same(h, pageHost) && !env.isAllowed(pageHost)))) return true
        }
        // v0.36.84: SDK iklan video IMA (mode ketat, hanya pihak ketiga)
        if (env.aturanTanganAktif() && strictVideo && (h == "imasdk.googleapis.com" || h.endsWith(".imasdk.googleapis.com")) &&
            (pageHost.isEmpty() || (!Site.same(h, pageHost) && !env.isAllowed(pageHost)))
        ) return true
        // v0.36.83: pelacak per path di host campuran, dan subdomain bernama ads./track./pixel./...; hanya pihak ketiga
        if (env.aturanTanganAktif() && h.isNotEmpty() && (hostPathHit(url, h) || (sub && !media && trackLabel(h, env))) &&
            (pageHost.isEmpty() || (!Site.same(h, pageHost) && !env.isAllowed(pageHost)))
        ) return true
        // v0.36.510: pasangan query server iklan; hanya sumber daya halaman non-media pihak ketiga, halaman harus diketahui
        if (env.aturanTanganAktif() && sub && !media && h.isNotEmpty() && pageHost.isNotEmpty() && queryPairHit(url) &&
            !Site.same(h, pageHost) && !env.isAllowed(pageHost) && !env.isNever(h)
        ) return true
        // v0.36.60: aturan dari repo ([AdRules]) dan dari pengguna ("Tandai iklan"): berlaku juga untuk media, karena disaring tangan
        // v0.36.113: tiga daftar host dicek dalam SATU penelusuran induk domain (dulu tiga kali)
        if (h.isEmpty()) return false
        // v0.36.429 (adblock adaptif, patch 3): host di luar semua daftar jatuh ke vonis skor, sama dengan cermin NETFAIL_JS. Hanya sumber daya halaman
        // ([sub]) dan bukan media: tautan yang diketuk (navigasi/popup) dan temuan pengintai tidak ikut. Daftar host tetap menang lebih dulu.
        // v0.36.430 (adblock adaptif, patch 6): domain telemetri/RUM/replay, hanya kalau saklarnya nyala; sebelum vonis skor karena lebih pasti
        if (env.aturanTanganAktif() && rum && sub && !media && rumBlocks(h, pageHost, env)) return true
        if (!hostListed(h, media, env)) return sub && !media && env.scoreAktif() && scoreBlocks(url, h, pageHost, method, env)
        if (pageHost.isNotEmpty()) {
            if (Site.same(h, pageHost)) return false // situsnya sendiri
            if (env.isAllowed(pageHost)) return false
        }
        return true
    }

    /**
     * v0.36.429 (adblock adaptif, patch 3): vonis skor. true kalau skor [url] >= [AdScore.BLOCK] dan terbukti pihak ketiga dari halaman
     * [pageHost], tidak satu situs, tidak diizinkan, bukan NEVER ([AdScore.wouldBlock], definisi yang sama dengan skor bayangan). Halaman
     * tidak diketahui ([pageHost] kosong) tidak pernah memblokir, seperti cermin JS. Segmen media (ekstensi dikenali [AdScore.MEDIA_EXT])
     * dilewati. Jalur panas: hampir semua permintaan berhenti di cek skor tanpa membaca konteks; [Site.same] dan izin hanya dibaca untuk skor tinggi.
     */
    private fun scoreBlocks(url: String, h: String, pageHost: String, method: String, env: Env): Boolean {
        if (h.isEmpty() || pageHost.isEmpty()) return false
        val p = AdScore.of(url, method)
        if (AdScore.scoreOf(p) < AdScore.BLOCK) return false
        if (AdScore.reasonsOf(p) and AdScore.MEDIA_EXT != 0) return false
        return AdScore.wouldBlock(AdScore.withContext(p, true, Site.same(h, pageHost), env.isAllowed(pageHost), env.isNever(h)))
    }

    /**
     * v0.36.113: [h] atau salah satu induk domainnya ada di aturan ([AdRules]), daftar bawaan [hosts], atau (kecuali [media]) daftar
     * unduhan [extra]. Sama dengan tiga [inSet] terpisah yang di-OR, tapi satu penelusuran dan satu rangkaian substring.
     */
    private fun hostListed(h: String, media: Boolean, env: Env): Boolean {
        val a = env.ruleHosts()
        val b = env.bundledHosts()
        val c: Set<String> = if (media) emptySet() else env.extraHosts()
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
}
