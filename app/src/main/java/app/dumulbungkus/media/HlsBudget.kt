package app.dumulbungkus.media

import java.util.concurrent.atomic.AtomicLong

/**
 * v0.36.111: anggaran memori untuk potongan HLS yang diunduh paralel ([HlsTransport.hlsParallel]). Murni (tanpa Android), jadi
 * gampang diuji.
 *
 * Dulu pekerja memeriksa "yang tertahan > batas?" SEBELUM mengklaim potongan, dan hanya menghitung potongan yang sudah selesai
 * ditarik. Beberapa pekerja lolos bersamaan, dan potongan yang sedang ditarik (sampai 24 MB masing-masing) tidak terhitung sama
 * sekali. Batasnya juga per unduhan, bukan antar-jalur. Sekarang tiap potongan memegang satu [Lease]: byte dipesan atomik
 * di muka (perkiraan), dinaikkan selagi isinya terbaca, dan baru dilepas setelah ditulis ke tujuan.
 *
 * Potongan yang paling dekat ditulis (`force`) selalu diizinkan walau anggaran habis, supaya tidak ada yang saling menunggu
 * selamanya: ia selesai, ditulis, dilepas, lalu potongan berikutnya jadi yang terdekat.
 */
class HlsBudget(val cap: Long) {
    private val used = AtomicLong(0L)

    /** Byte yang sedang dipegang semua [Lease]. */
    fun used(): Long = used.get()

    /**
     * Pesan [bytes] atomik: berhasil kalau muat di bawah [cap], atau kalau [force]. Null = tidak muat, coba lagi nanti.
     * [bytes] <= 0 dihitung 1 byte, supaya pesanan kosong tidak lolos selamanya.
     */
    fun open(bytes: Long, force: Boolean): Lease? {
        val want = bytes.coerceAtLeast(1L)
        while (true) {
            val cur = used.get()
            if (!force && cur + want > cap) return null
            if (used.compareAndSet(cur, cur + want)) return Lease(want)
        }
    }

    /** Pesanan satu potongan. Aman dipanggil dari satu thread pekerja; [close] boleh dari thread lain dan boleh berulang. */
    inner class Lease internal constructor(initial: Long) {
        private var held = initial
        private var closed = false

        @Synchronized
        fun held(): Long = if (closed) 0L else held

        /** Pastikan pesanan paling sedikit [bytes] (isi potongan terbaca melebihi perkiraan). Tidak pernah menurunkan. */
        @Synchronized
        fun atLeast(bytes: Long) {
            if (closed || bytes <= held) return
            used.addAndGet(bytes - held)
            held = bytes
        }

        /** Sesuaikan ke ukuran sebenarnya [bytes] (naik atau turun), mis. setelah potongan utuh terbaca. */
        @Synchronized
        fun settle(bytes: Long) {
            if (closed) return
            val b = bytes.coerceAtLeast(1L)
            used.addAndGet(b - held)
            held = b
        }

        /** Lepas semuanya. Berulang tidak berpengaruh. */
        @Synchronized
        fun close() {
            if (closed) return
            closed = true
            used.addAndGet(-held)
            held = 0L
        }
    }
}
