package app.dumulbungkus.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.36.699: log debug yang aman dibagikan. Satu pintu pencatat, ring buffer memori saja
 * (hilang saat proses mati, tidak ditulis ke disk), kolom daftar putih per kejadian:
 * waktu, kategori, host domain terdaftar, jenis, status, ukuran, durasi. URL lengkap,
 * path, query, cookie, header, token, nama berkas, dan isi vault tidak punya jalan masuk:
 * pemanggil hanya bisa memberi kolom di bawah, bukan string bebas.
 */
object CatatanDebug {
    enum class Kategori { UNDUHAN, EXTRACT, BROWSER, ADBLOCK, VAULT, APP }

    class Kejadian(
        val waktu: Long,
        val kategori: Kategori,
        val host: String,
        val jenis: String,
        val status: Int,
        val ukuran: Long,
        val durasiMs: Long,
    )

    private const val MAKS = 200
    private val JENIS_AMAN = Regex("[A-Za-z0-9_.-]{1,40}")
    private val antre = ArrayDeque<Kejadian>()

    @Synchronized
    fun catat(
        kategori: Kategori,
        jenis: String,
        hostMentah: String = "",
        status: Int = 0,
        ukuran: Long = -1,
        durasiMs: Long = -1,
        waktu: Long = System.currentTimeMillis(),
    ) {
        val host = if (hostMentah.isBlank()) "" else Site.of(hostMentah.substringBefore('/').substringBefore(':'))
        antre.addLast(
            Kejadian(
                waktu, kategori, host,
                if (JENIS_AMAN.matches(jenis)) jenis else "lain",
                status, ukuran, durasiMs,
            )
        )
        while (antre.size > MAKS) antre.removeFirst()
    }

    @Synchronized
    fun jumlah(): Int = antre.size

    @Synchronized
    fun hapus() = antre.clear()

    @Synchronized
    fun teks(): String {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return antre.joinToString("\n") { k ->
            buildString {
                append(fmt.format(Date(k.waktu))).append(' ').append(k.kategori.name).append(' ').append(k.jenis)
                if (k.host.isNotEmpty()) append(" host=").append(k.host)
                if (k.status != 0) append(" status=").append(k.status)
                if (k.ukuran >= 0) append(" ukuran=").append(k.ukuran)
                if (k.durasiMs >= 0) append(" durasiMs=").append(k.durasiMs)
            }
        }
    }
}
