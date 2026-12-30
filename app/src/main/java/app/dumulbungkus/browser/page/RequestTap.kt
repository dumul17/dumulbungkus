package app.dumulbungkus.browser.page

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.PickSidik
import app.dumulbungkus.browser.sniff.MediaSniffer
import app.dumulbungkus.browser.sniff.SniffCollector
import app.dumulbungkus.browser.tools.HostWatch
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.browser.tools.PageReferer
import app.dumulbungkus.extract.DisguisedHls
import app.dumulbungkus.media.FbDash

/**
 * v0.36.283: jalur permintaan WebView ([WebViewClient.shouldInterceptRequest]) dipindah dari [BrowserActivity.Client]; isinya
 * tidak berubah. Jalan untuk SETIAP subresource di utas WebView (hot path, lihat v0.36.113): adblock lebih dulu, lalu pengintai
 * media. Keadaan halaman dibaca lewat [Host] (getter, bukan salinan), temuan dicatat ke [collector] di utas utama.
 */
internal class RequestTap(private val host: Host, private val collector: SniffCollector) {
    interface Host {
        val web: WebView
        val pageUrl: String
        val pageHost: String
        val sniffOn: Boolean

        /** Jalankan di utas utama (balasan dari utas WebView). */
        fun onUi(block: () -> Unit)
    }

