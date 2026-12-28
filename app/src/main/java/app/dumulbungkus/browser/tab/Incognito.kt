package app.dumulbungkus.browser.tab

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.browser.ads.AdServiceWorker
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.sniff.HitThumbs
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.media.TsRemux
import app.dumulbungkus.storage.SniffHeaders
import java.io.File

/**
 * v0.36.41: mode penyamaran browser mini. Tab penyamaran ([BrowserStore.Tab.incognito]) memakai profil WebView sendiri
 * ([PROFILE]) yang terpisah dari profil biasa: cookie, penyimpanan situs, dan cache tidak tercampur dan tidak dibawa ke tab biasa.
 * Profilnya dihapus ([wipe]) begitu tab penyamaran terakhir ditutup, saat browser ditutup lewat X, dan saat browser dibuka
 * kalau tidak ada tab penyamaran yang hidup (sisa proses yang dimatikan sistem). Kalau penghapusan ditolak, sesi
 * berikutnya memakai nama profil baru ([gen]) dan sisa lama disapu di kesempatan berikutnya.
 * Profil terpisah butuh WebView yang mendukung [WebViewFeature.MULTI_PROFILE] ([supported]); kalau tidak, tab penyamaran
 * ditolak dibuka (v0.36.657, M7): tidak ada mode tanpa-riwayat ber-cookie tercampur, dan alamat privat tidak pernah
 * dimuat di profil biasa.
 */
object Incognito {
    const val PROFILE = "penyamaran"

    /**
     * v0.36.661 r2: generasi nama profil. Profil yang sudah pernah dimuat lewat getOrCreateProfile/getProfile
     * ditolak deleteProfile-nya, jadi utang hapus tidak akan pernah lunas selama proses hidup dan tab
     * penyamaran tidak bisa dibuka lagi. Gantinya: [wipe] yang gagal menaikkan generasi, sesi berikutnya
     * memakai nama baru yang bersih, dan sisa generasi lama disapu [wipe] berikutnya (di app yang baru
     * dibuka belum ada profil yang termuat, jadi sisanya benar-benar terhapus). Utas utama saja, seperti
     * semua pemanggil attach/wipe.
     */
    private var gen = 0
    private fun nama() = if (gen == 0) PROFILE else "$PROFILE-$gen"

    // v0.36.681 r2: tmp Simpan halaman penyamaran yang sedang dipakai; sapuan wipe melewatinya
    // (tab terakhir ditutup selagi arsip ditulis tidak boleh menghapus tmp aktif).
    private val tmpHalamanAktif: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** Daftarkan tmp halaman penyamaran sebelum berkasnya dibuat. */
    fun tandaiTmpHalaman(name: String) { tmpHalamanAktif.add(name) }

    /** Lepas tanda tmp halaman penyamaran sesudah berkasnya dihapus pemakai. */
    fun lepasTmpHalaman(name: String) { tmpHalamanAktif.remove(name) }

    /** WebView popup sementara profil penyamaran yang masih hidup + cara membuangnya; ikut dibuang [wipe]. */
    private val tmpViews = mutableMapOf<WebView, () -> Unit>()

    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /**
     * Pasang profil penyamaran di [w]. Harus dipanggil sebelum WebView memuat apa pun. True kalau [w] sungguh berjalan di profil
     * penyamaran; false kalau WebView menolak (pemanggil wajib tidak menampilkannya sebagai penyamaran, dan tidak memakai
     * manajer cookie profil penyamaran untuknya).
     */
    fun attach(w: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return false
        return try {
            val profile = ProfileStore.getInstance().getOrCreateProfile(nama())
            // v0.36.531: profil penyamaran punya controller Service Worker sendiri; klien pencegat yang sama dipasang
            // di sana (tanpa pencatatan) supaya fetch SW tab penyamaran tidak lolos seluruh vonis adblock
            AdServiceWorker.installIncognito(profile, nama())
            WebViewCompat.setProfile(w, nama())
            true
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Pasang profil penyamaran di WebView popup sementara dan catat kepemilikannya: [wipe] membuangnya
     * sebelum menghapus profil, jadi popup lambat yang masih menunggu alamat tidak menahan profil sesi
     * yang sudah berakhir (dan tidak menulis cookie/cache ke profil sesudah wipe).
     */
    fun attachTmp(w: WebView): Boolean {
        if (!attach(w)) return false
        tmpViews[w] = {
            try { w.stopLoading() } catch (_: Exception) { }
            try { w.destroy() } catch (_: Exception) { }
        }
        return true
    }

    /** Cara membuang popup sementara milik pemanggilnya (menandai selesai dulu), dipakai [wipe]. */
    fun onWipeTmp(w: WebView, kill: () -> Unit) {
        if (w in tmpViews) tmpViews[w] = kill
    }

    /** Popup sementara sudah dibuang pemanggilnya; tidak perlu ditunggu [wipe] lagi. */
    fun forgetTmp(w: WebView) {
        tmpViews.remove(w)
    }

    /**
     * CookieManager milik tab: profil penyamaran untuk tab penyamaran (kalau didukung), selain itu yang biasa.
     * v0.36.685: profilnya dibuat bila belum ada ([ProfileStore.getOrCreateProfile], sama seperti
     * [attach]), jadi profil yang sekadar belum ketemu tidak lagi diam-diam jatuh ke manajer
     * cookie profil biasa. Kalau pembuatan profilnya sendiri melempar error, fallback lama ke
     * profil biasa masih berlaku (jarang, dan tangkapan cookie lalu bisa membaca sesi yang salah).
     */
    fun cookies(incognito: Boolean): CookieManager {
        if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return ProfileStore.getInstance().getOrCreateProfile(nama()).cookieManager
            } catch (_: Exception) {
            }
        }
        return CookieManager.getInstance()
    }

