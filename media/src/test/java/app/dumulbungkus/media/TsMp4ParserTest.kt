package app.dumulbungkus.media

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.nio.file.Files

/**
 * v0.36.121: [TsMp4] — pemisah TS (PAT/PMT/PES, ADTS, Annex B) dan penulis MP4 (ftyp/moov/mdat).
 * Fixture TS dibangun programatis per byte; hasil MP4 dibaca lagi dengan parser kotak kecil di bawah,
 * jadi yang diuji perilaku ujung-ke-ujung `convert()`, bukan sekadar tidak crash.
 * Tiga fungsi murni diuji langsung: `signed33`, `nextStart`, `spsSize` (makanya ketiganya internal).
 * Jalur co64/mdat largesize (>4 GiB) tidak terjangkau dari test ini; yang teruji jalur stco/ukuran 32 bit
 * yang berbagi kode yang sama kecuali lebar offset dan nama kotak.
 */
class TsMp4ParserTest {

    // ---------- helper byte ----------

    private fun bytes(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }

    private fun gabung(vararg bagian: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        for (b in bagian) o.write(b)
        return o.toByteArray()
    }

    private fun u32be(v: Long): ByteArray =
        bytes((v shr 24).toInt(), (v shr 16).toInt(), (v shr 8).toInt(), v.toInt())

    // ---------- fixture TS ----------

    private val pmtPid = 0x1000
    private val vPid = 0x101
    private val aPid = 0x102

    /** Satu paket TS 188 byte; payload pendek diisi adaptation field stuffing supaya isi persis. */
    private fun tsPacket(pid: Int, pusi: Boolean, payload: ByteArray, tei: Boolean = false): ByteArray {
        require(payload.size <= 184)
        val o = ByteArrayOutputStream()
        val afc = if (payload.size == 184) 1 else 3
        o.write(bytes(0x47, (if (tei) 0x80 else 0) or (if (pusi) 0x40 else 0) or (pid shr 8), pid, afc shl 4))
        if (afc == 3) {
            val afl = 183 - payload.size
            o.write(afl)
            if (afl >= 1) {
                o.write(0)
                repeat(afl - 1) { o.write(0xFF) }
            }
        }
        o.write(payload)
        return o.toByteArray()
    }

    /** Paket mentah untuk afc aneh (0/2, adaptation field memenuhi paket, dsb); [isi] di-pad 0xFF sampai 188. */
    private fun paketMentah(pid: Int, pusi: Boolean, afc: Int, isi: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        o.write(bytes(0x47, (if (pusi) 0x40 else 0) or (pid shr 8), pid, afc shl 4))
        o.write(isi)
        repeat(188 - o.size()) { o.write(0xFF) }
        return o.toByteArray()
    }

    private fun patPayload(programs: List<Pair<Int, Int>>, pointer: Int = 0): ByteArray {
        val secLen = 9 + 4 * programs.size
        val o = ByteArrayOutputStream()
        o.write(pointer)
        repeat(pointer) { o.write(0xFF) }
        o.write(bytes(0x00, 0xB0 or (secLen shr 8), secLen, 0, 1, 0xC1, 0, 0))
        for ((prog, pid) in programs) o.write(bytes(prog shr 8, prog, 0xE0 or (pid shr 8), pid))
        o.write(ByteArray(4)) // CRC, tidak dicek parser
        return o.toByteArray()
    }

    private fun pmtPayload(
        streams: List<Triple<Int, Int, ByteArray>>,
        pil: ByteArray = ByteArray(0),
        pointer: Int = 0,
        secLenOverride: Int? = null,
    ): ByteArray {
        val secLen = secLenOverride ?: (9 + pil.size + streams.sumOf { 5 + it.third.size } + 4)
        val o = ByteArrayOutputStream()
        o.write(pointer)
        repeat(pointer) { o.write(0xFF) }
        o.write(
            bytes(
                0x02, 0xB0 or (secLen shr 8), secLen, 0, 1, 0xC1, 0, 0,
                0xE0 or (vPid shr 8), vPid, 0xF0 or (pil.size shr 8), pil.size,
            ),
        )
        o.write(pil)
        for ((type, pid, desc) in streams) {
            o.write(bytes(type, 0xE0 or (pid shr 8), pid, 0xF0 or (desc.size shr 8), desc.size))
            o.write(desc)
        }
        o.write(ByteArray(4))
        return o.toByteArray()
    }

    private fun paketPat(programs: List<Pair<Int, Int>> = listOf(1 to pmtPid), pointer: Int = 0): ByteArray =
        tsPacket(0, true, patPayload(programs, pointer))

    private fun paketPmt(
        streams: List<Triple<Int, Int, ByteArray>> = listOf(
            Triple(0x1B, vPid, ByteArray(0)), // H.264
            Triple(0x0F, aPid, ByteArray(0)), // AAC ADTS
        ),
        pil: ByteArray = ByteArray(0),
        pointer: Int = 0,
    ): ByteArray = tsPacket(pmtPid, true, pmtPayload(streams, pil, pointer))

    /** Timestamp 33 bit dalam 5 byte format PES. */
    private fun ts5(prefix: Int, v: Long): ByteArray = bytes(
        (prefix shl 4) or (((v shr 30).toInt() and 7) shl 1) or 1,
        (v shr 22).toInt(),
        (((v shr 15).toInt() and 0x7F) shl 1) or 1,
        (v shr 7).toInt(),
        ((v.toInt() and 0x7F) shl 1) or 1,
    )

    private fun pesPackets(
        pid: Int,
        streamId: Int,
        pts: Long?,
        dts: Long?,
        es: ByteArray,
        flagsOverride: Int? = null,
        hdlOverride: Int? = null,
        lengthOverride: Int? = null,
    ): ByteArray {
        val flags = flagsOverride ?: when {
            pts != null && dts != null -> 3
            pts != null -> 2
            else -> 0
        }
        val hdl = hdlOverride ?: when (flags) {
            3 -> 10
            2 -> 5
            else -> 0
        }
        val hdr = ByteArrayOutputStream()
        val len = lengthOverride ?: 0
        hdr.write(bytes(0, 0, 1, streamId, len shr 8, len, 0x80, flags shl 6, hdl))
        if (pts != null) hdr.write(ts5(if (flags == 3) 3 else 2, pts))
        if (dts != null) hdr.write(ts5(1, dts))
        val tsBytes = (if (pts != null) 5 else 0) + (if (dts != null) 5 else 0)
        if (hdl > tsBytes) hdr.write(ByteArray(hdl - tsBytes) { 0xFF.toByte() })
        val payload = hdr.toByteArray() + es
        val o = ByteArrayOutputStream()
        var off = 0
        var first = true
        while (off < payload.size) {
            val n = minOf(184, payload.size - off)
            o.write(tsPacket(pid, first, payload.copyOfRange(off, off + n)))
            first = false
            off += n
        }
        return o.toByteArray()
    }

    private fun videoPes(pts: Long?, dts: Long?, es: ByteArray): ByteArray =
        pesPackets(vPid, 0xE0, pts, dts, es)

    /** PTS = DTS, kasus tanpa B-frame. */
    private fun videoPes(t: Long, es: ByteArray): ByteArray = videoPes(t, t, es)

    private fun audioPes(pts: Long?, es: ByteArray): ByteArray = pesPackets(aPid, 0xC0, pts, null, es)

    private fun tsDasar(vararg paket: ByteArray): ByteArray = gabung(paketPat(), paketPmt(), *paket)

    // ---------- fixture H.264 ----------

    private fun sc(four: Boolean = false): ByteArray = if (four) bytes(0, 0, 0, 1) else bytes(0, 0, 1)

    /** Isi NAL tanpa start code (header + payload). */
    private fun nalData(type: Int, payload: ByteArray): ByteArray = bytes(0x60 or type) + payload

    private fun nal(type: Int, payload: ByteArray, four: Boolean = false): ByteArray =
        sc(four) + nalData(type, payload)

    /** Sampel MP4 yang diharapkan: tiap NAL diberi awalan panjang 4 byte. */
    private fun sampel(vararg nals: ByteArray): ByteArray {
        val o = ByteArrayOutputStream()
        for (n in nals) {
            o.write(u32be(n.size.toLong()))
            o.write(n)
        }
        return o.toByteArray()
    }

    private class BitW {
        private val bits = mutableListOf<Int>()
        fun bit(v: Int) {
            bits.add(v and 1)
        }
        fun u(v: Int, n: Int) {
            for (i in n - 1 downTo 0) bit(v shr i)
        }
        fun ue(v: Int) {
            val c = v + 1
            var z = 0
            while ((1 shl (z + 1)) <= c) z++
            repeat(z) { bit(0) }
            u(c, z + 1)
        }
        fun se(v: Int) = ue(if (v <= 0) -2 * v else 2 * v - 1)
        fun rbsp(): ByteArray {
            bit(1) // rbsp_stop_one_bit
            while (bits.size % 8 != 0) bit(0)
            val o = ByteArray(bits.size / 8)
            for (i in bits.indices) {
                if (bits[i] == 1) o[i / 8] = (o[i / 8].toInt() or (1 shl (7 - i % 8))).toByte()
            }
            return o
        }
    }