    fun intercept(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
        val r = request ?: return null
        val uri = r.url
        val u = uri.toString()
        val main = r.isForMainFrame
        // v0.36.113: hot path (jalan untuk SETIAP subresource, di utas WebView): jenis media dihitung SEKALI (dulu dua kali, tiap kali
        // parse HttpUrl penuh) dan host diambil dari Uri yang sudah ada (dulu Uri.parse ulang di adblock, dua kali per permintaan)
        val sniff = host.sniffOn
        val kind = if (sniff) MediaSniffer.classify(u) else null
        val hostName = if (main) "" else AdBlock.hostOfUri(uri)
        // v0.36.44: permintaan yang dikenali pengintai sebagai media (saat pengintai nyala) tidak diblokir daftar unduhan
        val method = r.method.orEmpty() // v0.36.429: dibaca vonis skor (POST menguatkan), jadi dihitung sebelum vonis
        val blockedByAd = !main && AdBlock.shouldBlock(u, host.pageHost, kind != null, sub = true, host = hostName, method = method)
        val emptied = !blockedByAd && !main && AdBlock.answersEmpty(u, host.pageHost, hostName) // v0.36.71: permintaan iklan milik situs sendiri
        // v0.36.396: skor bayangan sesudah vonis final; hanya dicatat di NetLog, tidak dibaca balik oleh keputusan/balasan di bawah
        // (vonis skor v0.36.429 hidup di BlockPolicy.decide, bukan di sini)
        val shadow = if (main || NetLog.off) -1 else AdBlock.shadowScore(u, hostName, host.pageHost, method)
        val logged = NetLog.add(method, u, main, blockedByAd || emptied, shadow) // v0.36.29: log jaringan
        // v0.36.425: memori host pihak ketiga lintas halaman, hanya diamati (belum dibaca vonis mana pun). Hanya tab aktif yang bukan
        // penyamaran: WebView latar tidak dicatat, dan NetLog.off sudah mengikuti tab aktif
        if (logged != null && !main && view != null && view === host.web) {
            HostWatch.note(hostName, host.pageHost, logged.type, method, logged.blocked, if (shadow >= 0) AdBlock.shadowScoreOf(shadow) else -1)
        }
        // v0.36.517: sidik picker bayangan, hanya diamati (tab aktif bukan penyamaran)
        if (PickSidik.active && !NetLog.off && view != null && view === host.web) {
            val sidikHost = if (main) AdBlock.hostOfUri(uri) else hostName
            PickSidik.observe(u, sidikHost, host.pageHost, blockedByAd || emptied, main, !main && AdBlock.isAllowed(host.pageHost))
        }
        // v0.36.17: adblock lebih dulu, jadi iklan tidak pernah sampai ke pengintai media (halaman utama tidak pernah diblokir di sini)
        if (blockedByAd) {
            AdBlock.blockedOnPage.incrementAndGet()
            return AdBlock.blockedResponse(u)
        }
        if (emptied) {
            AdBlock.blockedOnPage.incrementAndGet()
            return AdBlock.answerEmpty()
        }
        if (!sniff) return null // pengintai mati (bawaan): tidak ada yang dicatat atau diukur
        // v0.36.111: generasi halaman saat permintaan ini terlihat. Balasan yang baru sampai di utas utama setelah halaman berganti
        // (onPageStarted memanggil resetDisguised) dibuang, jadi temuan halaman lama tidak masuk daftar halaman baru.
        // Permintaan main-frame tidak diperiksa: justru ia yang membuka halaman baru, dan urutannya dengan onPageStarted tidak dijamin.
        val gen = collector.disguiseGen
        // v0.36.25: trek DASH Facebook (potongan dengan bytestart/byteend) dicatat sebagai satu trek utuh, bukan ratusan temuan
        val fb = FbDash.track(u)
        if (fb != null) {
            val fref = PageReferer.of(r.requestHeaders, host.pageUrl)
            host.onUi { if (view === host.web && (main || gen == collector.disguiseGen)) collector.addFbTrack(fb, fref) }
            return null
        }
        if (kind != null) {
            // v0.36.764: media dikenali tidak diblokir daftar unduhan (v0.36.44), tapi tetap ditandai supaya tidak memenuhi Temuan
            val listed = !main && AdBlock.shouldBlock(u, host.pageHost, false, sub = true, host = hostName, method = method)
            // v0.36.113: alamat yang sudah masuk daftar halaman ini tidak diposting lagi ke utas utama (pemutar meminta Range ke file yang
            // sama berkali-kali). Ditandai di utas utama, setelah addHit benar-benar menerimanya; dikosongkan di resetDisguised.
            if (main || !collector.postedHits.contains(u)) {
                val ref = PageReferer.of(r.requestHeaders, host.pageUrl)
                // view === host.web: balasan susulan dari WebView tab lain (sudah berganti) tidak boleh masuk daftar tab ini
                host.onUi {
                    // v0.36.118: main-frame juga dijaga: lolos kalau generasinya masih sama, atau kalau WebView memang sedang membuka
                    // alamat ini (onPageStarted-nya sudah lebih dulu naik generasi); permintaan main-frame halaman yang ditinggalkan dibuang
                    if (view === host.web && (gen == collector.disguiseGen || (main && FrameGuard.mainRequestCurrent(u, listOf(host.web.url, host.web.originalUrl))))) {
                        collector.addHit(u, kind, ref, listed)
                        if (host.sniffOn) collector.postedHits.add(u)
                    }
                }
            }
        } else if (!main && r.method == "GET" && view === host.web && !collector.disguiseDone) {
            // v0.36.56: playlist HLS yang disamarkan (.css, .txt, dst.): calon dicatat; potongan/kunci HLS memicu pemeriksaan
            // v0.36.113: sesudah pemeriksaan halaman ini selesai ([disguiseDone]) catatan calon tidak dibaca lagi sampai halaman baru,
            // jadi tidak dikerjakan; ekstensi dihitung sekali; satu pemeriksaan tertunda cukup (dulu satu runnable per potongan HLS)
            val e = DisguisedHls.extOf(u)
            if (e != null) {
                if (DisguisedHls.isSegmentLikeExt(e)) {
                    if (collector.disguisePending.compareAndSet(false, true)) {
                        host.onUi {
                            collector.disguisePending.set(false)
                            if (view === host.web && gen == collector.disguiseGen) collector.checkDisguised()
                        }
                    }
                } else if (DisguisedHls.isCandidateExt(e)) {
                    DisguisedHls.note(u, PageReferer.of(r.requestHeaders, host.pageUrl), e)
                }
            }
        }
        return null // tidak mengubah request: halaman jalan seperti biasa
    }
}
