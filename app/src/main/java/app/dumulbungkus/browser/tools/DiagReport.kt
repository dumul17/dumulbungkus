package app.dumulbungkus.browser.tools

import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.AdFirstParty

/**
 * v0.36.246: penyusun teks laporan "Diagnosa iklan melayang", dipindah dari [BrowserActivity]. Hanya merangkai teks dari data
 * yang sudah diambil pemanggil; tidak menyentuh WebView maupun papan klip.
 */
internal object DiagReport {
    /**
     * Batas panjang laporan. v0.36.425: 6000 -> 8000 (pecahan per jenis + kandidat host); v0.36.427: 8000 -> 12000,
     * karena di situs beriklan berat (Tribun, Kompas) bagian JS saja sudah menghabiskan 8000 dan memotong shadow score/kandidat/host di ekor.
     * v0.36.537: 12000 -> 16000, laporan kini berkas .txt yang dibagikan, bukan tempelan papan klip.
     */
    const val MAX_CHARS = 16000

    /** v0.36.427: jatah bagian laporan JS ([jsReport]); lebihnya dipotong dengan penanda, supaya bagian jaringan di ekor selalu muat utuh. v0.36.537: 5000 -> 8000 (lapangan Kompas/Tempo lewat 564/587). */
    const val JS_MAX_CHARS = 8000

    private val URL_TOKEN = Regex("""[a-zA-Z][a-zA-Z0-9+.-]*://[^\s"<>]+""")

    /**
     * v0.36.622: laporan diagnosa dibagikan keluar app, jadi query, fragment, dan userinfo URL tidak ikut: token sesi di
     * `?token=`/`#access_token=` dan `user:pass@` dibuang, skema+host+path tetap (path yang dibutuhkan buat vonis iklan).
     * Diterapkan ke semua bagian teks laporan (halaman, watchdog, JS, navigasi, iframe, sidik), bukan cuma baris Halaman.
     * Sisa sadar: rahasia yang memang tertanam di path tetap terbawa; itu tidak bisa dibedakan dari path iklan.
     */
    fun redact(text: String): String = URL_TOKEN.replace(text) { m ->
        val u = m.value
        val schemeEnd = u.indexOf("://") + 3
        val rest = u.substring(schemeEnd)
        val authEnd = rest.indexOfFirst { it == '/' || it == '?' || it == '#' }.let { if (it < 0) rest.length else it }
        val auth = rest.substring(0, authEnd).substringAfterLast('@')
        val tail = rest.substring(authEnd).substringBefore('?').substringBefore('#')
        u.substring(0, schemeEnd) + auth + tail
    }

    /**
     * v0.36.537: nama berkas laporan .txt dari host halaman + stempel waktu pemanggil; tanpa path/query, karakter asing jadi '-'.
     * v0.36.656 (M6): diagnosa penyamaran memakai nama generik tanpa host, supaya nama berkasnya sendiri tidak membocorkan
     * situsnya ke pemilih bagikan dan sisa cache-nya bisa dikenali [app.dumulbungkus.browser.tab.Incognito.wipe].
     */
    fun fileName(host: String, stamp: String, incognito: Boolean = false): String {
        val t = stamp.replace(Regex("[^0-9-]"), "")
        if (incognito) return "diagnosa-penyamaran-$t.txt"
        val h = host.lowercase().replace(Regex("[^a-z0-9.-]"), "-").trim('-', '.').take(60).ifEmpty { "halaman" }
        return "diagnosa-$h-$t.txt"
    }

    /**
     * v0.36.776: nama berkas ekspor semua baris [HostWatch]; tanpa host halaman, stempel saja.
     */
    fun watchFileName(stamp: String): String {
        val t = stamp.replace(Regex("[^0-9-]"), "")
        return "hostwatch-$t.csv"
    }

