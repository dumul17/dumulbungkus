package app.dumulbungkus.download

import java.io.EOFException
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.channels.Channels
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest
import java.util.zip.ZipException
import java.util.zip.ZipInputStream

/** Alasan sebuah zip dinilai bermasalah. Teksnya dipilih oleh layar, bukan di sini (hanya JDK). */
enum class ZipWhy {
    /** CRC32 sebuah entry tidak cocok dengan yang tercatat di zip: isinya berubah atau rusak. */
    CRC,

    /** Berkas berhenti di tengah entry. */
    TRUNCATED,

    /** Semua entry yang ada utuh, tapi penutup zip (central directory) tidak ada: zip belum selesai ditulis. */
    NO_END,

    /** Jumlah entry yang terbaca beda dengan daftar di penutup zip. */
    COUNT,

    /** Bukan zip (tidak diawali tanda PK). */
    NOT_ZIP,

    /** Isi entry tidak bisa diurai (data kompresi rusak, ukuran tidak cocok). */
    OTHER,
}

/** Hasil memeriksa satu zip. */
sealed interface ZipCheck {
    /** Semua entry terbaca habis dan CRC32 tiap entry cocok. [entries] = jumlah entry. */
    class Ok(val entries: Int) : ZipCheck

    /** [entries] = jumlah entry yang beres sebelum masalah; [name] = entry bermasalah (null = masalah di struktur zip). */
    class Bad(val entries: Int, val name: String?, val why: ZipWhy, val detail: String = "") : ZipCheck

    /** Tidak bisa dinilai (mis. entry tanpa kompresi dengan data descriptor dari alat lain). Bukan berarti rusak. */
    class Skipped(val detail: String) : ZipCheck
}

/** Hasil satu kali baca seluruh berkas: [bytes] yang terbaca, [sha256] (hex huruf kecil), [zip] (null = bukan pemeriksaan zip). */
class FileCheck(val bytes: Long, val sha256: String, val zip: ZipCheck?)

/**
 * v0.36.123: pemeriksaan keutuhan berkas tanpa library tambahan. Satu kali baca menghasilkan SHA-256 seluruh berkas
 * dan, untuk zip, pemeriksaan CRC32 tiap entry (java.util.zip memeriksanya sendiri di akhir tiap entry) ditambah
 * pengecekan penutup zip lewat [ZipDirectory]. Hanya JDK, tanpa Android.
 */
object Integrity {
    private const val BUF = 64 * 1024

    /** SHA-256 saja, dari aliran biasa (berkas bukan zip, atau penyedia berkas yang tidak bisa di-seek). [onBytes] = jumlah byte terbaca sejauh ini. */
    fun hashOnly(input: InputStream, onBytes: (Long) -> Unit = {}): FileCheck {
        val md = MessageDigest.getInstance("SHA-256")
        val tee = Tee(input, md, onBytes)
        drain(tee)
        return FileCheck(tee.count, hex(md.digest()), null)
    }

    /**
     * SHA-256 seluruh berkas + (kalau [isZip]) pemeriksaan zip. Dibaca satu kali dari awal sampai akhir.
     * [onBytes] boleh melempar (mis. CancellationException) untuk menghentikan pembacaan.
     */
    fun check(ch: SeekableByteChannel, isZip: Boolean, onBytes: (Long) -> Unit = {}): FileCheck {
        val (listed, pre) = if (isZip) listingOf(ch) else -1 to null
        ch.position(0L)

        val md = MessageDigest.getInstance("SHA-256")
        val tee = Tee(Channels.newInputStream(ch), md, onBytes)
        val zip = if (isZip) verdict(tee, listed, pre) else null
        drain(tee) // sisa berkas (penutup zip dan seterusnya) tetap masuk hash
        return FileCheck(tee.count, hex(md.digest()), zip)
    }

    /**
     * v0.36.562 (low7): isi zip benar-benar utuh — semua entry terbaca habis, CRC32 tiap entry cocok, penutup ada, dan
     * jumlah entry sama dengan central directory. Tanpa SHA-256 (gerbang "sudah lengkap" tidak butuh hash). Skipped
     * (tidak bisa dinilai) = false: yang tidak terbukti utuh tidak dinyatakan lengkap. Membaca seluruh berkas; thread IO.
     */
    fun zipOk(ch: SeekableByteChannel): Boolean {
        val (listed, pre) = listingOf(ch)
        ch.position(0L)
        return verdict(Channels.newInputStream(ch), listed, pre) is ZipCheck.Ok
    }

    /** Jumlah entry menurut central directory (-1 = tidak ada pembanding) + masalah struktur yang sudah ketahuan dari ujung berkas. */
    private fun listingOf(ch: SeekableByteChannel): Pair<Int, ZipCheck.Bad?> =
        when (val r = ZipDirectory.read(ch)) {
            is ZipRead.Listing -> r.records to null // bukan entries.size: nama kembar menyusut di peta (v0.36.164)
            is ZipRead.Unfinished -> -1 to ZipCheck.Bad(0, null, ZipWhy.NO_END)
            is ZipRead.NotZip -> -1 to ZipCheck.Bad(0, null, ZipWhy.NOT_ZIP)
            is ZipRead.Unreadable -> -1 to null // Zip64 atau daftar terlalu besar: tetap dialirkan, hanya tanpa pembanding jumlah
        }

