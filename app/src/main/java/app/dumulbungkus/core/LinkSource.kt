package app.dumulbungkus.core

/**
 * Sumber link yang dikenal app. Murni: tanpa jaringan dan tanpa Context, jadi bisa dipakai di mana saja
 * ([LinkFinder], [History], [Sessions], layar). Pekerjaan jaringannya ada di [Extractor].
 */
interface LinkSource {
    /** Pengenal singkat dan tetap. Disimpan di riwayat, catatan unduhan, dan [RemoteFile.source]: jangan diubah. */
    val id: String

    /** Nama untuk tampilan. */
    val label: String

    /** Butuh login atau verifikasi (TeraBox: WebView; Drive: login Google untuk file privat)? Menentukan ikon login di top bar. */
    val needsLogin: Boolean

    /** Link ini milik sumber ini? */
    fun canHandle(url: String): Boolean

    /**
     * Kunci pembanding: link ke share yang sama menghasilkan kunci yang sama walau bentuk linknya beda. Harus unik
     * antar sumber (sumber baru memberi awalan [id] kalau kuncinya bisa bertabrakan dengan sumber lain).
     */
    fun keyOf(url: String): String
}
