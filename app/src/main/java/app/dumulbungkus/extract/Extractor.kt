package app.dumulbungkus.extract

import android.content.Context
import app.dumulbungkus.CookieStore
import app.dumulbungkus.MediaKind
import app.dumulbungkus.SniffHeaders
import app.dumulbungkus.storage.Prefs
import java.io.IOException

/** Satu file hasil parse. [path] sudah termasuk struktur folder, mis. "/Album/foto1.jpg". */
data class RemoteFile(
    val path: String,
    val name: String,
    val size: Long,
    /** Alamat unduh dari sumbernya (TeraBox: dlink). Cara memakainya ditentukan [Extractor.resolveDownload]. */
    val dlink: String,
    /** URL thumbnail (foto/video). Kosong kalau sumbernya tidak menyediakan. */
    val thumb: String = "",
    /** [LinkSource.id] sumbernya, supaya unduhan (termasuk Coba ulang dan Lanjutkan) memilih [Extractor] yang benar. */
    val source: String = Sources.DEFAULT_ID,
    /** Ukuran belum diketahui (diukur menyusul lewat [Extractor.fillSizes]); [size] 0 belum berarti file kosong. */
    val sizeUnknown: Boolean = false,
    /** v0.35.99: id file di sumbernya (TeraBox: fs_id), dipakai untuk streaming HLS. Kosong = tidak diketahui. */
    val fsid: String = "",
) {
    /**
     * v0.36.205: jenis media, dibaca SEKALI dari [dlink] saat objek dibangun. Properti badan, bukan parameter konstruktor:
     * `copy(dlink = ...)` memanggil konstruktor lagi jadi jenisnya ikut dihitung ulang, tidak bisa basi atau lupa diisi.
     * Alamat berpenanda tetap disimpan apa adanya di riwayat dan catatan Lanjutkan; hanya pembacanya yang berpindah ke sini.
     */
    val kind: MediaKind = MediaKind.of(dlink)
}

/**
 * v0.35.99: playlist HLS (M3U8) hasil [Extractor.hlsPlaylist]. [url] = alamat playlist (untuk menyelesaikan alamat relatif),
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
)

data class ShareInfo(
    val title: String,
    val files: List<RemoteFile>,
    val debug: String = "",
    /**
     * Seluruh file share (v0.35.18), diisi kalau [files] hanya sebagian yang dipilih. Nama file di tujuan dihitung
     * atas seluruh share ([ZipDownloader.plan]) supaya tidak berubah mengikuti centangan: dua file bernama sama di
     * subfolder berbeda (mode tanpa struktur folder) selalu mendapat nama yang sama di unduhan bertahap.
     */
    val all: List<RemoteFile>? = null,
)

/** Dilempar kalau share berhasil dibaca tapi tidak ada file yang bisa diunduh. */
class NoFilesException(message: String) : IOException(message)

/**
 * Dilempar kalau sumber minta verifikasi (anti-bot, mis. TeraBox code 460020 "need verify"). Hanya sumber dengan
 * [LinkSource.needsLogin] yang melemparnya; ini yang membuka halaman web verifikasi.
 */
class VerifyException(message: String) : IOException(message)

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
     * segmennya jadi satu file ([HlsTransport.pumpHls]); [explainHtml] dan Range tidak dipakai untuk sumber ini.
     */
    val hls: Boolean = false,
    /**
     * v0.36.25: [url] adalah trek video DASH Facebook dan [dashAudio] trek suaranya (boleh null). Dua-duanya diunduh berurutan
     * ke satu file `.dash` lewat jalur potongan HLS ([HlsTransport.pumpHls], satu koneksi); digabung jadi MP4 sesudahnya.
     */
    val dash: Boolean = false,
    val dashAudio: String? = null,
)

/** HEAD tanpa mengikuti redirect: isi header `Location`, atau null kalau tidak ada atau gagal. Disediakan pengunduh. */
fun interface HeadProbe {
    fun location(url: String, headers: Map<String, String>): String?
}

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

