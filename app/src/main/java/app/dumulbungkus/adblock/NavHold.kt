package app.dumulbungkus.adblock

/**
 * v0.36.297: keputusan "tahan pengalihan halaman utama dari skrip" dan catatan navigasi untuk laporan Diagnosa, dipindah apa adanya
 * dari [AdBlock] (pecah AdBlock). Pintu publiknya tetap [AdBlock.shouldHoldNav] / [AdBlock.noteNav] / [AdBlock.navReport], jadi
 * pemanggil (NavGuard, PopupWindows, PopupBar, Privacy, AdblockSheet) tidak berubah. Di sini tanpa Android: bacaan yang butuh
 * Uri/prefs/ekstraktor datang lewat [Env] supaya urutan dan hubung-singkat keputusannya bisa dikunci test.
 */
internal object NavHold {
    /** Bacaan yang disuntik [AdBlock]; dipanggil malas, sesuai urutan keputusan aslinya. */
    interface Env {
        fun hostOf(url: String): String
        fun sameSite(a: String, b: String): Boolean
        fun isAllowed(host: String): Boolean

        /** Alamat ini link share yang dikenal ekstraktor ([app.dumulbungkus.core.SourceRouter]). */
        fun isShare(url: String): Boolean

        /** Host penting [AdBlock] (persis atau subdomainnya): tidak pernah ditahan. */
        fun never(host: String): Boolean
    }

    /** Layanan login/pembayaran/CDN yang lazim melempar halaman utama lewat skrip: tidak pernah ditahan (sebagai tujuan maupun asal). */
    val TRUSTED_NAV = listOf(
        "accounts.google.com", "appleid.apple.com", "apple.com", "login.microsoftonline.com", "login.live.com", "microsoft.com",
        "twitter.com", "x.com", "discord.com", "paypal.com", "line.me", "telegram.org", "twitch.tv", "tiktok.com", "stripe.com",
        // v0.36.524: login Facebook/GitHub (sekelas PopupAuth.HOSTS); dulu lolos jalur bajak tab lewat NEVER, sekarang
        // eksplisit di sini supaya trustedLogin sempit tidak ikut menahannya. Buat decide() tidak berubah (sudah tepercaya).
        "facebook.com", "github.com",
    )

    fun trusted(h: String, env: Env) = env.never(h) || TRUSTED_NAV.any { h == it || h.endsWith(".$it") }

    /**
     * v0.36.524: hanya layanan login/pembayaran [TRUSTED_NAV], TANPA daftar NEVER. Dipakai jalur tahan bajak tab
     * ([app.dumulbungkus.browser.tools.TabHijack]): domain NEVER utuh seperti google.com bukan halaman login, dan
     * bajakan lapangan 2026-12-22 justru mendarat di google.com/search 2 detik sesudah popup sah. NEVER untuk blokir
     * subresource dan [decide] tidak berubah.
     */
    fun trustedLogin(h: String): Boolean = TRUSTED_NAV.any { h == it || h.endsWith(".$it") }

    /**
     * v0.36.618 r2 (M6): alamat pelempar link Facebook saja (l.facebook.com, facebook.com/l.php) —
     * bukan semua host login. Hanya hop ini yang dihitung rantai tab tujuan; login facebook/google
     * lalu callback perantara (mis. firebaseapp.com) tetap hop lintas pertama yang lolos.
     */
    fun linkThrower(url: String): Boolean {
        val rest = url.substringAfter("://", "")
        if (rest.isEmpty()) return false
        val host = rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':').lowercase()
        if (host == "l.facebook.com") return true
        if (host != "facebook.com" && !host.endsWith(".facebook.com")) return false
        val path = "/" + rest.substringAfter('/', "").substringBefore('?').substringBefore('#')
        return path == "/l.php"
    }

    /**
     * v0.36.50: iklan "klik di mana saja": ketukan pada video/halaman membuat skrip situs mengganti halaman utama ke situs lain
     * (`location.href = ...`) tanpa popup, jadi daftar host dan pemblokir popup tidak kena. Ciri yang bisa dibedakan dari tautan sungguhan:
     * ada ketukan ([gesture]) tapi bukan pada tautan ([onLink] = hasil hitTest SRC_ANCHOR/SRC_IMAGE_ANCHOR), dan tujuannya situs lain.
     * Lompatan lanjutan dari server ([redirect]), tujuan/asal layanan login, link share yang dikenal ekstraktor, dan situs yang
     * diizinkan tidak ditahan. v0.36.658: di situs bertanda spam popup ([spamSite]), anchor overlay transparan di atas video
     * ikut ditahan walau [onLink] benar; tujuan se-situs/login/share/diizinkan tetap lolos lewat pagar di bawah.
     * [enabled] dan [navGuard] = saklar [AdBlock.enabled] dan [AdBlock.navGuard].
     */
    fun decide(
        url: String,
        pageHost: String,
        onLink: Boolean,
        gesture: Boolean,
        redirect: Boolean,
        enabled: Boolean,
        navGuard: Boolean,
        env: Env,
        spamSite: Boolean = false,
    ): Boolean {
        if (!enabled || !navGuard || (onLink && !spamSite) || redirect || !gesture) return false
        val h = env.hostOf(url)
        if (h.isEmpty() || pageHost.isEmpty() || env.sameSite(h, pageHost) || env.isAllowed(pageHost)) return false
        if (env.isShare(url)) return false
        return !(trusted(h, env) || trusted(pageHost, env))
    }
}

/** v0.36.297: catatan 14 navigasi halaman utama terakhir untuk Diagnosa (dipindah dari [AdBlock]). Satu per pemilik; aman antar-utas. */
internal class NavLog {
    private val navs = ArrayList<Pair<Long, String>>()

    /** Catat satu navigasi halaman utama untuk laporan Diagnosa ([report]); tidak dikosongkan saat halaman berganti. */
    @Synchronized
    fun note(url: String, gesture: Boolean, redirect: Boolean, onLink: Boolean, verdict: String, at: Long = System.currentTimeMillis(), incognito: Boolean = false) {
        if (navs.size >= 14) navs.removeAt(0)
        // v0.36.567: alamat tab penyamaran tidak pernah masuk catatan Diagnosa (yang bisa dibagikan); vonisnya saja yang berguna
        val u = if (incognito) "(penyamaran)" else url.substringBefore('#').let { if (it.length > 120) it.take(120) + "..." else it }
        val flags = (if (gesture) "g" else "-") + (if (redirect) "r" else "-") + (if (onLink) "L" else "-")
        navs.add(Pair(at, "$flags $verdict $u"))
    }

    /** g = ada ketukan, r = lompatan server, L = ketukan pada tautan; "TAHAN" = ditahan, "BLOK" = host iklan. */
    @Synchronized
    fun report(now: Long = System.currentTimeMillis()): String {
        if (navs.isEmpty()) return "(belum ada)"
        return navs.joinToString("\n") { "-" + ((now - it.first) / 1000) + "s " + it.second }
    }
}
