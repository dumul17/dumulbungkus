package app.dumulbungkus.extract

import android.content.Context
import android.webkit.CookieManager
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.SniffHeaders
import java.io.IOException
import app.dumulbungkus.core.LinkSource
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.HlsPlaylist
import app.dumulbungkus.core.HeadProbe

/** Dilempar kalau share berhasil dibaca tapi tidak ada file yang bisa diunduh. */
class NoFilesException(message: String) : IOException(message)

/**
 * Dilempar kalau sumber minta verifikasi (anti-bot, mis. TeraBox code 460020 "need verify"). Hanya sumber dengan
 * [LinkSource.needsLogin] yang melemparnya; ini yang membuka halaman web verifikasi.
 */
class VerifyException(message: String) : IOException(message)

/** Sumber link yang bisa mengambil daftar file dan menyiapkan alamat unduh. */
interface Extractor : LinkSource {
    /**
     * Ambil daftar file dari [url]. Galat dilempar sebagai exception biasa; [NoFilesException] dan [VerifyException] khusus.
     * v0.36.119: membatalkan coroutine pemanggil benar-benar memutus call jaringan dan jeda retry di dalamnya
     * (lewat [ExtractScope] yang diikat ke Job pemanggil), bukan hanya menandai coroutine-nya batal.
     */
    suspend fun fetch(url: String): ShareInfo

    /**
     * Alamat unduh [file], urut dari yang dicoba lebih dulu. Dipanggil tiap percobaan unduh (bukan saat Cek), jadi
     * link bertanda tangan tidak sempat kedaluwarsa, dan dari thread IO (boleh memakai [probe]). Header `Range`
     * ditambahkan pengunduh.
     */
    fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource>

    /**
     * v0.36.125: baca ulang daftar file share [link] untuk mendapat alamat unduh yang baru (file sudah kedaluwarsa di tengah
     * unduhan: 403/410). Dipanggil dari thread IO, satu kali coba tanpa retry. Null = sumber ini tidak punya alamat yang
     * kedaluwarsa (bawaan) atau pembacaan gagal; pengunduh lalu menjalani percobaan ulang biasa.
     */
    fun refreshFiles(link: String, scope: ExtractScope = ExtractScope()): List<RemoteFile>? = null

    /**
     * v0.35.99: playlist HLS (streaming resmi sumbernya, kualitas rendah) untuk [file] dari share [link]. Dipanggil dari
     * thread IO. Gagal = IOException dengan alasan. Bawaan: sumber ini tidak mendukung.
     * v0.36.119: [scope] milik pemanggil; membatalkannya memutus call dan jeda retry ambilan ini saja
     * (melempar CancellationException). Ambilan pertama dan refresh streaming memakai scope yang berbeda.
     */
    fun hlsPlaylist(
        link: String,
        file: RemoteFile,
        quality: Int = 480,
        fallback: Boolean = true,
        scope: ExtractScope = ExtractScope(),
    ): HlsPlaylist =
        throw IOException("Sumber ini belum mendukung streaming HLS")

    /**
     * Ukur file yang [RemoteFile.sizeUnknown], menyusul setelah daftar tampil. Tiap ukuran yang berhasil didapat
     * dilaporkan lewat [report] (path, ukuran > 0); yang gagal tidak dilaporkan. Dibatalkan lewat coroutine:
     * v0.36.119 call pengukuran yang sedang jalan (termasuk yang paralel) ikut diputus, bukan ditunggu selesai.
     * Bawaan: tidak melakukan apa-apa (sumber yang ukurannya sudah ada di daftar).
     */
    suspend fun fillSizes(files: List<RemoteFile>, report: (path: String, size: Long) -> Unit) {}

