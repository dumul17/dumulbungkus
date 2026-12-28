package app.dumulbungkus.browser.tools

/**
 * v0.36.440: satu ketukan satu tab. Tombol download situs seperti sfile memanggil `window.open` berkali-kali dari satu ketukan
 * (sebagian unduhan sah, sebagian perantara iklan), dan tiap panggilan membuka tab sampai batas `MAX_TABS`. Popup pertama yang lolos
 * jadi tab seperti biasa; popup susulan dari halaman pembuka yang sama dalam [windowMs] ditahan jadi spanduk Buka (tidak hilang,
 * user tetap bisa membukanya). Murni (tanpa Android): jam dan kunci pembuka dikirim dari [app.dumulbungkus.browser.shell.PopupWindows].
 * Hanya vonis TAB yang ditanya ke sini; vonis AD/SCRIPT tidak lewat sini dan tidak mengisi jendela.
 */
internal class PopupBurst(private val windowMs: Long = WINDOW_MS) {
    private var lastKey = 0
    private var lastAt = NONE

    /**
     * true = popup ini boleh jadi tab dan jendela dimulai dari [nowMs]; false = susulan dalam jendela, tahan.
     * Jendela tidak diperpanjang oleh popup yang ditahan. Pembuka lain ([key] beda) atau jam mundur dianggap popup baru.
     */
    fun admit(key: Int, nowMs: Long): Boolean {
        val prev = lastAt
        val fresh = prev == NONE || key != lastKey || nowMs < prev || nowMs - prev > windowMs
        if (fresh) {
            lastKey = key
            lastAt = nowMs
        }
        return fresh
    }

    companion object {
        /** Keputusan rasa: lompatan beruntun dari satu ketukan selesai jauh di bawah ini; dua ketukan sengaja tidak secepat ini. */
        const val WINDOW_MS = 3_000L

        /** Baris di Diagnosa. */
        const val LABEL = "POPUP-SUSULAN"

        private const val NONE = Long.MIN_VALUE
    }
}

/**
 * v0.36.447 (WOD adaptif): pelacak pasangan popup untuk menandai situs yang membuka popup BERLEBIH. Sekelas [PopupBurst]: murni, satu slot
 * peristiwa terakhir, jendela yang sama ([PopupBurst.WINDOW_MS]); jam dan kunci situs dikirim dari
 * [app.dumulbungkus.browser.shell.PopupWindows]. Satu popup buruk sendirian TIDAK menandai (window-open-defuser tidak mengubah nasib popup
 * pertama; bisa OAuth, share, atau smartlink sekali); buktinya harus kelebihan: popup susulan ([held], vonis [PopupBurst]) atau pasangan
 * dari situs pembuka yang sama dalam jendela dengan salah satunya buruk.
 */
internal class PopupTrail(private val windowMs: Long = PopupBurst.WINDOW_MS) {
    private var lastSite = ""
    private var lastAt = NONE
    private var lastBad = false

    /**
     * [site] = kunci tanda situs pembuka ("" = tidak layak/tidak boleh dicatat: gerbang menutup, penyamaran, situs diizinkan);
     * [bad] = vonis AD, SCRIPT, atau pola ([app.dumulbungkus.browser.tools.AdShape]); [held] = ditahan sebagai susulan satu ketukan;
     * [marked] = [site] sudah bertanda. true = tandai (atau perpanjang). Peristiwa terakhir SELALU diganti yang sekarang.
     */
    fun note(site: String, bad: Boolean, held: Boolean, marked: Boolean, nowMs: Long): Boolean {
        val prevSite = lastSite
        val prevAt = lastAt
        val prevBad = lastBad
        lastSite = site
        lastAt = nowMs
        lastBad = bad
        if (site.isEmpty()) return false
        val gap = nowMs - prevAt
        val pair = prevAt != NONE && prevSite == site && gap >= 0 && gap <= windowMs
        if (pair && (held || bad || prevBad)) return true
        return marked && (bad || held)
    }

    private companion object {
        const val NONE = Long.MIN_VALUE
    }
}