    /** v0.36.47: penyimpanan situs (localStorage dkk.) milik tab; sama seperti [cookies]: profil penyamaran kalau didukung, selain itu yang biasa. */
    fun webStorage(incognito: Boolean): WebStorage {
        if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                return ProfileStore.getInstance().getOrCreateProfile(nama()).webStorage
            } catch (_: Exception) {
            }
        }
        return WebStorage.getInstance()
    }

    /**
     * Akhiri sesi penyamaran: buang profilnya beserta isinya, dan sisa di memori (header unduhan, log jaringan).
     * True kalau profilnya terhapus. Kalau deleteProfile ditolak (profil sudah termuat), isinya (cookie dan
     * penyimpanan situs) dikosongkan, generasi nama dinaikkan supaya sesi berikutnya mulai dari profil baru
     * yang bersih, dan false dikembalikan; sisa lama disapu wipe berikutnya.
     */
    fun wipe(ctx: Context? = null): Boolean {
        // v0.36.661: popup sementara sesi ini dibuang dulu; yang masih hidup menahan deleteProfile dan
        // bisa menulis cookie/cache ke profil sesudah wipe, lalu diwarisi sesi berikutnya
        for (kill in tmpViews.values.toList()) { // salinan: kill menghapus dirinya dari map (forgetTmp)
            try { kill() } catch (_: Exception) { }
        }
        tmpViews.clear()
        SniffHeaders.clearMemory()
        FrameRef.clearIncognito() // v0.36.682: asal frame penyamaran tidak selamat melewati wipe
        HitThumbs.clearIncognito() // v0.36.658: thumbnail temuan penyamaran hanya hidup selama sesi
        NetLog.clear()
        // v0.36.656 (M6): sisa berkas diagnosa penyamaran di cache ikut dibuang; berkas diagnosa tab biasa tidak disentuh
        // v0.36.681: tmp .mhtml Simpan halaman penyamaran (proses mati di tengah) ikut disapu, tmp biasa tidak disentuh
        if (ctx != null) try {
            File(ctx.cacheDir, "diag").listFiles()?.forEach {
                if (it.name.startsWith("diagnosa-penyamaran-")) it.delete()
            }
            // v0.36.681 r2: tmp yang sedang dipakai (remux/halaman aktif) dilewati; pemiliknya menghapus sendiri
            val aktif = tmpHalamanAktif + TsRemux.tmpPrivatAktif()
            ctx.cacheDir.listFiles()?.forEach {
                if ((it.name.startsWith("page-penyamaran-") || it.name.startsWith("remux-penyamaran-")) && it.name !in aktif) it.delete()
            }
        } catch (_: Exception) {
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return true
        val store = try { ProfileStore.getInstance() } catch (_: Exception) { return false }
        // sapu sisa generasi lama; yang masih termuat ditolak dan dilewati, dicoba lagi wipe berikutnya
        runCatching {
            for (n in store.allProfileNames) {
                if ((n == PROFILE || n.startsWith("$PROFILE-")) && n != nama()) runCatching { store.deleteProfile(n) }
            }
        }
        return try {
            store.deleteProfile(nama()) // false = profilnya memang tidak ada; ditolak itu lempar exception
            true
        } catch (_: Exception) {
            runCatching {
                store.getProfile(nama())?.let {
                    it.cookieManager.removeAllCookies(null)
                    it.cookieManager.flush()
                    it.webStorage.deleteAllData()
                }
            }
            gen++
            false
        }
    }
}
