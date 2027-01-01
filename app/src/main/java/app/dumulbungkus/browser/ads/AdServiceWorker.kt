package app.dumulbungkus.browser.ads

import android.webkit.ServiceWorkerClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.webkit.Profile
import androidx.webkit.ServiceWorkerClientCompat
import androidx.webkit.ServiceWorkerControllerCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.browser.tools.NetLog

/**
 * v0.36.531: vonis permintaan Service Worker tanpa konteks halaman yang bisa dipercaya. Klien SW global dan tidak
 * menerima WebView/tab/frame, jadi satu-satunya petunjuk asal adalah header Referer, dan itu menunjuk asal SW/skrip
 * yang fetch, bukan halaman atas yang dibuka user. Karena itu [refHost] TIDAK pernah jadi pageHost vonis blokir:
 * memberinya pengecualian satu-situs/izin membuat SW pihak ketiga yang fetch ke host-nya sendiri yang terdaftar
 * lolos daftar host, dan izin per situs bisa nyangkut ke asal SW. Vonisnya [AdBlock.shouldBlock] dengan pageHost
 * kosong (daftar host, ownAd, pola path, hostPath tetap memblokir; pasangan query/RUM/skor adaptif tetap fail-open
 * tanpa konteks, itu desain halaman-tidak-diketahui yang sama dengan cermin JS). Ongkos jujurnya: SW milik situs
 * yang user izinkan ikut kena daftar host. Satu-satunya pemakaian [refHost] selain catatan log adalah
 * [AdBlock.answersEmpty]: aturan kosong memang berkunci situs pemiliknya, dan asal SW yang sama situs dengan
 * target adalah bukti kepemilikan yang cukup untuk paritas dengan jalur halaman.
 */
internal object SwKonteks {
    class Hasil(val block: Boolean, val emptied: Boolean, val sub: Boolean, val logMethod: String)

    fun nilai(
        url: String,
        refHost: String,
        mainFrame: Boolean,
        media: Boolean,
        method: String,
        shouldBlock: (url: String, pageHost: String, media: Boolean, sub: Boolean, method: String) -> Boolean,
        answersEmpty: (url: String, pageHost: String) -> Boolean,
    ): Hasil {
        val sub = !mainFrame
        val block = shouldBlock(url, "", media, sub, method)
        val emptied = !block && sub && answersEmpty(url, refHost)
        // v0.36.531: host Referer ikut dicatat di baris log SW buat bukti lapangan (seberapa sering Referer hadir dan
        // isinya apa); "-" kalau kosong. Ini catatan, bukan konteks vonis.
        return Hasil(block, emptied, sub, "SW $method ref=${refHost.ifEmpty { "-" }}")
    }
}

/**
 * v0.36.85: permintaan yang dibuat Service Worker tidak lewat `shouldInterceptRequest` halaman, jadi iklan dan pelacak
 * dari sana lolos dan tidak tercatat. Pencegat ini memakai aturan [AdBlock.shouldBlock] yang sama dan mencatat ke [NetLog]
 * dengan awalan "SW". Satu kali per proses; tanpa dukungan WebView-nya tidak berbuat apa-apa. Dipindah verbatim v0.36.304.
 *
 * v0.36.531: konteksnya diperbaiki (lihat [SwKonteks]). Pencatatan tidak lagi mengatribusi permintaan SW ke halaman
 * aktif: [app.dumulbungkus.browser.tools.HostWatch] tidak dicatat dari sini (kontraknya melarang WebView latar, dan
 * SW bisa milik tab mana pun), skor bayangan dihitung tanpa pageHost. Profil penyamaran punya controller SW sendiri,
 * jadi klien yang sama dipasang di sana lewat [installIncognito] dengan pencatatan dimatikan eksplisit.
 */
internal object AdServiceWorker {
    private var installed = false
    private var incognitoInstalledName: String? = null

    private fun supported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_BASIC_USAGE) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.SERVICE_WORKER_SHOULD_INTERCEPT_REQUEST)

    /** Vonis + pencatatan satu permintaan SW. [record] false = profil penyamaran: tidak dicatat sama sekali. */
    private fun intercept(request: WebResourceRequest, record: Boolean): WebResourceResponse? {
        val u = request.url.toString()
        val ref = request.requestHeaders?.get("Referer").orEmpty()
        val refHost = if (ref.isNotEmpty()) AdBlock.hostOf(ref) else ""
        val method = request.method.orEmpty()
        // v0.36.808 (#4): media = false, paritas dengan RequestTap (kelonggaran media dicabut di v0.36.766); dulu URL media
        // lewat SW lolos daftar unduhan, sedangkan URL yang sama dari halaman diblokir
        val hasil = SwKonteks.nilai(
            u, refHost, request.isForMainFrame, false, method,
            shouldBlock = { url, pageHost, media, sub, m -> AdBlock.shouldBlock(url, pageHost, media, sub = sub, method = m) },
            answersEmpty = { url, pageHost -> AdBlock.answersEmpty(url, pageHost) },
        )
        if (record && !NetLog.off) {
            // v0.36.396: skor bayangan, hanya dicatat; v0.36.531 tanpa pageHost supaya tidak mengatribusi ke halaman aktif
            val shadow = AdBlock.shadowScore(u, "", "", method)
            NetLog.add(hasil.logMethod, u, request.isForMainFrame, hasil.block || hasil.emptied, shadow)
        }
        return when {
            hasil.block -> AdBlock.blockedResponse(u)
            hasil.emptied -> AdBlock.answerEmpty()
            else -> null
        }
    }

    fun install() {
        if (installed) return
        installed = true
        try {
            if (!supported()) return
            ServiceWorkerControllerCompat.getInstance().setServiceWorkerClient(object : ServiceWorkerClientCompat() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                    intercept(request, record = true)
            })
        } catch (_: Throwable) {
        }
    }

    /**
     * v0.36.531: pasang klien yang sama di controller SW profil penyamaran. Profil itu terpisah dari controller
     * bawaan, jadi tanpa ini fetch SW tab penyamaran lolos seluruh vonis. Controller profil adalah framework
     * [android.webkit.ServiceWorkerController] (bukan Compat), kliennya framework [ServiceWorkerClient]
     * (minSdk 24, API-nya ada sejak 24). Pencatatan dimatikan eksplisit di sini, tidak mengandalkan [NetLog.off]
     * yang mengikuti tab aktif. Dipanggil tiap profil dibuat; sekali pasang cukup per nama profil, profil yang
     * dihapus lalu dibuat lagi dengan nama sama memakai controller yang sama. Nama generasi baru (wipe ditolak,
     * v0.36.661 r2) adalah profil lain dan wajib dipasang lagi, jadi benderanya dikunci nama, bukan boolean.
     */
    fun installIncognito(profile: Profile, name: String) {
        if (incognitoInstalledName == name) return
        try {
            if (!supported()) return
            profile.serviceWorkerController.setServiceWorkerClient(object : ServiceWorkerClient() {
                override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                    intercept(request, record = false)
            })
            incognitoInstalledName = name
        } catch (_: Throwable) {
        }
    }
}
