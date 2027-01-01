package app.dumulbungkus.download

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.SeekableByteChannel
import java.io.InputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

/** Hasil membaca daftar isi zip lewat central directory (tanpa mengekstrak apa pun). */
sealed interface ZipRead {
    /**
     * Zip selesai ditulis: nama tiap entry (path di dalam zip) dan ukuran aslinya (-1 = tidak diketahui). [report] =
     * letak entry laporan file gagal ([REPORT_NAME]) kalau ada dan bisa dibaca; ada tidaknya entry itu
     * sendiri bisa dilihat dari [entries].
     * [records] = jumlah catatan di central directory. [entries] berupa peta per nama, jadi nama kembar menyusut jadi satu;
     * pembanding jumlah entry (mis. [Integrity]) memakai [records], bukan entries.size (v0.36.164).
     */
    class Listing(val entries: Map<String, Long>, val report: ZipReport? = null, val records: Int = entries.size) : ZipRead

    /** Tidak ada penutup zip (EOCD): zip belum selesai ditulis atau terpotong. */
    object Unfinished : ZipRead

    /** Penutup ada tapi daftarnya tidak bisa dibaca (Zip64, rusak, terlalu besar). */
    object Unreadable : ZipRead

    /** Bukan zip (tidak diawali tanda PK). */
    object NotZip : ZipRead
}

/** Letak entry laporan gagal di dalam zip: offset header lokal, ukuran data tersimpan, dan metode (0 = simpan, 8 = deflate). */
class ZipReport(val offset: Long, val size: Long, val method: Int)

/**
 * Membaca nama dan ukuran semua entry zip dari central directory di ujung file. Zip yang belum selesai ditulis
 * tidak punya central directory, jadi hasilnya [ZipRead.Unfinished]. Hanya JDK, tanpa Android.
 */
object ZipDirectory {

    /** Nama entry laporan file gagal; satu-satunya sumber, dipakai juga oleh [ZipDownloader.FAIL_REPORT]. */
    const val REPORT_NAME = "_gagal.txt"
    private const val EOCD_SIG = 0x06054b50
    private const val CEN_SIG = 0x02014b50
    private const val LOC_SIG = 0x04034b50
    private const val MAX_REPORT = 64 * 1024 // laporan gagal yang lebih besar dari ini tidak dibaca (jumlahnya dianggap tidak diketahui)
    private const val EOCD_MIN = 22
    private const val MAX_TAIL = 0xFFFF + EOCD_MIN // penutup + komentar terpanjang
    private const val MAX_CEN = 32L * 1024 * 1024
    private const val U32_MAX = 0xFFFFFFFFL

