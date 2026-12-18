package app.dumulbungkus.media

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * Pengubah `.ts` (H.264 + AAC ADTS) jadi `.mp4` dengan pemisah TS dan penulis MP4 sendiri, tanpa [android.media.MediaExtractor]
 * dan [android.media.MediaMuxer]. Alasannya: untuk TS, MediaExtractor menyerahkan satu PES audio sebagai satu sampel (isi 4-8 frame
 * AAC sekaligus) dan timestamp video-nya kembar di awal, jadi MP4 hasilnya ditolak pemutar berbasis ExoPlayer (source error).
 *
 * Yang dikerjakan di sini:
 * - video: tiap PES = satu unit akses; Annex B diubah ke panjang-berawalan, SPS/PPS masuk avcC, DTS/PTS asli dipakai (ctts untuk B-frame);
 * - audio: tiap frame ADTS jadi tepat satu sampel (1024 sampel per frame), lalu esds dibuat dari header ADTS;
 * - loncatan atau putaran timestamp (33 bit) dirapikan supaya waktu video selalu naik;
 * - hasil ditulis sebagai moov di depan (siap diputar sebelum selesai diunduh), isi sampel lewat file sementara [tmp].
 *
 * Yang tidak didukung (video selain H.264, suara selain AAC ADTS) dilaporkan lewat [Unsupported]; pemanggil lalu memakai jalur lama.
 */
