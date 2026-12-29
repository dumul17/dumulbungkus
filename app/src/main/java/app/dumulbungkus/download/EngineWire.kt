package app.dumulbungkus.download

import app.dumulbungkus.core.HttpClients
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * v0.36.198 (Fase 3b-3): keadaan bersama SEMUA jalur transport ZipDownloader (sekuensial, paralel, HLS, HeadProbe): klien HTTP,
 * kumpulan koneksi aktif, penghitung byte tarikan, dan penanda "sengaja diam". Dulu empat anggota privat ZipDownloader; isinya
 * dipindah verbatim (komentar ikut). Sengaja belum memuat `isPaused`/`isOnline`/`gaveUp`: itu kebijakan dari service, bukan state
 * koneksi, dan jalur transport nanti menerimanya sebagai parameter. Tidak ada perubahan perilaku; ZipDownloader menunjuk ke sini
 * lewat properti pendelegasi supaya titik pakainya tidak berubah.
 */
internal class EngineWire {
    val client: OkHttpClient = HttpClients.of(HttpClients.Preset.DOWNLOAD)

    /**
     * Badan segmen/trek HLS-DASH. v0.36.642 r2 memaksanya HTTP/1.1 supaya stream paralel yang
     * ditahan HlsBudget.growTo tidak berbagi window HTTP/2; v0.36.748 paksaan itu dicabut
     * sebagai eksperimen karena CDN MissAV membalas 403 pada segmen sedangkan versi lama
     * berklien default jalan. Turunan newBuilder: interceptor RedirectGuard, timeout,
     * dan redirect sama persis.
     */
    val segmentClient: OkHttpClient = client.newBuilder().build()

    /**
     * v0.36.749: klien satu pekerja paralel HLS, pool koneksinya sendiri. HTTP/2 tetap
     * boleh (CDN MissAV menolak segmen HTTP/1.1), tetapi stream pekerja ini tidak berbagi
     * window koneksi dengan pekerja lain yang ditahan HlsBudget.growTo. Dipanggil sekali
     * per pekerja per unduhan, bukan per segmen, supaya koneksinya tetap dipakai ulang.
     */
    fun workerClient(): OkHttpClient = segmentClient.newBuilder()
        .connectionPool(ConnectionPool())
        .build()

    val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * Koneksi yang sedang dipakai; diputus oleh [abortCalls] supaya Jeda/Batal tidak menunggu timeout baca.
     * v0.35.91 (Paralel Drive, P2): sekumpulan, bukan satu, supaya nanti beberapa koneksi untuk satu file (P3) ikut
     * terputus. Tiap koneksi didaftarkan sebelum dijalankan dan dikeluarkan lagi saat selesai (apa pun hasilnya).
     * Sekarang tetap paling banyak satu koneksi sekaligus, jadi perilakunya belum berubah.
     */
    val activeCalls: MutableSet<Call> = Collections.newSetFromMap(ConcurrentHashMap<Call, Boolean>())

    /** Putuskan semua koneksi yang sedang berjalan (aman dipanggil dari thread mana pun). */
    fun abortCalls() {
        for (call in activeCalls) call.cancel()
    }

    /**
     * v0.36.116: byte yang ditarik dari jaringan (belum tentu sudah tertulis berurutan). Pengawas stall [DownloadService] memakainya
     * selain byte tertulis: potongan HLS/paralel besar di koneksi lambat belum menggerakkan byte tertulis selama menit-menitan,
     * padahal datanya terus mengalir. Hanya naik.
     */
    val pulledBytes = AtomicLong(0L)

    fun pulled(n: Int) {
        if (n > 0) pulledBytes.addAndGet(n.toLong())
    }

    /** v0.36.116: >0 selama pengunduh sengaja diam (menyelesaikan sumber, menunggu Wi-Fi/Jeda): bukan stall. */
    val quietWaits = AtomicInteger(0)
    val inQuietPhase: Boolean get() = quietWaits.get() > 0

    inline fun <T> quiet(block: () -> T): T {
        quietWaits.incrementAndGet()
        try {
            return block()
        } finally {
            quietWaits.decrementAndGet()
        }
    }
}
