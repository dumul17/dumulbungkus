package app.dumulbungkus.adblock

import android.content.Context
import android.os.Handler
import android.os.Looper
import app.dumulbungkus.R
import app.dumulbungkus.core.CatatanDebug
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * v0.36.302: daftar host iklan unduhan (unduh, simpan, baca) beserta state-nya, dipindah dari [AdBlock].
 * [hosts] diganti utuh, tidak pernah diubah di tempat: cache skrip penggagal fetch ([AdFrames]) membandingkan identitasnya.
 */
internal object ExtraLists {
    /** v0.36.44: host dari daftar unduhan ([update]); kosong kalau belum pernah diperbarui. */
    @Volatile
    var hosts: Set<String> = emptySet()
        private set

    /** v0.36.770: subset [hosts] yang dicerminkan ke JS penggagal fetch (Peter Lowe + ABPindo saja, dibatasi 6000). */
    @Volatile
    var hostsCermin: Set<String> = emptySet()
        private set

    private const val EXTRA_FILE = "adhosts-extra.txt"
    private const val EXTRA_URL = "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext"
    private const val EXTRA_MAX = 200_000

    /** v0.36.92: daftar domain ABPindo (sintaks Adblock Plus; hanya aturan `||host^` polos yang dipakai, lihat [ListParser.parseAbpHostLine]). */
    private const val ABPINDO_FILE = "adhosts-abpindo.txt"
    private const val ABPINDO_URL = "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt"

    /** Baca berkas simpanan di utas latar, sekali per proses. */
    fun loadAsync(ctx: Context) {
        // v0.36.108: daftar unduhan dibaca di latar (bisa ratusan ribu baris); halaman pertama yang terbuka sebelum selesai
        // hanya memakai daftar bawaan, sesudahnya penuh. Satu pembaca saja pada satu waktu.
        if (hosts.isEmpty() && !extraTried && loadingExtra.compareAndSet(false, true)) {
            extraTried = true // v0.36.109: daftar memang kosong (belum pernah diunduh) = tidak dibaca lagi tiap load()
            val app = ctx.applicationContext
            val gen = generation
            Thread {
                try {
                    val saved = read(app.filesDir)
                    val kecil = read(app.filesDir, SOURCES.filter { it.cermin })
                    if (gen == generation && hosts.isEmpty()) {
                        hostsCermin = kecil
                        hosts = saved
                    } // pembaruan/reset yang selesai lebih dulu tidak ditimpa (v0.36.541)
                    CatatanDebug.catat(CatatanDebug.Kategori.ADBLOCK, "daftar_dimuat", ukuran = saved.size.toLong())
                } finally {
                    loadingExtra.set(false)
                }
            }.start()
        }
    }

    /** v0.36.92: gabungan semua berkas daftar unduhan; yang belum pernah diunduh dilewati. */
    internal fun read(dir: File, sumber: List<ExtraSource> = SOURCES): Set<String> {
        val all = HashSet<String>()
        for (src in sumber) {
            try {
                val f = File(dir, src.file)
                if (f.exists()) f.bufferedReader().useLines { l -> l.mapNotNull { ListParser.parseHostLine(it) }.forEach { all.add(it) } }
            } catch (_: Exception) {
            }
        }
        return all
    }

    /** v0.36.92: satu sumber daftar host unduhan: berkas sendiri di filesDir, pembaca baris sendiri, dan batas bawah jumlah host. */
    internal class ExtraSource(val name: String, val url: String, val file: String, val min: Int, val cermin: Boolean = true, val parse: (String) -> String?)

    internal val SOURCES = listOf(
        ExtraSource("Peter Lowe", EXTRA_URL, EXTRA_FILE, 500) { ListParser.parseHostLine(it) },
        ExtraSource("ABPindo", ABPINDO_URL, ABPINDO_FILE, 300) { ListParser.parseAbpHostLine(it) },
        // v0.36.770: EasyList + EasyPrivacy sebagai daftar unduhan bawaan user; mode tes daftar host tetap mematikannya
        // buat pengembangan owl gaze dari nol. Hanya aturan ||host^ polos yang diambil, sama seperti ABPindo.
        ExtraSource("EasyList", "https://easylist.to/easylist/easylist.txt", "adhosts-easylist.txt", 10_000, cermin = false) { ListParser.parseAbpHostLine(it) },
        ExtraSource("EasyPrivacy", "https://easylist.to/easylist/easyprivacy.txt", "adhosts-easyprivacy.txt", 5_000, cermin = false) { ListParser.parseAbpHostLine(it) },
    )

    /** v0.36.92: catatan sumber yang gagal pada pembaruan terakhir yang tetap berhasil sebagian (null = semua beres). */
    @Volatile
    var updateWarning: String? = null
        private set