/**
 * v0.36.520 (bajak tab asal): popunder klasik yang lolos dari semua vonis lama. Ketukan pada tautan sungguhan membuka tujuan
 * sah di tab baru (vonis TAB), lalu skrip di tab PEMBUKA mengganti halaman asalnya ke redirector iklan (bukti lapangan
 * 2026-12-22: POPUP-TAB ke video satu situs, 3 detik kemudian tab asal `-rL ok` ke redirector lintas situs lanjut ke situs
 * iklan). [app.dumulbungkus.adblock.NavHold] tidak kena: syaratnya gestur + bukan tautan + bukan lompatan server, dan
 * bajakan ini tanpa gestur, hitTest masih menempel di tautan lama, hop pertamanya lompatan server. Bentuk alamatnya juga
 * bukan `/4/<hex32>` ([AdShape]), jadi pola-tahan tidak kena.
 *
 * Obatnya sempit: hanya tab yang membuka popup vonis TAB yang diawasi, dan hanya navigasi halaman utama LINTAS SITUS
 * TANPA GESTUR dari tab itu yang ditahan (spanduk Buka, bukan blokir keras). Ketukan user berikutnya selalu lolos
 * (gestur), satu situs lolos, dan pagar konteks tetap berlaku: situs pembuka/tujuan diizinkan per situs, layanan
 * login tepercaya sempit, dan link share ekstraktor tidak ditahan. Lompatan server
 * SENGAJA ikut ditahan di sini: itu persis celahnya.
 *
 * v0.36.523 (tanpa kedaluwarsa): jendela 10 detik 520 terbukti kurang panjang di lapangan (2026-12-22: POPUP-TAB sah,
 * 107 detik kemudian tab asal dinavigasi skrip tanpa gestur ke halaman satu situs lalu redirector lintas situs; jendela
 * sudah mati, tidak ada TAHAN-BAJAK). Jadi pengawasan TIDAK kedaluwarsa oleh waktu: ia hidup selama tab pembuka belum
 * diambil alih user lagi. Ia mati hanya oleh peristiwa yang benar-benar bisa dideteksi: navigasi bergestur bukan
 * lompatan server di tab pembuka yang tidak ditahan vonis lain ([userTookOver], dipanggil [NavGuard] dan jalur alamat
 * diketik/dipilih/Kembali di activity), tab pembuka ditutup ([forget] dari penutupan tab), atau navigasi lintas situs
 * tanpa gestur yang lolos pagar konteks tujuan (sejak v0.36.529 hop itu lolos tapi catatan TIDAK dibuang, lihat
 * di bawah). Sentuhan
 * tanpa navigasi (gulir) SENGAJA tidak membatalkan: user yang balik menggulir daftar lalu tabnya dibajak skrip adalah
 * persis kasus lapangannya, dan sentuhan sintetis pembuka suara juga lewat jalur sentuh yang sama. Navigasi satu situs
 * tanpa gestur juga tidak membatalkan: hop pertama bajakan lapangan justru satu situs, hop lintas situsnya yang ditahan.
 *
 * v0.36.524 (celah tujuan NEVER): pagar tujuan dulu ikut daftar NEVER utuh, jadi bajakan yang mendarat di
 * google.com/search (lapangan 2026-12-22: POPUP-TAB sah, 2 detik kemudian tab asal ke google.com/search?q=... tanpa
 * gestur) lolos tanpa TAHAN-BAJAK. NEVER itu daftar "jangan blokir subresource", bukan "halaman ini login": yang
 * dikecualikan sekarang hanya host login/pembayaran tepercaya sempit dari pemanggil ([held] parameter trustedNav,
 * diisi [app.dumulbungkus.adblock.AdBlock.isTrustedLoginNav]); accounts.google.com tetap lolos, google.com ditahan.
 * Pembuka juga dinilai dengan daftar sempit yang sama: tab google.com yang membuka popup ikut diawasi.
 *
 * v0.36.525 (jalur tak tercatat): bajakan berikutnya tidak tercatat sama sekali di Diagnosa (lapangan 2026-12-22,
 * sesudah 524: ketukan play membuka popup TAB, tab asal mendarat di gply711.com/index?up=exopopunder, daftar navigasi
 * berhenti di POPUP-TAB). Sebabnya batas callback Android: shouldOverrideUrlLoading tidak dipanggil untuk navigasi
 * POST (dan loadUrl programatik), jadi form POST popunder ExoClick tidak pernah dinilai NavGuard dan tidak menulis
 * catatan. Gestur ketukan play juga tidak bisa membedakan: ia ikut terbawa ke submit-nya. Obatnya penilaian kedua di
 * onPageStarted ([startedHeld]), yang selalu terpanggil untuk halaman utama: hanya tab pembuka yang diawasi, hanya
 * alamat yang belum dinilai NavGuard/muat internal ([markAssessed]), pagar konteksnya persis [held]. Navigasi yang
 * sudah dinilai dan diloloskan NavGuard ditandai supaya tidak dinilai dua kali; yang ditahan tidak ditandai, jadi
 * alamat yang sama lewat POST sesudahnya tetap ditahan di sini.
 *
 * v0.36.526 (balapan catatan): sesudah 525 bajakan POST yang sama masih lolos tak tercatat (lapangan 2026-12-22:
 * TAHAN-BAJAK+BAJAK-TUTUP livejasmin membuktikan 520/521/523, lalu POPUP-TAB berikutnya tab asal mendarat lagi di
 * gply711 tanpa catatan). Lubangnya urutan: catatan pengawasan baru dibuat di take() PopupWindows, yang async menunggu
 * WebView sementara menangkap alamat popup, sedangkan form POST popunder di tab pembuka bisa mulai duluan; saat
 * onPageStarted-nya dinilai belum ada catatan, dan sesudah take() mencatat tidak ada onPageStarted kedua. Jadi
 * catatan sementara dipasang sinkron di create() ([beginPopup], sebelum window.open kembali ke skrip halaman),
 * dikonfirmasi take() kalau popup benar jadi tab ([confirmPopup]), dibatalkan kalau vonisnya iklan/skrip/kosong
 * ([cancelPopup] mengembalikan catatan pengawasan sebelumnya). Bajakan yang ditahan selagi sementara diingat
 * ([peekHeldUrl]) supaya tab asal tetap bisa ditutup 521 sesudah tab tujuan lahir dan jejaknya ditempel.
 *
 * v0.36.527 (bajak tab latar): sesudah 526 bajakan yang sama masih lolos (lapangan 2026-12-22: POPUP-TAB sah, hop
 * satu situs getape tercatat ok, lalu tab asal mendarat di 711gp.net/index?up=exopopunder tanpa catatan). Sebabnya
 * bukan catatannya, tapi kliennya: tab tujuan lahir lewat TabOps.newTab(fromLink=true), tab pembuka dibekukan dan
 * ditahan hidup di HeldWebs dengan WebViewClient diganti klien pengaman polos (hanya onRenderProcessGone), jadi
 * navigasi latar sesudah pembekuan tidak pernah sampai ke NavGuard/PageEvents — hop getape tercatat karena ia mulai
 * sebelum tab tujuan lahir, lompatan terakhirnya sesudah. Klien pengaman tab ditahan sekarang meneruskan navigasi
 * halaman utama http(s) dan onPageStarted ke penilai bajakan yang sama ([held]/[startedHeld], pagar konteks utuh,
 * yang diloloskan ditandai [markAssessed]); panggilan balik lain tab latar tetap polos supaya tidak menyentuh
 * keadaan tab aktif, dan titipan parkir activity hancur tetap polos seluruhnya.
 *
 * v0.36.528 (gestur latar bukan ambil alih): penilaian tab ditahan 527 masih meniru NavGuard untuk gestur — hop
 * bergestur bukan lompatan server dianggap user mengambil alih ([userTookOver]) dan hopnya lolos. Premisnya runtuh
 * di latar: tab ditahan lepas dari layar + onPause, user tidak mungkin mengetuknya, jadi gestur di sana pasti
 * terbawa ketukan play atau sintetis (sekelas alasan 525 mengabaikan gestur POST). Hop latar sekarang dinilai
 * [heldBackground] persis [startedHeld]: gestur diabaikan, hop lintas situs bergestur ikut ditahan, satu situs
 * lolos pengawasan hidup, pagar konteks 520-527 utuh. Hop latar yang lolos juga dicatat ok di Diagnosa pemanggil
 * (hanya selagi diawasi, sekali: yang sudah [sudahDinilai] tidak dicatat ulang di onPageStarted) supaya log senyap
 * sesudah POPUP-TAB tidak ambigu dan hop penghapus catatan kelihatan. Gestur tab AKTIF tetap ambil alih lewat
 * NavGuard (syarat tidak ditahan TAHAN/pola utuh).
 *
 * v0.36.529 (rantai lewat host tepercaya): hop lintas situs ke tujuan diizinkan/login tepercaya sempit/share dulu
 * meloloskan hop itu DAN membuang catatan, jadi hop berikutnya tidak dinilai sama sekali — redirector terbuka di
 * host tepercaya (kelas facebook.com/l.php?u=...) cukup buat rantai pembuka -> tepercaya -> iklan lolos senyap.
 * Sekarang hop tujuan itu tetap lolos, tapi catatan TIDAK dibuang dan host pembuka ASAL dipertahankan (sengaja
 * tidak digeser ke host baru: pembuka yang diizinkan/tepercaya membuang catatan di cek atas [held], jadi menggeser
 * ke host tepercaya membunuh pengawasan di hop berikutnya juga, dan balik login ke situs pembuka jadi lintas
 * situs). Dengan host asal: balik login satu situs ke pembuka tetap lolos, hop tepercaya berulang tetap lolos,
 * hop lanjutan lintas situs ke iklan ditahan. Yang tetap membuang catatan hanya keputusan user eksplisit: saklar
 * adblock/navGuard mati, atau situs PEMBUKA kini diizinkan/tepercaya. Ongkos jujurnya: aliran sah yang sesudah
 * hop tepercaya mendarat lintas situs bukan situs pembuka tanpa gestur (OAuth balik ke domain aplikasi lain)
 * ikut ditahan/ditutup 521; gestur tab aktif/alamat diketik/Kembali tetap ambil alih dan mematikan pengawasan.
 *
 * v0.36.521 (pindah jejak): ditahan saja menyisakan tab asal dobel dengan tab tujuan, dan batas tab cuma 6. Jadi snapshot
 * jejak pembuka ditempel ke catatan saat tab tujuan lahir ([attachDestination]), dan hanya kalau bajakan benar-benar
 * ditahan jejak itu dipindah ke daftar Kembali tab tujuan lalu tab asal ditutup tanpa Urungkan (tab yang sengaja dibuang
 * tidak boleh hidup lagi dari Urungkan). Popup sah yang tidak dibajak tidak berubah: jejaknya tidak pernah dipindah.
 *
 * Murni (tanpa Android): kunci pembuka (identitas WebView, sekelas [PopupBurst]) dan host pembuka dikirim pemanggil;
 * bacaan host/situs/izin datang lewat lambda supaya urutan pagarnya bisa dites. State hanya RAM; kunci yang sama
 * mencatat ulang mengganti catatannya (popup TAB berikutnya dari tab yang sama, warisan lama ikut hilang). Tanpa
 * kedaluwarsa waktu, catatan dibatasi [MAX_CATATAN] entri tertua dibuang supaya kunci WebView yang sudah dibuang
 * (tab ditutup tanpa lewat penutupan tab, proses render mati) tidak menumpuk selamanya.
 */
