package app.dumulbungkus.browser.tools

import app.dumulbungkus.core.Site

/**
 * v0.36.425 (adblock adaptif, patch 5a): memori host pihak ketiga LINTAS halaman, hanya untuk MENGAMATI. Tidak ada vonis yang
 * membacanya: tidak dipanggil dari BlockPolicy, balasan, maupun hitungan blokir; satu-satunya pembacanya Diagnosa ([DiagReport]).
 * Tujuannya menghasilkan data penentu untuk patch 5b (promosi host): jenis sumber daya mana yang memisahkan jaringan nama acak
 * (script/iframe/beacon di banyak situs, tidak pernah diketuk) dari CDN gambar/font/video yang sah.
 *
 * Per host pihak ketiga (bukan satu situs dengan halaman): jumlah situs halaman berbeda (eTLD+1, maks [MAX_SITES], sisanya
 * ditandai `moreSites`), jumlah permintaan per jenis kasar ([group]), jumlah POST, jumlah yang diblokir, skor bayangan maksimum, dan
 * apakah situsnya pernah jadi tujuan ketukan sungguhan ([noteTap]).
 *
 * Privasi: hanya NAMA HOST (tanpa path/query), hanya di memori proses (berkas hanya ditulis kalau user mengekspor lewat Diagnosa, tidak ikut cadangan, hilang saat app
 * dimatikan), dibatasi [MAX_HOSTS] dengan buang yang paling lama tak terlihat, dikosongkan bersama "Hapus semua riwayat browser".
 * Pemanggil TIDAK boleh mencatat dari tab penyamaran ([NetLog.off]) maupun dari WebView latar.
 * Hot path (satu panggilan per subresource pihak ketiga): satu penelusuran peta di bawah satu kunci, tanpa alokasi sesudah host
 * pertama kali terlihat.
 */
object HostWatch {
    @Volatile var epoch = 0L
        private set
    const val MAX_HOSTS = 400
    const val MAX_SITES = 8
    const val MAX_TAPPED = 200

    /** Jenis kasar; urutannya dipakai sebagai indeks [Cell.n]. */
    const val JS = 0
    const val LAIN = 1 // lain + json: XHR/fetch/iframe tanpa ekstensi, tidak bisa dibedakan WebView
    const val DOK = 2
    const val ISI = 3 // gambar, media, font, css: konten

    /** Jenis kasar dari [NetLog.Entry.type]. */
    fun group(type: String): Int = when (type) {
        "js" -> JS
        "lain", "json" -> LAIN
        "dok" -> DOK
        else -> ISI
    }

    /** Satu baris hasil. [active] = js + lain + dok (bukan konten); [total] = semua jenis. */
    class Row(
        val host: String,
        val sites: Int,
        val moreSites: Boolean,
        val js: Int,
        val lain: Int,
        val dok: Int,
        val isi: Int,
        val post: Int,
        val blocked: Int,
        val tapped: Boolean,
        val score: Int,
    ) {
        val active: Int get() = js + lain + dok
        val total: Int get() = js + lain + dok + isi
    }

    private class Cell {
        val sites = HashSet<String>(4)
        var moreSites = false
        val n = IntArray(4)
        var post = 0
        var blocked = 0
        var score = -1

        fun addSite(site: String) {
            if (sites.contains(site)) return
            if (sites.size < MAX_SITES) {
                sites.add(site)
            } else {
                moreSites = true
            }
        }
    }

    private val cells = object : LinkedHashMap<String, Cell>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Cell>?): Boolean = size > MAX_HOSTS
    }

    private val tapped = object : LinkedHashMap<String, Boolean>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean = size > MAX_TAPPED
    }

    /**
     * Catat satu permintaan subresource. [host] = host permintaan ([app.dumulbungkus.adblock.AdBlock.hostOf]), [pageHost] = host halaman;
     * host satu situs dengan halaman, atau salah satunya kosong, diabaikan. [type] = [NetLog.Entry.type], [method] = metode HTTP
     * mentah, [blocked] = vonis final (diblokir atau dijawab kosong), [score] = skor bayangan 0..100 atau -1 kalau tidak dinilai.
     */
    fun note(host: String, pageHost: String, type: String, method: String, blocked: Boolean, score: Int, epoch: Long = this.epoch) {
        if (host.isEmpty() || pageHost.isEmpty() || Site.same(host, pageHost)) return
        val g = group(type)
        val site = Site.of(pageHost)
        synchronized(cells) {
            if (epoch != this.epoch) return
            val c = cells.getOrPut(host) { Cell() }
            c.n[g]++
            if (method.endsWith("POST")) c.post++
            if (blocked) c.blocked++
            if (score > c.score) c.score = score
            c.addSite(site)
        }
    }

    /**
     * Situs [host] jadi tujuan navigasi halaman utama yang diketuk user (ada gestur, bukan lompatan server, tidak ditahan). Dicatat
     * per situs (eTLD+1), tidak membuat entri host baru. Bukti sah terkuat bahwa host itu bukan iklan sembunyi-sembunyi.
     */
    fun noteTap(host: String, epoch: Long = this.epoch) {
        val s = Site.of(host)
        if (s.isEmpty()) return
        synchronized(tapped) { if (epoch == this.epoch) tapped[s] = true }
    }

    /** Salinan semua baris (tidak berurut); dipanggil hanya dari Diagnosa. */
    fun snapshot(): List<Row> = synchronized(cells) {
        val taps: Set<String> = synchronized(tapped) { HashSet(tapped.keys) }
        cells.map { (h, c) ->
            Row(h, c.sites.size, c.moreSites, c.n[JS], c.n[LAIN], c.n[DOK], c.n[ISI], c.post, c.blocked, Site.of(h) in taps, c.score)
        }
    }

    fun clear() {
        synchronized(cells) { epoch++; cells.clear(); synchronized(tapped) { tapped.clear() } }
    }
}