    /** [maxCen] = batas ukuran daftar entry yang dimuat ke memori; lebih besar dari itu = [ZipRead.Unreadable]. */
    fun read(ch: SeekableByteChannel, maxCen: Long = MAX_CEN): ZipRead {
        val size = ch.size()
        if (size == 0L) return ZipRead.Unfinished
        if (size < 4L) return ZipRead.NotZip
        val head = readAt(ch, 0L, 2) ?: return ZipRead.Unreadable
        if (head.get(0) != 0x50.toByte() || head.get(1) != 0x4B.toByte()) return ZipRead.NotZip

        val tailLen = minOf(size, MAX_TAIL.toLong()).toInt()
        if (tailLen < EOCD_MIN) return ZipRead.Unfinished
        val tail = readAt(ch, size - tailLen, tailLen) ?: return ZipRead.Unreadable
        // v0.36.122: penutup palsu di dalam komentar (panjang komentarnya pas sampai ujung) tidak boleh mengalahkan yang asli.
        // Dari ujung: ambil penutup pertama yang daftarnya masuk akal (central directory berhenti sebelum penutup dan diawali
        // tanda entry); kalau tidak ada yang masuk akal, pakai kandidat terakhir seperti dulu (hasilnya Unreadable, bukan Unfinished).
        var at = -1
        var firstCandidate = -1
        val tailStart = size - tailLen
        var i = tailLen - EOCD_MIN
        while (i >= 0) {
            // penutup yang sah: tanda cocok dan panjang komentarnya pas sampai ujung file
            if (tail.getInt(i) == EOCD_SIG && i + EOCD_MIN + (tail.getShort(i + 20).toInt() and 0xFFFF) == tailLen) {
                if (firstCandidate < 0) firstCandidate = i
                if (plausible(ch, tail, i, tailStart + i)) {
                    at = i
                    break
                }
            }
            i--
        }
        if (at < 0) at = firstCandidate
        if (at < 0) return ZipRead.Unfinished

        val count = tail.getShort(at + 10).toInt() and 0xFFFF
        val cenSize = tail.getInt(at + 12).toLong() and U32_MAX
        val cenOff = tail.getInt(at + 16).toLong() and U32_MAX
        if (count == 0xFFFF || cenSize == U32_MAX || cenOff == U32_MAX) return ZipRead.Unreadable // Zip64
        if (cenSize > maxCen || cenOff + cenSize > size) return ZipRead.Unreadable
        if (count == 0) return ZipRead.Listing(emptyMap())

        val cen = readAt(ch, cenOff, cenSize.toInt()) ?: return ZipRead.Unreadable
        val entries = LinkedHashMap<String, Long>(count * 2)
        var report: ZipReport? = null
        var p = 0
        for (n in 0 until count) {
            if (p + 46 > cen.limit() || cen.getInt(p) != CEN_SIG) return ZipRead.Unreadable
            var raw = cen.getInt(p + 24).toLong() and U32_MAX
            var comp = cen.getInt(p + 20).toLong() and U32_MAX
            var off = cen.getInt(p + 42).toLong() and U32_MAX
            val nameLen = cen.getShort(p + 28).toInt() and 0xFFFF
            val extraLen = cen.getShort(p + 30).toInt() and 0xFFFF
            val commentLen = cen.getShort(p + 32).toInt() and 0xFFFF
            if (p + 46 + nameLen + extraLen > cen.limit()) return ZipRead.Unreadable
            val nameBytes = ByteArray(nameLen)
            for (k in 0 until nameLen) nameBytes[k] = cen.get(p + 46 + k)
            val name = String(nameBytes, Charsets.UTF_8)
            // v0.36.562 (low7): kolom jenuh 0xFFFFFFFF = nilai aslinya di extra zip64 (0x0001), urutannya ukuran asli,
            // ukuran tersimpan, offset, disk — hanya untuk kolom yang jenuh. Tanpa ini entry > 4 GB terbaca -1 dan
            // dulu dianggap cocok ukuran apa pun oleh matched().
            if (raw == U32_MAX || comp == U32_MAX || off == U32_MAX) {
                var q = p + 46 + nameLen
                val qEnd = q + extraLen
                while (q + 4 <= qEnd) {
                    val id = cen.getShort(q).toInt() and 0xFFFF
                    val len = cen.getShort(q + 2).toInt() and 0xFFFF
                    if (q + 4 + len > qEnd) break
                    if (id == 0x0001) {
                        var r = q + 4
                        val rEnd = r + len
                        fun take(): Long? = if (r + 8 <= rEnd) cen.getLong(r).also { r += 8 } else null
                        if (raw == U32_MAX) raw = take() ?: raw
                        if (comp == U32_MAX) comp = take() ?: comp
                        if (off == U32_MAX) off = take() ?: off
                    }
                    q += 4 + len
                }
            }
            entries[name] = if (raw == U32_MAX) -1L else raw
            if (name == REPORT_NAME && comp != U32_MAX && off != U32_MAX) {
                report = ZipReport(off, comp, cen.getShort(p + 10).toInt() and 0xFFFF)
            }
            p += 46 + nameLen + extraLen + commentLen
        }
        return ZipRead.Listing(entries, report, count)
    }

    /** Penutup di [at] (offset [eocdPos] di berkas) menunjuk central directory yang mungkin: berhenti sebelum penutup dan diawali tanda entry. */
    private fun plausible(ch: SeekableByteChannel, tail: ByteBuffer, at: Int, eocdPos: Long): Boolean {
        val count = tail.getShort(at + 10).toInt() and 0xFFFF
        val cenSize = tail.getInt(at + 12).toLong() and U32_MAX
        val cenOff = tail.getInt(at + 16).toLong() and U32_MAX
        if (count == 0xFFFF || cenSize == U32_MAX || cenOff == U32_MAX) return true // Zip64: dinilai Unreadable di pemanggil
        if (cenOff + cenSize > eocdPos) return false
        if (count == 0) return cenSize == 0L
        val sig: ByteBuffer? = try {
            readAt(ch, cenOff, 4)
        } catch (_: Exception) {
            null
        }
        return sig != null && sig.getInt(0) == CEN_SIG
    }

    /**
     * Berapa file yang tercatat gagal di `_gagal.txt` (satu baris per file setelah baris judul), atau -1 kalau tidak
     * ada laporan, terlalu besar, atau tidak terbaca. Hanya membaca entry laporan itu (di dekat ujung zip).
     */
    fun failedCount(ch: SeekableByteChannel, listing: ZipRead.Listing): Int {
        val r = listing.report ?: return -1
        if (r.size <= 0L || r.size > MAX_REPORT) return -1
        return try {
            val lh = readAt(ch, r.offset, 30) ?: return -1
            if (lh.getInt(0) != LOC_SIG) return -1
            val nameLen = lh.getShort(26).toInt() and 0xFFFF
            val extraLen = lh.getShort(28).toInt() and 0xFFFF
            val data = readAt(ch, r.offset + 30 + nameLen + extraLen, r.size.toInt()) ?: return -1
            val bytes = ByteArray(data.remaining())
            data.get(bytes)
            val text = when (r.method) {
                0 -> bytes
                8 -> inflate(bytes) ?: return -1
                else -> return -1
            }
            val lines = String(text, Charsets.UTF_8).split('\n').count { it.isNotBlank() }
            (lines - 1).coerceAtLeast(0)
        } catch (e: Exception) {
            -1
        }
    }