internal class TabHijack {
    private data class Catatan(
        val openerHost: String,
        var destKey: Long? = null,
        var trail: List<String> = emptyList(),
        var assessedUrl: String? = null,
        var provisional: Boolean = false,
        var sebelumnya: Catatan? = null,
        var heldUrl: String? = null,
    )

    /** v0.36.521: warisan tab pembuka buat tab tujuan popup: kunci tab tujuan + jejak alamat pembuka (snapshot saat popup lahir). */
    class Warisan(val destKey: Long, val trail: List<String>)

    private val catatan = LinkedHashMap<Int, Catatan>()

    // v0.36.545: rantai pendaratan tab TUJUAN popup (kelas baru bokepking 2026-12-22: tab asal aman,
    // tab tujuan berantai coosync -> u5s5 -> s8ey afu.php?zoneid= -> intent ditolak -> m1rs ->
    // techpointspot -> AliExpress BLOK). Catatan terpisah berkunci identitas WebView tujuan.
    private data class Rantai(val openerHost: String, var lastHost: String, var cross: Int = 0, val at: Long, var assessedUrl: String? = null)
    private val rantai = LinkedHashMap<Int, Rantai>()

    /** Popup vonis TAB dari tab [key] (host [openerHost]) baru dibuka jadi tab: mulai pengawasan tab pembukanya. */
    fun notePopupTab(key: Int, openerHost: String) {
        if (openerHost.isEmpty()) return
        catatan.remove(key) // mencatat ulang = catatan termuda, bukan menempel di urutan lama
        catatan[key] = Catatan(openerHost)
        while (catatan.size > MAX_CATATAN) catatan.remove(catatan.keys.first())
    }

    /**
     * v0.36.526: popup baru mulai dibuat (onCreateWindow, sinkron di dalam window.open): pasang catatan pengawasan
     * SEMENTARA sekarang, sebelum form POST popunder di tab pembuka sempat mulai dan lolos dari penilaian
     * onPageStarted karena catatan take() yang async belum ada. Catatan pengawasan sebelumnya disimpan di dalam
     * catatan sementara dan dikembalikan [cancelPopup] kalau popup ini ternyata tidak jadi tab.
     */
    fun beginPopup(key: Int, openerHost: String) {
        if (openerHost.isEmpty()) return
        parkirToken.remove(key); kunciKini.remove(key) // v0.36.635 r3: percobaan baru dari WebView hidup
        val lama = catatan.remove(key)
        val sebelumnya = if (lama?.provisional == true) lama.sebelumnya else lama
        catatan[key] = Catatan(openerHost, provisional = true, sebelumnya = sebelumnya)
        while (catatan.size > MAX_CATATAN) catatan.remove(catatan.keys.first())
    }

    // v0.36.635 r3: vonis popup async bisa datang sesudah tab pembuka diparkir/dibuka lagi;
    // kunci lama dialihkan ke catatan parkir/kunci barunya, sekelas TahanSusulan.
    private val parkirToken = LinkedHashMap<Int, Long>()
    private val kunciKini = LinkedHashMap<Int, Int>()

    private fun catatanPopup(key: Int): Catatan? =
        parkirToken[key]?.let { parkir[it] } ?: catatan[kunciKini[key] ?: key]

    /** v0.36.526: popup sementara benar jadi tab (vonis TAB di take()): catatan sementara jadi pengawasan tetap. */
    fun confirmPopup(key: Int) {
        val c = catatanPopup(key) ?: return
        c.provisional = false
        c.sebelumnya = null
    }

    /**
     * v0.36.526: popup sementara tidak jadi tab (vonis iklan/skrip, tanpa alamat, app link, render mati): buang
     * catatan sementaranya dan kembalikan pengawasan popup sebelumnya apa adanya. Catatan yang sudah dikonfirmasi
     * tidak disentuh.
     */
    fun cancelPopup(key: Int) {
        val token = parkirToken[key]
        if (token != null) {
            val c = parkir[token] ?: return
            if (!c.provisional) return
            parkir.remove(token)
            c.sebelumnya?.let { parkir[token] = it }
            return
        }
        val tujuan = kunciKini[key] ?: key
        val c = catatan[tujuan] ?: return
        if (!c.provisional) return
        catatan.remove(tujuan)
        c.sebelumnya?.let { catatan[tujuan] = it }
    }

    /**
     * v0.36.526: alamat bajakan terakhir yang ditahan di tab [key], atau null. Dipakai sesudah tab tujuan lahir:
     * bajakan yang ditahan selagi catatan masih sementara (tab tujuan belum ada, warisan belum bisa ditempel) tetap
     * bisa menutup tab asal 521 begitu jejaknya ditempel, bukan berhenti di spanduk Buka.
     */
    fun peekHeldUrl(key: Int): String? = catatanPopup(key)?.heldUrl

