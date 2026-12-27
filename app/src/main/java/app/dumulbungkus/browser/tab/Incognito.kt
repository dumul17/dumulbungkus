package app.dumulbungkus.browser.tab

import android.content.Context
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.browser.ads.AdServiceWorker
import app.dumulbungkus.browser.sniff.HitThumbs
import app.dumulbungkus.browser.tools.NetLog
import app.dumulbungkus.storage.SniffHeaders
import java.io.File

/**
 * v0.36.41: mode penyamaran browser mini. Tab penyamaran ([BrowserStore.Tab.incognito]) memakai profil WebView sendiri
 * ([PROFILE]) yang terpisah dari profil biasa: cookie, penyimpanan situs, dan cache tidak tercampur dan tidak dibawa ke tab biasa.
 * Profilnya dihapus ([wipe]) begitu tab penyamaran terakhir ditutup, saat browser ditutup lewat X, dan saat browser dibuka
 * kalau tidak ada tab penyamaran yang hidup (sisa proses yang dimatikan sistem).
 * Profil terpisah butuh WebView yang mendukung [WebViewFeature.MULTI_PROFILE] ([supported]); kalau tidak, tab penyamaran
 * ditolak dibuka (v0.36.657, M7): tidak ada mode tanpa-riwayat ber-cookie tercampur, dan alamat privat tidak pernah
 * dimuat di profil biasa.
 */
object Incognito {
    const val PROFILE = "penyamaran"

    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /**
     * Pasang profil penyamaran di [w]. Harus dipanggil sebelum WebView memuat apa pun. True kalau [w] sungguh berjalan di profil
     * penyamaran; false kalau WebView menolak (pemanggil wajib tidak menampilkannya sebagai penyamaran, dan tidak memakai
     * manajer cookie profil penyamaran untuknya).
     */
    fun attach(w: WebView): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return false
        return try {
            val profile = ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            // v0.36.531: profil penyamaran punya controller Service Worker sendiri; klien pencegat yang sama dipasang
            // di sana (tanpa pencatatan) supaya fetch SW tab penyamaran tidak lolos seluruh vonis adblock
            AdServiceWorker.installIncognito(profile)
            WebViewCompat.setProfile(w, PROFILE)
            true
        } catch (_: Exception) {
            false
        }
    }

    /** CookieManager milik tab: profil penyamaran untuk tab penyamaran (kalau didukung), selain itu yang biasa. */
    fun cookies(incognito: Boolean): CookieManager {
        if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getProfile(PROFILE)?.cookieManager?.let { return it }
            } catch (_: Exception) {
            }
        }
        return CookieManager.getInstance()
    }

    /** v0.36.47: penyimpanan situs (localStorage dkk.) milik tab; sama seperti [cookies]: profil penyamaran kalau didukung, selain itu yang biasa. */
    fun webStorage(incognito: Boolean): WebStorage {
        if (incognito && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                ProfileStore.getInstance().getProfile(PROFILE)?.webStorage?.let { return it }
            } catch (_: Exception) {
            }
        }
        return WebStorage.getInstance()
    }

    /**
     * Akhiri sesi penyamaran: buang profilnya beserta isinya, dan sisa di memori (header unduhan, log jaringan).
     * True kalau profilnya sudah tidak ada. Kalau deleteProfile ditolak (masih ada WebView yang memakainya), isinya (cookie dan
     * penyimpanan situs) dikosongkan dulu supaya tidak hidup lagi di sesi berikutnya, dan false dikembalikan; dicoba lagi
     * di kesempatan berikutnya.
     */
    fun wipe(ctx: Context? = null): Boolean {
        SniffHeaders.clearMemory()
        HitThumbs.clearIncognito() // v0.36.658: thumbnail temuan penyamaran hanya hidup selama sesi
        NetLog.clear()
        // v0.36.656 (M6): sisa berkas diagnosa penyamaran di cache ikut dibuang; berkas diagnosa tab biasa tidak disentuh
        if (ctx != null) try {
            File(ctx.cacheDir, "diag").listFiles()?.forEach {
                if (it.name.startsWith("diagnosa-penyamaran-")) it.delete()
            }
        } catch (_: Exception) {
        }
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return true
        val store = try {
            ProfileStore.getInstance()
        } catch (_: Exception) {
            return false
        }
        try {
            store.deleteProfile(PROFILE)
        } catch (_: Exception) {
            // masih dipakai WebView: jatuh ke pengosongan isi di bawah
        }
        val left = try {
            store.getProfile(PROFILE)
        } catch (_: Exception) {
            null
        } ?: return true
        try {
            left.cookieManager.removeAllCookies(null)
            left.cookieManager.flush()
            left.webStorage.deleteAllData()
        } catch (_: Exception) {
        }
        return false
    }
}
