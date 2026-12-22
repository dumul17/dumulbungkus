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
 * Obatnya sempit: hanya tab yang BARU SAJA membuka popup vonis TAB yang diawasi, hanya [WINDOW_MS], dan hanya navigasi
 * halaman utama LINTAS SITUS TANPA GESTUR dari tab itu yang ditahan (spanduk Buka, bukan blokir keras). Ketukan user
 * berikutnya selalu lolos (gestur), satu situs lolos, dan pagar konteks yang sama dengan vonis lain tetap berlaku: situs
 * pembuka/tujuan diizinkan per situs, tujuan NEVER, layanan login tepercaya, dan link share ekstraktor tidak ditahan.
 * Lompatan server SENGAJA ikut ditahan di sini: itu persis celahnya, dan jendelanya cukup pendek untuk tidak mengganggu
 * alur sah (pengalihan lintas situs tanpa ketukan dalam 10 detik sesudah membuka tab hampir selalu popunder; yang sah
 * tetap bisa dibuka dari spanduk).
 *
 * v0.36.521 (pindah jejak): ditahan saja menyisakan tab asal dobel dengan tab tujuan, dan batas tab cuma 6. Jadi snapshot
 * jejak pembuka ditempel ke catatan saat tab tujuan lahir ([attachDestination]), dan hanya kalau bajakan benar-benar
 * ditahan jejak itu dipindah ke daftar Kembali tab tujuan lalu tab asal ditutup tanpa Urungkan (tab yang sengaja dibuang
 * tidak boleh hidup lagi dari Urungkan). Popup sah yang tidak dibajak tidak berubah: jejaknya tidak pernah dipindah.
 *
 * Murni (tanpa Android): kunci pembuka (identitas WebView, sekelas [PopupBurst]), host pembuka, dan jam dikirim pemanggil;
 * bacaan host/situs/izin datang lewat lambda supaya urutan pagarnya bisa dites. State hanya RAM, entri kedaluwarsa dibuang
 * tiap pencatatan; kunci yang sama mencatat ulang memperbarui jendelanya (popup TAB berikutnya dari tab yang sama).
 */
internal class TabHijack(private val windowMs: Long = WINDOW_MS) {
    private data class Catatan(
        val openerHost: String,
        val atMs: Long,
        var destKey: Int? = null,
        var trail: List<String> = emptyList(),
    )

    /** v0.36.521: warisan tab pembuka buat tab tujuan popup: kunci tab tujuan + jejak alamat pembuka (snapshot saat popup lahir). */
    class Warisan(val destKey: Int, val trail: List<String>)

    private val catatan = HashMap<Int, Catatan>()

    /** Popup vonis TAB dari tab [key] (host [openerHost]) baru dibuka jadi tab: mulai jendela pengawasan tab pembukanya. */
    fun notePopupTab(key: Int, openerHost: String, nowMs: Long) {
        if (openerHost.isEmpty()) return
        catatan.entries.removeAll { nowMs - it.value.atMs > windowMs || nowMs < it.value.atMs }
        catatan[key] = Catatan(openerHost, nowMs)
    }

    /**
     * v0.36.521 (pindah jejak): tab tujuan popup benar-benar lahir (bukan dimuat di tab yang sama karena penuh): tempelkan
     * kunci tab tujuan ([destKey], identitas tab) dan snapshot jejak pembuka ([trail]: daftar Kembali pembuka + halaman
     * pembuka saat popup lahir, sudah disaring http dan dipotong pemanggil) ke catatan pengawasan. Tanpa catatan (gerbang
     * 520 tertutup: saklar mati/situs diizinkan) tidak ada yang ditempel dan popup normal tidak berubah apa pun; jejak baru
     * benar-benar dipindah kalau bajakan ditahan, jadi rasa Kembali popup sah tetap seperti semula. true = tertempel.
     */
    fun attachDestination(key: Int, destKey: Int, trail: List<String>): Boolean {
        val c = catatan[key] ?: return false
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
    }

    /**
     * Navigasi halaman utama tab [key] ke [url] ditahan sebagai bajakan tab asal: [enabled] (adblock + navGuard), tanpa
     * [gesture], tab ini tercatat membuka popup TAB dalam jendela, dan tujuan lintas situs dari host pembuka dengan semua
     * pagar konteks lolos. Entri yang kedaluwarsa dibuang dan tidak menahan.
     */
    fun held(
        key: Int,
        url: String,
        gesture: Boolean,
        enabled: Boolean,
        nowMs: Long,
        hostOf: (String) -> String,
        sameSite: (String, String) -> Boolean,
        isAllowed: (String) -> Boolean,
        isNever: (String) -> Boolean,
        trustedNav: (String) -> Boolean,
        isShare: (String) -> Boolean,
    ): Boolean {
        if (!enabled || gesture) return false
        val c = catatan[key] ?: return false
        val umur = nowMs - c.atMs
        if (umur < 0 || umur > windowMs) {
            catatan.remove(key)
            return false
        }
        if (isAllowed(c.openerHost) || trustedNav(c.openerHost)) return false
        val h = hostOf(url)
        if (h.isEmpty() || sameSite(h, c.openerHost)) return false
        if (isAllowed(h) || isNever(h) || trustedNav(h) || isShare(url)) return false
        return true
    }

    companion object {
        /** Keputusan rasa: bajakan lapangan 3 detik sesudah popup; 10 detik menutup redirector lambat tanpa mengawasi lama. */
        const val WINDOW_MS = 10_000L

        /** Baris di Diagnosa. */
        const val LABEL = "TAHAN-BAJAK"

        /** v0.36.521: baris Diagnosa sesudah jejak dipindah dan tab asal ditutup. */
        const val CLOSE_LABEL = "BAJAK-TUTUP"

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