    /**
     * v0.35.90 (Paralel Drive, P1): paling banyak berapa koneksi untuk SATU file. 1 = selalu satu koneksi (bawaan).
     * TeraBox bawaannya 1: akun gratis dibatasi per akun dan tes chunk menunjukkan potongan tidak menambah laju;
     * akun premium bisa membukanya lewat setelan opt-in ([Prefs.teraParallel]).
     */
    val maxConnections: Int get() = 1

    /**
     * Paralel sumber ini opt-in dan belum terbukti aman di semua akun: kalau sumbernya menolak potongan paralel (balasan
     * salah, bukan sekadar jaringan putus), file berikutnya juga satu koneksi selama [ParallelCooldown.MS].
     */
    val stickyFallback: Boolean get() = false
}

/**
 * [Extractor] yang siap pakai, satu per sumber. Dibuat per pemakai (ViewModel, service); tidak menyentuh [ctx] saat dibuat.
 * v0.36.227: [onProgress] = teks progres Cek yang lama (Drive), diisi pemakai yang menampilkannya (ViewModel); bawaan: diabaikan.
 */
/** v0.36.633: [privateHeaders] = unduhan tab penyamaran, header titipan diambil dari memori saja. v0.36.654: cookie login TeraBox profil biasa juga tidak dipinjam. */
class Extractors(ctx: Context, onProgress: (String) -> Unit = {}, privateHeaders: Boolean = false) {
    init { Prefs.downloadDns(ctx) } // v0.36.834: terapkan DNS unduhan tersimpan
    // Varian/rendition jadi alias ke pemilik header master dalam satu kunci (rememberAlias). Ini jalur spekulatif
    // Cek Beranda (semua varian dialiaskan sebelum user memilih), jadi anti-destruktif: titipan varian yang sudah
    // antre/jeda tidak ditimpa, dan master tanpa header tidak memutus alias yang sudah ada.
    private val remember: (String, String) -> Unit = { from, to ->
        SniffHeaders.rememberAlias(ctx, from, to, memoryOnly = privateHeaders)
    }
    private val all: List<Extractor> = listOf(
        TeraBoxExtractor(parallelOptIn = { Prefs.teraParallel(ctx) }, cookieProvider = { if (privateHeaders) "" else CookieStore.load(ctx) }), // v0.36.654: Grab penyamaran tidak memakai cookie login profil biasa
        // v0.36.647: Drive privat memakai cookie login browser mini, bukan Drive API/OAuth. Tab penyamaran tidak
        // meminjam cookie profil biasa.
        DriveExtractor(
            cookieFor = { url -> if (privateHeaders) "" else CookieManager.getInstance().getCookie(url).orEmpty() },
            onProgress = onProgress,
        ), // v0.36.227: progres Cek diteruskan dari pemakai (ViewModel), bukan global
        PixeldrainExtractor(), // v0.36.130: API JSON publik, tanpa login; harus sebelum DirectExtractor (yang menerima alamat http(s) apa saja)
        DirectExtractor(rememberHeaders = remember, snapshotFor = { SniffHeaders.snapshot(ctx, it, memoryOnly = privateHeaders) }), // v0.35.110: link langsung ke satu file; paling akhir (menerima alamat http(s) apa saja). v0.36.0: header titipan browser mini
    ) + DirectLanes.extra.map { lane -> DirectExtractor(lane.id, remember, snapshotFor = { SniffHeaders.snapshot(ctx, it, memoryOnly = privateHeaders) }) } // v0.36.5: jalur tambahan

    fun forUrl(url: String): Extractor? = all.firstOrNull { it.canHandle(url) }

    fun byId(id: String): Extractor? = all.firstOrNull { it.id == id }

    /** Koneksi per file terbanyak yang diizinkan salah satu sumber. 1 = tak ada yang mendukung paralel (bagian "Mode unduh" disembunyikan). */
    val maxParallel: Int get() = all.maxOf { it.maxConnections }

    /** Untuk link yang tidak dikenali: sumber bawaan, supaya pesan galatnya sama seperti dulu. */
    val fallback: Extractor get() = all.first()
}