    /**
     * v0.36.521 (pindah jejak): tab tujuan popup benar-benar lahir (bukan dimuat di tab yang sama karena penuh): tempelkan
     * kunci tab tujuan ([destKey], identitas tab) dan snapshot jejak pembuka ([trail]: daftar Kembali pembuka + halaman
     * pembuka saat popup lahir, sudah disaring http dan dipotong pemanggil) ke catatan pengawasan. Tanpa catatan (gerbang
     * 520 tertutup: saklar mati/situs diizinkan) tidak ada yang ditempel dan popup normal tidak berubah apa pun; jejak baru
     * benar-benar dipindah kalau bajakan ditahan, jadi rasa Kembali popup sah tetap seperti semula. true = tertempel.
     */
    fun attachDestination(key: Int, destKey: Long, trail: List<String>): Boolean {
        val c = catatanPopup(key) ?: return false
        c.destKey = destKey
        c.trail = trail.toList()
        return true
    }

    /**
     * v0.36.521: warisan buat bajakan yang baru ditahan di tab [key], atau null (tidak ada catatan / tab tujuan tidak lahir).
     * Sengaja TIDAK mengonsumsi catatan: kalau penutupan tab asal batal di pagar pemanggil, pengawasan 520 tetap hidup dan
     * percobaan bajakan berikutnya tetap ditahan. Pemanggil memanggil [forget] hanya sesudah tab asal benar-benar tertutup.
     */
    fun peekWarisan(key: Int): Warisan? {
        val c = catatan[key] ?: return null
        val dest = c.destKey ?: return null
        return Warisan(dest, c.trail)
    }

    /** v0.36.521: tab asal sudah tertutup sesudah bajakannya ditahan: pengawasan selesai, catatan dibuang. */
    fun forget(key: Int) {
        catatan.remove(key)
        parkirToken.remove(key); kunciKini.remove(key)
    }

    // v0.36.635: WebView tab dibuang saat pindah tab biasa (switchTab hold=false), tab-nya tetap
    // ada dan kembali dengan WebView baru. Catatan berkunci identitas WebView lama yatim, jadi
    // diparkir berkunci token tab (namespace terpisah, tidak bisa tabrakan kunci WebView) dan
    // dipasang lagi ke WebView baru saat tab dibuka. Rantai tab tujuan ikut diparkir.
    private val parkir = LinkedHashMap<Long, Catatan>()
    private val parkirRantai = LinkedHashMap<Long, Rantai>()

    fun park(key: Int, token: Long) {
        catatan.remove(key)?.let { parkir[token] = it }
        rantai.remove(key)?.let { parkirRantai[token] = it }
        parkirToken[key] = token
        kunciKini.remove(key)
        for ((lama, tujuan) in kunciKini.entries.toList()) if (tujuan == key) {
            kunciKini.remove(lama); parkirToken[lama] = token
        }
        while (parkir.size > MAX_CATATAN) parkir.remove(parkir.keys.first())
        while (parkirRantai.size > MAX_CATATAN) parkirRantai.remove(parkirRantai.keys.first())
        while (parkirToken.size > MAX_CATATAN) parkirToken.remove(parkirToken.keys.first())
    }

    fun unpark(token: Long, key: Int) {
        parkir.remove(token)?.let { catatan[key] = it }
        parkirRantai.remove(token)?.let { rantai[key] = it }
        for ((lama, t) in parkirToken.entries.toList()) if (t == token) {
            parkirToken.remove(lama); kunciKini[lama] = key
        }
        while (kunciKini.size > MAX_CATATAN) kunciKini.remove(kunciKini.keys.first())
    }

    /** Tab benar-benar ditutup: catatan parkirnya ikut dibuang, Urungkan tidak menghidupkannya. */
    fun forgetParked(token: Long) {
        parkir.remove(token)
        parkirRantai.remove(token)
        for ((lama, t) in parkirToken.entries.toList()) if (t == token) parkirToken.remove(lama)
    }

    /**
     * v0.36.523: user mengambil alih tab pembuka [key] lagi (navigasi bergestur bukan lompatan server yang tidak ditahan
     * vonis lain, alamat diketik/dipilih, atau Kembali): pengawasan mati, catatan dibuang. Sesudah ini halaman tab itu
     * pilihan user sendiri, pengalihan lintas situs tanpa gestur berikutnya bukan lagi urusan popup lama.
     */
    fun userTookOver(key: Int) {
        catatan.remove(key)
    }

    /**
     * v0.36.525: alamat [url] di tab [key] sudah dinilai dan diloloskan jalur lain (NavGuard untuk navigasi GET,
     * muat internal untuk loadUrl programatik): onPageStarted-nya tidak dinilai ulang sebagai bajakan tak tercatat.
     * Tanpa catatan no-op. Hanya alamat terakhir yang diingat; navigasi berikutnya yang belum dinilai tetap dinilai.
     */
    fun markAssessed(key: Int, url: String) {
        catatan[key]?.assessedUrl = url
    }

    /** v0.36.528: tab [key] sedang diawasi (ada catatan popup TAB yang belum mati). Pemanggil latar memakainya supaya catatan ok Diagnosa hanya untuk hop tab pembuka yang diawasi, bukan semua tab ditahan. */
    // v0.36.635 r4: ikut melihat catatan parkir/kunci baru (user pindah tab selagi popup dimuat)
    fun diawasi(key: Int): Boolean = catatanPopup(key) != null

    /** v0.36.635 r4: host pembuka menurut catatan, bukan menurut tab yang kebetulan sedang aktif. */
    fun hostPembuka(key: Int): String? = catatanPopup(key)?.openerHost

    /**
     * v0.36.528: alamat [url] di tab [key] sudah ditandai [markAssessed] (dinilai jalur navigasi/muat internal):
     * onPageStarted-nya tidak dinilai ulang dan tidak dicatat ok kedua kali di Diagnosa. Garis miring ujung
     * dinormalisasi WebView, jadi dibandingkan tanpa itu.
     */
    fun sudahDinilai(key: Int, url: String): Boolean =
        catatan[key]?.assessedUrl?.trimEnd('/') == url.trimEnd('/')

    /**
     * v0.36.523: tab tujuan popup [destKey] ditutup user: warisannya dicabut (jejak tidak bisa dipindah ke tab yang sudah
     * tidak ada), tapi pengawasan tab pembuka tetap hidup; bajakan berikutnya jatuh ke spanduk Buka seperti 520.
     */
    fun destinationClosed(destKey: Long) {
        for (c in catatan.values + parkir.values) {
            if (c.destKey == destKey) {
                c.destKey = null
                c.trail = emptyList()
            }
        }
    }