// v0.36.386: internal lagi (v0.36.383 sempat public demi test di :app); TsMp4ParserTest sekarang di modul :media dan melihat internal
internal class TsMp4(
    private val input: InputStream,
    private val srcSize: Long,
    private val tmp: File,
    private val progress: (Int) -> Unit,
    private val cancelled: () -> Boolean,
) {
    /** Isi file tidak cocok untuk jalur ini; bukan galat, pemanggil mencoba jalur lain. */
    class Unsupported(message: String) : Exception(message)

    private class IntList {
        var a = IntArray(1024)
        var n = 0
        fun add(v: Int) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
    }

    private class LongList {
        var a = LongArray(1024)
        var n = 0
        fun add(v: Long) {
            if (n == a.size) a = a.copyOf(n * 2)
            a[n++] = v
        }
    }

    private class Buf {
        var a = ByteArray(1 shl 16)
        var n = 0
        fun ensure(c: Int) {
            if (c > a.size) a = a.copyOf(maxOf(c, a.size * 2))
        }
        fun add(s: ByteArray, off: Int, len: Int) {
            ensure(n + len)
            System.arraycopy(s, off, a, n, len)
            n += len
        }
        fun add1(v: Int) {
            ensure(n + 1)
            a[n++] = v.toByte()
        }
        fun clear() {
            n = 0
        }
    }

    private class Pes {
        val data = Buf()
        var pts = -1L
        var dts = -1L
        var has = false
    }

    private class Bits(val r: ByteArray) {
        var p = 0
        fun bit(): Int {
            val by = p shr 3
            val v = if (by >= r.size) 0 else (r[by].toInt() shr (7 - (p and 7))) and 1
            p++
            return v
        }
        fun ue(): Int {
            var z = 0
            while (bit() == 0 && z < 32) z++
            var v = 0L
            for (i in 0 until z) v = (v shl 1) or bit().toLong()
            return ((1L shl z) - 1 + v).toInt()
        }
        fun se(): Int {
            val k = ue()
            return if ((k and 1) == 1) (k + 1) / 2 else -(k / 2)
        }
    }

    private class W {
        val o = ByteArrayOutputStream()
        fun u8(v: Int): W {
            o.write(v)
            return this
        }
        fun u16(v: Int): W {
            o.write(v shr 8)
            o.write(v)
            return this
        }
        fun u32(v: Long): W {
            o.write((v shr 24).toInt())
            o.write((v shr 16).toInt())
            o.write((v shr 8).toInt())
            o.write(v.toInt())
            return this
        }
        fun u32(v: Int): W = u32(v.toLong() and 0xFFFFFFFFL)
        fun u64(v: Long): W {
            u32(v ushr 32)
            u32(v and 0xFFFFFFFFL)
            return this
        }
        fun b(x: ByteArray): W {
            o.write(x, 0, x.size)
            return this
        }
        fun str(s: String): W {
            for (i in s.indices) o.write(s[i].code)
            return this
        }
        fun zero(n: Int): W {
            for (i in 0 until n) o.write(0)
            return this
        }
        fun d(): ByteArray = o.toByteArray()
    }

    private val pkt = ByteArray(188)
    private var bytesRead = 0L
    private var pmtPid = -1
    private var vPid = -1
    private var aPid = -1
    private var pmtDone = false
    private val vPes = Pes()
    private val aPes = Pes()

    /**
     * Paket terakhir satu trek. Paket kembar (isi sama persis, termasuk continuity counter; pemancar boleh mengirim ulang
     * satu kali) dibuang. Hanya berlaku kalau counter di trek itu pernah berubah: pemuxer yang tidak menaikkan counter
     * (selalu 0) bisa mengirim paket berisi sama berturut-turut yang sah.
     */
    private class Last {
        val b = ByteArray(188)
        var set = false
        var ccVaries = false
    }

    private val vLast = Last()
    private val aLast = Last()

    private fun repeated(l: Last): Boolean {
        val dup = l.set && l.ccVaries && java.util.Arrays.equals(l.b, pkt)
        if (!dup) {
            if (l.set && (l.b[3].toInt() and 0x0F) != (pkt[3].toInt() and 0x0F)) l.ccVaries = true
            System.arraycopy(pkt, 0, l.b, 0, 188)
            l.set = true
        }
        return dup
    }

    // video
    private var sps: ByteArray? = null
    private var pps: ByteArray? = null
    private var vHasFirst = false
    private var vPrevRaw = 0L
    private var vPrevOut = 0L
    private var vDts0Raw = 0L
    private var vNominal = 3600L
    private var vMinPts = Long.MAX_VALUE
    private var vMaxPts = Long.MIN_VALUE
    private val vDts = LongList()
    private val vCto = IntList()
    private val vSizes = IntList()
    private val vSync = IntList()

    // audio
    private val aAcc = Buf()
    private var aHasFirst = false
    private var aPts0Raw = 0L
    private var aObj = 0
    private var aFreq = 0
    private var aCh = 0
    private var aCount = 0
    private val aSizes = IntList()

    // isi sampel di file sementara, dipotong jadi chunk tiap ganti trek
    private lateinit var mdat: OutputStream
    private var pos = 0L
    private var curTrack = -1
    private val chOff = arrayOf(LongList(), LongList())
    private val chCnt = arrayOf(IntList(), IntList())
    private val au = Buf()

    private fun u(i: Int): Int = pkt[i].toInt() and 0xFF

    private fun readFully(b: ByteArray, off: Int, len: Int): Boolean {
        var got = 0
        while (got < len) {
            val r = input.read(b, off + got, len - got)
            if (r < 0) return false
            got += r
        }
        bytesRead += len
        return true
    }

    private fun nextPacket(): Boolean {
        if (!readFully(pkt, 0, 188)) return false
        while (pkt[0].toInt() != 0x47) {
            // keluar jalur: geser sampai ketemu 0x47 berikutnya, lalu isi sisanya
            var i = 1
            while (i < 188 && pkt[i].toInt() != 0x47) i++
            System.arraycopy(pkt, i, pkt, 0, 188 - i)
            if (!readFully(pkt, 188 - i, i)) return false
        }
        return true
    }

    /**
     * Baca seluruh [input], lalu tulis MP4 ke aliran yang dibuka [openOut] (baru dibuka saat sudah pasti cocok).
     * Mengembalikan ukuran MP4 yang seharusnya sudah tertulis, supaya pemanggil bisa mencocokkannya dengan file tujuan.
     */
    fun convert(openOut: () -> OutputStream): Long {
        mdat = BufferedOutputStream(FileOutputStream(tmp), 1 shl 20)
        var closed = false
        try {
            var lastPct = -1
            while (nextPacket()) {
                if (cancelled()) throw TsRemux.Cancelled()
                handle()
                if (srcSize > 0L) {
                    val p = minOf(89L, bytesRead * 90L / srcSize).toInt()
                    if (p != lastPct) {
                        lastPct = p
                        progress(p)
                    }
                }
            }
            flushVideo()
            flushAudio()
            // v0.36.105: close() yang mengosongkan sisa buffer; galatnya (disk penuh) harus sampai ke pemanggil, tidak ditelan
            mdat.close()
            closed = true
        } finally {
            if (!closed) {
                try {
                    mdat.close()
                } catch (_: IOException) {
                }
            }
        }
        if (!pmtDone) throw Unsupported("tabel program TS tidak ditemukan")
        if (vSizes.n == 0) throw TsRemux.Fail("tidak ada data video yang terbaca")
        // header moov dihitung dari pos (byte yang direncanakan): kalau berkas sementara lebih pendek, MP4-nya akan menunjuk ke ruang kosong
        RemuxCheck.tmpProblem(tmp.length(), pos)?.let { throw TsRemux.Fail(it) }
        return finish(openOut)
    }

    private fun handle() {
        val pid = ((u(1) and 0x1F) shl 8) or u(2)
        val pusi = (u(1) and 0x40) != 0
        if ((u(1) and 0x80) != 0) return
        val afc = (u(3) shr 4) and 3
        if ((afc and 1) == 0) return
        var off = 4
        if ((afc and 2) != 0) off += 1 + u(4)
        if (off >= 188) return
        if (pid == 0 && pmtPid < 0) {
            if (pusi) parsePat(off)
            return
        }
        if (pid == pmtPid && !pmtDone) {
            if (pusi) parsePmt(off)
            return
        }
        if (!pmtDone) return
        if (pid == vPid) {
            if (repeated(vLast)) return
            pes(vPes, pusi, off, true)
        } else if (pid == aPid) {
            if (repeated(aLast)) return
            pes(aPes, pusi, off, false)
        }
    }

    private fun parsePat(off: Int) {
        val s = off + 1 + u(off)
        if (s + 8 > 188) return
        val secLen = ((u(s + 1) and 0x0F) shl 8) or u(s + 2)
        val end = minOf(188, s + 3 + secLen - 4)
        var p = s + 8
        while (p + 4 <= end) {
            val prog = (u(p) shl 8) or u(p + 1)
            if (prog != 0) {
                pmtPid = ((u(p + 2) and 0x1F) shl 8) or u(p + 3)
                return
            }
            p += 4
        }
    }

    private fun parsePmt(off: Int) {
        val s = off + 1 + u(off)
        if (s + 12 > 188) throw Unsupported("PMT terpotong")
        val secLen = ((u(s + 1) and 0x0F) shl 8) or u(s + 2)
        if (s + 3 + secLen > 188) throw Unsupported("PMT lebih dari satu paket")
        val end = s + 3 + secLen - 4
        val pil = ((u(s + 10) and 0x0F) shl 8) or u(s + 11)
        var otherV = 0
        var otherA = 0
        var p = s + 12 + pil
        while (p + 5 <= end) {
            val type = u(p)
            val epid = ((u(p + 1) and 0x1F) shl 8) or u(p + 2)
            val esLen = ((u(p + 3) and 0x0F) shl 8) or u(p + 4)
            p += 5 + esLen
            if (type == 0x1B) {
                if (vPid < 0) vPid = epid
            } else if (type == 0x01 || type == 0x02 || type == 0x10 || type == 0x24 || type == 0x42) {
                otherV++
            } else if (type == 0x0F) {
                if (aPid < 0) aPid = epid
            } else if (type == 0x03 || type == 0x04 || type == 0x11 || type == 0x81 || type == 0x87) {
                otherA++
            }
        }
        if (vPid < 0) throw Unsupported(if (otherV > 0) "codec video bukan H.264" else "tidak ada trek video")
        if (aPid < 0 && otherA > 0) throw Unsupported("codec suara bukan AAC ADTS")
        pmtDone = true
    }

    private fun ts5(o: Int): Long =
        ((u(o).toLong() and 0x0E) shl 29) or (u(o + 1).toLong() shl 22) or ((u(o + 2).toLong() and 0xFE) shl 14) or
            (u(o + 3).toLong() shl 7) or (u(o + 4).toLong() shr 1)

    private fun pes(p: Pes, pusi: Boolean, off: Int, video: Boolean) {
        if (pusi) {
            if (video) flushVideo() else flushAudio()
            p.data.clear()
            p.pts = -1L
            p.dts = -1L
            p.has = false
            if (off + 9 > 188 || u(off) != 0 || u(off + 1) != 0 || u(off + 2) != 1) return
            val flags = (u(off + 7) shr 6) and 3
            val hdl = u(off + 8)
            if (off + 9 + hdl > 188) return
            if (flags >= 2 && hdl >= 5) p.pts = ts5(off + 9)
            if (flags == 3 && hdl >= 10) p.dts = ts5(off + 14)
            p.has = true
            val es = off + 9 + hdl
            if (es < 188) p.data.add(pkt, es, 188 - es)
        } else if (p.has) {
            p.data.add(pkt, off, 188 - off)
        }
    }

    // ---------- video

    private fun flushVideo() {
        val p = vPes
        if (!p.has || p.data.n == 0) {
            p.has = false
            return
        }
        val d = p.data.a
        val n = p.data.n
        au.clear()
        var idr = false
        var vcl = false
        var s = nextStart(d, 0, n)
        while (s >= 0) {
            val ns = nextStart(d, s + 3, n)
            var e = if (ns >= 0) ns else n
            // nol penutup = bagian awal start code 4 byte berikutnya
            while (e > s + 3 && d[e - 1].toInt() == 0) e--
            val len = e - (s + 3)
            if (len > 0) {
                val t = d[s + 3].toInt() and 0x1F
                if (t == 7) {
                    if (sps == null) sps = d.copyOfRange(s + 3, e)
                } else if (t == 8) {
                    if (pps == null) pps = d.copyOfRange(s + 3, e)
                } else if (t != 9) {
                    if (t in 1..5) vcl = true
                    if (t == 5) idr = true
                    au.add1(len shr 24)
                    au.add1(len shr 16)
                    au.add1(len shr 8)
                    au.add1(len)
                    au.add(d, s + 3, len)
                }
            }
            s = ns
        }
        p.has = false
        if (!vcl) return
        val raw = if (p.dts >= 0L) p.dts else p.pts
        val outDts: Long
        if (!vHasFirst) {
            if (raw < 0L) return
            vHasFirst = true
            vDts0Raw = raw
            vPrevRaw = raw
            vPrevOut = 0L
            outDts = 0L
        } else {
            val r = if (raw < 0L) vPrevRaw + vNominal else raw
            var dd = signed33(r - vPrevRaw)
            if (dd <= 0L || dd > 450000L) dd = vNominal else vNominal = dd
            outDts = vPrevOut + dd
            vPrevRaw = r
            vPrevOut = outDts
        }
        var c = 0L
        if (p.pts >= 0L && p.dts >= 0L) {
            c = signed33(p.pts - p.dts)
            if (c < 0L || c > 180000L) c = 0L
        }
        vDts.add(outDts)
        vCto.add(c.toInt())
        vSizes.add(au.n)
        if (idr) vSync.add(vSizes.n)
        if (outDts + c < vMinPts) vMinPts = outDts + c
        if (outDts + c > vMaxPts) vMaxPts = outDts + c
        writeSample(0, au.a, 0, au.n)
    }

    // v0.36.121: internal (bukan private) supaya bisa diuji langsung di TsMp4ParserTest; perilaku tidak berubah
    internal fun nextStart(d: ByteArray, from: Int, n: Int): Int {
        var i = from
        while (i + 2 < n) {
            val c = d[i + 2].toInt()
            if (c > 1) {
                i += 3
            } else if (c == 1 && d[i].toInt() == 0 && d[i + 1].toInt() == 0) {
                return i
            } else {
                i++
            }
        }
        return -1
    }

    // ---------- audio

    private fun flushAudio() {
        val p = aPes
        if (!p.has) return
        p.has = false
        if (p.data.n > 0) aAcc.add(p.data.a, 0, p.data.n)
        val a = aAcc.a
        val n = aAcc.n
        var q = 0
        while (n - q >= 7) {
            if ((a[q].toInt() and 0xFF) != 0xFF || (a[q + 1].toInt() and 0xF0) != 0xF0) {
                q++
                continue
            }
            val hdr = if ((a[q + 1].toInt() and 1) == 1) 7 else 9
            val fl = ((a[q + 3].toInt() and 3) shl 11) or ((a[q + 4].toInt() and 0xFF) shl 3) or ((a[q + 5].toInt() and 0xFF) shr 5)
            if (fl < hdr) {
                q++
                continue
            }
            if (n - q < fl) break
            if (!aHasFirst) {
                val fq = (a[q + 2].toInt() shr 2) and 15
                if (fq > 12) {
                    q++
                    continue
                }
                aObj = ((a[q + 2].toInt() shr 6) and 3) + 1
                aFreq = fq
                aCh = ((a[q + 2].toInt() and 1) shl 2) or ((a[q + 3].toInt() shr 6) and 3)
                aHasFirst = true
                aPts0Raw = if (p.pts >= 0L) p.pts else if (vHasFirst) vDts0Raw else 0L
            }
            aSizes.add(fl - hdr)
            writeSample(1, a, q + hdr, fl - hdr)
            aCount++
            q += fl
        }
        if (q > 0) {
            System.arraycopy(a, q, a, 0, n - q)
            aAcc.n = n - q
        }
    }

    private fun writeSample(track: Int, b: ByteArray, off: Int, len: Int) {
        if (curTrack != track) {
            curTrack = track
            chOff[track].add(pos)
            chCnt[track].add(0)
        }
        chCnt[track].a[chCnt[track].n - 1]++
        mdat.write(b, off, len)
        pos += len
    }

    // ---------- MP4

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        var len = 8
        for (p in parts) len += p.size
        val w = W().u32(len).str(type)
        for (p in parts) w.b(p)
        return w.d()
    }

    private fun full(type: String, flags: Int, vararg parts: ByteArray): ByteArray {
        val w = W().u32(flags)
        for (p in parts) w.b(p)
        return box(type, w.d())
    }

    // v0.36.121: internal (bukan private) supaya bisa diuji langsung di TsMp4ParserTest; perilaku tidak berubah
    internal fun spsSize(s: ByteArray): IntArray {
        val o = ByteArrayOutputStream()
        var z = 0
        for (i in 1 until s.size) {
            val v = s[i].toInt() and 0xFF
            if (z >= 2 && v == 3) {
                z = 0
                continue
            }
            z = if (v == 0) z + 1 else 0
            o.write(v)
        }
        val br = Bits(o.toByteArray())
        var profile = 0
        for (i in 0 until 8) profile = (profile shl 1) or br.bit()
        for (i in 0 until 16) br.bit()
        br.ue()
        var chroma = 1
        if (profile == 100 || profile == 110 || profile == 122 || profile == 244 || profile == 44 || profile == 83 ||
            profile == 86 || profile == 118 || profile == 128 || profile == 138 || profile == 139 || profile == 134 || profile == 135
        ) {
            chroma = br.ue()
            if (chroma == 3) br.bit()
            br.ue()
            br.ue()
            br.bit()
            if (br.bit() == 1) {
                val lists = if (chroma != 3) 8 else 12
                for (i in 0 until lists) {
                    if (br.bit() == 1) {
                        val size = if (i < 6) 16 else 64
                        var last = 8
                        var next = 8
                        for (j in 0 until size) {
                            if (next != 0) next = (last + br.se() + 256) % 256
                            last = if (next == 0) last else next
                        }
                    }
                }
            }
        }
        br.ue()
        val poc = br.ue()
        if (poc == 0) {
            br.ue()
        } else if (poc == 1) {
            br.bit()
            br.se()
            br.se()
            val k = br.ue()
            for (i in 0 until k) br.se()
        }
        br.ue()
        br.bit()
        val w = br.ue() + 1
        val h = br.ue() + 1
        val fmo = br.bit()
        if (fmo == 0) br.bit()
        br.bit()
        var cl = 0
        var cr = 0
        var ct = 0
        var cb = 0
        if (br.bit() == 1) {
            cl = br.ue()
            cr = br.ue()
            ct = br.ue()
            cb = br.ue()
        }
        val cux = if (chroma == 1 || chroma == 2) 2 else 1
        val cuy = (if (chroma == 1) 2 else 1) * (2 - fmo)
        return intArrayOf(w * 16 - (cl + cr) * cux, (2 - fmo) * h * 16 - (ct + cb) * cuy)
    }

    private fun matrix(): ByteArray =
        W().u32(0x00010000).u32(0).u32(0).u32(0).u32(0x00010000).u32(0).u32(0).u32(0).u32(0x40000000L).d()

    private fun stts(dts: LongArray, n: Int, lastDelta: Long): ByteArray {
        val cnt = ArrayList<Long>()
        val dur = ArrayList<Long>()
        for (i in 0 until n) {
            val d = if (i + 1 < n) dts[i + 1] - dts[i] else lastDelta
            if (cnt.isNotEmpty() && dur[dur.size - 1] == d) {
                cnt[cnt.size - 1] = cnt[cnt.size - 1] + 1L
            } else {
                cnt.add(1L)
                dur.add(d)
            }
        }
        val w = W().u32(cnt.size)
        for (i in cnt.indices) w.u32(cnt[i]).u32(dur[i])
        return full("stts", 0, w.d())
    }

    private fun chunkTables(t: Int, dataStart: Long, co64: Boolean): ByteArray {
        val cc = chCnt[t]
        val co = chOff[t]
        val scb = W()
        var runs = 0
        var prev = -1
        for (i in 0 until cc.n) {
            if (cc.a[i] != prev) {
                scb.u32(i + 1).u32(cc.a[i]).u32(1)
                prev = cc.a[i]
                runs++
            }
        }
        val sc = W().u32(runs).b(scb.d())
        val off = W().u32(co.n)
        for (i in 0 until co.n) {
            if (co64) off.u64(dataStart + co.a[i]) else off.u32(dataStart + co.a[i])
        }
        return W().b(full("stsc", 0, sc.d())).b(full(if (co64) "co64" else "stco", 0, off.d())).d()
    }

    private fun trak(
        id: Int,
        video: Boolean,
        trackDur: Long,
        w: Int,
        h: Int,
        mediaTs: Long,
        mediaDur: Long,
        hdlr: String,
        hname: String,
        mhd: ByteArray,
        stbl: ByteArray,
        gap: Long,
        seg: Long,
        mediaTime: Long,
    ): ByteArray {
        val now = System.currentTimeMillis() / 1000 + 2082844800L
        val tkhd = full(
            "tkhd", 3,
            W().u32(now).u32(now).u32(id).u32(0).u32(trackDur).zero(8).u16(0).u16(0).u16(if (video) 0 else 0x0100).u16(0)
                .b(matrix()).u32(w.toLong() shl 16).u32(h.toLong() shl 16).d(),
        )
        val el = W()
        var cnt = 0
        if (gap > 0L) {
            el.u32(gap).u32(0xFFFFFFFFL).u32(0x00010000)
            cnt++
        }
        el.u32(seg).u32(mediaTime).u32(0x00010000)
        cnt++
        val edts = box("edts", full("elst", 0, W().u32(cnt).b(el.d()).d()))
        val mdhd = full("mdhd", 0, W().u32(now).u32(now).u32(mediaTs).u32(mediaDur).u16(0x55C4).u16(0).d())
        val hd = full("hdlr", 0, W().u32(0).str(hdlr).zero(12).str(hname).u8(0).d())
        val dinf = box("dinf", full("dref", 0, W().u32(1).d(), full("url ", 1)))
        val minf = box("minf", mhd, dinf, stbl)
        return box("trak", tkhd, edts, box("mdia", mdhd, hd, minf))
    }

    private fun buildMoov(dataStart: Long, co64: Boolean): ByteArray {
        val ts = 90000L
        val sp = sps ?: throw TsRemux.Fail("data video tidak lengkap (SPS tidak ada)")
        // v0.36.122: SPS < 4 byte membuat sp[1..3] keluar batas (IndexOutOfBounds, lolos dari jalur cadangan); PPS hilang menghasilkan avcC tak valid
        if (sp.size < 4) throw TsRemux.Fail("data video tidak lengkap (SPS terlalu pendek)")
        val pp = pps ?: throw TsRemux.Fail("data video tidak lengkap (PPS tidak ada)")
        val n = vSizes.n
        val dts = vDts.a.copyOf(n)
        var lastDelta = if (n > 1) dts[n - 1] - dts[n - 2] else 3600L
        if (lastDelta <= 0L) lastDelta = 3600L
        val vMediaDur = dts[n - 1] + lastDelta
        val wh = spsSize(sp)
        val dAV = if (aHasFirst) signed33(aPts0Raw - vDts0Raw) else 0L
        val p0 = if (aHasFirst) minOf(vMinPts, dAV) else vMinPts
        val gapV = vMinPts - p0
        val segV = maxOf(0L, vMaxPts + lastDelta - vMinPts)
        val sr = if (aHasFirst) SR[aFreq] else 0
        val aMediaDur = aCount.toLong() * 1024L
        val segA = if (aHasFirst) aMediaDur * ts / sr else 0L
        val gapA = if (aHasFirst) dAV - p0 else 0L
        val movieDur = maxOf(gapV + segV, if (aHasFirst) gapA + segA else 0L)
        val now = System.currentTimeMillis() / 1000 + 2082844800L

        val avcC = box(
            "avcC",
            W().u8(1).u8(sp[1].toInt() and 0xFF).u8(sp[2].toInt() and 0xFF).u8(sp[3].toInt() and 0xFF).u8(0xFF).u8(0xE1)
                .u16(sp.size).b(sp).u8(1).u16(pp.size).b(pp).d(),
        )
        val avc1 = box(
            "avc1",
            W().zero(6).u16(1).u16(0).u16(0).zero(12).u16(wh[0]).u16(wh[1]).u32(0x00480000).u32(0x00480000).u32(0).u16(1)
                .zero(32).u16(0x18).u16(0xFFFF).d(),
            avcC,
        )
        val stsd = full("stsd", 0, W().u32(1).d(), avc1)
        var anyCto = false
        for (i in 0 until n) {
            if (vCto.a[i] != 0) {
                anyCto = true
                break
            }
        }
        var ctts = ByteArray(0)
        if (anyCto) {
            val cnt = ArrayList<Long>()
            val off = ArrayList<Long>()
            for (i in 0 until n) {
                val c = vCto.a[i].toLong()
                if (cnt.isNotEmpty() && off[off.size - 1] == c) {
                    cnt[cnt.size - 1] = cnt[cnt.size - 1] + 1L
                } else {
                    cnt.add(1L)
                    off.add(c)
                }
            }
            val w = W().u32(cnt.size)
            for (i in cnt.indices) w.u32(cnt[i]).u32(off[i])
            ctts = full("ctts", 0, w.d())
        }
        var stss = ByteArray(0)
        if (vSync.n == 0) {
            // v0.36.122: tanpa IDR sama sekali, stss kosong ditolak pemutar yang ketat; tandai sampel pertama sebagai titik mulai
            stss = full("stss", 0, W().u32(1).u32(1).d())
        } else if (vSync.n != n) {
            val w = W().u32(vSync.n)
            for (i in 0 until vSync.n) w.u32(vSync.a[i])
            stss = full("stss", 0, w.d())
        }
        val sz = W().u32(0).u32(n)
        for (i in 0 until n) sz.u32(vSizes.a[i])
        val stbl = box("stbl", stsd, stts(dts, n, lastDelta), ctts, stss, chunkTables(0, dataStart, co64), full("stsz", 0, sz.d()))
        val vtrak = trak(
            1, true, gapV + segV, wh[0], wh[1], ts, vMediaDur, "vide", "VideoHandler",
            full("vmhd", 1, W().u16(0).u16(0).u16(0).u16(0).d()), stbl, gapV, segV, vMinPts,
        )

        var atrak = ByteArray(0)
        if (aHasFirst) {
            val asc = byteArrayOf(((aObj shl 3) or (aFreq shr 1)).toByte(), (((aFreq and 1) shl 7) or (aCh shl 3)).toByte())
            val dsi = W().u8(5).u8(2).b(asc).d()
            val dcd = W().u8(4).u8(13 + dsi.size).u8(0x40).u8(0x15).u8(0).u16(0).u32(0).u32(0).b(dsi).d()
            val esd = W().u8(3).u8(3 + dcd.size + 3).u16(0).u8(0).b(dcd).u8(6).u8(1).u8(2).d()
            val mp4a = box(
                "mp4a",
                W().zero(6).u16(1).zero(8).u16(maxOf(aCh, 1)).u16(16).u16(0).u16(0).u32(sr.toLong() shl 16).d(),
                full("esds", 0, esd),
            )
            val astsd = full("stsd", 0, W().u32(1).d(), mp4a)
            val astts = full("stts", 0, W().u32(1).u32(aCount).u32(1024).d())
            val asz = W().u32(0).u32(aCount)
            for (i in 0 until aCount) asz.u32(aSizes.a[i])
            val astbl = box("stbl", astsd, astts, chunkTables(1, dataStart, co64), full("stsz", 0, asz.d()))
            atrak = trak(
                2, false, gapA + segA, 0, 0, sr.toLong(), aMediaDur, "soun", "SoundHandler",
                full("smhd", 0, W().u16(0).u16(0).d()), astbl, gapA, segA, 0L,
            )
        }
        val mvhd = full(
            "mvhd", 0,
            W().u32(now).u32(now).u32(ts).u32(movieDur).u32(0x00010000).u16(0x0100).u16(0).zero(8).b(matrix()).zero(24)
                .u32(if (aHasFirst) 3 else 2).d(),
        )
        return box("moov", mvhd, vtrak, atrak)
    }

    private fun finish(openOut: () -> OutputStream): Long {
        val ftyp = box("ftyp", W().str("isom").u32(512).str("isom").str("iso2").str("avc1").str("mp41").d())
        val dataLen = pos
        val big = dataLen + 8 > 0xFFFFFFFFL
        val mdatHdr = if (big) 16 else 8
        var co64 = false
        var moov = buildMoov(0L, false)
        var start = ftyp.size + moov.size + mdatHdr.toLong()
        if (start + dataLen > 0xFFFFFFFFL) {
            co64 = true
            moov = buildMoov(0L, true)
            start = ftyp.size + moov.size + mdatHdr.toLong()
        }
        moov = buildMoov(start, co64)
        openOut().use { out ->
            out.write(ftyp)
            out.write(moov)
            if (big) out.write(W().u32(1).str("mdat").u64(dataLen + 16).d()) else out.write(W().u32(dataLen + 8).str("mdat").d())
            FileInputStream(tmp).use { ins ->
                val b = ByteArray(256 * 1024)
                var done = 0L
                var last = -1
                while (true) {
                    if (cancelled()) throw TsRemux.Cancelled()
                    val r = ins.read(b)
                    if (r < 0) break
                    out.write(b, 0, r)
                    done += r
                    val p = 90 + minOf(9L, done * 9L / maxOf(1L, dataLen)).toInt()
                    if (p != last) {
                        last = p
                        progress(p)
                    }
                }
                RemuxCheck.copyProblem(done, dataLen)?.let { throw TsRemux.Fail(it) }
            }
            out.flush()
        }
        progress(100)
        return ftyp.size + moov.size + mdatHdr + dataLen
    }

    // v0.36.121: internal (bukan private) supaya signed33 bisa diuji langsung di TsMp4ParserTest; perilaku tidak berubah
    internal companion object {
        const val MOD33 = 1L shl 33
        const val HALF33 = 1L shl 32
        val SR = intArrayOf(96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350)

        /** Selisih dua timestamp 33 bit sebagai bilangan bertanda (menangani putaran). */
        fun signed33(d0: Long): Long {
            val d = ((d0 % MOD33) + MOD33) % MOD33
            return if (d >= HALF33) d - MOD33 else d
        }
    }
}
