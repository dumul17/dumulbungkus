package app.dumulbungkus.core

/**
 * v0.35.99: playlist HLS (M3U8) hasil `Extractor.hlsPlaylist`. [url] = alamat playlist (untuk menyelesaikan alamat relatif),
 * [text] = isinya, [headers] = header untuk mengambil ulang playlist (mis. Cookie).
 */
class HlsPlaylist(
    val url: String,
    val text: String,
    val headers: Map<String, String> = emptyMap(),
    /** v0.35.108: resolusi (p) dari jenis streaming yang diterima server, dan jenisnya (mis. M3U8_AUTO_720); 0/kosong = tidak diketahui. */
    val quality: Int = 0,
    val type: String = "",
    /** Tinggi video terbesar yang tertulis di playlist (RESOLUTION=WxH); 0 = playlist tidak menyebutnya. */
    val height: Int = 0,
    /** v0.36.646: pemilik [headers] kalau beda dari [url] final redirect; disaring per tujuan dari sini. Null = [url]. */
    val headerOwner: String? = null,
) {
    /** Batch refactor 6: [headers]+pemilik sebagai satu nilai; pemilik null = [url] sendiri. */
    val owned: OwnedHeaders get() = OwnedHeaders(headers, headerOwner ?: url)
}