    /**
     * Navigasi halaman utama tab [key] ke [url] ditahan sebagai bajakan tab asal: [enabled] (adblock + navGuard), tanpa
     * [gesture], tab ini tercatat membuka popup TAB dan belum diambil alih user, dan tujuan lintas situs dari host
     * pembuka dengan semua pagar konteks lolos. Tidak ada kedaluwarsa waktu (v0.36.523). Yang membuang catatan
     * hanya keputusan user eksplisit: saklar mati, atau situs pembuka kini diizinkan/tepercaya. Tujuan lintas situs
     * yang lolos pagar konteks (diizinkan/login tepercaya sempit/share) meloloskan hop itu saja, catatan dan host
     * pembuka asal tetap hidup (v0.36.529): rantai lewat redirector terbuka host tepercaya ke iklan tetap ditahan,
     * balik login satu situs ke pembuka tetap lolos. Navigasi satu situs juga tidak membuang catatan: hop pertama
     * bajakan lapangan justru satu situs.
     */
    fun held(
        key: Int,
        url: String,
        gesture: Boolean,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
    ): Boolean {
        if (gesture) return false // pembatalan gestur urusan pemanggil (lompatan server bergestur tidak membatalkan)
        val c = catatan[key] ?: return false
        if (!enabled || isAllowed(c.openerHost) || trustedNav(c.openerHost)) {
            catatan.remove(key)
            return false
        }
        val h = hostOf(url)
        if (h.isEmpty() || sameSite(h, c.openerHost)) return false
        // v0.36.529: tujuan diizinkan/login tepercaya sempit/share meloloskan hop INI saja; catatan dan host
        // pembuka asal dipertahankan supaya hop lanjutan lintas situs (rantai redirector terbuka host tepercaya
        // ke iklan) tetap dinilai, sedangkan balik login satu situs ke pembuka tetap lolos di cek satu situs atas.
        if (isAllowed(h) || trustedNav(h) || isShare(url)) return false
        c.heldUrl = url // v0.36.526: diingat buat penutupan 521 kalau tab tujuan baru lahir sesudahnya
        return true
    }

    /**
     * v0.36.528: navigasi halaman utama tab pembuka yang sedang ditahan hidup di latar (shouldOverrideUrlLoading
     * klien pengaman HeldWebs). Sengaja TANPA parameter gestur: tab latar lepas layar + onPause, user mustahil
     * mengetuknya, jadi hasGesture di sini pasti terbawa ketukan play/sintetis dan bukan bukti ambil alih —
     * [userTookOver] tidak boleh dipanggil untuk hop latar. Dinilai persis [startedHeld] (gestur diabaikan): hop
     * lintas situs bergestur ikut ditahan, satu situs lolos dan pengawasan tetap hidup, tujuan diizinkan/login
     * tepercaya sempit/share lolos tanpa membuang catatan (v0.36.529), saklar mati membuangnya seperti [held].
     */
    fun heldBackground(
        key: Int,
        url: String,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
    ): Boolean = held(key, url, false, enabled, hostOf, sameSite, isAllowed, trustedNav, isShare)

    /**
     * v0.36.525: halaman utama tab [key] mulai dimuat ke [url] (onPageStarted) dan alamatnya belum dinilai jalur
     * lain: ini jalur yang tidak pernah sampai ke NavGuard, terutama form POST popunder (shouldOverrideUrlLoading
     * tidak dipanggil untuk POST). Dinilai persis [held] tanpa gestur: gestur ketukan play yang memicu popup ikut
     * terbawa ke submit popunder, jadi ia bukan bukti user mengambil alih tab pembuka. Alamat yang sudah ditandai
     * [markAssessed] lolos tanpa penilaian ulang. Tujuan yang lolos pagar konteks (diizinkan/login tepercaya/
     * share) tidak membuang catatan (v0.36.529), persis [held]: POST lanjutan ke iklan sesudahnya tetap ditahan.
     */
    fun startedHeld(
        key: Int,
        url: String,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
    ): Boolean {
        if (sudahDinilai(key, url)) return false // v0.36.528: satu definisi tanda sudah dinilai, dipakai juga penahan catatan ok dobel
        return held(key, url, false, enabled, hostOf, sameSite, isAllowed, trustedNav, isShare)
    }


    /**
     * v0.36.545: tab tujuan popup lahir: mulai pengawasan rantai pendaratannya dari alamat awal popup.
     * v0.36.618 r2 (M6): popup yang langsung mendarat di pelempar link (l.facebook.com/facebook
     * l.php) dihitung hop lintas pertama, jadi hop lanjutan ke iklan adalah hop kedua dan ditahan;
     * mendarat di host login biasa tidak dihitung, callback perantara sesudahnya tetap lolos.
     */
    fun attachDestChain(destWebKey: Int, openerHost: String, initialUrl: String, nowMs: Long, hostOf: (String) -> String, sameSite: (String, String) -> Boolean, isLinkThrower: (String) -> Boolean) {
        if (openerHost.isEmpty()) return
        rantai.remove(destWebKey)
        val awal = hostOf(initialUrl)
        rantai[destWebKey] = Rantai(openerHost, awal, cross = if (awal.isNotEmpty() && !sameSite(awal, openerHost) && isLinkThrower(initialUrl)) 1 else 0, at = nowMs)
        while (rantai.size > MAX_CATATAN) rantai.remove(rantai.keys.first())
    }

    /** v0.36.545: user mengambil alih tab tujuan (gestur/alamat/Kembali): pengawasan rantai mati. */
    fun destChainSettled(destWebKey: Int) { rantai.remove(destWebKey) }

    /**
     * v0.36.545: hop halaman utama tab tujuan popup ditahan sebagai rantai redirector. Syarat sempit:
     * tab tujuan baru lahir (<= [CHAIN_MAX_AGE_MS]), hop lintas situs tanpa gestur user, dan buktinya
     * berantai: hop lintas kedua, atau hop lintas ber-query `zoneid=` (sidik zona iklan, ada di semua
     * hop lapangan bokepking). Satu hop lintas biasa (shortlink) lolos. Tujuan diizinkan/login
     * tepercaya sempit/share dan balik satu situs ke pembuka lolos tanpa dihitung (OAuth aman);
     * gestur bukan lompatan server = user ambil alih, catatan dibuang. Saklar mati membuang catatan.
     */
    fun destChainHeld(
        destWebKey: Int, url: String, gesture: Boolean, redirect: Boolean, enabled: Boolean, nowMs: Long,
        hostOf: (String) -> String, sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean, trustedNav: (String) -> Boolean, isShare: (String) -> Boolean,
        isLinkThrower: (String) -> Boolean,
    ): Boolean {
        val r = rantai[destWebKey] ?: return false
        if (gesture && !redirect) { rantai.remove(destWebKey); return false }
        if (!enabled || nowMs - r.at !in 0..CHAIN_MAX_AGE_MS) { rantai.remove(destWebKey); return false }
        val h = hostOf(url)
        if (h.isEmpty()) return false
        if (sameSite(h, r.lastHost) || sameSite(h, r.openerHost)) { r.lastHost = h; return false }
        // v0.36.618 r2 (M6): hanya hop pelempar link (l.facebook.com/facebook l.php) yang DIHITUNG
        // sebagai hop lintas: rantai pembuka -> l.php -> iklan ditahan di hop iklan. Host login biasa
        // tidak dihitung, jadi login facebook/google -> callback perantara (firebaseapp.com) tetap
        // hop lintas pertama yang lolos. Tujuan diizinkan/share tidak dihitung: pilihan user sendiri.
        if (isLinkThrower(url)) { r.cross++; r.lastHost = h; return false }
        if (trustedNav(h) || isAllowed(h) || isShare(url)) { r.lastHost = h; return false }
        r.cross++
        val zone = url.substringAfter('?', "").split('&').any { it.substringBefore('=').equals("zoneid", true) }
        if (r.cross >= 2 || zone) return true
        r.lastHost = h
        return false
    }

