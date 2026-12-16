package app.dumulbungkus.extract

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import okhttp3.Call
import okhttp3.Response
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v0.36.119: pembatalan SATU operasi extractor (satu Cek, satu pengukuran ukuran, satu ambil playlist HLS).
 *
 * Kenapa per-operasi, bukan per-extractor: satu instance extractor dipakai bersamaan oleh beberapa operasi
 * (Cek Beranda, panel Lanjutkan, pengukuran ukuran, Putar HLS dan refresh playlist-nya), dan extractor unduhan
 * adalah instance lain lagi. Membatalkan lewat extractor akan membunuh operasi tetangga yang tidak bersalah;
 * membatalkan lewat scope ini hanya memutus call dan jeda retry milik operasi itu sendiri.
 *
 * Pemakaian: operasi suspend ([Extractor.fetch], [Extractor.fillSizes]) membuat scope sendiri lalu [bind] ke
 * Job coroutine-nya, jadi membatalkan coroutine benar-benar memutus call OkHttp yang sedang jalan dan membangunkan
 * [sleep] retry, bukan hanya menandai coroutine-nya batal sementara thread IO-nya terus bekerja sampai timeout.
 * Operasi non-suspend ([Extractor.hlsPlaylist]) menerima scope dari pemanggilnya: pemanggil yang menentukan
 * siapa pemiliknya (job Putar untuk ambilan pertama, sesi [PlayProxy] untuk refresh saat streaming).
 */
class ExtractScope {
    private val cancelled = AtomicBoolean(false)

    /** Aksi pembatalan yang terdaftar (call OkHttp yang sedang jalan). Tiap aksi jalan paling banyak sekali. */
    private val actions: MutableSet<() -> Unit> = Collections.newSetFromMap(ConcurrentHashMap<() -> Unit, Boolean>())

    /** Jeda [sleep] yang sedang menunggu, dibangunkan oleh [cancel]. */
    private val waiters: MutableSet<CountDownLatch> = Collections.newSetFromMap(ConcurrentHashMap<CountDownLatch, Boolean>())

    val isCancelled: Boolean get() = cancelled.get()

    /** Batalkan operasi ini: semua call terdaftar diputus dan semua [sleep] dibangunkan. Aman dipanggil berkali-kali. */
    fun cancel() {
        if (!cancelled.compareAndSet(false, true)) return
        for (a in actions) a()
        for (w in waiters) w.countDown()
    }

    /**
     * Ikat ke [job]: job dibatalkan = operasi ini dibatalkan. Selesai normal tidak membatalkan apa pun
     * (scope-nya memang sudah tidak dipakai lagi sesudah itu).
     */
    fun bind(job: Job?) {
        job?.invokeOnCompletion { if (it is CancellationException) cancel() }
    }

    /**
     * Daftarkan [action] untuk dijalankan saat [cancel]. Kalau scope sudah batal, [action] langsung dijalankan.
     * Hasilnya fungsi untuk mencabut pendaftaran (call yang sudah selesai tidak perlu diputus).
     */
    fun register(action: () -> Unit): () -> Unit {
        val done = AtomicBoolean(false)
        val run = { if (done.compareAndSet(false, true)) action() }
        actions.add(run)
        if (cancelled.get()) run() // balapan dengan cancel(): yang menang salah satu, aksinya tetap jalan sekali
        return { actions.remove(run) }
    }

    /** Lempar [CancellationException] kalau operasi ini sudah dibatalkan. Dipanggil di sela langkah dan di jalur retry. */
    fun check() {
        if (cancelled.get()) throw CancellationException("Operasi dibatalkan")
    }

    /** Seperti [Thread.sleep], tapi langsung bangun dan melempar [CancellationException] begitu operasi dibatalkan. */
    fun sleep(ms: Long) {
        check()
        if (ms <= 0) return
        val latch = CountDownLatch(1)
        waiters.add(latch)
        try {
            if (cancelled.get()) check() // batal di antara check() dan pendaftaran: jangan menunggu
            latch.await(ms, TimeUnit.MILLISECONDS)
        } catch (e: InterruptedException) {
            check() // interrupt karena pembatalan = CancellationException
            throw e // interrupt lain: sama seperti Thread.sleep lama, diteruskan ke pemanggil
        } finally {
            waiters.remove(latch)
        }
        check()
    }

    /**
     * Jalankan [call] dan pakai balasannya di [block] (balasan selalu ditutup), terdaftar di scope ini selama
     * itu: [cancel] di tengah menghubungi server ATAU di tengah membaca isi balasan memutusnya.
     */
    inline fun <T> withCall(call: Call, block: (Response) -> T): T {
        val unregister = register { call.cancel() }
        try {
            check()
            return call.execute().use(block)
        } finally {
            unregister()
        }
    }
}
