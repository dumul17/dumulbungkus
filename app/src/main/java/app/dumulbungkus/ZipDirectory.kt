package app.dumulbungkus

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel

/** Hasil membaca daftar isi zip lewat central directory (tanpa mengekstrak apa pun). */
sealed interface ZipRead {
    /** Zip selesai ditulis: nama tiap entry (path di dalam zip) dan ukuran aslinya (-1 = tidak diketahui). */
    class Listing(val entries: Map<String, Long>) : ZipRead

    /** Tidak ada penutup zip (EOCD): zip belum selesai ditulis atau terpotong. */
    object Unfinished : ZipRead

    /** Penutup ada tapi daftarnya tidak bisa dibaca (Zip64, rusak, terlalu besar). */
    object Unreadable : ZipRead

    /** Bukan zip (tidak diawali tanda PK). */
    object NotZip : ZipRead
}

/**
 * Membaca nama dan ukuran semua entry zip dari central directory di ujung file. Zip yang belum selesai ditulis
 * tidak punya central directory, jadi hasilnya [ZipRead.Unfinished]. Hanya JDK, tanpa Android.
 */
object ZipDirectory {
    private const val EOCD_SIG = 0x06054b50
    private const val CEN_SIG = 0x02014b50
    private const val EOCD_MIN = 22
    private const val MAX_TAIL = 0xFFFF + EOCD_MIN // penutup + komentar terpanjang
    private const val MAX_CEN = 32L * 1024 * 1024
    private const val U32_MAX = 0xFFFFFFFFL

    fun read(ch: SeekableByteChannel): ZipRead {
        val size = ch.size()
        if (size == 0L) return ZipRead.Unfinished
        if (size < 4L) return ZipRead.NotZip
        val head = readAt(ch, 0L, 2) ?: return ZipRead.Unreadable
        if (head.get(0) != 0x50.toByte() || head.get(1) != 0x4B.toByte()) return ZipRead.NotZip

        val tailLen = minOf(size, MAX_TAIL.toLong()).toInt()
        if (tailLen < EOCD_MIN) return ZipRead.Unfinished
        val tail = readAt(ch, size - tailLen, tailLen) ?: return ZipRead.Unreadable
        var at = -1
        var i = tailLen - EOCD_MIN
        while (i >= 0) {
            // penutup yang sah: tanda cocok dan panjang komentarnya pas sampai ujung file
            if (tail.getInt(i) == EOCD_SIG && i + EOCD_MIN + (tail.getShort(i + 20).toInt() and 0xFFFF) == tailLen) {
                at = i
                break
            }
            i--
        }
        if (at < 0) return ZipRead.Unfinished

        val count = tail.getShort(at + 10).toInt() and 0xFFFF
        val cenSize = tail.getInt(at + 12).toLong() and U32_MAX
        val cenOff = tail.getInt(at + 16).toLong() and U32_MAX
        if (count == 0xFFFF || cenSize == U32_MAX || cenOff == U32_MAX) return ZipRead.Unreadable // Zip64
        if (cenSize > MAX_CEN || cenOff + cenSize > size) return ZipRead.Unreadable
        if (count == 0) return ZipRead.Listing(emptyMap())

        val cen = readAt(ch, cenOff, cenSize.toInt()) ?: return ZipRead.Unreadable
        val entries = LinkedHashMap<String, Long>(count * 2)
        var p = 0
        for (n in 0 until count) {
            if (p + 46 > cen.limit() || cen.getInt(p) != CEN_SIG) return ZipRead.Unreadable
            val raw = cen.getInt(p + 24).toLong() and U32_MAX
            val nameLen = cen.getShort(p + 28).toInt() and 0xFFFF
            val extraLen = cen.getShort(p + 30).toInt() and 0xFFFF
            val commentLen = cen.getShort(p + 32).toInt() and 0xFFFF
            if (p + 46 + nameLen > cen.limit()) return ZipRead.Unreadable
            val nameBytes = ByteArray(nameLen)
            for (k in 0 until nameLen) nameBytes[k] = cen.get(p + 46 + k)
            entries[String(nameBytes, Charsets.UTF_8)] = if (raw == U32_MAX) -1L else raw
            p += 46 + nameLen + extraLen + commentLen
        }
        return ZipRead.Listing(entries)
    }

    /**
     * Berapa dari [expected] (nama, ukuran; ukuran <= 0 = tidak diketahui) yang ada di [listing] dengan nama sama dan,
     * kalau kedua ukurannya diketahui, ukuran sama.
     */
    fun matched(listing: ZipRead.Listing, expected: List<Pair<String, Long>>): Int {
        var n = 0
        for ((name, size) in expected) {
            val have = listing.entries[name] ?: continue
            if (size <= 0L || have < 0L || have == size) n++
        }
        return n
    }

    private fun readAt(ch: SeekableByteChannel, pos: Long, len: Int): ByteBuffer? {
        val b = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        ch.position(pos)
        while (b.hasRemaining()) {
            if (ch.read(b) < 0) return null
        }
        b.flip()
        return b
    }
}