    /** v0.36.545: hop rantai sudah dinilai NavGuard dan lolos; onPageStarted tidak menghitungnya dua kali. */
    fun markChainAssessed(destWebKey: Int, url: String) { rantai[destWebKey]?.assessedUrl = url }

    /** v0.36.545: jalur onPageStarted (POST tak tercatat) untuk rantai tab tujuan; gestur diabaikan sekelas [startedHeld]. */
    fun destChainStartedHeld(
        destWebKey: Int, url: String, enabled: Boolean, nowMs: Long,
        hostOf: (String) -> String, sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean, trustedNav: (String) -> Boolean, isShare: (String) -> Boolean,
        isLinkThrower: (String) -> Boolean,
    ): Boolean {
        if (rantai[destWebKey]?.assessedUrl?.trimEnd('/') == url.trimEnd('/')) return false
        return destChainHeld(destWebKey, url, false, true, enabled, nowMs, hostOf, sameSite, isAllowed, trustedNav, isShare, isLinkThrower)
    }

    companion object {
        /** v0.36.523: batas catatan pengawasan (tab maks 6; sisanya ruang kunci WebView lama yang belum sempat dibuang). */
        const val MAX_CATATAN = 12

        /** Baris di Diagnosa. */
        const val LABEL = "TAHAN-BAJAK"

        /** v0.36.521: baris Diagnosa sesudah jejak dipindah dan tab asal ditutup. */
        const val CLOSE_LABEL = "BAJAK-TUTUP"

        /** v0.36.545: baris Diagnosa rantai tab tujuan ditahan. */
        const val CHAIN_LABEL = "TAHAN-RANTAI"

        /** v0.36.545: rantai pendaratan hanya dinilai selagi tab tujuan baru lahir. */
        const val CHAIN_MAX_AGE_MS = 30_000L

        /**
         * v0.36.521: tab asal boleh ditutup sesudah bajakannya ditahan hanya kalau tab tujuan benar-benar tab lain yang masih
         * ada, mode penyamarannya sama (jejak tidak menyeberang mode), dan bukan tab terakhir. Di luar itu 520 tetap berlaku
         * apa adanya: navigasi ditahan + spanduk Buka, tab asal tidak disentuh.
         */
        fun bolehTutup(jumlahTab: Int, pembukaAda: Boolean, tujuanAda: Boolean, samaTab: Boolean, samaPenyamaran: Boolean): Boolean =
            jumlahTab > 1 && pembukaAda && tujuanAda && !samaTab && samaPenyamaran

        /**
         * v0.36.521: gabung jejak pembuka ke daftar Kembali tab tujuan: jejak pembuka dulu (paling lama), lalu daftar tujuan
         * yang sudah ada, hanya alamat http, tanpa kembaran berurutan ([BackTrail.offer]), dipotong [max] terakhir supaya
         * halaman pembuka (ujung jejak) dan daftar tujuan yang paling baru yang bertahan. Kembali dari tab tujuan menyusuri
         * daftar tujuan dulu, lalu halaman pembuka, lalu jejak sebelumya; muat ulang segar, gulir/formulir/SPA tidak ikut
         * (batas [app.dumulbungkus.browser.tab.BrowserStore.Tab.base] yang sudah diterima sejak v0.36.21).
         */
        fun gabungJejak(jejakPembuka: List<String>, daftarTujuan: List<String>, max: Int): List<String> {
            val out = ArrayList<String>()
            for (u in jejakPembuka) BackTrail.offer(out, u)
            for (u in daftarTujuan) BackTrail.offer(out, u)
            return if (max <= 0) emptyList() else out.takeLast(max)
        }
    }
}

/**
 * v0.36.598 (tahan susulan sesudah TAHAN): spam klik pola redirect membuktikan celah [app.dumulbungkus.adblock.NavHold]:
 * percobaan pertama membawa gestur ketukan bukan-tautan jadi ditahan (TAHAN), percobaan berikutnya datang tanpa gestur
 * (`--- ok` di Diagnosa, gesturnya sudah terpakai percobaan pertama) dan decide() meloloskan semua navigasi tanpa
 * gestur. Obatnya sekelas [TabHijack] tapi pemicunya TAHAN, bukan popup TAB: sesudah TAHAN di satu tab, navigasi
 * halaman utama LINTAS SITUS TANPA GESTUR dari tab itu ikut ditahan (spanduk Buka, label [LABEL]), termasuk lompatan
 * server dan form POST tak tercatat (dinilai onPageStarted lewat [startedHeld], sekelas 525).
 *
 * Pengawasan mati hanya oleh keputusan user yang bisa dideteksi: ketukan tautan sungguhan yang tidak ditahan
 * ([userTookOver] dari NavGuard), alamat diketik/dipilih/Kembali/Maju/Buka spanduk (activity), tab ditutup
 * ([forget]), saklar adblock/navGuard mati, atau halaman sudah pindah ke situs lain dari host asal TAHAN.
 * Hop satu situs (termasuk subdomain saudara) TIDAK membatalkan dan host asal dipertahankan, persis 529: rantai
 * satu-situs -> redirector lintas situs adalah celah berikutnya yang jelas, dan reset persis saat pageHost berubah
 * akan membunuh pengawasan di hop pertamanya. Tujuan diizinkan/tepercaya/share meloloskan hop itu saja, catatan
 * hidup (rantai lewat redirector terbuka host tepercaya tetap ditahan; balik login satu situs tetap lolos).
 * Pagar tepercaya di sini [app.dumulbungkus.adblock.AdBlock.isTrustedNav] (sama dengan decide(), ikut NEVER),
 * bukan login sempit TabHijack: pemicunya TAHAN decide(), jadi pengecualiannya harus sama dengan decide().
 * Ongkos jujurnya: redirect sah tertunda (meta refresh/timer) lintas situs sesudah TAHAN ikut kena spanduk Buka,
 * dan aliran OAuth yang sesudah hop tepercaya mendarat lintas situs bukan situs asal tanpa gestur ikut ditahan;
 * keduanya bisa dipulihkan user dari spanduk, arah aman. Tanpa kedaluwarsa waktu, konsisten 523.
 *
 * Murni (tanpa Android): kunci tab (identitas WebView) dan host asal dikirim pemanggil; bacaan host/situs/izin
 * lewat lambda supaya pagarnya bisa dites. State hanya RAM, dibatasi [TabHijack.MAX_CATATAN] entri tertua dibuang.
 */
internal class TahanSusulan {
    private data class Catatan(val asalHost: String, var assessedUrl: String? = null, var lewatPelempar: Boolean = false, var provisional: Boolean = false, var sebelumnya: Catatan? = null)

