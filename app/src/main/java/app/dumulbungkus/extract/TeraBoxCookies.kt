package app.dumulbungkus.extract

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Domain TeraBox dan cara mematikan cookie-nya satu per satu ([android.webkit.CookieManager] tidak punya hapus per domain). */
internal object TeraBoxCookies {
    val ROOTS = listOf(
        "terabox.com", "1024terabox.com", "1024tera.com", "1024tera.co", "4funbox.com", "4funbox.co", "freeterabox.com",
        "gibibox.com", "mirrobox.com", "momerybox.com", "nephobox.com", "terabox.app", "terabox.fun", "terabox1024.com",
        "teraboxapp.com", "teraboxlink.com", "teraboxshare.com", "teraboxurl.com", "terafileshare.com", "terasharefile.com",
        "terasharelink.com", "tibibox.com", "terabox.club",
    )

    /**
     * Alamat resmi menurut prioritas menang gabungan cookie: dm.1024tera.com paling depan karena API
     * unduhan memang ke sana, jadi csrfToken/ndus terbarunya yang harus menang (urutan lama sebelum
     * v0.36.565: yang terakhir dibaca yang menang). Halaman terakhir selalu di belakang daftar ini.
     */
    val OFFICIAL_PRIORITY = listOf(
        "https://dm.1024tera.com",
        "https://www.1024tera.com",
        "https://1024terabox.com",
        "https://www.1024terabox.com",
        "https://terabox.com",
        "https://www.terabox.com",
    )

    /** Root keluarga TeraBox dari [host] (persis atau subdomainnya); null = host asing, cookie tidak boleh menyentuhnya. */
    fun rootOf(host: String): String? {
        val h = host.lowercase().trimEnd('.')
        return ROOTS.filter { h == it || h.endsWith(".$it") }.maxByOrNull { it.length }
    }

    /** [url] https di host keluarga TeraBox. Host dibaca pengurai yang sama dengan pengirim permintaan (OkHttp). */
    fun isFamilyUrl(url: String?): Boolean {
        val u = url?.toHttpUrlOrNull() ?: return false
        return u.isHttps && rootOf(u.host) != null
    }

    /**
     * Gabung cookie dari beberapa sumber menurut urutan prioritas: nama yang sudah ada tidak ditimpa sumber
     * berikutnya. Cookie resmi TeraBox ditaruh di depan, halaman terakhir di belakang, jadi halaman asing/terakhir
     * tidak bisa menimpa tanda login resmi (ndus) dengan nama sama.
     *
     * Di dalam satu raw, duplikat terakhir yang menang dan nilai kosong dilewati: CookieManager bisa
     * mengembalikan nama sama dua kali (host-only vs Domain/path beda) urut waktu-buat menaik, jadi yang
     * pertama justru tertua; `ndus=` kosong juga tidak boleh memblokir nilai asli dari sumber berikutnya.
     */
    fun merge(priorityRaws: List<String?>): String {
        val merged = linkedMapOf<String, String>()
        for (raw in priorityRaws) {
            val satuRaw = linkedMapOf<String, String>()
            for (pair in raw.orEmpty().split(";")) {
                val p = pair.trim()
                val i = p.indexOf('=')
                if (i > 0 && i < p.length - 1) satuRaw[p.substring(0, i)] = p.substring(i + 1)
            }
            for ((k, v) in satuRaw) merged.putIfAbsent(k, v)
        }
        return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
    }

    private val SAFE_VALUE = Regex("[A-Za-z0-9._~%+/=-]{1,512}")

    /**
     * v0.36.366: nilai `ndus` (tanda login) dari string cookie gabungan atau satu per alamat; null kalau tidak ada atau bentuknya
     * tidak aman dipasang ulang sebagai cookie. Login dibuat di terabox.com, sedangkan halaman share di domain lain
     * (mis. 1024terabox.com) tidak pernah menerimanya dari WebView, jadi ndus-nya dioper ke sana ([bridgeCookie]).
     */
    fun ndusOf(raw: String?): String? =
        // duplikat dalam satu raw: yang terakhir yang berlaku, kosong/tidak aman tidak memblokir nilai asli
        raw.orEmpty().split(";").map { it.trim() }
            .filter { it.startsWith("ndus=") }
            .map { it.substringAfter('=') }
            .lastOrNull { SAFE_VALUE.matches(it) }

    /** Set-Cookie untuk memasang [ndus] di [root] dan subdomainnya (sama bentuknya dengan pemulihan cookie lain). */
    fun bridgeCookie(ndus: String, root: String): String = "ndus=$ndus; Domain=.$root; Path=/; Secure"

    fun urls(root: String): List<String> = listOf("https://$root", "https://www.$root", "https://dm.$root")

    /** Nilai Set-Cookie yang mematikan tiap cookie di [header], versi domain dan versi host saja. */
    fun expire(header: String, root: String): List<String> =
        header.split(";").map { it.substringBefore('=').trim() }.filter { it.isNotEmpty() }.distinct().flatMap { name ->
            val dead = "$name=; Max-Age=0; Path=/; Secure"
            listOf("$dead; Domain=.$root", dead)
        }
}
