package app.dumulbungkus.download

import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.extract.Sources

/**
 * Penafsiran kecepatan unduhan akun gratis TeraBox (v0.31.2).
 *
 * Dasarnya HIPOTESIS dari ukur v0.31.2-ukur dan tes manual (plan, Fase 2b, H1 sampai H3): server membatasi per FILE
 * menurut ukurannya, bukan menurunkan kecepatan di tengah unduhan. File di bawah ambang jalan penuh (terukur ±2 MB/s),
 * file di atas ambang datar di ±100 KB/s sejak sampel pertama. Karena itu penjelasannya memakai ukuran file, bukan rasio
 * kecepatan. Semua angka di sini sengaja satu tempat: kalau TeraBox mengubah aturannya, cukup ubah di sini.
 */
object Bandwidth {
    /** Ambang ukuran file (50 MiB; "MB" di app = MiB). Hipotesis H1: di atas ini kena batas, di bawahnya tidak. */
    const val LIMIT_BYTES = 50L shl 20

    /** Kecepatan file yang kena batas, terukur datar 90 sampai 106 KB/s. Dipakai untuk perkiraan waktu. */
    const val LIMITED_BPS = 100L * 1024

    /** File di atas ambang dianggap "dibatasi server" kalau kecepatannya di bawah ini (jauh di atas 100 KB/s, jauh di bawah 2 MB/s). */
    private const val SERVER_CEILING_BPS = 300L * 1024

    /** File di bawah ambang tapi sedekat ini dengan angka batas: bukan salah server, kemungkinan jaringan atau VPN. */
    private const val NETWORK_CEILING_BPS = 150L * 1024

    /** Kecepatan baru dinilai setelah file ini terunduh sekian byte, supaya rata-rata (EMA) sudah stabil. */
    private const val MIN_FILE_BYTES = 2L shl 20

    /** Status baru harus bertahan selama ini sebelum tampil (dan sebelum hilang), supaya chip tidak berkedip. */
    private const val HOLD_MS = 5_000L

    enum class Slow { NONE, SERVER, NETWORK }

    /** File ini kemungkinan kena batas akun gratis? Hanya ukuran yang sudah diketahui yang dihitung. */
    fun isLimitedSize(size: Long, sizeUnknown: Boolean = false): Boolean = !sizeUnknown && size >= LIMIT_BYTES

    /**
     * Urutan unduh "dahulukan yang kecil" (v0.35.13): file TeraBox yang kena batas akun gratis (ukuran diketahui dan >=
     * [LIMIT_BYTES]) dipindah ke belakang; yang lain (kecil, ukuran belum diketahui, atau dari sumber lain) tetap di depan.
     * Urutan asli dijaga di dalam tiap kelompok ([sortedBy] stabil). Hanya mengubah urutan, bukan nama atau isi daftar.
     */
    fun <T> smallFirst(list: List<T>, file: (T) -> RemoteFile): List<T> =
        list.sortedBy { x ->
            val f = file(x)
            if (f.source == Sources.DEFAULT_ID && isLimitedSize(f.size, f.sizeUnknown)) 1 else 0
        }

    /**
     * Penilaian sesaat. [throttleable]: sumbernya TeraBox (Drive tidak kena batas ini). Belum dihaluskan: pakai [Detector]
     * supaya hasilnya tidak berkedip.
     */
    fun raw(throttleable: Boolean, fileTotal: Long, fileBytes: Long, speedBps: Long): Slow {
        if (speedBps <= 0L || fileBytes < MIN_FILE_BYTES) return Slow.NONE
        if (throttleable && fileTotal >= LIMIT_BYTES) {
            return if (speedBps < SERVER_CEILING_BPS) Slow.SERVER else Slow.NONE
        }
        return if (speedBps < NETWORK_CEILING_BPS) Slow.NETWORK else Slow.NONE
    }

    /** Menahan perubahan status sampai bertahan [HOLD_MS]. Satu per unduhan. */
    class Detector {
        private var shown = Slow.NONE
        private var candidate = Slow.NONE
        private var since = 0L

        fun update(raw: Slow, nowMs: Long): Slow {
            if (raw == shown) {
                candidate = raw
                return shown
            }
            if (raw != candidate) {
                candidate = raw
                since = nowMs
                return shown
            }
            if (nowMs - since >= HOLD_MS) shown = raw
            return shown
        }
    }
}
