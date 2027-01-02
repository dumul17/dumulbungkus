package app.dumulbungkus.core

import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap

/** v0.36.834: DNS pilihan khusus klien unduhan (DoH). Browser WebView tidak ikut. */
object DownloadDns {
    enum class Choice(val id: String, val url: String?, val bootstrap: List<String>) {
        SYSTEM("system", null, emptyList()),
        CLOUDFLARE("cloudflare", "https://cloudflare-dns.com/dns-query", listOf("1.1.1.1", "1.0.0.1")),
        GOOGLE("google", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
        QUAD9("quad9", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112")),
        ADGUARD("adguard", "https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15")),
        NEXTDNS("nextdns", "https://dns.nextdns.io/dns-query", listOf("45.90.28.0", "45.90.30.0")),
        CUSTOM("custom", null, emptyList());
        companion object { fun of(id: String?): Choice = entries.firstOrNull { it.id == id } ?: SYSTEM }
    }

    @Volatile var choice: Choice = Choice.SYSTEM
    @Volatile var customUrl: String = ""

    fun validCustom(url: String): Boolean {
        val u = url.trim().toHttpUrlOrNull() ?: return false
        return u.isHttps && u.username.isEmpty() && u.password.isEmpty()
    }

    private val cache = ConcurrentHashMap<String, Dns>()
    private fun doh(url: String, bootstrap: List<String>): Dns = cache.getOrPut(url) {
        val b = DnsOverHttps.Builder().client(OkHttpClient()).url(url.toHttpUrlOrNull()!!)
        if (bootstrap.isNotEmpty()) b.bootstrapDnsHosts(bootstrap.map { InetAddress.getByName(it) })
        b.build()
    }

    /** Delegasi hidup: ganti pilihan langsung berlaku ke klien lama. DoH mati = gagal, tidak balik ke sistem. */
    val dns: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val c = choice
            if (c == Choice.SYSTEM) return Dns.SYSTEM.lookup(hostname)
            if (c == Choice.CUSTOM) {
                val u = customUrl.trim()
                if (!validCustom(u)) throw UnknownHostException("alamat DoH kustom tidak valid")
                return doh(u, emptyList()).lookup(hostname)
            }
            return doh(c.url!!, c.bootstrap).lookup(hostname)
        }
    }
}
