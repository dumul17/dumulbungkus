package app.dumulbungkus.browser

/**
 * v0.36.20: pilihan Agen pengguna (User-Agent) browser mini, per tab ([BrowserStore.Tab.ua]). Indeks 0 = Bawaan (UA Chrome seluler
 * hasil [BrowserActivity] dan Mode desktop berlaku seperti biasa); indeks lain memakai UA tetap di bawah ini.
 * [Preset.wide] = halaman dimuat selebar layar desktop (viewport lebar), sama seperti Mode desktop.
 * Versi Chrome diambil dari WebView sendiri supaya UA tidak bertentangan dengan mesinnya.
 */
object UserAgents {
    class Preset(val label: String, val wide: Boolean, val build: (chrome: String) -> String)

    val presets = listOf(
        Preset("Bawaan", false) { "" },
        Preset("Android (Phone)", false) { c -> "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) $c Mobile Safari/537.36" },
        Preset("Android (Tablet)", true) { c -> "Mozilla/5.0 (Linux; Android 13; SM-X700) AppleWebKit/537.36 (KHTML, like Gecko) $c Safari/537.36" },
        Preset("Windows (Chrome)", true) { c -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) $c Safari/537.36" },
        Preset("Windows (IE 11)", true) { _ -> "Mozilla/5.0 (Windows NT 10.0; WOW64; Trident/7.0; rv:11.0) like Gecko" },
        Preset("macOS", true) { _ -> "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Safari/605.1.15" },
        Preset("iPhone", false) { _ -> "Mozilla/5.0 (iPhone; CPU iPhone OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1" },
        Preset("iPad", true) { _ -> "Mozilla/5.0 (iPad; CPU OS 17_4 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.4 Mobile/15E148 Safari/604.1" },
        Preset("Symbian", false) { _ -> "Mozilla/5.0 (Symbian/3; Series60/5.2 NokiaN8-00/012.002; Profile/MIDP-2.1 Configuration/CLDC-1.1; en-us) AppleWebKit/533.4 (KHTML, like Gecko) NokiaBrowser/7.3.0 Mobile Safari/533.4 3gpp-gba" },
    )
}