/** Daftar [LinkSource] yang dikenal (versi murni, tanpa Context). Sumber baru didaftarkan di sini dan di [Extractors]. */
object Sources {
    /** Sumber bawaan: untuk data lama (sebelum ada `source`) dan cadangan kalau link tidak dikenali. */
    const val DEFAULT_ID = "terabox"

    // DirectSource menerima alamat http(s) apa saja (v0.35.110), jadi HARUS paling akhir: sumber yang lebih khusus menang dulu
    // v0.36.5: jalur tambahan link langsung ditaruh di belakang (tidak menerima link, hanya dipilih lewat RemoteFile.source)
    val all: List<LinkSource> = listOf(TeraBoxSource, DriveSource, PixeldrainSource, DirectSource) + DirectLanes.extra

    fun forUrl(url: String): LinkSource? = all.firstOrNull { it.canHandle(url) }

    fun byId(id: String): LinkSource? = all.firstOrNull { it.id == id }

    /** [LinkSource.id] untuk [link] (boleh teks bebas yang memuat link); tidak dikenali = [DEFAULT_ID]. */
    fun idOf(link: String): String = forUrl(clean(link))?.id ?: DEFAULT_ID

    /** Kunci pembanding link; link yang tidak dikenali dihitung seperti dulu (kunci TeraBox), jadi perilakunya tetap. */
    fun keyOf(link: String): String {
        val c = clean(link)
        return (forUrl(c) ?: TeraBoxSource).keyOf(c)
    }

    /** Link ini butuh login? Kosong atau tidak dikenali = ya (sumber bawaan), supaya ikon login tidak hilang tanpa sebab. */
    fun needsLogin(link: String): Boolean = forUrl(clean(link))?.needsLogin ?: true

    private fun clean(link: String): String = (LinkFinder.find(link) ?: link).trim()
}

/**
 * [Extractor] yang siap pakai, satu per sumber. Dibuat per pemakai (ViewModel, service); tidak menyentuh [ctx] saat dibuat.
 * v0.36.227: [onProgress] = teks progres Cek yang lama (Drive), diisi pemakai yang menampilkannya (ViewModel); bawaan: diabaikan.
 */
class Extractors(ctx: Context, onProgress: (String) -> Unit = {}) {
    private val all: List<Extractor> = listOf(
        TeraBoxExtractor(parallelOptIn = { Prefs.teraParallel(ctx) }, cookieProvider = { CookieStore.load(ctx) }),
        // login Google (Drive privat): status dan token dibaca lewat ctx hanya saat dipakai, bukan saat dibuat
        DriveExtractor(signedIn = { DriveAuth.signedIn(ctx) }, token = { DriveAuth.accessToken(ctx) }, onProgress = onProgress), // v0.36.227: progres Cek diteruskan dari pemakai (ViewModel), bukan global
        PixeldrainExtractor(), // v0.36.130: API JSON publik, tanpa login; harus sebelum DirectExtractor (yang menerima alamat http(s) apa saja)
        DirectExtractor { SniffHeaders.get(ctx, it) }, // v0.35.110: link langsung ke satu file; paling akhir (menerima alamat http(s) apa saja). v0.36.0: header titipan browser mini
    ) + DirectLanes.extra.map { lane -> DirectExtractor(lane.id) { SniffHeaders.get(ctx, it) } } // v0.36.5: jalur tambahan

    fun forUrl(url: String): Extractor? = all.firstOrNull { it.canHandle(url) }

    fun byId(id: String): Extractor? = all.firstOrNull { it.id == id }

    /** Koneksi per file terbanyak yang diizinkan salah satu sumber. 1 = tak ada yang mendukung paralel (bagian "Mode unduh" disembunyikan). */
    val maxParallel: Int get() = all.maxOf { it.maxConnections }

    /** Untuk link yang tidak dikenali: sumber bawaan, supaya pesan galatnya sama seperti dulu. */
    val fallback: Extractor get() = all.first()
}
