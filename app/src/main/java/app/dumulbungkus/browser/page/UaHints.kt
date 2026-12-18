package app.dumulbungkus.browser.page

import android.os.Build
import android.webkit.WebSettings
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

/**
 * v0.36.372: petunjuk klien (UA-CH: header `Sec-CH-UA*` dan `navigator.userAgentData`) disamakan dengan UA Chrome yang kita kirim.
 * [UserAgents.chrome] membuang "; wv" dari string UA, tapi UA-CH WebView berdiri sendiri: merek "Android WebView" ikut terkirim, atau
 * (kalau UA diganti tanpa metadata) daftar merek kosong dan `mobile=false` padahal UA bilang Android Mobile. Penilai risiko login
 * (IG/Meta, reCAPTCHA Enterprise) membaca ketidakcocokan itu. Di sini metadata diturunkan dari string UA akhir tab, jadi preset
 * Android/Windows/Mode desktop ikut konsisten. Bagian murni ([spec]) diuji unit; [apply] hanya menempelkannya ke WebView.
 */
internal object UaHints {
    class Brand(val brand: String, val major: String, val full: String)

    class Spec(
        val brands: List<Brand>,
        val fullVersion: String,
        val platform: String,
        val platformVersion: String,
        val model: String,
        val mobile: Boolean,
        val architecture: String,
        val bitness: Int,
    )

    private val CHROME = Regex("Chrome/(\\d+)((?:\\.\\d+){3})")
    private val ANDROID = Regex("Android ([\\d.]+)(?:; ([^;)]+))?")

    /** Metadata untuk [ua], atau null kalau bukan UA Chrome (Safari/IE/Symbian tidak punya UA-CH, biarkan bawaan). */
    fun spec(ua: String): Spec? {
        val m = CHROME.find(ua) ?: return null
        val major = m.groupValues[1]
        val full = major + m.groupValues[2]
        val brands = listOf(Brand("Not_A Brand", "24", "24.0.0.0"), Brand("Chromium", major, full), Brand("Google Chrome", major, full))
        val a = ANDROID.find(ua)
        return when {
            a != null -> Spec(brands, full, "Android", padVersion(a.groupValues[1]), a.groupValues[2].trim(), ua.contains(" Mobile"), "", 0)
            ua.contains("Windows NT") -> Spec(brands, full, "Windows", "10.0.0", "", false, "x86", 64)
            ua.contains("Macintosh") -> Spec(brands, full, "macOS", "10.15.7", "", false, "x86", 64)
            ua.contains("Linux") -> Spec(brands, full, "Linux", "", "", false, "x86", 64)
            else -> null
        }
    }

    /** "11" -> "11.0.0", "13.1" -> "13.1.0": platformVersion UA-CH selalu tiga bagian. */
    fun padVersion(v: String): String {
        val p = v.split('.').filter { it.isNotEmpty() }.toMutableList()
        while (p.size < 3) p.add("0")
        return p.take(3).joinToString(".")
    }

    /** Pasang ke [settings]; panggil SESUDAH `userAgentString` diganti (mengganti UA bisa menimpa metadata). Gagal = diam, bawaan WebView. */
    fun apply(settings: WebSettings, ua: String = settings.userAgentString) {
        try {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) return
            val s = spec(ua)
            if (s == null) { // bukan UA Chrome: kosongkan sisa metadata preset sebelumnya
                WebSettingsCompat.setUserAgentMetadata(settings, UserAgentMetadata.Builder().build())
                return
            }
            val b = UserAgentMetadata.Builder()
                .setBrandVersionList(s.brands.map { UserAgentMetadata.BrandVersion.Builder().setBrand(it.brand).setMajorVersion(it.major).setFullVersion(it.full).build() })
                .setFullVersion(s.fullVersion)
                .setPlatform(s.platform)
                .setPlatformVersion(s.platformVersion)
                .setModel(s.model)
                .setMobile(s.mobile)
                .setArchitecture(s.architecture)
            if (s.bitness != 0) b.setBitness(s.bitness)
            WebSettingsCompat.setUserAgentMetadata(settings, b.build())
        } catch (_: Exception) {
        }
    }
}
