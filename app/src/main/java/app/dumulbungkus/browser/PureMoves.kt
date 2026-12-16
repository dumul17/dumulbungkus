package app.dumulbungkus.browser

/**
 * v0.36.254 (pecah BrowserActivity, cicilan aman): tiga potongan logika murni (tanpa WebView, Context, dan jaringan)
 * dipindah apa adanya dari [BrowserActivity] supaya bisa dites. Perilaku tidak berubah.
 */

/** Susunan daftar Kembali satu tab (alamat web saja, tanpa kembar berurutan). */
internal object BackTrail {
    /**
     * Tambahkan [url] ke [out] kalau berupa alamat web (`http...`) dan bukan kembaran langsung dari item terakhir [out].
     * Yang sama tapi tidak berurutan (A, B, A) tetap masuk. Mengembalikan true kalau ditambahkan.
     */
    fun offer(out: MutableList<String>, url: String?): Boolean {
        if (url == null || !url.startsWith("http") || out.lastOrNull() == url) return false
        out.add(url)
        return true
    }
}

/** Nama dasar berkas "Simpan halaman" (tanpa ekstensi). */
internal object SaveName {
    const val MAX_LENGTH = 80
    const val FALLBACK = "halaman"
    private val forbidden = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+")

    /**
     * Judul halaman ([title]; kosong atau spasi saja = [host]) tanpa karakter terlarang di nama file (tiap rentetannya jadi satu
     * spasi), dipotong [MAX_LENGTH] karakter, lalu dirapikan. Hasil kosong jadi [FALLBACK].
     */
    fun of(title: String?, host: String): String =
        title.orEmpty().ifBlank { host }
            .replace(forbidden, " ").trim().take(MAX_LENGTH).trim().ifEmpty { FALLBACK }
}

/**
 * Host dari alamat lewat `java.net.URI`. Sengaja BUKAN [UrlSuggest.hostOf] (potongan string, huruf kecil, tanpa `www.`) dan bukan
 * `AdBlock.hostOf`: hasil ketiganya beda untuk alamat yang sama, jadi jangan disatukan tanpa menguji pemakainya satu per satu.
 */
internal object PageHost {
    fun of(url: String): String =
        try {
            java.net.URI(url).host.orEmpty()
        } catch (_: Exception) {
            ""
        }
}