    /**
     * v0.36.776: ekspor SEMUA baris [HostWatch] sesi ini sebagai CSV, buat data latih rumus zero. Bagian kandidat di
     * [build] sengaja menyaring (maks 8+8+4, host NEVER disembunyikan, yang sudah keblokir semua dibuang), jadi data
     * latih dari sana bias: contoh sah (NEVER/konten) dan contoh yang sudah tertangkap tidak pernah ikut. Di sini tidak
     * ada saringan dan tidak ada batas baris selain [HostWatch.MAX_HOSTS]; labelnya kolom never/morph/skor, vonis
     * sesinya kolom blocked/total. Host saja tanpa path/query, urut host biar dua ekspor gampang dibandingkan.
     * Skor -1 (tidak dinilai) ditulis apa adanya, beda dari 0 (dinilai bersih).
     */
    fun watchExport(
        rows: List<HostWatch.Row>,
        listTest: Boolean = false,
        isNever: (String) -> Boolean = { AdBlock.isNever(it) },
        morphOf: (String) -> String = { AdBlock.shadowMorph(it) },
    ): String {
        val sb = StringBuilder()
        sb.append("# ekspor HostWatch DumulBungkus: semua host pihak ketiga sesi ini, host saja tanpa path/query\n")
        sb.append("# mode_tes=").append(if (listTest) 1 else 0).append(" baris=").append(rows.size).append('\n')
        sb.append("host,sites,more,js,lain,dok,isi,post,blocked,total,tapped,score,never,morph\n")
        rows.sortedBy { it.host }.forEach { r ->
            sb.append(r.host).append(',').append(r.sites).append(',').append(if (r.moreSites) 1 else 0)
                .append(',').append(r.js).append(',').append(r.lain).append(',').append(r.dok).append(',').append(r.isi)
                .append(',').append(r.post).append(',').append(r.blocked).append(',').append(r.total)
                .append(',').append(if (r.tapped) 1 else 0).append(',').append(r.score)
                .append(',').append(if (isNever(r.host)) 1 else 0).append(',').append(morphOf(r.host)).append('\n')
        }
        return sb.toString()
    }

    fun build(
        url: String?,
        fbReport: String,
        jsReport: String?,
        navReport: String,
        requests: List<NetLog.Entry>,
        pageHost: String,
        hostOf: (String) -> String = { AdBlock.hostOf(it) },
        sameSite: (String, String) -> Boolean = { a, b -> AdBlock.sameSite(a, b) },
        shadowScoreOf: (Int) -> Int = { AdBlock.shadowScoreOf(it) },
        shadowWouldBlock: (Int) -> Boolean = { AdBlock.shadowWouldBlock(it) },
        shadowReasons: (Int) -> String = { AdBlock.shadowReasons(it) },
        watch: List<HostWatch.Row> = emptyList(),
        isNever: (String) -> Boolean = { AdBlock.isNever(it) },
        morphOf: (String) -> String = { AdBlock.shadowMorph(it) },
        sidik: String = "", // v0.36.517: bagian jadi dari PickSidik.report()
        slots: List<String> = emptyList(), // v0.36.535: hasil [AdFirstParty.slotJs], urutan sama dengan [firstParty]
        listTest: Boolean = false, // v0.36.541: mode tes daftar host nyala = ditandai di kepala laporan
    ): String {
        val sb = StringBuilder()
        sb.append("Halaman: ").append(url?.let { redact(it) }).append('\n')
        if (listTest) sb.append("MODE TES DAFTAR HOST: daftar bawaan + Peter Lowe/ABPindo/EasyList/EasyPrivacy dan CSS bawaan/FB/YouTube/selektor collapse/aturan jaringan tulisan tangan/penanda baku penyapu, aturan kosong bawaan/jalur is typing/pemburu iframe kosong melayang tidak memblokir; aturan pengguna/adaptif/collapse tetap jalan\n")
        sb.append("--- watchdog beranda FB ---\n").append(redact(fbReport)).append('\n')
        sb.append(jsReport?.let { capJs(redact(it)) } ?: "(JS tidak membalas)").append('\n')
        sb.append("--- navigasi halaman utama (terbaru; g=ketukan r=lompatan server L=pada tautan) ---\n").append(redact(navReport)).append('\n')
        sb.append("--- iframe/dokumen non-utama (jaringan) ---\n")
        val docs = requests.filter { !it.main && it.type == "dok" }
        if (docs.isEmpty()) sb.append("(tidak ada)\n")
        docs.takeLast(15).forEach { sb.append(if (it.blocked) "[X] " else "").append(redact(it.url).take(140)).append('\n') }
        appendFirstParty(sb, firstParty(requests, pageHost, hostOf, sameSite), slots)
        appendShadow(sb, requests, hostOf, shadowScoreOf, shadowWouldBlock, shadowReasons)
        appendWatch(sb, watch, isNever)
        sb.append(redact(sidik))
        appendMorph(sb, watch, isNever, morphOf)
        appendServiceWorker(sb, requests, hostOf)
        sb.append("--- host pihak ketiga ---\n")
        val third = requests.filter { !it.main }.groupBy { hostOf(it.url) }
            .filterKeys { it.isNotEmpty() && !sameSite(it, pageHost) }
        third.entries.sortedByDescending { it.value.size }.take(25).forEach { (h, l) ->
            sb.append(h).append(" x").append(l.size).append(kinds(l)).append(if (l.any { it.blocked }) " [X]" else "").append('\n')
        }
        return sb.toString().take(MAX_CHARS)
    }