    /** SPS utuh (termasuk header NAL 0x67 dan emulation prevention) dengan ukuran makroblok yang diminta. */
    private fun spsNal(
        profile: Int = 66,
        widthMbs: Int = 80,
        heightMap: Int = 45,
        fmo: Int = 1,
        crop: IntArray? = null,
        chroma: Int = 1,
        pocType: Int = 0,
        scaling: Boolean = false,
    ): ByteArray {
        val w = BitW()
        w.ue(0) // seq_parameter_set_id
        if (profile in intArrayOf(100, 110, 122, 244, 44, 83, 86, 118, 128, 138, 139, 134, 135)) {
            w.ue(chroma)
            if (chroma == 3) w.bit(0) // separate_colour_plane_flag
            w.ue(0) // bit_depth_luma_minus8
            w.ue(0) // bit_depth_chroma_minus8
            w.bit(0) // qpprime_y_zero_transform_bypass_flag
            w.bit(if (scaling) 1 else 0)
            if (scaling) {
                val lists = if (chroma != 3) 8 else 12
                for (i in 0 until lists) {
                    w.bit(1)
                    repeat(if (i < 6) 16 else 64) { w.se(0) }
                }
            }
        }
        w.ue(0) // log2_max_frame_num_minus4
        w.ue(pocType)
        when (pocType) {
            0 -> w.ue(0)
            1 -> {
                w.bit(0)
                w.se(0)
                w.se(-1)
                w.ue(2)
                w.se(1)
                w.se(-2)
            }
        }
        w.ue(1) // max_num_ref_frames
        w.bit(0) // gaps_in_frame_num_value_allowed_flag
        w.ue(widthMbs - 1)
        w.ue(heightMap - 1)
        w.bit(fmo)
        if (fmo == 0) w.bit(0) // mb_adaptive_frame_field_flag
        w.bit(1) // direct_8x8_inference_flag
        w.bit(if (crop != null) 1 else 0)
        crop?.forEach { w.ue(it) }
        w.bit(0) // vui_parameters_present_flag
        val o = ByteArrayOutputStream()
        o.write(bytes(0x67, profile, 0, 30))
        var zeros = 0
        for (b in w.rbsp()) {
            val v = b.toInt() and 0xFF
            if (zeros >= 2 && v <= 3) {
                o.write(3)
                zeros = 0
            }
            o.write(v)
            zeros = if (v == 0) zeros + 1 else 0
        }
        return o.toByteArray()
    }

    private val sps720: ByteArray = spsNal() // 1280x720 baseline
    private val ppsData: ByteArray = bytes(0x68, 0xCE, 0x38, 0x80)

    private fun esIdr(payload: ByteArray = bytes(0x88, 0x99, 0xAA, 0xBB)): ByteArray =
        gabung(sc(), sps720, sc(), ppsData, nal(5, payload))

    private fun esNonIdr(payload: ByteArray = bytes(0x11, 0x22)): ByteArray = nal(1, payload)

    // ---------- fixture ADTS ----------

    private fun adts(
        payload: ByteArray,
        freqIdx: Int = 4, // 44100
        chan: Int = 2,
        profile: Int = 1, // AAC LC (aObj = 2)
        crc: Boolean = false,
    ): ByteArray {
        val hdr = if (crc) 9 else 7
        val fl = hdr + payload.size
        val o = ByteArrayOutputStream()
        o.write(
            bytes(
                0xFF, 0xF0 or (if (crc) 0 else 1),
                (profile shl 6) or (freqIdx shl 2) or (chan shr 2),
                ((chan and 3) shl 6) or (fl shr 11),
                fl shr 3,
                ((fl and 7) shl 5) or 0x1F,
                0xFC,
            ),
        )
        if (crc) o.write(bytes(0, 0))
        o.write(payload)
        return o.toByteArray()
    }

    // ---------- menjalankan convert ----------

    private class Hasil(val mp4: ByteArray, val kembali: Long, val progress: List<Int>, val tmpUkuran: Long)

    private fun konversi(
        ts: ByteArray,
        srcSize: Long = ts.size.toLong(),
        batal: () -> Boolean = { false },
        input: InputStream? = null,
    ): Hasil {
        val tmp = Files.createTempFile("tsmp4-test", ".bin").toFile()
        try {
            val out = ByteArrayOutputStream()
            val prog = mutableListOf<Int>()
            val ret = TsMp4(input ?: ByteArrayInputStream(ts), srcSize, tmp, { prog.add(it) }, batal)
                .convert { out }
            return Hasil(out.toByteArray(), ret, prog, tmp.length())
        } finally {
            tmp.delete()
        }
    }

    /** convert harus melempar [T] dan tidak boleh membuka output sama sekali. */
    private inline fun <reified T : Throwable> gagal(ts: ByteArray, noinline batal: () -> Boolean = { false }): T {
        val tmp = Files.createTempFile("tsmp4-test", ".bin").toFile()
        var open = false
        try {
            TsMp4(ByteArrayInputStream(ts), ts.size.toLong(), tmp, {}, batal).convert {
                open = true
                ByteArrayOutputStream()
            }
            throw AssertionError("seharusnya melempar ${T::class.simpleName}")
        } catch (e: Throwable) {
            if (e is T) {
                assertFalse("openOut tidak boleh dipanggil saat gagal", open)
                return e
            }
            throw e
        } finally {
            tmp.delete()
        }
    }

    /** InputStream yang mengembalikan paling banyak [maks] byte per read, seperti aliran jaringan. */
    private class AliranPendek(private val data: ByteArray, private val maks: Int) : InputStream() {
        private var p = 0
        override fun read(): Int = if (p < data.size) data[p++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (p >= data.size) return -1
            val n = minOf(maks, len, data.size - p)
            System.arraycopy(data, p, b, off, n)
            p += n
            return n
        }
    }

    // ---------- parser kotak MP4 hasil ----------

    private class Kotak(val type: String, val start: Int, val size: Int, val header: Int) {
        val isi: Int get() = start + header
        val akhir: Int get() = start + size
    }

    private fun u32(d: ByteArray, o: Int): Long =
        ((d[o].toLong() and 0xFF) shl 24) or ((d[o + 1].toLong() and 0xFF) shl 16) or
            ((d[o + 2].toLong() and 0xFF) shl 8) or (d[o + 3].toLong() and 0xFF)

    private fun u64(d: ByteArray, o: Int): Long = (u32(d, o) shl 32) or u32(d, o + 4)

    private fun u16(d: ByteArray, o: Int): Int =
        ((d[o].toInt() and 0xFF) shl 8) or (d[o + 1].toInt() and 0xFF)

    private fun str4(d: ByteArray, o: Int): String = String(d, o, 4, Charsets.ISO_8859_1)

    private fun daftarKotak(d: ByteArray, dari: Int, sampai: Int): List<Kotak> {
        val out = mutableListOf<Kotak>()
        var p = dari
        while (p + 8 <= sampai) {
            var size = u32(d, p)
            var hdr = 8
            if (size == 1L) {
                size = u64(d, p + 8)
                hdr = 16
            } else if (size == 0L) {
                size = (sampai - p).toLong()
            }
            if (size < hdr || p + size > sampai) break
            out.add(Kotak(str4(d, p + 4), p, size.toInt(), hdr))
            p += size.toInt()
        }
        return out
    }

    private fun anak(d: ByteArray, induk: Kotak, type: String, lewati: Int = 0): Kotak? =
        daftarKotak(d, induk.isi + lewati, induk.akhir).firstOrNull { it.type == type }

    private fun kotakAtas(d: ByteArray): List<Kotak> = daftarKotak(d, 0, d.size)

    private fun moov(d: ByteArray): Kotak = kotakAtas(d).first { it.type == "moov" }

    private fun mdat(d: ByteArray): Kotak = kotakAtas(d).first { it.type == "mdat" }

    private fun traks(d: ByteArray): List<Kotak> =
        daftarKotak(d, moov(d).isi, moov(d).akhir).filter { it.type == "trak" }

    private fun mdia(d: ByteArray, trak: Kotak): Kotak = anak(d, trak, "mdia")!!

    private fun hdlrType(d: ByteArray, trak: Kotak): String =
        str4(d, anak(d, mdia(d, trak), "hdlr")!!.isi + 8)

    private fun trakVideo(d: ByteArray): Kotak = traks(d).first { hdlrType(d, it) == "vide" }

    private fun trakAudio(d: ByteArray): Kotak = traks(d).first { hdlrType(d, it) == "soun" }

    private fun stbl(d: ByteArray, trak: Kotak): Kotak =
        anak(d, anak(d, mdia(d, trak), "minf")!!, "stbl")!!

    private fun kotakStbl(d: ByteArray, trak: Kotak, type: String): Kotak? = anak(d, stbl(d, trak), type)

    /** Tabel pasangan (count, nilai): stts/ctts. */
    private fun entriPasangan(d: ByteArray, k: Kotak): List<Pair<Long, Long>> {
        val n = u32(d, k.isi + 4).toInt()
        return (0 until n).map { u32(d, k.isi + 8 + it * 8) to u32(d, k.isi + 12 + it * 8) }
    }

    private fun stts(d: ByteArray, trak: Kotak): List<Pair<Long, Long>> =
        entriPasangan(d, kotakStbl(d, trak, "stts")!!)

