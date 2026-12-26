package app.dumulbungkus.download

import app.dumulbungkus.core.RedirectGuard
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Protocol
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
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
    val client: OkHttpClient = RedirectGuard.install(OkHttpClient.Builder())
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * v0.36.642 r2: badan segmen/trek HLS-DASH selalu HTTP/1.1. Pekerja paralel bisa berhenti
     * membaca selagi menunggu anggaran memori (HlsBudget.growTo); di HTTP/2 semua stream berbagi
     * satu window koneksi, jadi segmen yang ditahan bisa membuat segmen prioritas penulis ikut
     * kelaparan sampai timeout. Playlist/kunci/VTT tetap [client] (sekuensial, tidak ditahan).
     * Turunan newBuilder: interceptor RedirectGuard, timeout, dan redirect sama persis.
     */
    val segmentClient: OkHttpClient = client.newBuilder()
        .protocols(listOf(Protocol.HTTP_1_1))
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
