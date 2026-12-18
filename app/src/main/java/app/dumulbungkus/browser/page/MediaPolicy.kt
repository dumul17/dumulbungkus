package app.dumulbungkus.browser.page

import app.dumulbungkus.browser.shell.UrlSuggest

/**
 * v0.36.158 (audit #2): kebijakan autoplay browser mini. Sebelumnya `mediaPlaybackRequiresUserGesture=false` berlaku di semua situs
 * (demi pemutar YouTube), jadi berita, iklan iframe, dan halaman acak bisa berbunyi sendiri. Sekarang bawaan WebView (butuh ketukan)
 * dipakai di mana-mana kecuali host di [AUTOPLAY_HOSTS] (host persis atau subdomainnya) dan rute feed vertikal
 * ([UrlSuggest.isVerticalFeed], v0.36.239: reel berikutnya mulai dari play() programatis sesudah geser, aktivasi
 * gesturnya bisa kedaluwarsa sehingga gambar jalan tapi bisu; feed dan iklan di luar rute itu tetap ketat). Situs lain
 * yang memang butuh: tambahkan di daftar ini satu per satu, jangan dibuka global lagi. Murni, tanpa Android.
 */
object MediaPolicy {
    /**
     * v0.36.371: Facebook dan Instagram ikut, semua rute. Dulu hanya rute reel yang longgar, dan setelan tidak mempan dibalik di
     * tengah dokumen, jadi masuk reel dari beranda memaksa muat segar ([VerticalEntry]): layar berkedip/berubah, riwayat dibuang
     * sehingga Kembali memuat ulang beranda. Dengan dokumen longgar sejak awal, beranda -> reel -> Kembali murni navigasi SPA.
     * Harganya: video feed mulai sendiri (FB memulainya tanpa suara). Mau dikembalikan: cabut dua host ini.
     */
    val AUTOPLAY_HOSTS = listOf("youtube.com", "youtu.be", "youtube-nocookie.com", "facebook.com", "instagram.com")

    /** [host] (huruf kecil, tanpa titik di ujung) boleh memutar media tanpa ketukan? Kosong = tidak. */
    fun autoplayHost(host: String): Boolean {
        val h = host.trim().lowercase().removeSuffix(".")
        if (h.isEmpty()) return false
        return AUTOPLAY_HOSTS.any { h == it || h.endsWith(".$it") }
    }

    /** Nilai `mediaPlaybackRequiresUserGesture` untuk halaman berhost [host] di alamat [url]. */
    fun requiresGesture(host: String, url: String? = null): Boolean =
        !autoplayHost(host) && !UrlSuggest.isVerticalFeed(url)
}
