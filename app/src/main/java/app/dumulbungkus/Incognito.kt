package app.dumulbungkus

import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * v0.36.41: mode penyamaran browser mini. Tab penyamaran ([BrowserStore.Tab.incognito]) memakai profil WebView sendiri
 * ([PROFILE]) yang terpisah dari profil biasa: cookie, penyimpanan situs, dan cache tidak tercampur dan tidak dibawa ke tab biasa.
 * Profilnya dihapus ([wipe]) begitu tab penyamaran terakhir ditutup, saat browser ditutup lewat X, dan saat browser dibuka
 * kalau tidak ada tab penyamaran yang hidup (sisa proses yang dimatikan sistem).
 * Profil terpisah butuh WebView yang mendukung [WebViewFeature.MULTI_PROFILE] ([supported]); kalau tidak, tab penyamaran
 * tetap tanpa riwayat tapi cookie-nya tercampur dengan tab biasa.
 */
object Incognito {
    const val PROFILE = "penyamaran"

    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Pasang profil penyamaran di [w]. Harus dipanggil sebelum WebView memuat apa pun. */
    fun attach(w: WebView) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            ProfileStore.getInstance().getOrCreateProfile(PROFILE)
            WebViewCompat.setProfile(w, PROFILE)
        } catch (_: Exception) {
            // WebView menolak: tab ini jalan di profil biasa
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

    /** Hapus profil penyamaran beserta isinya. Gagal diam-diam kalau masih ada WebView yang memakainya; dicoba lagi di kesempatan berikutnya. */
    fun wipe() {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return
        try {
            ProfileStore.getInstance().deleteProfile(PROFILE)
        } catch (_: Exception) {
        }
    }
}