    private val catatan = LinkedHashMap<Int, Catatan>()

    // v0.36.618: tanda sudah dinilai terpisah dari catatan pengawasan, supaya muat internal/user
    // (Buka spanduk, alamat diketik, pulihkan tab) bisa ditandai sebelum ada catatan susulan;
    // penilaian pola POST di onPageStarted hanya untuk alamat yang belum dinilai jalur lain.
    private val dinilai = LinkedHashMap<Int, String>()

    /** TAHAN baru saja terjadi di tab [key] dari halaman [asalHost]: mulai (atau segarkan) pengawasan susulannya. */
    fun noteTahan(key: Int, asalHost: String) {
        if (asalHost.isEmpty()) return
        mati.remove(key); parkirToken.remove(key); kunciKini.remove(key) // v0.36.635 r3: kunci hidup lagi
        // v0.36.621 r2: percobaan berikutnya (BLOK/pola/popup) selagi halaman di facebook sesudah
        // hop pelempar tidak boleh menimpa catatan: asal asli + lewatPelempar hilang, lalu
        // trustedNav(facebook.com) membuang catatan dan iklan kedua lolos.
        if (catatan[key]?.lewatPelempar == true &&
            (asalHost == "facebook.com" || asalHost.endsWith(".facebook.com"))) return
        catatan.remove(key) // mencatat ulang = catatan termuda
        catatan[key] = Catatan(asalHost)
        while (catatan.size > TabHijack.MAX_CATATAN) catatan.remove(catatan.keys.first())
    }

    /**
     * v0.36.635: popup bergestur mulai dibuat (onCreateWindow, sinkron): pasang pengawasan susulan
     * SEMENTARA sekarang, sekelas [TabHijack.beginPopup]. Dulu popup kosong baru memasang susulan
     * sesudah 5 detik, jadi location= lintas situs detik pertama dari tab pembuka hanya dinilai
     * bajak sementara (gestur ketukan yang terbawa membatalkannya di NavGuard). [confirmPopup]
     * kalau popup terbukti iklan/skrip/kosong/mati, [cancelPopup] kalau benar jadi tab/app sah
     * (catatan sebelumnya dikembalikan apa adanya).
     */
    fun beginPopup(key: Int, asalHost: String) {
        if (asalHost.isEmpty()) return
        mati.remove(key); parkirToken.remove(key); kunciKini.remove(key) // percobaan baru dari WebView hidup
        val lama = catatan.remove(key)
        val sebelumnya = if (lama?.provisional == true) lama.sebelumnya else lama
        // v0.36.635 r4: sekelas penjaga [noteTahan]: popup dari halaman facebook sesudah hop pelempar
        // tidak boleh mengganti asal asli, kalau tidak trustedNav(facebook.com) membuang catatan
        val pelempar = lama?.takeIf { it.lewatPelempar && (asalHost == "facebook.com" || asalHost.endsWith(".facebook.com")) }
        catatan[key] = Catatan(pelempar?.asalHost ?: asalHost, lewatPelempar = pelempar != null, provisional = true, sebelumnya = sebelumnya)
        while (catatan.size > TabHijack.MAX_CATATAN) catatan.remove(catatan.keys.first())
    }

    // v0.36.635 r3: vonis popup datang async, selagi itu tab pembuka bisa diparkir (WebView dibuang,
    // tab tetap ada), dibuka lagi (WebView baru), ditutup, atau diambil alih user. Tiga nasib itu
    // dibedakan: parkir = vonis dipasang ke catatan parkir/unpark-nya, tutup/ambil alih = vonis
    // basi tidak menghidupkan pengawasan (kunci WebView mati juga tidak jadi yatim yang bisa
    // menempel ke identitas yang dipakai ulang). [parkirToken] kunci lama -> token tab selagi
    // parkir, [kunciKini] kunci lama -> kunci WebView baru sesudah unpark, [mati] kunci yang
    // tabnya ditutup sesudah popup lahir. Ambil alih user BUKAN mati: vonis popup iklan adalah
    // bukti yang lebih baru dari ambil alihnya (ketukan tautan sungguhan yang sama bisa memicu
    // popup iklan), jadi [pastikan] tetap memasang di kunci hidupnya.
    private val parkirToken = LinkedHashMap<Int, Long>()
    private val kunciKini = LinkedHashMap<Int, Int>()
    private val mati = LinkedHashSet<Int>()

    private fun tandaiMati(key: Int) {
        mati.remove(key); mati.add(key)
        while (mati.size > TabHijack.MAX_CATATAN) mati.remove(mati.first())
    }

    private fun catatanPopup(key: Int): Catatan? =
        parkirToken[key]?.let { parkir[it] } ?: catatan[kunciKini[key] ?: key]

    fun confirmPopup(key: Int) {
        val c = catatanPopup(key) ?: return
        c.provisional = false
        c.sebelumnya = null
    }

    fun cancelPopup(key: Int) {
        val token = parkirToken[key]
        if (token != null) {
            val c = parkir[token] ?: return
            if (!c.provisional) return
            parkir.remove(token)
            c.sebelumnya?.let { if (c.lewatPelempar) it.lewatPelempar = true; parkir[token] = it }
            return
        }
        val tujuan = kunciKini[key] ?: key
        val c = catatan[tujuan] ?: return
        if (!c.provisional) return
        catatan.remove(tujuan)
        c.sebelumnya?.let { if (c.lewatPelempar) it.lewatPelempar = true; catatan[tujuan] = it }
    }

    /**
     * v0.36.635 r2: vonis popup harus tetap memasang susulan walau catatan sementaranya sudah hilang
     * karena popup lain dari ketukan yang sama dibatalkan duluan, atau user mengambil alih tab di
     * antaranya. r3: hilang karena tab diparkir = pasang ke parkirnya (hidup lagi saat unpark, atau
     * ke kunci barunya kalau sudah unpark); hilang karena tab ditutup = jangan hidupkan lagi.
     * Catatan yang ada dibiarkan.
     */
    fun pastikan(key: Int, asalHost: String) {
        if (asalHost.isEmpty() || key in mati) return
        val token = parkirToken[key]
        if (token != null) {
            if (parkir[token] == null) {
                parkir[token] = Catatan(asalHost)
                while (parkir.size > TabHijack.MAX_CATATAN) parkir.remove(parkir.keys.first())
            }
            return
        }
        val tujuan = kunciKini[key] ?: key
        if (tujuan in mati) return
        if (catatan[tujuan] == null) noteTahan(tujuan, asalHost)
    }

    // v0.36.635: parkir/unpark sekelas [TabHijack.park]: WebView dibuang saat pindah tab biasa,
    // catatan + tanda sudah-dinilai dipasang lagi ke WebView baru tab yang sama.
    private val parkir = LinkedHashMap<Long, Catatan>()
    private val parkirDinilai = LinkedHashMap<Long, String>()

