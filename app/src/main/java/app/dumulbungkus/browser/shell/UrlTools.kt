package app.dumulbungkus.browser.shell

import app.dumulbungkus.core.TeraBoxLinks
import app.dumulbungkus.core.UrlHost

/**
 * v0.36.79: saran alamat di kolom URL browser. Murni logika (tanpa Android), supaya mudah diuji.
 *
 * Sumber saran, urut kepentingan: bookmark, pintasan Beranda, riwayat (terbaru dulu), lalu daftar situs populer bawaan.
 * Yang cocok diawal host paling atas, lalu yang memuat teksnya di host, di alamat, di judul. Halaman utama situs
 * naik di atas tautan dalam yang sama-sama cocok. Satu host paling banyak dua baris.
 */
object UrlSuggest {
    /** [kind]: 'b' bookmark, 's' pintasan, 'h' riwayat, 'p' populer bawaan. */
    class Cand(val url: String, val title: String, val kind: Char)

    class Item(val url: String, val title: String, val kind: Char)

    val POPULAR = listOf(
        "google.com", "youtube.com", "facebook.com", "instagram.com", "tiktok.com", "x.com", "whatsapp.com",
        "wikipedia.org", "github.com", "reddit.com", "netflix.com", "twitch.tv", "spotify.com", "soundcloud.com",
        "pinterest.com", "linkedin.com", "telegram.org", "mediafire.com", "terabox.com", "drive.google.com",
        "mail.google.com", "maps.google.com", "translate.google.com", "bing.com", "duckduckgo.com", "chatgpt.com",
        "claude.ai", "tokopedia.com", "shopee.co.id", "bukalapak.com", "detik.com", "kompas.com", "cnnindonesia.com",
        "liputan6.com", "kumparan.com", "tribunnews.com", "traveloka.com", "tiket.com", "gojek.com", "vidio.com",
    )

    /** Aturannya di [UrlHost] (core), dipakai bersama `LinkClean`. */
    fun norm(u: String): String = UrlHost.norm(u)

    fun hostOf(u: String): String = UrlHost.hostOf(u)

    /**
     * v0.36.238/v0.36.239: rute feed vertikal (reel Facebook/Instagram, Shorts YouTube). Isinya menggulir sendiri di
     * kontainer internal (scroll-snap), dokumennya tidak menggulir, jadi tarik-ke-bawah harus dimatikan di rute ini:
     * WebView selalu terbaca "di paling atas" dan gestur geser dicuri jadi muat ulang. Dibaca dari alamat hidup per
     * sentuhan, jadi pindah rute SPA ikut tertangkap. Feed biasa ketiga situs tidak ikut.
     */
    fun isVerticalFeed(u: String?): Boolean {
        if (u.isNullOrEmpty()) return false
        val h = hostOf(u)
        val seg = norm(u).substringAfter('/', "").substringBefore('?').substringBefore('#').substringBefore('/')
        fun hostIs(domain: String) = h == domain || h.endsWith(".$domain")
        return when {
            hostIs("facebook.com") || hostIs("instagram.com") -> seg == "reel" || seg == "reels"
            hostIs("youtube.com") -> seg == "shorts"
            else -> false
        }
    }

    /**
     * v0.36.240: rute beranda Facebook saja (path kosong atau home.php). Watchdog skeleton hanya dipasang di rute ini:
     * balik ke beranda lewat SPA bisa meninggalkan placeholder loading yang fetch feed-nya tidak pernah dilanjutkan.
     */
    fun isFbHome(u: String?): Boolean {
        if (u.isNullOrEmpty()) return false
        val h = hostOf(u)
        if (!(h == "facebook.com" || h.endsWith(".facebook.com"))) return false
        val seg = norm(u).substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/')
        return seg.isEmpty() || seg == "home.php"
    }

    /**
     * v0.36.252: alamat yang dibuka untuk teks [t] (sudah di-trim, tidak kosong; dipindah dari BrowserActivity.go): alamat http(s)
     * apa adanya, yang mirip alamat diberi https://, selain itu dicari lewat [search].
     */
    fun toUrl(t: String, search: (String) -> String): String = when {
        t.startsWith("http://", true) || t.startsWith("https://", true) -> t
        LOCAL_ADDR.matches(t) -> "http://$t" // v0.36.443: server lokal biasanya HTTP polos, https:// di sini pasti gagal
        !t.contains(' ') && t.contains('.') -> "https://$t"
        else -> search(t)
    }

