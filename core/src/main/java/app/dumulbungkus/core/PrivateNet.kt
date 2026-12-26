package app.dumulbungkus.core

import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * v0.36.102: permintaan otomatis yang alamatnya dipilih halaman (ukur ukuran temuan, cek playlist samaran, gambar mini) tidak
 * boleh menjangkau jaringan lokal. Halaman jahat bisa menaruh `http://192.168.1.1/...` atau nama publik yang menunjuk ke
 * alamat lokal sebagai "video", lalu app menembaknya membawa Cookie dan Referer, tanpa klik user.
 *
 * Tiga lapis, karena OkHttp tidak memanggil [Dns] untuk IP literal: [Dns] untuk nama (hasil resolusi yang lokal ditolak,
 * jadi nama publik yang menunjuk ke IP lokal juga mati), interceptor aplikasi untuk alamat awal sebelum menyambung, dan
 * interceptor jaringan untuk tiap lompatan redirect (ditahan sebelum satu byte permintaan terkirim).
 *
 * v0.36.643: pindah ke core supaya PlayProxy (media) memakai penjaga yang sama. Hanya dipasang di klien pengukur otomatis dan PlayProxy. Unduhan yang user tekan sendiri memakai klien lain dan tidak dibatasi.
 * Sengaja tidak diblokir: 100.64.0.0/10 dan 198.18.0.0/15 (dipakai Tailscale, CGNAT operator, dan DNS palsu sebagian VPN).
 */
object PrivateNet {
    private val NAME_SUFFIX = listOf(".localhost", ".local", ".internal", ".lan", ".home.arpa", ".intranet")
    private val IPV4_LITERAL = Regex("""\d{1,3}(\.\d{1,3}){3}""")

    /** Bentuk angka selain dotted-quad baku (`2130706433`, `0x7f.1`, `127.1`): resolver sistem menganggapnya IP, jadi dianggap lokal. */
    private val NUMERIC_FORM = Regex("""(0x[0-9a-f]+|\d+)(\.(0x[0-9a-f]+|\d+))*""")

    fun isPrivateAddress(a: InetAddress): Boolean {
        if (a.isAnyLocalAddress || a.isLoopbackAddress || a.isLinkLocalAddress || a.isSiteLocalAddress || a.isMulticastAddress) return true
        val b = a.address
        if (b.size == 4 && b[0].toInt() == 0) return true // 0.0.0.0/8
        if (b.size == 16 && (b[0].toInt() and 0xfe) == 0xfc) return true // ULA fc00::/7
        return false
    }

    /** [host] jelas lokal: nama lokal, IP literal lokal, atau bentuk angka yang meragukan. Nama publik biasa -> false (dijaga [dns]). */
    fun isPrivateHost(host: String): Boolean {
        val h = host.trim().lowercase().trimEnd('.').removePrefix("[").removeSuffix("]")
        if (h.isEmpty()) return true
        if (h == "localhost" || NAME_SUFFIX.any { h.endsWith(it) }) return true
        if (h.contains(':') || IPV4_LITERAL.matches(h)) {
            // literal: tidak ada pencarian DNS, jadi aman dipanggil dari utas mana pun
            return try {
                isPrivateAddress(InetAddress.getByName(h))
            } catch (_: Exception) {
                true
            }
        }
        if (NUMERIC_FORM.matches(h)) return true
        return !h.contains('.') // satu label (router, nas): jaringan lokal
    }

    private val dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            if (isPrivateHost(hostname)) throw UnknownHostException("host jaringan lokal ditolak: $hostname")
            val all = Dns.SYSTEM.lookup(hostname)
            if (all.any { isPrivateAddress(it) }) throw UnknownHostException("host menunjuk ke jaringan lokal: $hostname")
            return all
        }
    }

    private val guard = Interceptor { chain ->
        val host = chain.request().url.host
        if (isPrivateHost(host)) throw IOException("host jaringan lokal ditolak: $host")
        chain.proceed(chain.request())
    }

    fun install(b: OkHttpClient.Builder): OkHttpClient.Builder = b.dns(dns).addInterceptor(guard).addNetworkInterceptor(guard)
}
