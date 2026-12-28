package app.dumulbungkus.media

/**
 * v0.36.678 (batch refactor 15): satu sesi playlist HLS yang sudah diambil.
 *
 * Dua alamatnya sengaja dipisah di tipe, karena mencampurnya adalah sumber bug redirect:
 * [relativeBase] adalah alamat final sesudah redirect (dasar menyelesaikan alamat relatif di isi playlist),
 * sedangkan [headerOwner] adalah pemilik asal header rahasia (dasar menyaring Cookie/Authorization per tujuan).
 * Keduanya boleh sama, boleh beda; sesi ini tidak pernah menimpa yang satu dengan yang lain.
 *
 * Kebijakan pemilihannya eksplisit per jalur dan beda rasanya dipertahankan, tidak diseragamkan:
 * [best] untuk pengunduh (kualitas tertinggi), [choices] untuk daftar pilihan Cek (unik, terbaik dulu, dibatasi),
 * [lowestThumb] untuk thumbnail (video paling ringan), dan [rewriteAll] untuk PlayProxy (semua alamat ditulis ulang,
 * tidak ada varian yang dibuang). Fetch, header, vonis bisa-diunduh, dan akibat galat tetap milik pemanggil.
 */
class PlaylistSession private constructor(
    val text: String,
    val relativeBase: String,
    val headerOwner: String,
    /** Daftar kualitas kalau master, null kalau playlist media. Daftar kosong = master tanpa varian yang terbaca. */
    val variants: List<HlsVariant>?,
) {
    /** Playlist media dari isi sesi ini, relatif diselesaikan dari [relativeBase]. */
    fun media(): HlsMedia = HlsParser.parseMedia(text, relativeBase)

    /** Trek tambahan master (audio/subtitle ber-URI), relatif dari [relativeBase]; kosong untuk playlist media. */
    fun renditions(): List<HlsRendition> =
        if (variants == null) emptyList() else HlsParser.parseRenditions(text, relativeBase)

    /**
     * Kebijakan pengunduh: kualitas terbaik (resolusi lalu laju bit tertinggi, persis [HlsParser.best]).
     * Null untuk playlist media dan untuk master kosong; pemanggil yang memutuskan galatnya, seperti dulu.
     */
    fun best(): HlsVariant? = variants?.takeIf { it.isNotEmpty() }?.let { HlsParser.best(it) }

    /**
     * Kebijakan daftar pilihan: alamat unik (yang pertama menang), terbaik dulu (tinggi lalu laju bit),
     * paling banyak [max]. Urutan seri dipertahankan dari playlist, persis salinan lama di DirectExtractor.
     */
    fun choices(max: Int): List<HlsVariant> = variants.orEmpty()
        .distinctBy { it.url }
        .sortedWith(compareByDescending<HlsVariant> { it.height }.thenByDescending { it.bandwidth })
        .take(max)

    /**
     * Kebijakan thumbnail: video beresolusi dengan laju bit terendah; kalau tidak ada yang beresolusi,
     * bukan audio murni (codec tidak diawali mp4a); laju bit tak diketahui dianggap paling berat.
     * Null untuk playlist media / tidak ada calon, persis salinan lama di HitThumbs.
     */
    fun lowestThumb(): HlsVariant? {
        val vs = variants ?: return null
        return vs.filter { it.height > 0 }
            .ifEmpty { vs.filter { !it.codecs.startsWith("mp4a") } }
            .minByOrNull { if (it.bandwidth > 0L) it.bandwidth else Long.MAX_VALUE }
    }

    /** Kebijakan PlayProxy: seluruh isi ditulis ulang lewat [route], relatif dari [relativeBase]. */
    fun rewriteAll(route: (String, String) -> String): String = PlayProxy.rewrite(text, relativeBase, route)

    companion object {
        /**
         * Buka sesi dari isi yang sudah diambil. [relativeBase] alamat final redirect,
         * [headerOwner] pemilik header asal (bawaan sama dengan [relativeBase] untuk pemanggil yang memang begitu).
         * Tidak memeriksa [HlsParser.isPlaylist]: tiap jalur punya pesan/penolakan sendiri untuk isi bukan playlist.
         */
        fun open(text: String, relativeBase: String, headerOwner: String = relativeBase): PlaylistSession =
            PlaylistSession(text, relativeBase, headerOwner, HlsParser.parseMaster(text, relativeBase))
    }
}
