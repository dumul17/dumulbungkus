package app.dumulbungkus.core

/** Satu alamat yang dicoba untuk mengunduh sebuah file. [tag] muncul di alasan gagal (`_gagal.txt`). */
class DownloadSource(
    val tag: String,
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    /**
     * Kalau diisi: balasan `text/html` pada alamat ini berarti halaman web (peringatan, kuota, tidak publik), bukan file.
     * Pengunduh membuangnya dan mencatat alasan dari fungsi ini (menerima isi halamannya). Null = tidak diperiksa.
     */
    val explainHtml: ((String) -> String)? = null,
    /**
     * v0.36.7: [url] adalah playlist HLS (media atau master), bukan file. Pengunduh membaca playlist-nya lalu menyambung semua
     * segmennya jadi satu file (`HlsTransport.pumpHls`); [explainHtml] dan Range tidak dipakai untuk sumber ini.
     */
    val hls: Boolean = false,
    /**
     * v0.36.25: [url] adalah trek video DASH Facebook dan [dashAudio] trek suaranya (boleh null). Dua-duanya diunduh berurutan
     * ke satu file `.dash` lewat jalur potongan HLS (`HlsTransport.pumpHls`, satu koneksi); digabung jadi MP4 sesudahnya.
     */
    val dash: Boolean = false,
    val dashAudio: String? = null,
    /**
     * v0.36.646: alamat pemilik [headers] (asal cookie/Referer), kalau beda dari [url] (mis. varian
     * HLS di CDN lain yang segmennya kembali ke situs master). Header disaring per tujuan dari
     * pemilik ini dan tidak pernah ditimpa hasil saringan, jadi jalur A->B->A tetap membawa cookie
     * di A dan tidak membocorkannya di B. Null = pemiliknya [url] sendiri.
     */
    val headerOwner: String? = null,
    /**
     * v0.36.687: sumber file link langsung dari browser; request unduhannya memakai bentuk
     * navigasi unduhan browser ([RequestSpec.browserDownload]). Sumber API/CDN extractor
     * lain (Drive/TeraBox/Pixeldrain) dan playlist/segmen sengaja tidak, bentuknya bukan
     * navigasi dan Accept HTML bisa mengubah balasan endpoint mereka.
     */
    val browserDownload: Boolean = false,
    /**
     * v0.36.813: kalau diisi dan balasan suksesnya halaman web, fungsi ini (isi halaman, alamat yang diminta) boleh
     * mengembalikan alamat konfirmasi untuk diulang SEKALI dengan header yang sama. Hanya Drive ([DriveConfirm]).
     */
    val followHtml: ((String, String) -> String?)? = null,
) {
    /** Batch refactor 6: [headers]+pemilik sebagai satu nilai; pemilik null = [url] sendiri. */
    val owned: OwnedHeaders get() = OwnedHeaders(headers, headerOwner ?: url)
}
