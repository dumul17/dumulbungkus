package app.dumulbungkus.browser.sniff

import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.ProbeReading

/**
 * v0.36.252 (pecah BrowserActivity, langkah 3): penafsiran hasil pengukuran temuan sniffer (`Range: bytes=0-0`), dipindah dari
 * [BrowserActivity.probe] jadi fungsi murni (tanpa jaringan dan WebView) supaya bisa dites. Perilaku tidak berubah.
 */
internal object HitProbe {
    /** Temuan yang ukurannya diketahui dan lebih kecil dari ini disembunyikan (piksel pelacak, klip iklan, efek suara). */
    const val MIN_SIZE = 256L * 1024 // v0.36.57: dari 64 KB; klip iklan 100-200 KB lolos ambang lama

    /** [size] 0 = tidak diketahui; [bad] = balasannya halaman web (text/html), bukan file media. */
    class Reading(val size: Long, val bad: Boolean)

    /**
     * Tafsirkan balasan: 206 memakai total dari `Content-Range` ("bytes 0-0/12345"), selain itu panjang badan balasan
     * ([bodyLength], null kalau tanpa badan; negatif dianggap 0). Yang tak terbaca jadi 0.
     */
    fun read(code: Int, contentType: String?, contentRange: String?, bodyLength: Long?): Reading {
        val bad = BodyVerdict.classify(code, contentType, konteks = BodyVerdict.Konteks.PROBE) == BodyVerdict.Halaman
        val size = ProbeReading.probeSize(code, contentRange, bodyLength)
        return Reading(size, bad)
    }

    /**
     * v0.36.764: buang temuan dari host iklan ([listed]). Kalau SEMUANYA kena daftar, tampilkan apa adanya: daftar unduhan
     * kadang memuat CDN video asli, jadi video target tidak boleh hilang total.
     */
    fun <T> withoutListed(list: List<T>, listed: (T) -> Boolean): List<T> = list.filterNot(listed).ifEmpty { list }

    /** v0.36.765: isi daftar dan lencana: tanpa yang disembunyikan, tanpa anak playlist induk, tanpa iklan. */
    fun shown(all: Collection<SniffHit>): List<SniffHit> =
        withoutListed(all.filter { !it.hidden && !it.child }) { it.listed }

    /** Temuan disembunyikan kalau balasannya halaman web atau ukurannya terlalu kecil; FBDASH selalu tampil supaya galat (mis. 403) kelihatan saat Unduh. */
    fun shouldHide(r: Reading, kind: SniffKind): Boolean = (r.bad || r.size in 1 until MIN_SIZE) && kind != SniffKind.FBDASH
}

/**
 * v0.36.252: jendela popup dari skrip halaman yang tidak diblokir: dari situs yang sama dengan halaman, atau layanan login
 * ([HOSTS]) yang memang membuka popup lewat skrip. Dipakai [PopupWindows].
 */
internal object PopupAuth {
    /** Layanan login yang membuka jendela popup lewat skrip; tidak ikut diblokir pemblokir popup. */
    val HOSTS = listOf(
        "accounts.google.com", "appleid.apple.com", "facebook.com", "login.microsoftonline.com", "login.live.com", "github.com",
        "twitter.com", "x.com", "discord.com", "paypal.com", "line.me", "telegram.org", "id.twitch.tv", "tiktok.com",
    )

    /** [host] = host tujuan popup (kosong = ditolak); [sameSite] menilai kesamaan situs, disuntik supaya bisa dites. */
    fun allows(host: String, pageHost: String, sameSite: (String, String) -> Boolean): Boolean {
        if (host.isEmpty()) return false
        if (pageHost.isNotEmpty() && sameSite(host, pageHost)) return true
        return HOSTS.any { host == it || host.endsWith(".$it") }
    }
}