    /**
     * v0.36.443: alamat perangkat ini sendiri tanpa skema, dengan port dan/atau jalur (`localhost:8080/tes.html`, `127.0.0.1:8000`); nama saja tanpa keduanya tidak dihitung.
     * Hanya dua nama ini, sama dengan yang diizinkan `res/xml/network_security_config.xml`; IP jaringan lokal lain tidak.
     */
    private val LOCAL_ADDR = Regex("""(?i)(localhost|127\.0\.0\.1)(:\d{1,5}([/?#]\S*)?|[/?#]\S*)""")

    /** Teks yang diketik terlihat seperti alamat (tanpa spasi, ada titik, atau alamat perangkat ini): Enter membukanya, bukan mencarinya. */
    fun looksLikeUrl(q: String): Boolean {
        val t = q.trim()
        return t.isNotEmpty() && ((!t.contains(' ') && t.contains('.')) || LOCAL_ADDR.matches(t))
    }

    fun suggest(query: String, cands: List<Cand>, limit: Int = 6): List<Item> {
        val q = norm(query)
        if (q.isEmpty()) return emptyList()
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        class Scored(val c: Cand, val key: String, val score: Int, val idx: Int)
        val scored = ArrayList<Scored>()
        for ((i, c) in cands.withIndex()) {
            val u = norm(c.url)
            if (u.isEmpty()) continue
            val host = u.substringBefore('/')
            val title = c.title.lowercase()
            var s = -1
            if (host.startsWith(q) || u.startsWith(q)) {
                s = 100
            } else if (host.contains(q)) {
                s = 70
            } else if (u.contains(q)) {
                s = 50
            } else if (title.contains(q)) {
                s = 40
            } else if (tokens.size > 1 && tokens.all { title.contains(it) || u.contains(it) }) {
                s = 35
            }
            if (s < 0) continue
            s += when (c.kind) {
                'b' -> 15
                's' -> 10
                'p' -> -10
                else -> 0
            }
            s -= minOf(u.length, 100) / 10
            if (u != host) s -= 12 // tautan dalam di bawah halaman utama situs yang sama-sama cocok
            scored.add(Scored(c, u, s, i))
        }
        scored.sortWith(compareByDescending<Scored> { it.score }.thenBy { it.idx })
        val seen = HashSet<String>()
        val perHost = HashMap<String, Int>()
        val out = ArrayList<Item>()
        for (s in scored) {
            if (out.size >= limit) break
            if (!seen.add(s.key)) continue
            val h = s.key.substringBefore('/')
            val n = perHost[h] ?: 0
            if (n >= 2) continue
            perHost[h] = n + 1
            out.add(Item(s.c.url, s.c.title, s.c.kind))
        }
        return out
    }
}

/**
 * v0.36.240: keputusan murni watchdog skeleton beranda FB. Status probe dari JS: "busy" (masih memuat),
 * "empty"/"ok" (dokumen kosong/sehat tanpa penanda loading), "feed:<len>" (artikel sudah ada),
 * "skeleton:<len>" (penanda loading ada, artikel nol, <len> = panjang teks), "overlay"/"active"
 * (v0.36.615: dialog terlihat atau user berinteraksi, watchdog menunda, bukan nyangkut). Nyangkut hanya
 * kalau dua probe berjarak beberapa detik sama-sama skeleton/thin dan teksnya tidak bertambah: itu
 * pembeda lambat vs macet.
 */
object FbSkeleton {
    const val MAX_TICKS = 10
    /** v0.36.615: batas probe tunda overlay/aktif (tiap 6 dtk, ~5 menit) supaya rantai tidak hidup selamanya. */
    const val MAX_DEFERS = 50
    const val MAX_FIRES = 2
    const val RESET_MS = 120_000L

    private val log = ArrayDeque<String>()

    fun note(line: String) {
        log.addLast(line)
        while (log.size > 12) log.removeFirst()
    }

    fun report(): String = if (log.isEmpty()) "(belum ada probe)" else log.joinToString("\n")

