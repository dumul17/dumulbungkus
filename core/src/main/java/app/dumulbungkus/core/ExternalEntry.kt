package app.dumulbungkus.core

/**
 * v0.36.671 (batch refactor 8): satu pintu keputusan alamat luar yang masuk ke BrowserActivity —
 * link dari app lain (peran browser), widget cari, dan login Drive. Dulu keputusannya tersebar:
 * pengalihan TeraBox ke Beranda, alamat awal onCreate (recreate tidak membuka ulang), dan alamat
 * onNewIntent dinilai di tiga tempat dengan penyaring yang sama tapi urutan beda.
 *
 * Fungsi ini hanya memutuskan; efek samping (startActivity, finish, setIntent, membuka tab)
 * tetap milik pemanggil, termasuk urutannya: pengalihan dinilai paling awal sebelum WebView
 * dibuat, alamat awal sesudah attach. Perbedaan per pintu jadi parameter eksplisit ([Pintu]):
 * - [Pintu.ALIH]: hanya data ACTION_VIEW yang dialihkan ke Beranda bila link berbagi TeraBox
 *   (host sah + kode share); extra widget/Drive sengaja tidak ikut, jadi TeraBox ketikan widget
 *   tetap terbuka di tab. Beranda/akun TeraBox tetap halaman browser.
 * - [Pintu.CREATE]: recreate ([recreate] = savedInstanceState ada) tidak membuka intent lama
 *   lagi; link baru datang lewat onNewIntent. Extra menang atas data, data hanya untuk VIEW.
 * - [Pintu.NEW_INTENT]: extra menang atas data, data hanya untuk VIEW.
 *
 * Activity browser exported, jadi hanya http:// dan https:// utuh yang diterima; `intent:`,
 * `file:`, `content:`, `javascript:`, dan `httpfoo:` ditolak di semua pintu.
 */
object ExternalEntry {
    const val ACTION_VIEW = "android.intent.action.VIEW"

    enum class Pintu { ALIH, CREATE, NEW_INTENT }

    sealed interface Hasil {
        /** Link berbagi TeraBox: kirim ke layar utama (Beranda, langsung Cek), jangan dibuka di sini. */
        class Alihkan(val url: String) : Hasil

        /** Alamat web dibuka di browser; [forceNormal] = jangan masuk profil penyamaran (login Drive). */
        class Buka(val url: String, val forceNormal: Boolean) : Hasil

        /** Tidak ada alamat yang dibuka pintu ini. */
        object Abaikan : Hasil
    }

    private val WEB = Regex("^https?://\\S+$", RegexOption.IGNORE_CASE)

    /** [extra] menang atas [data]; [data] hanya dibaca kalau [action] = VIEW. Null = tidak ada alamat web. */
    private fun urlOf(action: String?, data: String?, extra: String?): String? {
        extra?.trim()?.takeIf { WEB.matches(it) }?.let { return it }
        if (action != ACTION_VIEW) return null
        return data?.trim()?.takeIf { WEB.matches(it) }
    }

    fun decide(
        pintu: Pintu,
        action: String?,
        data: String?,
        extra: String?,
        forceNormal: Boolean,
        recreate: Boolean,
    ): Hasil = when (pintu) {
        Pintu.ALIH -> {
            val url = urlOf(action, data, null)
            if (url != null && TeraBoxLinks.isValid(url) && TeraBoxLinks.extractSurl(url) != null) {
                Hasil.Alihkan(url)
            } else {
                Hasil.Abaikan
            }
        }
        Pintu.CREATE -> {
            if (recreate) {
                Hasil.Abaikan
            } else {
                urlOf(action, data, extra)?.let { Hasil.Buka(it, forceNormal) } ?: Hasil.Abaikan
            }
        }
        Pintu.NEW_INTENT ->
            urlOf(action, data, extra)?.let { Hasil.Buka(it, forceNormal) } ?: Hasil.Abaikan
    }
}
