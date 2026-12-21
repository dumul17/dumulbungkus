package app.dumulbungkus.browser.page

import app.dumulbungkus.R
/**
 * v0.36.20: pilihan Agen pengguna (User-Agent) browser mini, per tab ([BrowserStore.Tab.ua]). Indeks 0 = Bawaan (UA Chrome seluler
 * hasil [BrowserActivity] dan Mode desktop berlaku seperti biasa); indeks lain memakai UA tetap di bawah ini.
 * [Preset.wide] = halaman dimuat selebar layar desktop (viewport lebar), sama seperti Mode desktop.
 * Versi Chrome diambil dari WebView sendiri supaya UA tidak bertentangan dengan mesinnya.
 */
object UserAgents {
    class Preset(val labelRes: Int, val wide: Boolean, val build: (chrome: String) -> String)

    val presets = listOf(
        Preset(R.string.br_ua_default, false) { "" },
        Preset(R.string.br_ua_android_phone, false) { c -> "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) $c Mobile Safari/537.36" },
        Preset(R.string.br_ua_android_tablet, true) { c -> "Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) $c Safari/537.36" },
        Preset(R.string.br_ua_windows_chrome, true) { c -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $c Safari/537.36" },
        Preset(R.string.br_ua_windows_ie11, true) { _ -> "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko" },
        Preset(R.string.br_ua_macos, true) { _ -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15" },
        Preset(R.string.br_ua_iphone, false) { _ -> "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1" },
        Preset(R.string.br_ua_ipad, true) { _ -> "Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1" },
        Preset(R.string.br_ua_symbian, false) { _ -> "Mozilla/5.0 (Symbian/3; Series60/5.2 NokiaN8-00/012.002; Profile/MIDP-2.1 Configuration/CLDC-1.1; en-us) AppleWebKit/533.4 (KHTML, like Gecko) NokiaBrowser/7.3.0 Mobile Safari/533.4 3gpp-gba" },
    )

    /**
     * v0.36.284: UA bawaan WebView dibersihkan jadi bentuk Chrome seluler (dipindah dari BrowserActivity.chromeUa): "; wv" membuat
     * sebagian situs menganggap ini WebView dan menyajikan halaman lain / menolak, dan token " Version/4.0" hanya ada di WebView
     * (Chrome asli tidak punya).
     */
    fun chrome(raw: String): String = raw.replace("; wv", "").replace(" Version/4.0", "")

    /**
     * v0.36.252: UA akhir sebuah tab (dipindah dari BrowserActivity.uaFor). [base] = UA Chrome seluler bawaan WebView, [preset] =
     * indeks di [presets] (0 = Bawaan), [desktop] = Mode desktop (hanya berlaku kalau preset Bawaan). Versi Chrome dibaca dari [base].
     */
    fun compose(base: String, preset: Int, desktop: Boolean): String {
        val chrome = Regex("Chrome/[\\d.]+").find(base)?.value ?: "Chrome/120.0.0.0"
        if (preset != 0) presets.getOrNull(preset)?.let { return it.build(chrome) }
        if (!desktop) return base
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) $chrome Safari/537.36"
    }
}