    fun stuck(first: String?, second: String?): Boolean {
        val a = len(first) ?: return false
        val b = len(second) ?: return false
        return b <= a
    }

    private fun len(status: String?): Int? = when {
        status == "empty" -> 0
        status?.startsWith("skeleton:") == true || status?.startsWith("thin:") == true -> status.substringAfter(':').toIntOrNull()
        else -> null
    }
}

/**
 * v0.36.241: gerbang masuk rute feed vertikal lewat SPA. Dokumen yang dimuat sebagai feed (autoplay butuh ketukan,
 * v0.36.158) lalu pindah ke reel tanpa muat halaman: membalik `mediaPlaybackRequiresUserGesture` di tengah dokumen
 * terbukti tidak mempan di HP (reel berikutnya diam sesudah jendela aktivasi ketukan habis; muat ulang menyembuhkan).
 * Jadi masuk rute vertikal dari dokumen ketat harus muat segar sekali, supaya setelan longgar terpasang sebelum
 * dokumen dimuat. Geser antar-reel (vertikal ke vertikal) tidak pernah memicu; keluar lalu masuk lagi memicu lagi
 * karena setelan diketatkan lagi saat keluar. Dokumen yang memang dimuat longgar (masuk reel langsung, host
 * YouTube yang longgar di semua rute) tidak dimuat segar. Murni, tanpa Android.
 */
object VerticalEntry {
    class Gate {
        private var prevVertical = false
        private var docLoose = false

        /** Dokumen baru mulai dimuat di [vertical] dengan setelan autoplay [loose] terpasang sebelum muat. */
        fun pageStarted(vertical: Boolean, loose: Boolean) {
            prevVertical = vertical
            docLoose = loose
        }

        /** WebView titipan/tab ditahan dipasang lagi: anggap dokumennya sesuai alamat yang tampil. */
        fun reset(vertical: Boolean, loose: Boolean) = pageStarted(vertical, loose)

        /**
         * Alamat riwayat berubah (SPA/Kembali) ke rute [vertical]. [routeNeedsFresh] = kebijakan rute ini memang
         * beda dari luar rute (FB/IG; YouTube longgar di semua rute jadi tidak perlu). True = muat segar sekali.
         */
        fun history(vertical: Boolean, routeNeedsFresh: Boolean): Boolean {
            if (!vertical) {
                prevVertical = false
                docLoose = false // setelan diketatkan lagi di luar rute; masuk lagi nanti harus segar lagi
                return false
            }
            if (prevVertical) return false // geser antar-reel: bukan masuk baru, jangan muat segar
            prevVertical = true
            return routeNeedsFresh && !docLoose
        }
    }
}

/**
 * v0.36.449 (peran browser): alamat yang dibawa intent ke [app.dumulbungkus.browser.BrowserActivity]. Murni logika, supaya bisa diuji.
 *
 * Dua sumber: [EXTRA_URL] (widget cari, sudah berupa alamat) dan data intent ACTION_VIEW (link dari app lain). Activity ini sekarang
 * exported, jadi hanya http:// dan https:// yang diterima; `intent:`, `file:`, `content:`, `javascript:`, dan `httpfoo:` ditolak.
 */
object ExternalLink {
    const val ACTION_VIEW = "android.intent.action.VIEW"

    private val WEB = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    /** [extra] menang atas [data]; [data] hanya dibaca kalau [action] = VIEW. Null = tidak ada alamat web. */
    fun urlOf(action: String?, data: String?, extra: String?): String? {
        extra?.trim()?.takeIf { WEB.matches(it) }?.let { return it }
        if (action != ACTION_VIEW) return null
        return data?.trim()?.takeIf { WEB.matches(it) }
    }

    /**
     * v0.36.450: link berbagi TeraBox dari app lain tidak dibuka sebagai halaman web, tapi dikirim ke layar utama (Beranda, langsung Cek).
     * Syaratnya sama dengan filter TeraBox di manifest layar utama (host TeraBox + kode share), jadi beranda `terabox.com` atau halaman
     * akun tetap terbuka di browser mini.
     */
    fun forDownloader(url: String): Boolean = TeraBoxLinks.isValid(url) && TeraBoxLinks.extractSurl(url) != null
}