    private fun stsz(d: ByteArray, trak: Kotak): List<Long> {
        val k = kotakStbl(d, trak, "stsz")!!
        val n = u32(d, k.isi + 8).toInt()
        return (0 until n).map { u32(d, k.isi + 12 + it * 4) }
    }

    private fun stco(d: ByteArray, trak: Kotak): List<Long> {
        val k = kotakStbl(d, trak, "stco")!!
        val n = u32(d, k.isi + 4).toInt()
        return (0 until n).map { u32(d, k.isi + 8 + it * 4) }
    }

    private fun stsc(d: ByteArray, trak: Kotak): List<Triple<Long, Long, Long>> {
        val k = kotakStbl(d, trak, "stsc")!!
        val n = u32(d, k.isi + 4).toInt()
        return (0 until n).map {
            Triple(u32(d, k.isi + 8 + it * 12), u32(d, k.isi + 12 + it * 12), u32(d, k.isi + 16 + it * 12))
        }
    }

    /** (durasi segmen, media_time bertanda, rate) per entri elst. */
    private fun elst(d: ByteArray, trak: Kotak): List<Triple<Long, Long, Long>> {
        val k = anak(d, anak(d, trak, "edts")!!, "elst")!!
        val n = u32(d, k.isi + 4).toInt()
        return (0 until n).map {
            Triple(
                u32(d, k.isi + 8 + it * 12),
                u32(d, k.isi + 12 + it * 12).toInt().toLong(),
                u32(d, k.isi + 16 + it * 12),
            )
        }
    }

    private fun tkhd(d: ByteArray, trak: Kotak): Kotak = anak(d, trak, "tkhd")!!

    private fun mdhd(d: ByteArray, trak: Kotak): Kotak = anak(d, mdia(d, trak), "mdhd")!!

    private val parser = TsMp4(ByteArrayInputStream(ByteArray(0)), 0L, File("tmp-tidak-dipakai"), {}, { false })

    // ---------- signed33 ----------

    @Test fun selisihTimestamp33BiasaDanPutaran() {
        val mod = 1L shl 33
        assertEquals(0L, TsMp4.signed33(0L))
        assertEquals(3600L, TsMp4.signed33(3600L))
        assertEquals(-3600L, TsMp4.signed33(-3600L))
        assertEquals(-3600L, TsMp4.signed33(mod - 3600L)) // baru saja berputar
        assertEquals(3600L, TsMp4.signed33(-(mod - 3600L)))
        assertEquals(0L, TsMp4.signed33(mod))
        assertEquals(5L, TsMp4.signed33(2 * mod + 5L))
        assertEquals(-5L, TsMp4.signed33(-2 * mod - 5L))
    }

    @Test fun selisihTimestamp33BatasSetengah() {
        val half = 1L shl 32
        assertEquals(half - 1, TsMp4.signed33(half - 1))
        assertEquals(-half, TsMp4.signed33(half)) // tepat setengah putaran dibaca negatif
        assertEquals(-half, TsMp4.signed33(-half))
    }

    // ---------- nextStart ----------

    @Test fun startCodeTigaDanEmpatByteDitemukan() {
        assertEquals(0, parser.nextStart(bytes(0, 0, 1, 0x67), 0, 4))
        // start code 4 byte ditemukan di nol kedua; nol pertama jadi penutup NAL sebelumnya
        assertEquals(1, parser.nextStart(bytes(0, 0, 0, 1, 0x67), 0, 5))
        assertEquals(2, parser.nextStart(bytes(0x11, 0x22, 0, 0, 1, 0x41), 0, 6))
        assertEquals(5, parser.nextStart(bytes(0, 0, 1, 0x67, 0x42, 0, 0, 1, 0x68), 3, 9))
        assertEquals(-1, parser.nextStart(bytes(0, 0, 1, 0x67), 3, 4)) // mulai sesudah start code
    }

    @Test fun startCodeDiAkhirDanTidakLengkap() {
        assertEquals(1, parser.nextStart(bytes(0x41, 0, 0, 1), 0, 4)) // NAL kosong di ekor
        assertEquals(-1, parser.nextStart(bytes(0x41, 0, 0), 0, 3)) // terpotong, bukan start code
        assertEquals(-1, parser.nextStart(bytes(0, 0), 0, 2))
        assertEquals(-1, parser.nextStart(ByteArray(0), 0, 0))
        // n membatasi pencarian, byte sesudah n tidak dilihat
        assertEquals(-1, parser.nextStart(bytes(0, 0, 1, 0x67), 0, 2))
    }

    @Test fun polaMiripStartCodeTidakSalahKenali() {
        assertEquals(-1, parser.nextStart(bytes(0, 0, 3, 1), 0, 4)) // emulation prevention
        assertEquals(2, parser.nextStart(bytes(0, 1, 0, 0, 1), 0, 5))
        assertEquals(3, parser.nextStart(bytes(0, 0, 2, 0, 0, 1), 0, 6))
        assertEquals(2, parser.nextStart(bytes(0, 0, 0, 0, 1), 0, 5)) // nol beruntun
        assertEquals(2, parser.nextStart(bytes(0xFF, 0xFF, 0, 0, 1), 0, 5)) // byte negatif tidak mengacaukan lompatan
        assertEquals(-1, parser.nextStart(bytes(1, 0, 0, 2, 0, 0, 3), 0, 7))
    }

    // ---------- spsSize ----------

    @Test fun ukuranSpsBaseline720p() {
        assertArrayEquals(intArrayOf(1280, 720), parser.spsSize(sps720))
        assertArrayEquals(intArrayOf(640, 368), parser.spsSize(spsNal(widthMbs = 40, heightMap = 23)))
    }

    @Test fun ukuranSps1080pDenganCrop() {
        // 1920x1088 dipotong 4 unit crop bawah (masing-masing 2 piksel) jadi 1080
        val sps = spsNal(profile = 100, widthMbs = 120, heightMap = 68, crop = intArrayOf(0, 0, 0, 4))
        assertArrayEquals(intArrayOf(1920, 1080), parser.spsSize(sps))
        // crop kiri/kanan chroma 4:2:0: unit crop x = 2 piksel
        val cropX = spsNal(widthMbs = 80, heightMap = 45, crop = intArrayOf(1, 2, 0, 0))
        assertArrayEquals(intArrayOf(1280 - 6, 720), parser.spsSize(cropX))
    }

    @Test fun ukuranSpsInterlaced() {
        // frame_mbs_only=0: tinggi map digandakan, unit crop y = 4 piksel
        val sps = spsNal(widthMbs = 120, heightMap = 34, fmo = 0, crop = intArrayOf(0, 0, 0, 2))
        assertArrayEquals(intArrayOf(1920, 1080), parser.spsSize(sps))
    }

    @Test fun ukuranSpsHighProfileChromaDanScaling() {
        assertArrayEquals(
            intArrayOf(1280, 720),
            parser.spsSize(spsNal(profile = 100, scaling = true)),
        )
        // chroma 3 (4:4:4) punya 12 scaling list dan bit separate_colour_plane
        assertArrayEquals(
            intArrayOf(1280, 720),
            parser.spsSize(spsNal(profile = 100, chroma = 3, scaling = true)),
        )
        // monochrome: unit crop x = 1 piksel
        assertArrayEquals(
            intArrayOf(1278, 720),
            parser.spsSize(spsNal(profile = 100, chroma = 0, crop = intArrayOf(0, 2, 0, 0))),
        )
        // chroma 4:2:2: unit crop y = 1 piksel
        assertArrayEquals(
            intArrayOf(1280, 718),
            parser.spsSize(spsNal(profile = 100, chroma = 2, crop = intArrayOf(0, 0, 0, 2))),
        )
    }

    @Test fun ukuranSpsPocType1() {
        assertArrayEquals(intArrayOf(1280, 720), parser.spsSize(spsNal(pocType = 1)))
        assertArrayEquals(intArrayOf(1280, 720), parser.spsSize(spsNal(pocType = 2)))
    }

    @Test fun spsEmulationPreventionDilewati() {
        // 00 00 03 di RBSP adalah emulation prevention, bukan data; hasil parse harus sama
        val rbsp = sps720.copyOfRange(4, sps720.size)
        val denganEp = gabung(bytes(0x67, 66, 0, 0, 3), rbsp)
        val tanpaEp = gabung(bytes(0x67, 66, 0, 0), rbsp)
        assertArrayEquals(parser.spsSize(tanpaEp), parser.spsSize(denganEp))
        assertArrayEquals(intArrayOf(1280, 720), parser.spsSize(denganEp))
    }

    @Test fun spsTerpotongTidakCrash() {
        // TEMUAN: SPS rusak/terpotong tidak ditolak; bit yang hilang dibaca 0 sehingga ukurannya
        // bisa absurd dan nanti terpotong diam-diam di avc1 (u16) / tkhd. Di sini cukup pastikan
        // tidak melempar, supaya perilakunya tercatat.
        parser.spsSize(bytes(0x67))
        parser.spsSize(ByteArray(0))
        parser.spsSize(bytes(0x67, 66, 0, 30, 0xFF))
    }

    // ---------- struktur MP4 hasil ----------