    /** v0.36.535: permintaan lolos, satu situs, bersinyal [AdFirstParty]: (alamat tanpa query, sinyal). Maks [FP_ROWS], unik. */
    fun firstParty(
        requests: List<NetLog.Entry>,
        pageHost: String,
        hostOf: (String) -> String = { AdBlock.hostOf(it) },
        sameSite: (String, String) -> Boolean = { a, b -> AdBlock.sameSite(a, b) },
    ): List<Pair<String, String>> = requests.asSequence()
        .filter { !it.main && !it.blocked && pageHost.isNotEmpty() && sameSite(hostOf(it.url), pageHost) }
        .map { it.url.substringBefore('#').substringBefore('?') to AdFirstParty.signal(it.url) }
        .filter { it.second.isNotEmpty() }
        .distinctBy { it.first }
        .take(FP_ROWS)
        .toList()

    private fun appendFirstParty(sb: StringBuilder, rows: List<Pair<String, String>>, slots: List<String>) {
        sb.append("--- first-party bayangan (tidak memblokir; path tanpa query) ---\n")
        if (rows.isEmpty()) sb.append("(tidak ada)\n")
        rows.forEachIndexed { i, (url, signal) ->
            sb.append('[').append(signal).append("] ").append(redact(url).substringAfter("://").take(100))
                .append(" | ").append(slots.getOrNull(i) ?: "?").append('\n')
        }
    }

    private fun capJs(js: String): String =
        if (js.length <= JS_MAX_CHARS) js else js.take(JS_MAX_CHARS) + "\n...(laporan JS dipotong, " + (js.length - JS_MAX_CHARS) + " karakter lagi)"

    /**
     * v0.36.425: pecahan jenis kasar satu host di halaman ini (hanya yang bukan nol): ` js3 lain91 dok1 isi133 p3`. js = ekstensi js,
     * lain = XHR/fetch/iframe tanpa ekstensi, dok = ekstensi html, isi = gambar/media/font/css, p = jumlah POST (ikut terhitung di jenisnya).
     * Dulu hanya total, jadi CDN gambar sah (x133) dan jaringan iklan nama acak (x91) terlihat sama bentuknya.
     */
    private fun kinds(l: List<NetLog.Entry>): String {
        val n = IntArray(4)
        var post = 0
        for (e in l) {
            n[HostWatch.group(e.type)]++
            // v0.36.534: POST Service Worker tercatat "SW POST ref=..." ([app.dumulbungkus.browser.ads.SwKonteks]), jadi tidak
            // berakhiran POST dan dulu tidak terhitung di sini.
            if (e.method.endsWith("POST") || e.method.startsWith("SW POST ")) post++
        }
        val sb = StringBuilder()
        if (n[HostWatch.JS] > 0) sb.append(" js").append(n[HostWatch.JS])
        if (n[HostWatch.LAIN] > 0) sb.append(" lain").append(n[HostWatch.LAIN])
        if (n[HostWatch.DOK] > 0) sb.append(" dok").append(n[HostWatch.DOK])
        if (n[HostWatch.ISI] > 0) sb.append(" isi").append(n[HostWatch.ISI])
        if (post > 0) sb.append(" p").append(post)
        return sb.toString()
    }

