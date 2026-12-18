package app.dumulbungkus.browser.page

/**
 * v0.36.390: bahan halaman galat custom (`assets/error_page.html`, animasi pixel-art 16-bit). Murni, tanpa Android, supaya bisa dites:
 * klasifikasi galat WebView jadi [kind] + teks Indonesia, dan pengisian token `{{...}}` di templat (semua nilai di-escape HTML).
 */
internal object ErrorPageHtml {
    /** Judul dokumen halaman galat; dipakai [PageEvents.finished] untuk tidak mencatatnya ke riwayat. */
    const val TITLE = "Halaman tidak tersedia"

    class Msg(val title: String, val text: String, val hint: String)

    fun isErrorTitle(t: String?): Boolean = t == TITLE

    /** ERROR_UNSUPPORTED_SCHEME: ditangani NavGuard/intent, bukan galat yang perlu halaman ini. */
    fun skip(code: Int): Boolean = code == -10

    /** Jenis galat: off, dns, conn, time, ssl, http, loop, x. [desc] contoh `net::ERR_NAME_NOT_RESOLVED`. */
    fun kind(code: Int, desc: String): String {
        val d = desc.uppercase()
        return when {
            "INTERNET_DISCONNECTED" in d || "NETWORK_CHANGED" in d || "ADDRESS_UNREACHABLE" in d || "NETWORK_ACCESS_DENIED" in d -> "off"
            "HTTP_RESPONSE_CODE_FAILURE" in d || code == -15 -> "http"
            "NAME_NOT_RESOLVED" in d || code == -2 -> "dns"
            "TIMED_OUT" in d || code == -8 -> "time"
            "SSL" in d || "CERT" in d || code == -11 -> "ssl"
            "REDIRECT" in d || code == -9 -> "loop"
            "CONNECTION" in d || code == -6 || code == -7 -> "conn"
            else -> "x"
        }
    }

    fun message(kind: String, http: Int): Msg = when (kind) {
        "off" -> Msg("Tidak ada sinyal", "Hoo... HP sedang offline. Nyalakan data atau Wi-Fi, halaman dimuat ulang otomatis begitu sinyal kembali.", "Kalau Mode pesawat atau hemat data aktif, matikan dulu.")
        "dns" -> Msg("Alamat tidak ketemu", "Hoo... alamat situs ini tidak ditemukan.", "Cek penulisan alamatnya, atau DNS pribadi/VPN yang sedang aktif.")
        "time" -> Msg("Kelamaan menunggu", "Hoo... situs tidak menjawab tepat waktu.", "Sinyal lemah atau server sedang sibuk. Coba lagi sebentar lagi.")
        "ssl" -> Msg("Jabat tangan aman gagal", "Hoo... koneksi aman (HTTPS) ke situs ini gagal dibuat.", "Cek tanggal dan jam HP, atau coba tanpa VPN.")
        "loop" -> Msg("Pengalihan berputar", "Hoo... situs mengalihkan terus-menerus tanpa ujung.", "Hapus data situs ini lewat menu Hapus data, lalu coba lagi.")
        "conn" -> Msg("Koneksi gagal", "Hoo... tidak bisa tersambung ke server situs.", "Server mati, atau koneksi diputus. Coba ganti jaringan atau matikan VPN.")
        "http" -> when {
            http == 429 || http == -15 -> Msg("Terlalu banyak permintaan", "Hoo... server membatasi permintaan (HTTP 429). Tunggu beberapa menit, lalu coba lagi.", "Kalau terus begini, matikan VPN atau ganti Agen pengguna.")
            http == 401 -> Msg("Perlu login", "Hoo... server meminta masuk dulu (HTTP 401).", "Login di situsnya, lalu muat ulang.")
            http == 403 -> Msg("Akses ditolak", "Hoo... server menolak permintaan ini (HTTP 403).", "Bisa karena IP/VPN diblokir atau perlu login. Coba matikan VPN atau ganti Agen pengguna.")
            http == 404 || http == 410 -> Msg("Halaman tidak ada", "Hoo... halaman ini tidak ada di server (HTTP $http).", "Cek alamatnya, mungkin sudah dihapus atau dipindah.")
            http in 500..599 -> Msg("Server bermasalah", "Hoo... server sedang error (HTTP $http).", "Bukan salah HP. Tunggu sebentar lalu coba lagi.")
            else -> Msg("Server menolak", "Hoo... server membalas dengan kode galat tanpa isi halaman${if (http > 0) " (HTTP $http)" else ""}.", "Coba lagi, atau matikan VPN/ganti Agen pengguna.")
        }
        else -> Msg("Ada yang error", "Hoo... halaman ini gagal dimuat.", "Lihat DETAIL untuk kode galatnya, lalu coba lagi.")
    }

    fun esc(s: String): String {
        val b = StringBuilder(s.length + 16)
        for (c in s) when (c) {
            '&' -> b.append("&amp;")
            '<' -> b.append("&lt;")
            '>' -> b.append("&gt;")
            '"' -> b.append("&quot;")
            '\'' -> b.append("&#39;")
            else -> b.append(c)
        }
        return b.toString()
    }

    fun hostOf(url: String): String {
        val a = url.indexOf("://").let { if (it < 0) 0 else it + 3 }
        val e = url.indexOfAny(charArrayOf('/', '?', '#'), a).let { if (it < 0) url.length else it }
        return url.substring(a, e).ifEmpty { url }
    }

    /** Isi token templat. [http] <= 0 = tidak diketahui. */
    fun render(template: String, url: String, code: Int, desc: String, http: Int): String {
        val k = kind(code, desc)
        val m = message(k, http)
        val u = url.take(2000)
        val vals = mapOf(
            "TITLE" to m.title, "MSG" to m.text, "HINT" to m.hint, "URL" to u, "HOST" to hostOf(u),
            "CODE" to code.toString(), "DESC" to desc.take(200), "HTTP" to if (http > 0) http.toString() else "-", "KIND" to k,
        )
        var out = template
        for ((key, v) in vals) out = out.replace("{{$key}}", esc(v))
        return out
    }
}