    @Test fun strukturKotakMp4Dasar() {
        val s1 = sampel(nalData(5, bytes(0x88, 0x99, 0xAA, 0xBB)))
        val s2 = sampel(nalData(1, bytes(0x11, 0x22)))
        val s3 = sampel(nalData(1, bytes(0x33)))
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            audioPes(0L, gabung(adts(bytes(1, 2, 3, 4, 5)), adts(bytes(6, 7, 8)))),
            videoPes(3600L, esNonIdr()),
            videoPes(7200L, nal(1, bytes(0x33))),
        )
        val h = konversi(ts)
        val d = h.mp4

        // urutan kotak: ftyp, moov (di depan, siap putar), mdat; ukuran pas tanpa sisa
        val atas = kotakAtas(d)
        assertEquals(listOf("ftyp", "moov", "mdat"), atas.map { it.type })
        assertEquals(d.size, atas.sumOf { it.size })
        assertEquals(d.size.toLong(), h.kembali)
        assertEquals("isom", str4(d, atas[0].isi))
        assertEquals(512L, u32(d, atas[0].isi + 4))
        assertEquals(
            listOf("isom", "iso2", "avc1", "mp41"),
            (0 until 4).map { str4(d, atas[0].isi + 8 + it * 4) },
        )
        // isi mdat persis sampel video lalu audio (audio baru di-flush di akhir)
        val md = mdat(d)
        assertEquals((s1.size + s2.size + s3.size + 5 + 3).toLong(), h.tmpUkuran)
        assertArrayEquals(
            gabung(s1, s2, s3, bytes(1, 2, 3, 4, 5, 6, 7, 8)),
            d.copyOfRange(md.isi, md.akhir),
        )

        // mvhd
        val mvhd = anak(d, moov(d), "mvhd")!!
        assertEquals(90000L, u32(d, mvhd.isi + 12)) // timescale
        assertEquals(10800L, u32(d, mvhd.isi + 16)) // durasi = video 3 frame x 3600
        assertEquals(3L, u32(d, mvhd.akhir - 4)) // next_track_ID
        assertEquals(2, traks(d).size)

        // trek video
        val v = trakVideo(d)
        val vtkhd = tkhd(d, v)
        assertEquals(3L, u32(d, vtkhd.isi) and 0xFFFFFF) // flags enabled|in_movie
        assertEquals(1L, u32(d, vtkhd.isi + 12)) // track_ID
        assertEquals(10800L, u32(d, vtkhd.isi + 20))
        assertEquals(1280L shl 16, u32(d, vtkhd.isi + 76))
        assertEquals(720L shl 16, u32(d, vtkhd.isi + 80))
        val vmdhd = mdhd(d, v)
        assertEquals(90000L, u32(d, vmdhd.isi + 12))
        assertEquals(10800L, u32(d, vmdhd.isi + 16))
        assertEquals(0x55C4, u16(d, vmdhd.isi + 20)) // bahasa "und"
        val vhdlr = anak(d, mdia(d, v), "hdlr")!!
        assertEquals("vide", str4(d, vhdlr.isi + 8))
        assertEquals("VideoHandler", String(d, vhdlr.isi + 24, 12, Charsets.ISO_8859_1))
        assertNotNull(anak(d, anak(d, mdia(d, v), "minf")!!, "vmhd"))
        assertNotNull(anak(d, anak(d, mdia(d, trakAudio(d)), "minf")!!, "smhd"))
        assertEquals(listOf(s1.size.toLong(), s2.size.toLong(), s3.size.toLong()), stsz(d, v))
        assertEquals(listOf(3L to 3600L), stts(d, v))
        assertNull(kotakStbl(d, v, "ctts"))
        val stss = kotakStbl(d, v, "stss")!!
        assertEquals(1L, u32(d, stss.isi + 4))
        assertEquals(1L, u32(d, stss.isi + 8)) // hanya frame pertama yang IDR
        assertEquals(listOf(Triple(1L, 3L, 1L)), stsc(d, v))
        assertEquals(listOf(md.isi.toLong()), stco(d, v))
        assertEquals(listOf(Triple(10800L, 0L, 0x10000L)), elst(d, v))

        // avc1 + avcC membawa SPS/PPS apa adanya
        val stsd = kotakStbl(d, v, "stsd")!!
        val avc1 = anak(d, stsd, "avc1", 8)!!
        assertEquals(1280, u16(d, avc1.isi + 24))
        assertEquals(720, u16(d, avc1.isi + 26))
        val avcC = anak(d, avc1, "avcC", 78)!!
        assertEquals(1, d[avcC.isi].toInt() and 0xFF)
        assertEquals(66, d[avcC.isi + 1].toInt() and 0xFF) // profile dari SPS
        assertEquals(30, d[avcC.isi + 3].toInt() and 0xFF) // level dari SPS
        assertEquals(0xFF, d[avcC.isi + 4].toInt() and 0xFF) // lengthSizeMinusOne = 3
        assertEquals(0xE1, d[avcC.isi + 5].toInt() and 0xFF)
        assertEquals(sps720.size, u16(d, avcC.isi + 6))
        assertArrayEquals(sps720, d.copyOfRange(avcC.isi + 8, avcC.isi + 8 + sps720.size))
        val ppsOff = avcC.isi + 8 + sps720.size
        assertEquals(1, d[ppsOff].toInt() and 0xFF)
        assertEquals(ppsData.size, u16(d, ppsOff + 1))
        assertArrayEquals(ppsData, d.copyOfRange(ppsOff + 3, ppsOff + 3 + ppsData.size))
        assertEquals(avcC.akhir, ppsOff + 3 + ppsData.size)

        // trek audio
        val a = trakAudio(d)
        val atkhd = tkhd(d, a)
        assertEquals(2L, u32(d, atkhd.isi + 12))
        assertEquals(4179L, u32(d, atkhd.isi + 20)) // 2048 sampel * 90000 / 44100
        assertEquals(0x0100, u16(d, atkhd.isi + 36)) // volume
        assertEquals(0L, u32(d, atkhd.isi + 76))
        val amdhd = mdhd(d, a)
        assertEquals(44100L, u32(d, amdhd.isi + 12))
        assertEquals(2048L, u32(d, amdhd.isi + 16))
        assertEquals("soun", hdlrType(d, a))
        assertEquals(listOf(5L, 3L), stsz(d, a))
        assertEquals(listOf(2L to 1024L), stts(d, a))
        assertEquals(listOf(Triple(1L, 2L, 1L)), stsc(d, a))
        assertEquals(listOf((md.isi + s1.size + s2.size + s3.size).toLong()), stco(d, a))
        assertEquals(listOf(Triple(4179L, 0L, 0x10000L)), elst(d, a))

        // mp4a + esds: AAC LC 44100 stereo -> AudioSpecificConfig 0x12 0x10
        val astsd = kotakStbl(d, a, "stsd")!!
        val mp4a = anak(d, astsd, "mp4a", 8)!!
        assertEquals(2, u16(d, mp4a.isi + 16)) // channelcount
        assertEquals(16, u16(d, mp4a.isi + 18)) // samplesize
        assertEquals(44100L shl 16, u32(d, mp4a.isi + 24))
        val esds = anak(d, mp4a, "esds", 28)!!
        assertEquals(0x03, d[esds.isi + 4].toInt() and 0xFF) // ES_Descriptor
        assertEquals(0x40, d[esds.isi + 11].toInt() and 0xFF) // objectTypeIndication AAC
        assertEquals(0x12, d[esds.isi + 26].toInt() and 0xFF)
        assertEquals(0x10, d[esds.isi + 27].toInt() and 0xFF)