    /**
     * Unduh daftar host iklan ([SOURCES]: Peter Lowe dan ABPindo) dan pakai mulai sekarang. Jalan di utas latar; [onDone] dipanggil
     * di utas utama dengan jumlah host gabungan (berhasil) atau pesan galat. v0.36.92: tiap sumber berdiri sendiri; yang gagal tidak
     * menghapus daftar lamanya, dan selama satu sumber berhasil hasilnya tetap dipakai ([updateWarning] mencatat yang gagal).
     */
    fun update(ctx: Context, onDone: (Int?, String?) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        // v0.36.107: dua ketukan beruntun tidak boleh menjalankan dua pembaruan yang menulis berkas yang sama;
        // v0.36.541: klaimnya di dalam [lock] yang sama dengan reset, supaya reset tidak balapan dengan pembaruan yang baru mulai
        val claimed = synchronized(lock) { updating.compareAndSet(false, true) }
        if (!claimed) {
            main.post { onDone(null, app.getString(R.string.br_extra_busy)) }
            return
        }
        Thread {
            try {
                val client = OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
                val errors = ArrayList<String>()
                var okAny = false
                for (src in SOURCES) {
                    try {
                        saveHosts(app, src, fetchHosts(app, client, src))
                        okAny = true
                    } catch (e: Exception) {
                        errors.add("${src.name}: ${e.message ?: app.getString(R.string.br_extra_failed)}")
                    }
                }
                if (okAny) {
                    hostsCermin = read(app.filesDir, SOURCES.filter { it.cermin })
                    hosts = read(app.filesDir)
                    CatatanDebug.catat(CatatanDebug.Kategori.ADBLOCK, if (errors.isEmpty()) "perbarui_ok" else "perbarui_sebagian", ukuran = hosts.size.toLong())
                    updateWarning = errors.takeIf { it.isNotEmpty() }?.joinToString("; ")
                    main.post { onDone(hosts.size, null) }
                } else {
                    CatatanDebug.catat(CatatanDebug.Kategori.ADBLOCK, "perbarui_gagal")
                    main.post { onDone(null, errors.joinToString("; ")) }
                }
            } catch (t: Throwable) {
                CatatanDebug.catat(CatatanDebug.Kategori.ADBLOCK, "perbarui_gagal")
                main.post { onDone(null, t.message ?: t.javaClass.simpleName) }
            } finally {
                updating.set(false)
            }
        }.start()
    }

    private val updating = java.util.concurrent.atomic.AtomicBoolean(false)
    private val lock = Any()

    /** v0.36.541: naik tiap reset; pembacaan latar dari generasi lama tidak boleh menghidupkan lagi daftar yang sudah direset. */
    @Volatile
    private var generation = 0

    /** v0.36.541: hapus berkas dua daftar unduhan di [dir] saja (aturan pengguna berkas lain, tidak disentuh). */
    internal fun resetFiles(dir: File) {
        for (src in SOURCES) File(dir, src.file).delete()
    }

    /**
     * v0.36.541: reset daftar unduhan ke keadaan sebelum pernah diunduh (tinggal daftar bawaan tertanam).
     * false kalau pembaruan sedang jalan (berkasnya sedang ditulis); pemanggil memberi tahu pengguna, bukan menunggu.
     */
    fun reset(ctx: Context): Boolean = synchronized(lock) {
        if (updating.get()) return false
        generation++
        resetFiles(ctx.applicationContext.filesDir)
        hosts = emptySet()
        hostsCermin = emptySet()
        updateWarning = null
        extraTried = true // berkasnya memang sudah tidak ada; jangan dibaca lagi tiap load()
        true
    }

    private val loadingExtra = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var extraTried = false

    private fun fetchHosts(app: Context, client: OkHttpClient, src: ExtraSource): Set<String> {
        client.newCall(Request.Builder().url(src.url).build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("HTTP ${r.code}")
            val set = HashSet<String>()
            val body = r.body ?: throw java.io.IOException(app.getString(R.string.br_extra_empty))
            // v0.36.107: daftar tidak dibaca tanpa batas (server salah atau diganti pihak lain bisa mengirim berkas raksasa)
            if (body.contentLength() > HostList.MAX_BYTES) throw java.io.IOException(app.getString(R.string.br_extra_too_big))
            HostList.capped(body.byteStream(), tooLargeMsg = app.getString(R.string.br_extra_too_big_kb, HostList.MAX_BYTES / 1024)).bufferedReader().useLines { lines ->
                for (l in lines) {
                    src.parse(l)?.let { set.add(it) }
                    if (set.size >= EXTRA_MAX) break
                }
            }
            if (set.size < src.min) throw java.io.IOException(app.getString(R.string.br_extra_too_short, set.size))
            return set
        }
    }

    private fun saveHosts(app: Context, src: ExtraSource, set: Set<String>) {
        val tmp = File.createTempFile("${src.file}.", ".tmp", app.filesDir) // v0.36.107: nama unik per pembaruan
        try {
            tmp.bufferedWriter().use { w -> for (h in set.sorted()) w.appendLine(h) }
            if (!tmp.renameTo(File(app.filesDir, src.file))) throw java.io.IOException(app.getString(R.string.br_extra_save_fail))
        } finally {
            if (tmp.exists()) tmp.delete() // sisa kalau gagal; setelah rename sudah tidak ada
        }
    }
}