    /**
     * v0.36.534: baris Service Worker. Permintaan SW dicatat [NetLog] dengan method "SW <metode> ref=<host Referer>"
     * ([app.dumulbungkus.browser.ads.SwKonteks]), tapi laporan ini tidak pernah mencetak method, jadi vonis SW (termasuk
     * yang terblokir) tidak terbaca di Diagnosa walau tercatat. Dicetak hanya kalau ada entri berawalan "SW " (tanpa itu
     * keluaran sama persis seperti sebelumnya) dan SEBELUM daftar host pihak ketiga, supaya pemotongan dari ekor tidak
     * memakannya. Dikelompokkan per (method utuh termasuk ref=, host tujuan, diblokir) dengan hitungan; host saja, tanpa
     * path/query (aman ditempel ke chat, sekelas bagian shadow). Tab penyamaran tidak mencatat SW sama sekali, jadi
     * ketiadaan bagian ini di sana memang diharapkan.
     */
    private fun appendServiceWorker(sb: StringBuilder, requests: List<NetLog.Entry>, hostOf: (String) -> String) {
        val sw = requests.filter { it.method.startsWith("SW ") }
        if (sw.isEmpty()) return
        sb.append("--- Service Worker (jaringan) ---\n")
        sw.groupBy { Triple(it.method, hostOf(it.url).ifEmpty { "-" }, it.blocked) }
            .entries
            .sortedWith(
                compareByDescending<Map.Entry<Triple<String, String, Boolean>, List<NetLog.Entry>>> { it.value.size }
                    .thenBy { it.key.first }.thenBy { it.key.second }.thenBy { it.key.third },
            )
            .take(SW_ROWS)
            .forEach { (k, l) ->
                sb.append(k.first).append(' ').append(k.second).append(" x").append(l.size)
                    .append(if (k.third) " [X]" else "").append('\n')
            }
    }

    /**
     * v0.36.425 (patch 5a): kandidat promosi host dari memori lintas halaman ([HostWatch]); belum memblokir apa pun. Dicetak hanya kalau
     * ada data, dan SEBELUM daftar host pihak ketiga (laporan dipotong dari ekor). Kandidat = pernah muncul sebagai js/lain/dok (bukan
     * hanya konten) dan belum semuanya diblokir. v0.36.428: host NEVER ([isNever]) tidak jadi kandidat (aturan promosi mengecualikannya
     * juga; hanya dihitung di baris "disembunyikan"), dan daftar dipecah supaya host satu situs tidak tergeser host banyak situs:
     * maks [WATCH_MULTI] host di >= 2 situs (urut situs lalu jumlah aktif), lalu maks [WATCH_SINGLE] host satu situs (urut jumlah aktif).
     * Di bawahnya "pembanding konten": host yang bukan kandidat tapi bervolume gambar/media/font. Host saja, tanpa path/query.
     */
    private fun appendWatch(sb: StringBuilder, rows: List<HostWatch.Row>, isNever: (String) -> Boolean) {
        if (rows.isEmpty()) return
        sb.append("--- kandidat host lintas halaman (belum memblokir) ---\n")
        sb.append("S=situs halaman beda, js/lain/dok/isi=jumlah per jenis, p=POST, X=diblokir, ktk=situsnya pernah diketuk, sk=skor bayangan maks\n")
        val live = rows.filter { it.active > 0 && it.blocked < it.total }
        val cand = live.filterNot { isNever(it.host) }
        val multi = cand.filter { it.sites >= 2 }
            .sortedWith(compareByDescending<HostWatch.Row> { it.sites }.thenByDescending { it.active }.thenBy { it.host }).take(WATCH_MULTI)
        val single = cand.filter { it.sites < 2 }
            .sortedWith(compareByDescending<HostWatch.Row> { it.active }.thenBy { it.host }).take(WATCH_SINGLE)
        if (multi.isEmpty() && single.isEmpty()) sb.append("(tidak ada)\n")
        multi.forEach { watchLine(sb, it) }
        if (single.isNotEmpty()) {
            sb.append("satu situs saja:\n")
            single.forEach { watchLine(sb, it) }
        }
        val hidden = live.size - cand.size
        if (hidden > 0) sb.append('(').append(hidden).append(" host NEVER disembunyikan)\n")
        val names = live.mapTo(HashSet<String>()) { it.host }
        val rest = rows.filter { it.host !in names && it.isi > 0 }.sortedWith(compareByDescending<HostWatch.Row> { it.isi }.thenBy { it.host }).take(WATCH_REST)
        if (rest.isNotEmpty()) {
            sb.append("pembanding konten:\n")
            rest.forEach { watchLine(sb, it) }
        }
    }