        // progress naik monoton dan berakhir 100
        assertEquals(h.progress.sorted(), h.progress)
        assertEquals(100, h.progress.last())
        assertTrue(h.progress.first() <= 89)
    }

    @Test fun tanpaAudioHanyaSatuTrek() {
        val d = konversi(tsDasar(videoPes(0L, esIdr()), videoPes(3600L, esNonIdr()))).mp4
        assertEquals(1, traks(d).size)
        assertEquals("vide", hdlrType(d, traks(d)[0]))
        val mvhd = anak(d, moov(d), "mvhd")!!
        assertEquals(7200L, u32(d, mvhd.isi + 16))
        assertEquals(2L, u32(d, mvhd.akhir - 4)) // next_track_ID tanpa audio
    }

    @Test fun audioTanpaFrameValidTidakJadiTrek() {
        // PES audio ada tapi isinya bukan ADTS: tidak ada trek suara, bukan galat
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            audioPes(0L, bytes(0x11, 0x22, 0x33, 0x44, 0x55, 0x66, 0x77)),
        )
        val d = konversi(ts).mp4
        assertEquals(1, traks(d).size)
        assertEquals(2L, u32(d, anak(d, moov(d), "mvhd")!!.akhir - 4))
    }

    @Test fun chunkBergantianStscDanStco() {
        // Urutan flush: v1 a1 v2 a2 v3 v4 a3 (audio terakhir baru keluar di akhir)
        val ts = tsDasar(
            videoPes(0L, esIdr(bytes(0xA1))),
            audioPes(0L, adts(ByteArray(10) { 0x51 })),
            videoPes(3600L, nal(1, bytes(0xA2, 0xA2))),
            audioPes(2089L, adts(ByteArray(20) { 0x52 })),
            videoPes(7200L, nal(1, bytes(0xA3, 0xA3, 0xA3))),
            audioPes(4179L, adts(ByteArray(30) { 0x53 })),
            videoPes(10800L, nal(1, bytes(0xA4, 0xA4, 0xA4, 0xA4))),
        )
        val d = konversi(ts).mp4
        val md = mdat(d)
        val v = trakVideo(d)
        val a = trakAudio(d)
        // ukuran sampel video 6,7,8,9; audio 10,20,30
        assertEquals(listOf(6L, 7L, 8L, 9L), stsz(d, v))
        assertEquals(listOf(10L, 20L, 30L), stsz(d, a))
        assertEquals(listOf(Triple(1L, 1L, 1L), Triple(3L, 2L, 1L)), stsc(d, v))
        assertEquals(listOf(Triple(1L, 1L, 1L)), stsc(d, a)) // semua chunk 1 sampel: satu run
        assertEquals(
            listOf(md.isi.toLong(), md.isi + 16L, md.isi + 43L),
            stco(d, v),
        )
        assertEquals(
            listOf(md.isi + 6L, md.isi + 23L, md.isi + 60L),
            stco(d, a),
        )
        // byte di offset chunk benar-benar sampelnya
        assertArrayEquals(sampel(nalData(5, bytes(0xA1))), d.copyOfRange(md.isi, md.isi + 6))
        assertArrayEquals(ByteArray(10) { 0x51 }, d.copyOfRange(md.isi + 6, md.isi + 16))
        assertArrayEquals(
            gabung(sampel(nalData(1, bytes(0xA3, 0xA3, 0xA3))), sampel(nalData(1, bytes(0xA4, 0xA4, 0xA4, 0xA4)))),
            d.copyOfRange(md.isi + 43, md.isi + 60),
        )
        assertArrayEquals(ByteArray(30) { 0x53 }, d.copyOfRange(md.isi + 60, md.isi + 90))
        assertEquals(md.akhir, md.isi + 90)
    }

    @Test fun satuFrameVideoSaja() {
        val d = konversi(tsDasar(videoPes(90000L, esIdr()))).mp4
        val v = trakVideo(d)
        assertEquals(listOf(1L to 3600L), stts(d, v)) // delta terakhir bawaan 3600
        assertEquals(3600L, u32(d, mdhd(d, v).isi + 16))
        assertNull(kotakStbl(d, v, "stss")) // semua sampel sync: stss tidak perlu
        assertEquals(listOf(Triple(3600L, 0L, 0x10000L)), elst(d, v))
        assertEquals(3600L, u32(d, anak(d, moov(d), "mvhd")!!.isi + 16))
    }

    @Test fun semuaIdrTanpaStssDanTanpaIdrStssKosong() {
        val semuaIdr = konversi(
            tsDasar(videoPes(0L, esIdr()), videoPes(3600L, nal(5, bytes(0x21))), videoPes(7200L, nal(5, bytes(0x22)))),
        ).mp4
        assertNull(kotakStbl(semuaIdr, trakVideo(semuaIdr), "stss"))

        // v0.36.122: tidak ada IDR sama sekali -> stss berisi satu titik mulai (sampel 1), bukan count 0
        // (kotak kosong begitu bisa ditolak pemutar yang ketat).
        val tanpaIdr = konversi(
            tsDasar(
                videoPes(0L, gabung(sc(), sps720, sc(), ppsData, esNonIdr())),
                videoPes(3600L, esNonIdr()),
            ),
        ).mp4
        val stss = kotakStbl(tanpaIdr, trakVideo(tanpaIdr), "stss")
        assertNotNull(stss)
        assertEquals(1L, u32(tanpaIdr, stss!!.isi + 4))
        assertEquals(1L, u32(tanpaIdr, stss.isi + 8))
    }

    // ---------- timestamp dan durasi ----------

    @Test fun cttsUntukBFrameDanElst() {
        // urutan decode DTS 0/3000/6000, urutan tampil PTS 6000/3000/9000
        val ts = tsDasar(
            videoPes(6000L, 0L, esIdr()),
            videoPes(3000L, 3000L, esNonIdr()),
            videoPes(9000L, 6000L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        val v = trakVideo(d)
        assertEquals(listOf(3L to 3000L), stts(d, v))
        assertEquals(
            listOf(1L to 6000L, 1L to 0L, 1L to 3000L),
            entriPasangan(d, kotakStbl(d, v, "ctts")!!),
        )
        // PTS terkecil 3000 jadi media_time elst, segmen 9000
        assertEquals(listOf(Triple(9000L, 3000L, 0x10000L)), elst(d, v))
        assertEquals(9000L, u32(d, mdhd(d, v).isi + 16))
        assertEquals(9000L, u32(d, tkhd(d, v).isi + 20))
    }

    @Test fun cttsRleOffsetBerulang() {
        val ts = tsDasar(
            videoPes(6000L, 0L, esIdr()),
            videoPes(9000L, 3000L, esNonIdr()),
            videoPes(6000L, 6000L, esNonIdr()),
            videoPes(9000L, 9000L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(
            listOf(2L to 6000L, 2L to 0L),
            entriPasangan(d, kotakStbl(d, trakVideo(d), "ctts")!!),
        )
    }

    @Test fun ctoNegatifDanTerlaluBesarDijepitNol() {
        val ts = tsDasar(
            videoPes(0L, 3600L, esIdr()), // PTS < DTS
            videoPes(7200L + 999999L, 7200L, esNonIdr()), // cto > 2 detik
            videoPes(10800L + 180000L, 10800L, esNonIdr()), // tepat 2 detik: diterima
        )
        val d = konversi(ts).mp4
        assertEquals(
            listOf(2L to 0L, 1L to 180000L),
            entriPasangan(d, kotakStbl(d, trakVideo(d), "ctts")!!),
        )
    }

    @Test fun sttsRleDeltaBerubah() {
        val waktu = listOf(0L, 3600L, 7200L, 10200L, 13200L, 16800L)
        val paket = waktu.mapIndexed { i, t -> videoPes(t, if (i == 0) esIdr() else esNonIdr()) }
        val d = konversi(tsDasar(*paket.toTypedArray())).mp4
        // delta 3600,3600,3000,3000,3600 + delta terakhir 3600 menyatu dengan run sebelumnya
        assertEquals(
            listOf(2L to 3600L, 2L to 3000L, 2L to 3600L),
            stts(d, trakVideo(d)),
        )
    }

    @Test fun timestampPutaran33Bit() {
        val mod = 1L shl 33
        val ts = tsDasar(
            videoPes(mod - 3600L, esIdr()),
            videoPes(0L, esNonIdr()),
            videoPes(3600L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(listOf(3L to 3600L), stts(d, trakVideo(d)))
        assertEquals(10800L, u32(d, mdhd(d, trakVideo(d)).isi + 16))
    }

    @Test fun lompatanTimestampDijepitNominal() {
        // delta 3000 jadi nominal; duplikat, lompatan >5 detik, dan mundur semua dijepit ke nominal
        val waktu = listOf(0L, 3000L, 3000L, 903000L, 906000L)
        val paket = waktu.mapIndexed { i, t -> videoPes(t, if (i == 0) esIdr() else esNonIdr()) }
        val d = konversi(tsDasar(*paket.toTypedArray())).mp4
        assertEquals(listOf(5L to 3000L), stts(d, trakVideo(d)))

        val mundur = konversi(
            tsDasar(videoPes(0L, esIdr()), videoPes(3600L, esNonIdr()), videoPes(1800L, esNonIdr()), videoPes(5400L, esNonIdr())),
        ).mp4
        assertEquals(listOf(4L to 3600L), stts(mundur, trakVideo(mundur)))
    }

    @Test fun lompatanTepatLimaDetikDiterimaLebihDitolak() {
        val tepat = konversi(
            tsDasar(videoPes(0L, esIdr()), videoPes(450000L, esNonIdr()), videoPes(453000L, esNonIdr())),
        ).mp4
        assertEquals(listOf(1L to 450000L, 2L to 3000L), stts(tepat, trakVideo(tepat)))

        val lebih = konversi(tsDasar(videoPes(0L, esIdr()), videoPes(450001L, esNonIdr()))).mp4
        assertEquals(listOf(2L to 3600L), stts(lebih, trakVideo(lebih))) // nominal bawaan
    }

    @Test fun frameTanpaTimestampDiTengahPakaiNominal() {
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            videoPes(null, null, esNonIdr()),
            videoPes(7200L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(3, stsz(d, trakVideo(d)).size)
        assertEquals(listOf(3L to 3600L), stts(d, trakVideo(d)))
    }

    @Test fun framePertamaTanpaTimestampDibuangSpsTetap() {
        val ts = tsDasar(
            videoPes(null, null, esIdr()), // dibuang, tapi SPS/PPS-nya tetap tertangkap
            videoPes(3600L, esNonIdr()),
            videoPes(7200L, nal(5, bytes(0x31))),
        )
        val d = konversi(ts).mp4
        val v = trakVideo(d)
        assertEquals(2, stsz(d, v).size)
        assertEquals(listOf(2L to 3600L), stts(d, v))
        val stss = kotakStbl(d, v, "stss")!!
        assertEquals(1L, u32(d, stss.isi + 4))
        assertEquals(2L, u32(d, stss.isi + 8)) // IDR yang tersisa adalah sampel ke-2
        assertNotNull(kotakStbl(d, v, "stsd"))
    }

    @Test fun audioMulaiLebihLambatGapAudio() {
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            videoPes(3600L, esNonIdr()),
            audioPes(90000L, gabung(adts(bytes(1, 2, 3)), adts(bytes(4, 5)))),
        )
        val d = konversi(ts).mp4
        assertEquals(
            listOf(Triple(90000L, -1L, 0x10000L), Triple(4179L, 0L, 0x10000L)),
            elst(d, trakAudio(d)),
        )
        assertEquals(listOf(Triple(7200L, 0L, 0x10000L)), elst(d, trakVideo(d)))
        assertEquals(94179L, u32(d, tkhd(d, trakAudio(d)).isi + 20))
        assertEquals(94179L, u32(d, anak(d, moov(d), "mvhd")!!.isi + 16))
    }

    @Test fun audioMulaiLebihAwalGapVideo() {
        val ts = tsDasar(
            audioPes(0L, gabung(adts(bytes(1, 2, 3)), adts(bytes(4, 5)))),
            videoPes(90000L, esIdr()),
            videoPes(93600L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(
            listOf(Triple(90000L, -1L, 0x10000L), Triple(7200L, 0L, 0x10000L)),
            elst(d, trakVideo(d)),
        )
        assertEquals(listOf(Triple(4179L, 0L, 0x10000L)), elst(d, trakAudio(d)))
        assertEquals(97200L, u32(d, anak(d, moov(d), "mvhd")!!.isi + 16))
    }

    @Test fun audioMulaiSesudahVideoMelewatiPutaran() {
        val mod = 1L shl 33
        val ts = tsDasar(
            videoPes(mod - 45000L, esIdr()),
            audioPes(45000L, adts(bytes(1, 2, 3))),
        )
        val d = konversi(ts).mp4
        assertEquals(90000L, elst(d, trakAudio(d))[0].first) // gap 1 detik melewati putaran 33 bit
        assertEquals(-1L, elst(d, trakAudio(d))[0].second)
    }

    @Test fun durasiAudioDanSegmenElst() {
        val es = gabung(*Array(43) { adts(ByteArray(10) { 0x40 }) })
        val ts = tsDasar(videoPes(0L, esIdr()), audioPes(0L, es))
        val d = konversi(ts).mp4
        val a = trakAudio(d)
        assertEquals(43, stsz(d, a).size)
        assertTrue(stsz(d, a).all { it == 10L })
        assertEquals(listOf(43L to 1024L), stts(d, a))
        assertEquals(44032L, u32(d, mdhd(d, a).isi + 16)) // 43 * 1024
        // segmen dalam timescale film: 44032 * 90000 / 44100 = 89861 (dibulatkan ke bawah)
        assertEquals(listOf(Triple(89861L, 0L, 0x10000L)), elst(d, a))
        assertEquals(89861L, u32(d, anak(d, moov(d), "mvhd")!!.isi + 16))
    }

    // ---------- Annex B / NAL ----------

    @Test fun pesHanyaSpsPpsAudSeiTidakJadiSampel() {
        val sei = nalData(6, bytes(0x04, 0x03, 0xFF))
        val slice = nalData(1, bytes(0x41, 0x42))
        val ts = tsDasar(
            videoPes(0L, gabung(sc(), sps720, sc(), ppsData, nal(9, bytes(0x10)))), // SPS/PPS/AUD saja
            videoPes(3600L, nal(6, bytes(0x04, 0x03, 0xFF))), // SEI saja, bukan VCL
            videoPes(7200L, nal(5, bytes(0x51))),
            videoPes(10800L, gabung(sc(), sei, sc(), slice)), // SEI ikut masuk sampel
        )
        val d = konversi(ts).mp4
        val v = trakVideo(d)
        assertEquals(2, stsz(d, v).size)
        assertEquals(sampel(sei, slice).size.toLong(), stsz(d, v)[1])
        val md = mdat(d)
        val off2 = md.isi + stsz(d, v)[0].toInt()
        assertArrayEquals(sampel(sei, slice), d.copyOfRange(off2, off2 + sampel(sei, slice).size))
        assertEquals(listOf(2L to 3600L), stts(d, v))
        val stss = kotakStbl(d, v, "stss")!!
        assertEquals(1L, u32(d, stss.isi + 8))
    }

    @Test fun audDanSpsPpsTidakMasukSampelSpsPertamaMenang() {
        val spsLain = spsNal(widthMbs = 40, heightMap = 23) // 640x368, harus diabaikan
        val ppsLain = bytes(0x68, 0x11, 0x22)
        val ts = tsDasar(
            videoPes(0L, gabung(nal(9, bytes(0x10)), sc(), sps720, sc(), ppsData, nal(5, bytes(0x61)))),
            videoPes(3600L, gabung(sc(), spsLain, sc(), ppsLain, esNonIdr())),
        )
        val d = konversi(ts).mp4
        val v = trakVideo(d)
        assertEquals(sampel(nalData(5, bytes(0x61))).size.toLong(), stsz(d, v)[0])
        val avc1 = anak(d, kotakStbl(d, v, "stsd")!!, "avc1", 8)!!
        assertEquals(1280, u16(d, avc1.isi + 24)) // ukuran dari SPS pertama
        assertEquals(720, u16(d, avc1.isi + 26))
        val avcC = anak(d, avc1, "avcC", 78)!!
        assertArrayEquals(sps720, d.copyOfRange(avcC.isi + 8, avcC.isi + 8 + sps720.size))
    }

    @Test fun startCodeEmpatByteDanNolPenutup() {
        // NAL pertama diakhiri nol penutup sebelum start code 4 byte; NAL terakhir diakhiri nol di ujung PES.
        // Keduanya harus dipangkas, bukan ikut jadi isi sampel.
        val es = gabung(
            sc(true), sps720, sc(true), ppsData,
            bytes(0, 0, 0, 1, 0x65, 0x11, 0, 0),
            bytes(0, 0, 0, 1, 0x41, 0x22, 0, 0, 0),
        )
        val d = konversi(tsDasar(videoPes(0L, es))).mp4
        val md = mdat(d)
        val diharapkan = sampel(bytes(0x65, 0x11), bytes(0x41, 0x22))
        assertEquals(listOf(diharapkan.size.toLong()), stsz(d, trakVideo(d)))
        assertArrayEquals(diharapkan, d.copyOfRange(md.isi, md.akhir))
    }

    @Test fun sampelVideoBesarMelewatiBanyakPaket() {
        val payload = ByteArray(1000) { (it % 200 + 1).toByte() } // tanpa byte nol: tidak ada start code palsu
        val ts = tsDasar(videoPes(0L, esIdr(payload)), videoPes(3600L, esNonIdr()))
        val d = konversi(ts).mp4
        val v = trakVideo(d)
        val diharapkan = sampel(nalData(5, payload))
        assertEquals(diharapkan.size.toLong(), stsz(d, v)[0])
        val md = mdat(d)
        assertArrayEquals(diharapkan, d.copyOfRange(md.isi, md.isi + diharapkan.size))
    }

    @Test fun tanpaSpsAtauPpsFail() {
        val e = gagal<TsRemux.Fail>(tsDasar(videoPes(0L, nal(5, bytes(0x71)))))
        assertTrue(e.message!!.contains("SPS"))

        // v0.36.122: PPS tidak ada ditolak (dulu avcC ditulis dengan PPS berukuran 0, tidak valid)
        val p = gagal<TsRemux.Fail>(tsDasar(videoPes(0L, gabung(sc(), sps720, nal(5, bytes(0x71))))))
        assertTrue(p.message!!.contains("PPS"))
    }

    @Test fun spsTerlaluPendekFail() {
        // v0.36.122: SPS 2 byte dulu membuat buildMoov membaca sp[2]/sp[3] di luar batas (IndexOutOfBoundsException);
        // sekarang Fail supaya pemanggil jatuh ke jalur cadangan.
        val es = gabung(sc(), bytes(0x67, 66), nal(5, bytes(0x71)))
        val e = gagal<TsRemux.Fail>(tsDasar(videoPes(0L, es)))
        assertTrue(e.message!!.contains("SPS"))
    }

    // ---------- ADTS ----------

    @Test fun frameAdtsTerpotongAntarPesDanSisaDibuang() {
        val f1 = adts(bytes(1, 2, 3, 4, 5, 6, 7, 8))
        val f2 = adts(bytes(9, 10, 11))
        val separuh = f1.copyOfRange(0, 6)
        val sisa = gabung(f1.copyOfRange(6, f1.size), f2, adts(bytes(12, 13)).copyOfRange(0, 4))
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            audioPes(0L, separuh),
            audioPes(90000L, sisa),
        )
        val d = konversi(ts).mp4
        val a = trakAudio(d)
        assertEquals(listOf(8L, 3L), stsz(d, a)) // frame ketiga yang terpotong dibuang
        // TEMUAN ringan: PTS audio diambil dari PES tempat frame pertama *selesai* terbaca,
        // jadi frame yang terpotong antar-PES membuat gap audio meleset sebesar jarak antar-PES.
        assertEquals(90000L, elst(d, a)[0].first)
        assertEquals(-1L, elst(d, a)[0].second)
    }

    @Test fun sampahSebelumSyncAdtsDilewati() {
        val es = gabung(
            bytes(0x00, 0x11, 0x22, 0xFF, 0x00), // 0xFF tanpa sync sesudahnya bukan awal frame
            adts(bytes(1, 2, 3)),
            bytes(0x00, 0x00, 0x55),
            adts(bytes(4, 5)),
        )
        val d = konversi(tsDasar(videoPes(0L, esIdr()), audioPes(0L, es))).mp4
        assertEquals(listOf(3L, 2L), stsz(d, trakAudio(d)))
    }

    @Test fun adtsCrcDanKanalDanSampleRate() {
        // 48000 Hz, 6 kanal (5.1), header 9 byte karena CRC
        val es = adts(bytes(0x21, 0x22, 0x23, 0x24), freqIdx = 3, chan = 6, crc = true)
        val d = konversi(tsDasar(videoPes(0L, esIdr()), audioPes(0L, es))).mp4
        val a = trakAudio(d)
        assertEquals(listOf(4L), stsz(d, a)) // header CRC tidak ikut sampel
        assertEquals(48000L, u32(d, mdhd(d, a).isi + 12))
        assertEquals(1024L, u32(d, mdhd(d, a).isi + 16))
        val mp4a = anak(d, kotakStbl(d, a, "stsd")!!, "mp4a", 8)!!
        assertEquals(6, u16(d, mp4a.isi + 16))
        assertEquals(48000L shl 16, u32(d, mp4a.isi + 24))
        val esds = anak(d, mp4a, "esds", 28)!!
        assertEquals(0x11, d[esds.isi + 26].toInt() and 0xFF) // asc: LC, 48000, 6 kanal
        assertEquals(0xB0, d[esds.isi + 27].toInt() and 0xFF)
        val md = mdat(d)
        val off = stco(d, a)[0].toInt()
        assertArrayEquals(bytes(0x21, 0x22, 0x23, 0x24), d.copyOfRange(off, off + 4))
        assertTrue(off >= md.isi)
    }

    @Test fun adtsFreqTidakValidDanPanjangRusakDilewati() {
        val freqRusak = adts(ByteArray(20) { 0x11 }, freqIdx = 13) // indeks sample rate terlarang
        val panjangRusak = bytes(0xFF, 0xF1, 0x40, 0x00, 0x00, 0x00, 0x00) // frame_length 0 < header
        val es = gabung(panjangRusak, freqRusak, adts(bytes(7, 8, 9)))
        val d = konversi(tsDasar(videoPes(0L, esIdr()), audioPes(0L, es))).mp4
        assertEquals(listOf(3L), stsz(d, trakAudio(d)))
        assertEquals(44100L, u32(d, mdhd(d, trakAudio(d)).isi + 12))
    }

    @Test fun adtsKanalNolMp4aSatu() {
        // channel_configuration 0 (ditentukan PCE): mp4a tetap ditulis 1 kanal, asc tetap 0
        val es = adts(bytes(1, 2), chan = 0)
        val d = konversi(tsDasar(videoPes(0L, esIdr()), audioPes(0L, es))).mp4
        val mp4a = anak(d, kotakStbl(d, trakAudio(d), "stsd")!!, "mp4a", 8)!!
        assertEquals(1, u16(d, mp4a.isi + 16))
        val esds = anak(d, mp4a, "esds", 28)!!
        assertEquals(0x12, d[esds.isi + 26].toInt() and 0xFF)
        assertEquals(0x00, d[esds.isi + 27].toInt() and 0xFF)
    }

    // ---------- PAT / PMT ----------

    @Test fun patPmtPointerDanDeskriptor() {
        val ts = gabung(
            paketPat(listOf(0 to 0x10, 1 to pmtPid), pointer = 3), // program 0 (NIT) dilewati
            paketPmt(
                streams = listOf(
                    Triple(0x06, 0x103, ByteArray(0)), // private stream: diabaikan
                    Triple(0x1B, vPid, bytes(0x05, 0x04, 0x48, 0x44, 0x4D, 0x56)), // deskriptor ES dilewati
                    Triple(0x1B, 0x104, ByteArray(0)), // H.264 kedua: yang pertama menang
                    Triple(0x0F, aPid, ByteArray(0)),
                    Triple(0x0F, 0x105, ByteArray(0)), // AAC kedua diabaikan
                ),
                pil = bytes(0x09, 0x04, 0x00, 0x00, 0x00, 0x00), // deskriptor program dilewati
                pointer = 2,
            ),
            pesPackets(0x104, 0xE0, 0L, 0L, esIdr()), // PID yang tidak dipilih
            videoPes(0L, esIdr()),
            audioPes(0L, adts(bytes(1, 2, 3))),
            videoPes(3600L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(2, traks(d).size)
        assertEquals(2, stsz(d, trakVideo(d)).size)
        assertEquals(listOf(3L), stsz(d, trakAudio(d)))
    }

    @Test fun codecTidakDidukungUnsupported() {
        fun pmtSaja(streams: List<Triple<Int, Int, ByteArray>>): ByteArray =
            gabung(paketPat(), paketPmt(streams), videoPes(0L, esIdr()), audioPes(0L, adts(bytes(1))))

        var e = gagal<TsMp4.Unsupported>(pmtSaja(listOf(Triple(0x24, vPid, ByteArray(0))))) // H.265
        assertTrue(e.message!!.contains("H.264"))
        e = gagal<TsMp4.Unsupported>(pmtSaja(listOf(Triple(0x0F, aPid, ByteArray(0))))) // tanpa video
        assertTrue(e.message!!.contains("video"))
        e = gagal<TsMp4.Unsupported>(
            pmtSaja(listOf(Triple(0x1B, vPid, ByteArray(0)), Triple(0x03, aPid, ByteArray(0)))),
        ) // MP3
        assertTrue(e.message!!.contains("AAC"))
        gagal<TsMp4.Unsupported>(
            pmtSaja(listOf(Triple(0x1B, vPid, ByteArray(0)), Triple(0x11, aPid, ByteArray(0)))),
        ) // AAC LATM bukan ADTS
        // H.264 + AAC + codec lain yang tidak dikenal: tetap jalan, yang lain diabaikan
        val d = konversi(
            pmtSaja(
                listOf(
                    Triple(0x1B, vPid, ByteArray(0)),
                    Triple(0x0F, aPid, ByteArray(0)),
                    Triple(0x06, 0x103, ByteArray(0)),
                ),
            ),
        ).mp4
        assertEquals(2, traks(d).size)
    }

    @Test fun tanpaPatPmtUnsupported() {
        gagal<TsMp4.Unsupported>(ByteArray(0))
        gagal<TsMp4.Unsupported>(ByteArray(100)) // kurang dari satu paket
        gagal<TsMp4.Unsupported>(gabung(*Array(4) { tsPacket(0x1FFF, false, ByteArray(184)) }))
        gagal<TsMp4.Unsupported>(ByteArray(188 * 3) { 0x55 }) // tidak ada sync byte sama sekali
        // PAT hanya berisi program 0: PID PMT tidak pernah ketemu
        gagal<TsMp4.Unsupported>(gabung(paketPat(listOf(0 to 0x10)), paketPmt(), videoPes(0L, esIdr())))
    }

    @Test fun pmtTerpotongDanLebihDariSatuPaketUnsupported() {
        // pointer_field menunjuk melewati akhir paket
        val pointerJauh = ByteArray(181) { 0xFF.toByte() }
        pointerJauh[0] = 180.toByte()
        var e = gagal<TsMp4.Unsupported>(gabung(paketPat(), tsPacket(pmtPid, true, pointerJauh)))
        assertTrue(e.message!!.contains("terpotong"))
        // section_length mengaku lebih panjang dari satu paket
        val secPanjang = pmtPayload(listOf(Triple(0x1B, vPid, ByteArray(0))), secLenOverride = 200)
        e = gagal<TsMp4.Unsupported>(gabung(paketPat(), tsPacket(pmtPid, true, secPanjang)))
        assertTrue(e.message!!.contains("satu paket"))
        // program_info_length raksasa: tidak ada stream yang terbaca
        val pilRaksasa = gabung(
            bytes(0, 0x02, 0xB0, 13, 0, 1, 0xC1, 0, 0, 0xE1, 0x01, 0xFF, 0xFF),
            ByteArray(4),
        )
        e = gagal<TsMp4.Unsupported>(gabung(paketPat(), tsPacket(pmtPid, true, pilRaksasa)))
        assertTrue(e.message!!.contains("video"))
    }

    @Test fun tanpaSampelVideoFail() {
        var e = gagal<TsRemux.Fail>(tsDasar(audioPes(0L, adts(bytes(1, 2, 3)))))
        assertTrue(e.message!!.contains("video"))
        // PES video ada tapi tidak pernah ada VCL
        e = gagal<TsRemux.Fail>(tsDasar(videoPes(0L, gabung(sc(), sps720, sc(), ppsData))))
        assertTrue(e.message!!.contains("video"))
    }

    @Test fun paketSebelumPmtDiabaikanDanPatKeduaTidakMembajak() {
        val ts = gabung(
            videoPes(0L, esIdr()), // sebelum PAT/PMT: dibuang
            paketPmt(), // PMT sebelum PAT: dibuang
            paketPat(),
            paketPmt(),
            videoPes(0L, esIdr()),
            paketPat(listOf(1 to 0x888)), // PAT kedua tidak membajak PID PMT
            tsPacket(0x888, true, pmtPayload(listOf(Triple(0x24, vPid, ByteArray(0))))),
            paketPmt(listOf(Triple(0x24, vPid, ByteArray(0)))), // PMT ulang sesudah selesai diabaikan
            videoPes(3600L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(2, stsz(d, trakVideo(d)).size)
    }

    // ---------- level paket TS ----------

    @Test fun syncByteRusakResync() {
        val dasar = tsDasar(videoPes(0L, esIdr()), videoPes(3600L, esNonIdr()))
        // sampah di depan dan di tengah (tanpa 0x47): parser geser sampai sync berikutnya
        val denganSampah = gabung(
            ByteArray(10),
            paketPat(),
            ByteArray(37) { 0xFF.toByte() },
            paketPmt(),
            videoPes(0L, esIdr()),
            ByteArray(5) { 0x11 },
            videoPes(3600L, esNonIdr()),
        )
        for (ts in listOf(dasar, denganSampah)) {
            val d = konversi(ts).mp4
            assertEquals(2, stsz(d, trakVideo(d)).size)
            assertEquals(listOf(2L to 3600L), stts(d, trakVideo(d)))
        }
        // sync byte satu paket null rusak: paket itu hilang, sisanya utuh
        val nullRusak = tsPacket(0x1FFF, false, ByteArray(184) { 0x22 })
        nullRusak[0] = 0x46
        val ts = gabung(paketPat(), paketPmt(), videoPes(0L, esIdr()), nullRusak, videoPes(3600L, esNonIdr()))
        val d = konversi(ts).mp4
        assertEquals(2, stsz(d, trakVideo(d)).size)
    }

    @Test fun paketTerakhirTerpotongDiabaikan() {
        val utuh = tsDasar(videoPes(0L, esIdr()), videoPes(3600L, esNonIdr()))
        // sisa potongan paket di ekor tidak menghalangi konversi
        val denganSisa = gabung(utuh, tsPacket(0x1FFF, false, ByteArray(184)).copyOf(100))
        val dSisa = konversi(denganSisa).mp4
        assertEquals(2, stsz(dSisa, trakVideo(dSisa)).size)
        // paket video terakhir terpotong: frame-nya hilang, frame sebelumnya tetap jadi
        val terpotong = utuh.copyOf(utuh.size - 88)
        val d = konversi(terpotong).mp4
        assertEquals(1, stsz(d, trakVideo(d)).size)
    }

    @Test fun paketTeiAdaptationDanPidLainDiabaikan() {
        val patTei = tsPacket(0, true, patPayload(listOf(1 to 0x999)), tei = true)
        val ts = gabung(
            patTei, // TEI: PAT rusak ini tidak boleh menetapkan PID PMT
            paketPat(),
            paketPmt(),
            paketMentah(vPid, false, 0, ByteArray(184) { 0xFF.toByte() }), // afc 0 terlarang
            paketMentah(vPid, false, 2, gabung(bytes(183, 0), ByteArray(182))), // adaptation saja
            paketMentah(vPid, true, 3, gabung(bytes(183, 0), ByteArray(182))), // adaptation memenuhi paket
            tsPacket(0x1FFF, true, ByteArray(184) { 0x47 }), // null packet
            pesPackets(0x777, 0xE0, 0L, 0L, esIdr()), // PID tidak dikenal
            videoPes(0L, esIdr()),
            videoPes(3600L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(2, stsz(d, trakVideo(d)).size)
    }

    /** Isi continuity counter paket-paket di [paket] berurutan mulai dari [mulai] (fixture lain selalu 0). */
    private fun conCc(paket: ByteArray, mulai: Int): ByteArray {
        val o = paket.copyOf()
        var c = mulai
        var i = 0
        while (i < o.size) {
            o[i + 3] = ((o[i + 3].toInt() and 0xF0) or (c and 0x0F)).toByte()
            c++
            i += 188
        }
        return o
    }

    @Test fun paketDuplikatDibuang() {
        // v0.36.122: paket kembar berurutan di PID yang sama (CC dan isi sama, pengiriman ulang) dibuang,
        // bukan jadi sampel ganda.
        val a = conCc(videoPes(0L, esIdr()), 0)
        val v2 = conCc(videoPes(3600L, esNonIdr()), a.size / 188)
        val d = konversi(tsDasar(a, v2, v2)).mp4
        assertEquals(2, stsz(d, trakVideo(d)).size)
    }

    @Test fun paketSamaTanpaCcBerubahTidakDibuang() {
        // pemuxer yang tidak menaikkan counter (selalu 0): paket berisi sama berturut-turut bukan duplikat
        val v2 = videoPes(3600L, esNonIdr())
        val d = konversi(tsDasar(videoPes(0L, esIdr()), v2, v2)).mp4
        assertEquals(3, stsz(d, trakVideo(d)).size)
    }

    // ---------- header PES ----------

    @Test fun pesHeaderRusakDibuang() {
        val startCodeRusak = tsPacket(
            vPid, true,
            gabung(bytes(0, 0, 2, 0xE0, 0, 0, 0x80, 0xC0, 10), ts5(3, 3600L), ts5(1, 3600L), esNonIdr()),
        )
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            startCodeRusak,
            pesPackets(vPid, 0xE0, 7200L, 7200L, esNonIdr(), hdlOverride = 200), // header melewati paket
            videoPes(10800L, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(2, stsz(d, trakVideo(d)).size)
        assertEquals(listOf(2L to 10800L), stts(d, trakVideo(d)))
    }

    @Test fun pesHeaderVarianFlags() {
        val ts = tsDasar(
            videoPes(0L, esIdr()),
            // flags 1 (terlarang): PTS di header tidak dibaca, frame pakai nominal
            pesPackets(vPid, 0xE0, 3600L, null, esNonIdr(), flagsOverride = 1, hdlOverride = 5),
            // flags 3 tapi header hanya memuat PTS: DTS dianggap tidak ada
            pesPackets(vPid, 0xE0, 7200L, null, esNonIdr(), flagsOverride = 3, hdlOverride = 5),
            // PES_packet_length dan stream_id tidak dicek parser
            pesPackets(vPid, 0xBD, 10800L, 10800L, esNonIdr(), lengthOverride = 5),
        )
        val d = konversi(ts).mp4
        assertEquals(4, stsz(d, trakVideo(d)).size)
        assertEquals(listOf(4L to 3600L), stts(d, trakVideo(d)))
        assertNull(kotakStbl(d, trakVideo(d), "ctts"))
    }

    @Test fun pesHanyaPtsTanpaDts() {
        val ts = tsDasar(
            pesPackets(vPid, 0xE0, 0L, null, esIdr()),
            pesPackets(vPid, 0xE0, 3600L, null, esNonIdr()),
        )
        val d = konversi(ts).mp4
        assertEquals(listOf(2L to 3600L), stts(d, trakVideo(d)))
        assertNull(kotakStbl(d, trakVideo(d), "ctts"))
    }

    // ---------- convert: batal, progress, aliran pendek ----------

    @Test fun batalDiTengahCancelled() {
        val ts = tsDasar(videoPes(0L, esIdr()), videoPes(3600L, esNonIdr()))
        gagal<TsRemux.Cancelled>(ts, batal = { true })
        var cek = 0
        gagal<TsRemux.Cancelled>(ts, batal = { ++cek > 3 })
    }

    @Test fun progressDanUkuranKembali() {
        val ts = tsDasar(videoPes(0L, esIdr()), audioPes(0L, adts(bytes(1, 2, 3))))
        val normal = konversi(ts)
        assertEquals(normal.mp4.size.toLong(), normal.kembali)
        assertEquals(normal.progress.sorted(), normal.progress)
        assertEquals(100, normal.progress.last())
        assertTrue(normal.progress.any { it in 1..89 })

        // srcSize tidak diketahui: progress baca dilewati, hanya tahap tulis 90..100
        val tanpaUkuran = konversi(ts, srcSize = 0L)
        assertTrue(tanpaUkuran.progress.all { it in 90..100 })
        assertEquals(100, tanpaUkuran.progress.last())

        // srcSize jauh lebih kecil dari aslinya: progress baca mentok 89, tidak melompat ke 100 duluan
        val ukuranSalah = konversi(ts, srcSize = 1L)
        assertEquals(ukuranSalah.progress.sorted(), ukuranSalah.progress)
        assertTrue(ukuranSalah.progress.contains(89))
        assertEquals(100, ukuranSalah.progress.last())
    }

    @Test fun inputShortRead() {
        val ts = tsDasar(
            videoPes(0L, esIdr(ByteArray(500) { 0x5A })),
            audioPes(0L, adts(bytes(1, 2, 3))),
            videoPes(3600L, esNonIdr()),
        )
        val normal = konversi(ts)
        val pendek = konversi(ts, input = AliranPendek(ts, 1))
        assertEquals(normal.mp4.size, pendek.mp4.size)
        assertEquals(stsz(normal.mp4, trakVideo(normal.mp4)), stsz(pendek.mp4, trakVideo(pendek.mp4)))
        assertEquals(stsz(normal.mp4, trakAudio(normal.mp4)), stsz(pendek.mp4, trakAudio(pendek.mp4)))
        assertEquals(normal.kembali, pendek.kembali)
    }
}