    private fun inflate(src: ByteArray): ByteArray? {
        val inf = Inflater(true)
        try {
            inf.setInput(src)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inf.finished()) {
                val n = inf.inflate(buf)
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) break
                out.write(buf, 0, n)
                if (out.size() > 1024 * 1024) return null
            }
            return if (inf.finished()) out.toByteArray() else null
        } finally {
            inf.end()
        }
    }

    /**
     * Berapa dari [expected] (nama, ukuran; ukuran <= 0 = tidak diketahui) yang ada di [listing] dengan nama sama dan,
     * kalau ukuran harapannya diketahui, ukuran di zip sama persis. v0.36.562 (low7): ukuran zip yang tidak diketahui
     * (-1, zip64 tanpa extra terbaca) tidak lagi dianggap cocok — dulu entry korup/zip64 ukuran apa pun lolos "lengkap".
     */
    fun matched(listing: ZipRead.Listing, expected: List<Pair<String, Long>>): Int {
        var n = 0
        for ((name, size) in expected) {
            val have = listing.entries[name] ?: continue
            // v0.36.581: -2 = ukuran tidak diketahui tapi wajib ada isinya (HLS/DASH); entry 0 byte atau
            // ukuran zip yang tidak diketahui (-1) tidak pernah cocok untuk harapan itu
            if (have >= 0L && (size == -1L || (size == -2L && have > 0L) || have == size)) n++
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

/**
 * v0.36.814: vonis murni zip hasil dari daftar isi + CRC, tanpa metadata ukuran penyedia.
 * Metadata SIZE dokumen SAF yang baru dibuat/diganti bisa basi 0/null sesudah byte tertulis;
 * yang membuktikan zip bukan kosong adalah central directory berisi entry rencana dan CRC utuh.
 * Null = terbukti; selain itu alasan teknis singkat untuk detail kartu gagal.
 */
object ZipFreshProof {
    fun reason(read: ZipRead, expected: List<Pair<String, Long>>, zipOk: () -> Boolean): String? {
        // v0.36.815: nama varian ditulis eksplisit; simpleName kelas kena obfuscation
        // R8 di APK rilis ("(c)"/"(d)") sehingga detail teknis tidak bisa dibaca.
        val listing = when (read) {
            is ZipRead.Listing -> read
            ZipRead.Unfinished -> return "penutup zip belum terbaca"
            ZipRead.Unreadable -> return "daftar isi zip rusak atau zip64"
            ZipRead.NotZip -> return "hasil bukan zip"
        }
        if (listing.entries.isEmpty()) return "zip hasil kosong"
        val matched = ZipDirectory.matched(listing, expected)
        if (matched != expected.size) {
            val miss = expected.firstOrNull { (name, size) ->
                val have = listing.entries[name]
                have == null || have < 0L || !(size == -1L || (size == -2L && have > 0L) || have == size)
            }
            return if (miss == null) {
                "entry rencana tidak cocok $matched/${expected.size}"
            } else {
                "entry rencana tidak cocok $matched/${expected.size}: ${miss.first} harap ${miss.second} ada ${listing.entries[miss.first]}"
            }
        }
        return if (zipOk()) null else "CRC/struktur zip tidak terbukti"
    }

    /**
     * Bukti cadangan lewat aliran berurutan (v0.36.815): descriptor SAF bisa
     * melaporkan ukuran channel basi sehingga central directory di ujung zip
     * tidak ketemu walau byte-nya utuh dan zip bisa dibuka app lain. Aliran
     * tidak butuh ukuran/posisi: tiap entry dibaca sampai habis (CRC dicek
     * ZipInputStream) dan ukurannya dihitung dari byte yang benar-benar lewat.
     * Null = terbukti; selain itu alasan.
     */
    fun streamReason(input: InputStream, expected: List<Pair<String, Long>>): String? {
        val entries = LinkedHashMap<String, Long>()
        ZipInputStream(input).use { zin ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val entry = zin.nextEntry ?: break
                var size = 0L
                while (true) {
                    val n = zin.read(buf)
                    if (n < 0) break
                    size += n
                }
                entries[entry.name] = size
                zin.closeEntry()
            }
        }
        if (entries.isEmpty()) return "zip hasil kosong"
        return reason(ZipRead.Listing(entries), expected) { true }
    }

    /**
     * Loop buka-ulang descriptor, dipisah murni supaya nilai suksesnya teruji: [check]
     * mengembalikan null = terbukti dan harus keluar sebagai null, bukan ditangkap elvis
     * pembungkus jadi alasan gagal. Alasan terakhir dikembalikan kalau semua percobaan gagal.
     */
    fun retry(attempts: Int = 3, sleep: () -> Unit = {}, check: () -> String?): String? {
        var reason = "zip hasil tidak terbaca"
        repeat(attempts.coerceAtLeast(1)) { attempt ->
            reason = check() ?: return null
            if (attempt < attempts - 1) sleep()
        }
        return reason
    }
}