    private fun verdict(input: InputStream, listed: Int, pre: ZipCheck.Bad?): ZipCheck {
        if (pre?.why == ZipWhy.NOT_ZIP) return pre
        val (count, failure) = scanZip(input)
        return when {
            failure is ZipCheck.Bad -> failure // CRC atau potongan: paling spesifik, menang
            pre != null -> ZipCheck.Bad(count, null, ZipWhy.NO_END)
            failure != null -> failure // Skipped
            listed >= 0 && listed != count -> ZipCheck.Bad(count, null, ZipWhy.COUNT, "$listed/$count")
            else -> ZipCheck.Ok(count)
        }
    }

    /** Membaca habis semua entry. Hasil: jumlah entry yang beres, dan masalah pertama (null = tidak ada). */
    private fun scanZip(input: InputStream): Pair<Int, ZipCheck?> {
        var done = 0
        var cur: String? = null
        val buf = ByteArray(BUF)
        // ZipInputStream ditutup supaya Inflater-nya dilepas, tapi tidak boleh menutup [input]: sisa berkas masih dibaca untuk hash
        val z = ZipInputStream(object : FilterInputStream(input) {
            override fun close() {}
        })
        try {
            while (true) {
                val e = z.nextEntry ?: break
                cur = e.name
                while (z.read(buf) >= 0) { /* CRC32 dicek ZipInputStream saat entry habis */ }
                done++
                cur = null
            }
            return done to null
        } catch (x: ZipException) {
            val m = x.message.orEmpty()
            val r: ZipCheck = when {
                m.contains("CRC", ignoreCase = true) -> ZipCheck.Bad(done, cur, ZipWhy.CRC, m)
                m.contains("EXT descriptor") -> ZipCheck.Skipped(m)
                else -> ZipCheck.Bad(done, cur, ZipWhy.OTHER, m)
            }
            return done to r
        } catch (x: EOFException) {
            return done to ZipCheck.Bad(done, cur, ZipWhy.TRUNCATED, x.message.orEmpty())
        } catch (x: IllegalArgumentException) {
            // nama entry yang bukan UTF-8 sah
            return done to ZipCheck.Bad(done, cur, ZipWhy.OTHER, x.message.orEmpty())
        } finally {
            z.close()
        }
        // IOException lain (penyimpanan gagal dibaca) sengaja dilempar ke atas: itu bukan "zip rusak"
    }

    private fun drain(input: InputStream) {
        val buf = ByteArray(BUF)
        while (input.read(buf) >= 0) { /* hanya untuk menghitung hash */ }
    }

    fun hex(b: ByteArray): String {
        val d = "0123456789abcdef"
        val sb = StringBuilder(b.size * 2)
        for (x in b) {
            val v = x.toInt() and 0xFF
            sb.append(d[v ushr 4]).append(d[v and 0x0F])
        }
        return sb.toString()
    }

    /** Bentuk baku hash tempelan: huruf kecil, tanpa spasi/titik dua, tanpa awalan "sha256:". */
    fun normalizeHash(s: String): String =
        s.trim().lowercase().removePrefix("sha256:").filter { !it.isWhitespace() && it != ':' }

    /** Tampak seperti SHA-256 (64 digit heksadesimal)? Dipakai untuk membedakan "beda hash" dari "salah tempel". */
    fun looksLikeSha256(s: String): Boolean {
        val n = normalizeHash(s)
        return n.length == 64 && n.all { it in '0'..'9' || it in 'a'..'f' }
    }

    /** Hash tempelan [pasted] sama dengan [actual] (hex dari [check])? Abaikan huruf besar, spasi, dan awalan. */
    fun sameHash(actual: String, pasted: String): Boolean = normalizeHash(pasted) == actual.lowercase()

    /** Meneruskan bacaan ke [md] dan menghitung byte. Semua jalur baca lewat sini, jadi hash tidak bolong. */
    private class Tee(input: InputStream, private val md: MessageDigest, private val onBytes: (Long) -> Unit) : FilterInputStream(input) {
        var count = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b >= 0) {
                md.update(b.toByte())
                count++
                onBytes(count)
            }
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val r = super.read(b, off, len)
            if (r > 0) {
                md.update(b, off, r)
                count += r
                onBytes(count)
            }
            return r
        }

        override fun skip(n: Long): Long {
            // lompat tanpa membaca akan membolongi hash: baca dan buang
            if (n <= 0L) return 0L
            val tmp = ByteArray(minOf(n, BUF.toLong()).toInt())
            val r = read(tmp, 0, tmp.size)
            return if (r > 0) r.toLong() else 0L
        }

        override fun markSupported(): Boolean = false
    }
}