    fun park(key: Int, token: Long) {
        catatan.remove(key)?.let { parkir[token] = it }
        dinilai.remove(key)?.let { parkirDinilai[token] = it }
        // vonis popup berkunci lama yang datang selagi parkir harus sampai ke parkir ini,
        // termasuk kunci-kunci lama yang sebelumnya sudah dialihkan ke [key] oleh unpark
        parkirToken[key] = token
        kunciKini.remove(key)
        for ((lama, tujuan) in kunciKini.entries.toList()) if (tujuan == key) {
            kunciKini.remove(lama); parkirToken[lama] = token
        }
        while (parkir.size > TabHijack.MAX_CATATAN) parkir.remove(parkir.keys.first())
        while (parkirDinilai.size > TabHijack.MAX_CATATAN) parkirDinilai.remove(parkirDinilai.keys.first())
        while (parkirToken.size > TabHijack.MAX_CATATAN) parkirToken.remove(parkirToken.keys.first())
    }

    fun unpark(token: Long, key: Int) {
        parkir.remove(token)?.let { catatan[key] = it }
        parkirDinilai.remove(token)?.let { dinilai[key] = it }
        for ((lama, t) in parkirToken.entries.toList()) if (t == token) {
            parkirToken.remove(lama); kunciKini[lama] = key
        }
        while (kunciKini.size > TabHijack.MAX_CATATAN) kunciKini.remove(kunciKini.keys.first())
    }

    fun forgetParked(token: Long) {
        parkir.remove(token)
        parkirDinilai.remove(token)
        // tab parkir ditutup/di-wipe: vonis popup berkunci lamanya basi, jangan dihidupkan
        for ((lama, t) in parkirToken.entries.toList()) if (t == token) {
            parkirToken.remove(lama); tandaiMati(lama)
        }
    }

    /** User mengambil alih tab [key] lagi (tautan sungguhan/alamat/Kembali/Maju/Buka): pengawasan susulan mati. */
    fun userTookOver(key: Int) {
        catatan.remove(key)
        // bukan [tandaiMati]: vonis popup iklan yang datang sesudah ambil alih tetap memasang
        // lewat [pastikan] (bukti lebih baru); yang tidak boleh hidup lagi hanya tab yang ditutup
    }

    /** Tab [key] ditutup: catatan dibuang. */
    fun forget(key: Int) {
        catatan.remove(key)
        dinilai.remove(key)
        parkirToken.remove(key); kunciKini.remove(key)
        tandaiMati(key)
    }

    /** Alamat [url] di tab [key] sudah dinilai dan diloloskan jalur lain: onPageStarted tidak menilai ulang. */
    fun markAssessed(key: Int, url: String) {
        catatan[key]?.assessedUrl = url
        dinilai.remove(key)
        dinilai[key] = url
        while (dinilai.size > TabHijack.MAX_CATATAN) dinilai.remove(dinilai.keys.first())
    }

    /** v0.36.618: alamat [url] di tab [key] sudah dinilai jalur lain (NavGuard/muat internal/user). */
    fun sudahDinilai(key: Int, url: String): Boolean =
        (dinilai[key] ?: catatan[key]?.assessedUrl)?.trimEnd('/') == url.trimEnd('/')

    /**
     * Navigasi halaman utama tab [key] ke [url] ditahan sebagai susulan TAHAN: tab ini baru kena TAHAN dan belum
     * diambil alih user, [gesture] tidak ada, [pageHost] masih satu situs dengan host asal (halaman belum pindah
     * situs), dan tujuan lintas situs dari host asal maupun halaman sekarang dengan semua pagar konteks lolos.
     * Lompatan server sengaja tidak dibedakan di sini: itu persis celahnya. Yang membuang catatan hanya saklar
     * mati, halaman pindah situs, atau situs asal kini diizinkan/tepercaya.
     */
    fun held(
        key: Int,
        url: String,
        gesture: Boolean,
        pageHost: String,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
        isLinkThrower: (String) -> Boolean,
    ): Boolean {
        val c = catatan[key] ?: return false
        if (!enabled || isAllowed(c.asalHost) || trustedNav(c.asalHost)) {
            catatan.remove(key)
            return false
        }
        // v0.36.621 (M6 sisa): hop pelempar link (l.facebook.com/facebook l.php) lolos sebagai hop
        // tepercaya, tapi dicatat: halaman yang kini di facebook sesudah hop itu bukan "sudah pindah
        // situs" yang membuang catatan, jadi hop lanjutan ke iklan tetap ditahan. Dicatat sebelum
        // gestur dinilai: skrip location ke l.php sesudah ketukan video membawa gestur itu.
        if (isLinkThrower(url)) { c.lewatPelempar = true; return false }
        if (gesture) return false // pembatalan gestur urusan pemanggil (hanya tautan sungguhan yang membatalkan)
        // halaman sudah pindah ke situs lain dari asal TAHAN (tautan sungguhan/alamat yang lolos tanpa reset
        // terdeteksi, mis. muat internal): pengawasan halaman lama tidak berlaku lagi. Pengecualian
        // v0.36.621: halaman di facebook sesudah hop pelempar tercatat di atas; login facebook biasa
        // tanpa hop pelempar tetap membuang catatan seperti sebelumnya.
        if (pageHost.isNotEmpty() && !sameSite(pageHost, c.asalHost) &&
            !(c.lewatPelempar && sameSite(pageHost, "facebook.com"))) {
            catatan.remove(key)
            return false
        }
        val h = hostOf(url)
        if (h.isEmpty() || sameSite(h, c.asalHost) || (pageHost.isNotEmpty() && sameSite(h, pageHost))) return false
        // tujuan diizinkan/tepercaya/share meloloskan hop INI saja; catatan dan host asal dipertahankan (529)
        if (isAllowed(h) || trustedNav(h) || isShare(url)) return false
        return true
    }

    /**
     * v0.36.598: halaman utama tab [key] mulai dimuat ke [url] (onPageStarted) dan alamatnya belum dinilai jalur
     * lain: form POST susulan tidak pernah sampai ke NavGuard, dinilai di sini persis [held] tanpa gestur.
     * [pageHost] = host halaman sebelum muatan ini (asal TAHAN atau satu situs dengannya).
     */
    fun startedHeld(
        key: Int,
        url: String,
        pageHost: String,
        enabled: Boolean,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
        isLinkThrower: (String) -> Boolean,
    ): Boolean {
        // v0.36.621 (M6 sisa): hop pelempar yang sudah ditandai dinilai jalur lain tetap dicatat,
        // kalau tidak halaman facebook sesudahnya membuang catatan di penilaian berikutnya.
        if (isLinkThrower(url)) catatan[key]?.lewatPelempar = true
        if (sudahDinilai(key, url)) return false
        return held(key, url, false, pageHost, enabled, hostOf, sameSite, isAllowed, trustedNav, isShare, isLinkThrower)
    }

    companion object {
        /** Baris di Diagnosa. */
        const val LABEL = "TAHAN-SUSULAN"
    }
}
