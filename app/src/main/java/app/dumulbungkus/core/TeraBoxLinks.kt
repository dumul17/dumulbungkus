package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Mengenali link TeraBox (murni: host, kode share). Dipakai [TeraBoxSource]; `TeraBoxExtractor` meneruskan ke sini. */
object TeraBoxLinks {
    private val HOSTS = listOf(
        "mirrobox.com", "nephobox.com", "freeterabox.com", "1024tera.com", "4funbox.co",
        "4funbox.com", "terabox.app", "terabox.com", "1024tera.co", "momerybox.com",
        "teraboxapp.com", "tibibox.com", "teraboxlink.com", "terasharelink.com",
        "terafileshare.com", "teraboxshare.com", "terabox.club", "teraboxurl.com",
        "terasharefile.com", "terabox.fun", "gibibox.com", "terabox1024.com", "1024terabox.com",
    )

    /** [host] persis salah satu domain TeraBox atau subdomainnya ("terabox.com.evil.example" dan "evil.example/?x=terabox.com" bukan). */
    fun isHost(host: String): Boolean {
        val h = host.lowercase().trimEnd('.')
        return h.isNotEmpty() && HOSTS.any { h == it || h.endsWith(".$it") }
    }

    fun isValid(url: String): Boolean {
        val t = url.trim()
        if (t.isEmpty()) return false
        // link tanpa skema ("terabox.com/s/1abc") tetap diterima seperti sebelumnya
        val u = (if (t.contains("://")) t else "https://$t").toHttpUrlOrNull() ?: return false
        return isHost(u.host)
    }

    private val QUERY_SURL = Regex("[?&]surl=([A-Za-z0-9_-]+)")
    private val PATH_SURL = Regex("/s/([A-Za-z0-9_-]+)")
    private val BARE = Regex("([A-Za-z0-9_-]+)")

    fun extractSurl(input: String): String? {
        var url = input.trim()
        if (url.startsWith("1")) url = url.substring(1)

        QUERY_SURL.find(url)?.let { return it.groupValues[1] }

        PATH_SURL.find(url)?.let { return it.groupValues[1].removePrefix("1") }

        // v0.36.108: kode polos ("1AbC..." atau "AbC...?pwd=1") diterima, tapi bukan awalan alamat: "https://evil.example"
        // dulu menghasilkan surl "https", dan "terabox.com/x" menghasilkan "terabox" (identitas .part berbagai link bertabrakan)
        if (!url.contains("://")) {
            BARE.find(url)?.let { m ->
                val next = url.getOrNull(m.range.last + 1)
                if (m.range.first == 0 && (next == null || next == '?' || next == '&' || next == '#' || next.isWhitespace())) {
                    return m.groupValues[1].removePrefix("1")
                }
            }
        }
        return null
    }
}

/** Sumber TeraBox (murni: pengenalan link). Dipakai [TeraBoxExtractor] dan [Sources]. */
object TeraBoxSource : LinkSource {
    override val id: String = Sources.DEFAULT_ID // sumber bawaan
    override val label: String = "TeraBox"
    override val needsLogin: Boolean = true
    override fun canHandle(url: String): Boolean = TeraBoxLinks.isValid(url)
    override fun keyOf(url: String): String = (TeraBoxLinks.extractSurl(url)?.removePrefix("1") ?: url).lowercase()
}