    /** v0.36.511: morfem host, bayangan: tidak memblokir apa pun. Dicetak hanya kalau ada yang cocok. */
    private fun appendMorph(sb: StringBuilder, rows: List<HostWatch.Row>, isNever: (String) -> Boolean, morphOf: (String) -> String) {
        val found = rows.filterNot { isNever(it.host) }.mapNotNull { r -> morphOf(r.host).takeIf { it.isNotEmpty() }?.let { r to it } }
        if (found.isEmpty()) return
        sb.append("--- morfem host (bayangan, tidak memblokir) ---\n")
        found.sortedBy { it.first.host }.take(20).forEach { (r, m) ->
            sb.append(r.host).append(" [").append(m).append("] S").append(r.sites).append(" X").append(r.blocked).append('/').append(r.total).append('\n')
        }
    }

    private fun watchLine(sb: StringBuilder, r: HostWatch.Row) {
        sb.append(r.host).append(" S").append(r.sites).append(if (r.moreSites) "+" else "")
            .append(" js").append(r.js).append(" lain").append(r.lain).append(" dok").append(r.dok).append(" isi").append(r.isi)
            .append(" p").append(r.post).append(" X").append(r.blocked).append(" ktk").append(if (r.tapped) 1 else 0)
            .append(" sk").append(r.score.coerceAtLeast(0)).append('\n')
    }

    /**
     * v0.36.396: ringkasan skor ([AdBlock.shadowScore]). Sejak v0.36.429 skor >= 70 pihak ketiga memblokir sumber daya halaman non-media
     * ([AdBlock.shouldBlock]), jadi daftar would-block di bawah tinggal yang lolos (media, navigasi, halaman tidak diketahui). Hanya dicetak kalau ada entri bernilai
     * (supaya keluaran tanpa skor tetap sama persis) dan diletakkan SEBELUM daftar host pihak ketiga, karena laporan dipotong di
     * [MAX_CHARS] dari ekor. Host saja, tanpa path/query (aman ditempel ke chat).
     * Titik buta: fetch yang digagalkan JS sebelum sampai pencegat tidak tercatat, jadi ketiadaan host di sini bukan bukti bersih.
     */
    private fun appendShadow(
        sb: StringBuilder,
        requests: List<NetLog.Entry>,
        hostOf: (String) -> String,
        scoreOf: (Int) -> Int,
        wouldBlock: (Int) -> Boolean,
        reasons: (Int) -> String,
    ) {
        val rated = requests.filter { !it.main && it.shadow >= 0 }
        if (rated.isEmpty()) return
        val pass = IntArray(3)
        val held = IntArray(3)
        for (e in rated) {
            val s = scoreOf(e.shadow)
            val b = if (s < AdBlock.SHADOW_WATCH) 0 else if (s < AdBlock.SHADOW_BLOCK) 1 else 2
            if (e.blocked) held[b]++ else pass[b]++
        }
        sb.append("--- shadow score (70+ memblokir sub-sumber daya pihak ketiga) ---\n")
        sb.append("lolos 0-39=").append(pass[0]).append(" 40-69=").append(pass[1]).append(" 70+=").append(pass[2]).append('\n')
        sb.append("diblokir 0-39=").append(held[0]).append(" 40-69=").append(held[1]).append(" 70+=").append(held[2]).append('\n')
        val hits = rated.filter { !it.blocked && wouldBlock(it.shadow) }.groupBy { hostOf(it.url) }.filterKeys { it.isNotEmpty() }
        if (hits.isEmpty()) {
            sb.append("would-block: (tidak ada)\n")
            return
        }
        sb.append("would-block (host, skor maks, jumlah, alasan):\n")
        hits.entries
            .map { (h, l) -> Triple(h, l.maxByOrNull { scoreOf(it.shadow) }!!, l.size) }
            .sortedWith(compareByDescending<Triple<String, NetLog.Entry, Int>> { scoreOf(it.second.shadow) }.thenByDescending { it.third })
            .take(SHADOW_HOSTS)
            .forEach { (h, top, n) ->
                sb.append(h).append(" s").append(scoreOf(top.shadow)).append(" x").append(n).append(' ').append(reasons(top.shadow)).append('\n')
            }
    }

    private const val SW_ROWS = 15
    private const val FP_ROWS = 12
    private const val SHADOW_HOSTS = 15
    private const val WATCH_MULTI = 8
    private const val WATCH_SINGLE = 8
    private const val WATCH_REST = 4
}
