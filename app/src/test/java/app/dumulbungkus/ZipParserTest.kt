package app.dumulbungkus

import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipDownloader
import app.dumulbungkus.download.ZipFreshProof
import app.dumulbungkus.download.ZipRead
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * v0.36.121: parser zip — [ZipDirectory.read] (penutup/EOCD + central directory), [ZipDirectory.failedCount]
 * (laporan `_gagal.txt`), [ZipDirectory.matched], plus sisi baca/nama di [ZipDownloader] ([ZipDownloader.peekEntryNames]
 * dan [ZipDownloader.plan]; nama kembar murninya sudah di [ZipNamesTest]).
 *
 * Fixture byte zip dibangun programatis (lihat [Entri]/[rakit]) supaya kasus yang tidak bisa dibuat
 * [ZipOutputStream] — ZIP64 jenuh, komentar berisi penutup palsu, entry terpotong, dsb — bisa dibuat persis.
 * Kasus bertanda TEMUAN mengunci perilaku sekarang yang patut dipertanyakan; kalau perilakunya diperbaiki,
 * test itu yang diubah, bukan diam-diam dilonggarkan.
 */
class ZipParserTest {

    // ---------- perkakas fixture ----------

    private fun b(s: String): ByteArray = s.toByteArray(Charsets.UTF_8)

    private fun ByteArrayOutputStream.u16(v: Int) {
        write(v and 0xFF); write((v shr 8) and 0xFF)
    }

    private fun ByteArrayOutputStream.u32(v: Long) {
        for (i in 0 until 4) write(((v shr (8 * i)) and 0xFF).toInt())
    }

    private fun ByteArrayOutputStream.u64(v: Long) {
        for (i in 0 until 8) write(((v shr (8 * i)) and 0xFF).toInt())
    }

    private fun gabung(vararg bagian: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        for (p in bagian) out.write(p)
        return out.toByteArray()
    }

    /** Deflate mentah (tanpa pembungkus zlib), seperti isi entry metode 8. */
    private fun deflateMentah(data: ByteArray): ByteArray {
        val d = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            d.setInput(data)
            d.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!d.finished()) out.write(buf, 0, d.deflate(buf))
            return out.toByteArray()
        } finally {
            d.end()
        }
    }

    /** Extra field ZIP64 (0x0001): nilai 64-bit berurutan untuk kolom yang jenuh (ukuran asli, tersimpan, offset). */
    private fun extraZip64(vararg nilai: Long): ByteArray {
        val out = ByteArrayOutputStream()
        out.u16(0x0001); out.u16(nilai.size * 8)
        for (v in nilai) out.u64(v)
        return out.toByteArray()
    }

    /** Record EOCD64 + locator-nya, seperti yang ditulis alat zip64 sebelum EOCD biasa. */
    private fun eocd64DanLocator(jumlah: Long, cenSize: Long, cenOff: Long, offsetRecord: Long): ByteArray {
        val out = ByteArrayOutputStream()
        out.u32(0x06064b50); out.u64(44) // tanda + ukuran sisa record
        out.u16(45); out.u16(45) // versi pembuat / dibutuhkan
        out.u32(0); out.u32(0) // disk ini / disk central directory
        out.u64(jumlah); out.u64(jumlah)
        out.u64(cenSize); out.u64(cenOff)
        out.u32(0x07064b50); out.u32(0); out.u64(offsetRecord); out.u32(1) // locator
        return out.toByteArray()
    }

    /**
     * Satu entry fixture. Bawaan: header lokal dan central directory konsisten dengan [data].
     * Kolom `*Cen` menimpa yang tertulis di central directory saja; `*Diklaim` menimpa kolom panjangnya saja
     * (byte aslinya tetap pendek) untuk membuat entry terpotong.
     */
    private class Entri(
        val nama: String,
        val data: ByteArray = ByteArray(0),
        val metode: Int = 0,
        val metodeCen: Int? = null,
        val flagCen: Int? = null,
        val rawCen: Long? = null,
        val compCen: Long? = null,
        val offCen: Long? = null,
        val extraLokal: ByteArray = ByteArray(0),
        val extraCen: ByteArray = ByteArray(0),
        val komentarCen: ByteArray = ByteArray(0),
        val namaBytes: ByteArray? = null,
        val namaLokal: String? = null,
        val isiTersimpan: ByteArray? = null,
        val deskriptor: Boolean = false,
        val deskriptorTanda: Boolean = true,
        val tanpaLokal: Boolean = false,
        val tandaLokal: Long = 0x04034b50,
        val tandaCen: Long = 0x02014b50,
        val namaDiklaim: Int? = null,
        val extraDiklaim: Int? = null,
        val komentarDiklaim: Int? = null,
    )

    private class HasilLokal(val bytes: ByteArray, val comp: Long, val crc: Long)

    /** Header lokal + isi tersimpan (+ data descriptor bila diminta) untuk satu [Entri]. */
    private fun bytesLokal(e: Entri): HasilLokal {
        val isi = e.isiTersimpan ?: if (e.metode == 8) deflateMentah(e.data) else e.data
        val crc = CRC32().apply { update(e.data) }.value
        val nama = e.namaLokal?.let { b(it) } ?: e.namaBytes ?: b(e.nama)
        val out = ByteArrayOutputStream()
        out.u32(e.tandaLokal); out.u16(20)
        out.u16(0x800 or if (e.deskriptor) 0x8 else 0) // nama UTF-8 (+ bit data descriptor)
        out.u16(e.metode); out.u16(0); out.u16(0) // waktu/tanggal
        if (e.deskriptor) {
            out.u32(0); out.u32(0); out.u32(0) // ukuran baru diketahui sesudah isi (di descriptor + central)
        } else {
            out.u32(crc); out.u32(isi.size.toLong()); out.u32(e.data.size.toLong())
        }
        out.u16(nama.size); out.u16(e.extraLokal.size)
        out.write(nama); out.write(e.extraLokal); out.write(isi)
        if (e.deskriptor) {
            if (e.deskriptorTanda) out.u32(0x08074b50)
            out.u32(crc); out.u32(isi.size.toLong()); out.u32(e.data.size.toLong())
        }
        return HasilLokal(out.toByteArray(), isi.size.toLong(), crc)
    }

    /**
     * Rakit zip utuh: header lokal semua entry, [sebelumCen], central directory, [sebelumEocd], lalu EOCD
     * dengan [komentarZip]. Jumlah/ukuran/offset EOCD bawaan konsisten; timpa untuk membuat zip rusak/jenuh.
     */
    private fun rakit(
        entri: List<Entri>,
        komentarZip: ByteArray = ByteArray(0),
        jumlah: Int? = null,
        cenSize: Long? = null,
        cenOff: Long? = null,
        disk: Int = 0,
        diskCen: Int = 0,
        jumlahDisk: Int? = null,
        sebelumCen: ByteArray = ByteArray(0),
        sebelumEocd: ByteArray = ByteArray(0),
    ): ByteArray {
        val lokal = ByteArrayOutputStream()
        val cen = ByteArrayOutputStream()
        for (e in entri) {
            val hasil = bytesLokal(e)
            val offset = lokal.size().toLong()
            if (!e.tanpaLokal) lokal.write(hasil.bytes)
            val nama = e.namaBytes ?: b(e.nama)
            cen.u32(e.tandaCen); cen.u16(20); cen.u16(20)
            cen.u16(e.flagCen ?: (0x800 or if (e.deskriptor) 0x8 else 0))
            cen.u16(e.metodeCen ?: e.metode); cen.u16(0); cen.u16(0)
            cen.u32(hasil.crc)
            cen.u32(e.compCen ?: hasil.comp)
            cen.u32(e.rawCen ?: e.data.size.toLong())
            cen.u16(e.namaDiklaim ?: nama.size)
            cen.u16(e.extraDiklaim ?: e.extraCen.size)
            cen.u16(e.komentarDiklaim ?: e.komentarCen.size)
            cen.u16(0); cen.u16(0); cen.u32(0) // disk awal, atribut dalam/luar
            cen.u32(e.offCen ?: offset)
            cen.write(nama); cen.write(e.extraCen); cen.write(e.komentarCen)
        }
        val out = ByteArrayOutputStream()
        out.write(lokal.toByteArray()); out.write(sebelumCen); out.write(cen.toByteArray()); out.write(sebelumEocd)
        out.u32(0x06054b50); out.u16(disk); out.u16(diskCen)
        out.u16(jumlahDisk ?: jumlah ?: entri.size)
        out.u16(jumlah ?: entri.size)
        out.u32(cenSize ?: cen.size().toLong())
        out.u32(cenOff ?: (lokal.size() + sebelumCen.size).toLong())
        out.u16(komentarZip.size); out.write(komentarZip)
        return out.toByteArray()
    }

    /** Zip asli lewat [ZipOutputStream] (deflate = ukuran di header lokal 0 + data descriptor, seperti hasil app). */
    private fun zipAsli(vararg entri: Pair<String, String>, tersimpan: Boolean = false, komentar: String? = null): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            if (komentar != null) zip.setComment(komentar)
            for ((nama, isi) in entri) {
                val data = b(isi)
                val ze = ZipEntry(nama)
                if (tersimpan) {
                    ze.method = ZipEntry.STORED
                    ze.size = data.size.toLong()
                    ze.crc = CRC32().apply { update(data) }.value
                }
                zip.putNextEntry(ze)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Channel baca-saja di memori; bisa membatasi byte per baca dan/atau mengaku lebih besar dari isinya. */
    private class KanalMemori(
        private val bytes: ByteArray,
        private val maksPerBaca: Int = Int.MAX_VALUE,
        private val ukuranDiklaim: Long = bytes.size.toLong(),
        private val gagalBaca: Boolean = false,
    ) : SeekableByteChannel {
        private var pos = 0L
        private var terbuka = true
        override fun read(dst: ByteBuffer): Int {
            if (gagalBaca) throw IOException("baca gagal (fixture)")
            if (pos >= bytes.size) return -1
            val n = minOf(dst.remaining(), maksPerBaca, bytes.size - pos.toInt())
            dst.put(bytes, pos.toInt(), n)
            pos += n
            return n
        }
        override fun write(src: ByteBuffer): Int = throw UnsupportedOperationException()
        override fun position(): Long = pos
        override fun position(newPosition: Long): SeekableByteChannel = apply { pos = newPosition }
        override fun size(): Long = ukuranDiklaim
        override fun truncate(size: Long): SeekableByteChannel = throw UnsupportedOperationException()
        override fun isOpen(): Boolean = terbuka
        override fun close() { terbuka = false }
    }

    private fun baca(bytes: ByteArray): ZipRead = ZipDirectory.read(KanalMemori(bytes))

    private fun daftar(bytes: ByteArray): ZipRead.Listing {
        val r = baca(bytes)
        assertTrue("harap Listing, dapat $r", r is ZipRead.Listing)
        return r as ZipRead.Listing
    }

    private fun gagal(bytes: ByteArray): Int = ZipDirectory.failedCount(KanalMemori(bytes), daftar(bytes))

    private fun intip(bytes: ByteArray, batas: Int): List<String> =
        ZipDownloader().peekEntryNames(ByteArrayInputStream(bytes), batas)

    private fun berkas(path: String, nama: String = path.substringAfterLast('/')): RemoteFile =
        RemoteFile(path, nama, 1L, "x")

    private fun rencana(
        judul: String,
        berkas: List<RemoteFile>,
        keepFolders: Boolean = true,
        all: List<RemoteFile>? = null,
        reserveReport: Boolean = true,
    ): List<String> = ZipDownloader().plan(ShareInfo(judul, berkas, all = all), keepFolders, reserveReport).map { it.name }

    // ---------- ZipDirectory.read: penutup (EOCD) ----------

    @Test fun zipKosongHanyaPenutup() {
        val d = daftar(rakit(emptyList()))
        assertEquals(emptyMap<String, Long>(), d.entries)
        assertNull(d.report)
        // zip kosong berkomentar juga sah
        assertEquals(emptyMap<String, Long>(), daftar(rakit(emptyList(), komentarZip = b("kosong"))).entries)
    }

    @Test fun berkasKosongBelumSelesai() {
        // 0 byte = zip yang menunggu giliran / baru dibuat, bukan "bukan zip"
        assertSame(ZipRead.Unfinished, baca(ByteArray(0)))
    }

    @Test fun bukanZip() {
        assertSame(ZipRead.NotZip, baca(b("ini bukan zip sama sekali, cuma teks panjang")))
        assertSame(ZipRead.NotZip, baca(b("MZ"))) // awalan exe/arsip lain
        assertSame(ZipRead.NotZip, baca(b("P"))) // di bawah 4 byte belum bisa dinilai zip
        assertSame(ZipRead.NotZip, baca(b("PK")))
        assertSame(ZipRead.NotZip, baca(byteArrayOf(0x50, 0x4B, 0x03)))
    }

    @Test fun tanpaPenutupBelumSelesai() {
        val utuh = rakit(listOf(Entri("a.txt", b("halo"))))
        // header lokal saja (unduhan terputus sebelum central directory ditulis)
        assertSame(ZipRead.Unfinished, baca(bytesLokal(Entri("a.txt", b("halo"))).bytes))
        // central directory ada tapi penutup belum / terpotong di tengah penutup
        assertSame(ZipRead.Unfinished, baca(utuh.copyOf(utuh.size - 22)))
        assertSame(ZipRead.Unfinished, baca(utuh.copyOf(utuh.size - 5)))
        // diawali PK tapi terlalu pendek untuk memuat penutup
        assertSame(ZipRead.Unfinished, baca(gabung(b("PK"), ByteArray(10))))
    }

    @Test fun zipAsliDeflateNamaUkuranDanUrutan() {
        // deflate: ukuran di header lokal 0 + data descriptor; ukuran asli hanya ada di central directory
        val d = daftar(zipAsli("Album/a.mp4" to "isi a", "Album/" to "", "b.bin" to "1234567"))
        assertEquals(listOf("Album/a.mp4", "Album/", "b.bin"), d.entries.keys.toList())
        assertEquals(mapOf("Album/a.mp4" to 5L, "Album/" to 0L, "b.bin" to 7L), d.entries)
        assertNull(d.report)
    }

    @Test fun zipAsliStoredDenganKomentar() {
        val d = daftar(zipAsli("a.txt" to "halo", tersimpan = true, komentar = "komentar biasa"))
        assertEquals(mapOf("a.txt" to 4L), d.entries)
        // tanda penutup di dalam komentar yang panjang komentarnya tidak pas sampai ujung berkas bukan penutup
        val palsu = daftar(zipAsli("a.txt" to "halo", komentar = "PK\u0005\u0006 ini bukan penutup"))
        assertEquals(mapOf("a.txt" to 4L), palsu.entries)
    }

    @Test fun komentarZipTerpanjangTetapTerbaca() {
        // komentar 65535 byte = batas kolomnya; penutupnya persis di awal jendela ekor yang dibaca
        val d = daftar(rakit(listOf(Entri("a.txt", b("halo"))), komentarZip = ByteArray(0xFFFF) { 'x'.code.toByte() }))
        assertEquals(mapOf("a.txt" to 4L), d.entries)
    }

    @Test fun komentarBohongAtauSampahSesudahPenutup() {
        val berkomentar = rakit(listOf(Entri("a.txt", b("halo"))), komentarZip = b("abc"))
        // byte tambahan sesudah penutup+komentar: tidak ada penutup yang pas sampai ujung berkas
        assertSame(ZipRead.Unfinished, baca(berkomentar + b("sampah")))
        assertSame(ZipRead.Unfinished, baca(rakit(listOf(Entri("a.txt", b("halo")))) + b("x")))
        // komentar terpotong satu byte dari yang diklaim penutup
        assertSame(ZipRead.Unfinished, baca(berkomentar.copyOf(berkomentar.size - 1)))
    }

    @Test fun penutupPalsuDiDalamKomentarKalah() {
        // v0.36.122: penutup palsu di dalam komentar (panjang komentarnya pas sampai ujung) tidak lagi mengalahkan yang asli:
        // yang dipilih penutup yang central directory-nya masuk akal. Dulu zip asing yang sah dinilai Unreadable.
        val palsu = ByteArrayOutputStream().apply {
            u32(0x06054b50); u16(0); u16(0); u16(1); u16(1); u32(46); u32(0); u16(0)
        }.toByteArray()
        val d = daftar(rakit(listOf(Entri("a.txt", b("halo"))), komentarZip = palsu))
        assertEquals(mapOf("a.txt" to 4L), d.entries)
    }

    // ---------- ZipDirectory.read: central directory ----------

    @Test fun jumlahEntryEocdLebihBesarDariCen() {
        val dua = listOf(Entri("a.txt", b("1")), Entri("b.txt", b("22")))
        assertSame(ZipRead.Unreadable, baca(rakit(dua, jumlah = 3)))
        assertSame(ZipRead.Unreadable, baca(rakit(dua, jumlah = 0xFFFE)))
    }

    @Test fun jumlahEntryEocdLebihKecilEntryEkstraDiabaikan() {
        // karakterisasi: jumlah di penutup yang dipercaya; record central selebihnya tidak dilihat
        val d = daftar(rakit(listOf(Entri("a.txt", b("1")), Entri("b.txt", b("22"))), jumlah = 1))
        assertEquals(mapOf("a.txt" to 1L), d.entries)
    }

    @Test fun cenTerpotongAtauDiLuarBerkas() {
        val dua = listOf(Entri("a.txt", b("1")), Entri("b.txt", b("22"))) // central 2 x 51 byte
        assertSame(ZipRead.Unreadable, baca(rakit(dua, cenSize = 80))) // record kedua terpotong
        assertSame(ZipRead.Unreadable, baca(rakit(dua, cenSize = 0)))
        assertSame(ZipRead.Unreadable, baca(rakit(dua, cenOff = 9999)))
        assertSame(ZipRead.Unreadable, baca(rakit(dua, cenSize = 102 + 1000))) // melewati ujung berkas
    }

    @Test fun tandaCenSalahSeluruhnyaTidakTerbaca() {
        // satu record rusak = tidak ada daftar sebagian; pemanggil menilai zip tidak bisa dicek, bukan setengah lengkap
        val bytes = rakit(listOf(Entri("a.txt", b("1")), Entri("b.txt", b("22"), tandaCen = 0x02014b51)))
        assertSame(ZipRead.Unreadable, baca(bytes))
    }

    @Test fun namaEntryMelewatiBatasCen() {
        assertSame(ZipRead.Unreadable, baca(rakit(listOf(Entri("a.txt", b("1"), namaDiklaim = 100)))))
    }

    @Test fun extraDanKomentarEntryDilewati() {
        val ut = ByteArrayOutputStream().apply { u16(0x5455); u16(5); write(1); u32(0) }.toByteArray()
        val d = daftar(
            rakit(
                listOf(
                    Entri("a.txt", b("1"), extraLokal = ByteArray(8), extraCen = ut, komentarCen = b("catatan entry")),
                    Entri("b.txt", b("22")),
                )
            )
        )
        assertEquals(mapOf("a.txt" to 1L, "b.txt" to 2L), d.entries)
    }

    @Test fun extraAtauKomentarTerpotongDitolak() {
        // v0.36.562: TEMUAN lama ditutup — panjang extra diperiksa terhadap batas central directory (extra zip64
        // dibaca dari sana), jadi klaim extra berlebih konsisten Unreadable, termasuk di entry terakhir. Komentar
        // berlebih di entry terakhir tetap diterima (tidak ada yang dibaca dari sana).
        assertSame(ZipRead.Unreadable, baca(rakit(listOf(Entri("a.txt", b("1"), extraDiklaim = 50)))))
        assertEquals(mapOf("a.txt" to 1L), daftar(rakit(listOf(Entri("a.txt", b("1"), komentarDiklaim = 50)))).entries)
        val bukanTerakhir = rakit(listOf(Entri("a.txt", b("1"), extraDiklaim = 50), Entri("b.txt", b("22"))))
        assertSame(ZipRead.Unreadable, baca(bukanTerakhir))
    }

    @Test fun batasMaxCenPas() {
        val bytes = rakit(listOf(Entri("a.txt", b("halo")))) // central directory 46 + 5 = 51 byte
        assertTrue(ZipDirectory.read(KanalMemori(bytes), maxCen = 51) is ZipRead.Listing)
        assertSame(ZipRead.Unreadable, ZipDirectory.read(KanalMemori(bytes), maxCen = 50))
    }

    @Test fun jumlahNolMengabaikanByteCen() {
        // karakterisasi: jumlah 0 langsung Listing kosong tanpa membaca central directory-nya
        val bytes = rakit(listOf(Entri("a.txt", b("1"))), jumlah = 0)
        assertEquals(emptyMap<String, Long>(), daftar(bytes).entries)
        // ...tapi pemeriksaan batas sebelum itu tetap jalan
        assertSame(ZipRead.Unreadable, baca(rakit(listOf(Entri("a.txt", b("1"))), jumlah = 0, cenOff = 9999)))
        assertSame(ZipRead.Unreadable, ZipDirectory.read(KanalMemori(bytes), maxCen = 10))
    }

    @Test fun kolomDiskMultiDiabaikan() {
        // karakterisasi: kolom disk (zip terbelah/spanned) tidak diperiksa; jumlah total yang dipakai
        val d = daftar(rakit(listOf(Entri("a.txt", b("1"))), disk = 1, diskCen = 1, jumlahDisk = 0))
        assertEquals(mapOf("a.txt" to 1L), d.entries)
    }

    @Test fun celahDiSekitarCenDiterima() {
        // celah sesudah central directory memang ada di zip64 (record+locator); celah sebelumnya juga diterima
        val d = daftar(rakit(listOf(Entri("a.txt", b("1"))), sebelumCen = ByteArray(16), sebelumEocd = ByteArray(20)))
        assertEquals(mapOf("a.txt" to 1L), d.entries)
    }

    @Test fun headerLokalTidakDiverifikasiUntukDaftar() {
        // daftar hanya dari central directory: offset lokal ngawur, tanda lokal salah, metode tak dikenal, dan
        // flag terenkripsi tidak menghalangi nama+ukuran terbaca
        val d = daftar(
            rakit(listOf(Entri("a.txt", b("halo!"), offCen = 9999, tandaLokal = 0xFF034b50, metodeCen = 99, flagCen = 0x801)))
        )
        assertEquals(mapOf("a.txt" to 5L), d.entries)
        assertNull(d.report)
    }

    @Test fun namaKembarDiCenUkuranTerakhirMenang() {
        val d = daftar(rakit(listOf(Entri("a.txt", b("123")), Entri("a.txt", b("1234567")))))
        assertEquals(mapOf("a.txt" to 7L), d.entries)
    }

    @Test fun namaTidakDinormalisasi() {
        // karakterisasi: nama apa adanya dari central directory — backslash, "./", "/" depan, bahkan nama kosong
        // tidak dibersihkan, jadi zip asing bergaya Windows tidak akan cocok dengan nama rencana app
        val d = daftar(
            rakit(
                listOf(
                    Entri("Dir\\a.txt", b("1")),
                    Entri("./b.txt", b("22")),
                    Entri("/c.txt", b("333")),
                    Entri("", b("4444")),
                )
            )
        )
        assertEquals(mapOf("Dir\\a.txt" to 1L, "./b.txt" to 2L, "/c.txt" to 3L, "" to 4L), d.entries)
    }

    @Test fun namaBukanUtf8DigantiDanFlagUtf8Diabaikan() {
        val rusak = Entri("x.txt", b("1"), namaBytes = byteArrayOf(0x82.toByte()) + b(".txt"))
        val tanpaFlag = Entri("é.txt", b("22"), flagCen = 0) // byte UTF-8 tetap dibaca UTF-8 walau flag mati
        val d = daftar(rakit(listOf(rusak, tanpaFlag)))
        assertEquals(mapOf("\uFFFD.txt" to 1L, "é.txt" to 2L), d.entries)
    }

    @Test fun ukuranMentahBesarDiBawahSentinel() {
        val d = daftar(rakit(listOf(Entri("besar.bin", b("1"), rawCen = 0xFFFFFFFE, compCen = 0xFFFFFFFE))))
        assertEquals(mapOf("besar.bin" to 4294967294L), d.entries)
    }

    @Test fun bacaSebagianDariChannel() {
        val bytes = rakit(listOf(Entri("a.txt", b("halo")), Entri("_gagal.txt", b("judul\na.txt\n"))))
        // channel yang mengembalikan sedikit byte per baca (fd SAF bisa begitu) tetap terbaca utuh
        for (maks in listOf(1, 3, 7)) {
            val r = ZipDirectory.read(KanalMemori(bytes, maksPerBaca = maks))
            assertTrue("maksPerBaca=$maks", r is ZipRead.Listing)
            assertEquals(mapOf("a.txt" to 4L, "_gagal.txt" to 12L), (r as ZipRead.Listing).entries)
        }
        // posisi awal channel sembarang dan channel yang sama dipakai ulang (read lalu failedCount) tetap benar
        val kanal = KanalMemori(bytes)
        kanal.position(10)
        val d = ZipDirectory.read(kanal) as ZipRead.Listing
        assertEquals(1, ZipDirectory.failedCount(kanal, d))
        assertEquals(d.entries, (ZipDirectory.read(kanal) as ZipRead.Listing).entries)
    }

    @Test fun channelMengakuLebihBesarDariIsi() {
        val bytes = rakit(listOf(Entri("a.txt", b("halo"))))
        // ukuran berubah di tengah baca: EOF lebih awal = Unreadable, bukan macet/crash
        assertSame(ZipRead.Unreadable, ZipDirectory.read(KanalMemori(bytes, ukuranDiklaim = bytes.size + 1000L)))
    }

    @Test fun channelMelemparDiteruskanKePemanggil() {
        val bytes = rakit(listOf(Entri("_gagal.txt", b("judul\na.txt\n"))))
        // read tidak menelan IOException (pemanggil di ShareScan/Berkas yang menangkapnya)...
        assertThrows(IOException::class.java) { ZipDirectory.read(KanalMemori(bytes, gagalBaca = true)) }
        // ...sedangkan failedCount menelannya jadi -1 (jumlah gagal tidak diketahui)
        assertEquals(-1, ZipDirectory.failedCount(KanalMemori(bytes, gagalBaca = true), daftar(bytes)))
    }

    // ---------- ZIP64 ----------

    @Test fun zip64JumlahJenuhTidakTerbaca() {
        // jumlah 0xFFFF = sentinel zip64, walau central directory aslinya cuma satu entry
        assertSame(ZipRead.Unreadable, baca(rakit(listOf(Entri("a.txt", b("1"))), jumlah = 0xFFFF)))
    }

    @Test fun zip64UkuranAtauOffsetCenJenuhTidakTerbaca() {
        val satu = listOf(Entri("a.txt", b("1")))
        assertSame(ZipRead.Unreadable, baca(rakit(satu, cenSize = 0xFFFFFFFF)))
        assertSame(ZipRead.Unreadable, baca(rakit(satu, cenOff = 0xFFFFFFFF)))
    }

    @Test fun zip64LocatorDanRecordDiabaikanBilaEocdNormal() {
        // zip64 "kecil" dari alat lain: record+locator ada, tapi kolom EOCD biasa tidak jenuh -> tetap terbaca
        // (lokal a.txt = 30+5+5 = 40 byte, central = 51 byte, record mulai di 91)
        val sebelum = eocd64DanLocator(jumlah = 1, cenSize = 51, cenOff = 40, offsetRecord = 91)
        val d = daftar(rakit(listOf(Entri("a.txt", b("halo!"))), sebelumEocd = sebelum))
        assertEquals(mapOf("a.txt" to 5L), d.entries)
    }

    @Test fun zip64JenuhTetapTidakTerbacaWalauAdaRecord() {
        // sesuai dokumentasi ZipRead.Unreadable: zip64 yang benar-benar jenuh tidak didukung, record-nya tidak dibaca
        val sebelum = eocd64DanLocator(jumlah = 1, cenSize = 51, cenOff = 40, offsetRecord = 91)
        val bytes = rakit(
            listOf(Entri("a.txt", b("halo!"))),
            jumlah = 0xFFFF, cenSize = 0xFFFFFFFF, cenOff = 0xFFFFFFFF, sebelumEocd = sebelum,
        )
        assertSame(ZipRead.Unreadable, baca(bytes))
    }

    @Test fun zip64UkuranEntryJenuhDibacaDariExtra() {
        // v0.36.562 (low7): ukuran asli di extra 0x0001 dibaca; dulu -1 dan matched menganggapnya cocok ukuran apa pun
        val d = daftar(
            rakit(listOf(Entri("besar.bin", b("12345"), rawCen = 0xFFFFFFFF, extraCen = extraZip64(5_000_000_000L))))
        )
        assertEquals(mapOf("besar.bin" to 5_000_000_000L), d.entries)
        assertEquals(1, ZipDirectory.matched(d, listOf("besar.bin" to 123L, "besar.bin" to 5_000_000_000L)))
        // jenuh tanpa extra: ukuran tidak diketahui, tidak cocok dengan harapan berapa pun
        val tanpaExtra = daftar(rakit(listOf(Entri("besar.bin", b("12345"), rawCen = 0xFFFFFFFF))))
        assertEquals(mapOf("besar.bin" to -1L), tanpaExtra.entries)
        assertEquals(0, ZipDirectory.matched(tanpaExtra, listOf("besar.bin" to 5L)))
    }

    @Test fun zip64OffsetDanCompNonLaporanDiabaikan() {
        val d = daftar(
            rakit(
                listOf(
                    Entri("a.txt", b("halo!"), compCen = 0xFFFFFFFF, offCen = 0xFFFFFFFF, extraCen = extraZip64(5, 0)),
                )
            )
        )
        assertEquals(mapOf("a.txt" to 5L), d.entries)
        assertNull(d.report)
    }

    @Test fun zip64LaporanTerbacaDariExtra() {
        val teks = b("judul\na.txt\n")
        // v0.36.562 (low7): ukuran tersimpan / offset laporan yang jenuh dibaca dari extra zip64, laporannya terbaca
        val compJenuh = rakit(listOf(Entri("_gagal.txt", teks, compCen = 0xFFFFFFFF, extraCen = extraZip64(teks.size.toLong()))))
        assertEquals(mapOf("_gagal.txt" to teks.size.toLong()), daftar(compJenuh).entries)
        assertNotNull(daftar(compJenuh).report)
        assertEquals(1, gagal(compJenuh))
        val offJenuh = rakit(listOf(Entri("_gagal.txt", teks, offCen = 0xFFFFFFFF, extraCen = extraZip64(0))))
        assertNotNull(daftar(offJenuh).report)
        assertEquals(1, gagal(offJenuh))
    }

    // ---------- laporan _gagal.txt / failedCount ----------

    @Test fun laporanStoredDihitungDanLetaknya() {
        val teks = b("File berikut gagal diunduh atau tidak lengkap:\na.mp4 — HTTP 404\nb.mp4\n")
        val bytes = rakit(listOf(Entri("a.txt", b("123")), Entri("_gagal.txt", teks)))
        val d = daftar(bytes)
        assertNotNull(d.report)
        assertEquals(38L, d.report!!.offset) // sesudah header lokal+isi a.txt (30+5+3)
        assertEquals(teks.size.toLong(), d.report!!.size)
        assertEquals(0, d.report!!.method)
        assertEquals(2, ZipDirectory.failedCount(KanalMemori(bytes), d))
    }

    @Test fun laporanDeflateDihitung() {
        // lewat ZipOutputStream (deflate + data descriptor, seperti zip hasil app) dan rakitan manual berdescriptor
        val asli = zipAsli("a.mp4" to "isi", "_gagal.txt" to "judul\na.mp4\nb.mp4\nc.mp4\n")
        assertEquals(8, daftar(asli).report!!.method)
        assertEquals(3, gagal(asli))
        val manual = rakit(listOf(Entri("_gagal.txt", b("judul\na.mp4\nb.mp4\n"), metode = 8, deskriptor = true)))
        assertEquals(2, gagal(manual))
    }

    @Test fun laporanHanyaJudulDanBarisKosong() {
        assertEquals(0, gagal(rakit(listOf(Entri("_gagal.txt", b("judul\n"))))))
        assertEquals(0, gagal(rakit(listOf(Entri("_gagal.txt", b("judul")))))) // tanpa newline akhir
        assertEquals(1, gagal(rakit(listOf(Entri("_gagal.txt", b("judul\n\n\na.mp4\n\n")))))) // baris kosong dilewati
        assertEquals(2, gagal(rakit(listOf(Entri("_gagal.txt", b("judul\r\na.mp4\r\nb.mp4\r\n")))))) // CRLF
        assertEquals(1, gagal(rakit(listOf(Entri("_gagal.txt", b("judul\na.mp4"))))))
    }

    @Test fun tanpaLaporanAtauLaporanDiFolder() {
        assertNull(daftar(rakit(listOf(Entri("a.txt", b("1"))))).report)
        assertEquals(-1, gagal(rakit(listOf(Entri("a.txt", b("1"))))))
        // hanya _gagal.txt di akar yang laporan; di dalam folder / berawalan ./ adalah file biasa
        for (nama in listOf("Album/_gagal.txt", "./_gagal.txt")) {
            val bytes = rakit(listOf(Entri(nama, b("judul\na.mp4\n"))))
            assertNull(nama, daftar(bytes).report)
            assertEquals(nama, -1, gagal(bytes))
        }
    }

    @Test fun laporanUkuranNolAtauHanyaSpasi() {
        // karakterisasi: laporan kosong ada di daftar tapi jumlahnya -1 (tidak diketahui), bukan 0
        val kosong = rakit(listOf(Entri("_gagal.txt", ByteArray(0))))
        assertNotNull(daftar(kosong).report)
        assertEquals(-1, gagal(kosong))
        // TEMUAN ringan: laporan berisi spasi/newline saja terhitung 0 gagal, bukan -1
        assertEquals(0, gagal(rakit(listOf(Entri("_gagal.txt", b(" \n\n"))))))
    }

    @Test fun laporanBatasUkuranPas() {
        val pas = b("judul\n" + "a\n".repeat(32765)) // tepat 65536 byte = batas baca laporan
        assertEquals(65536, pas.size)
        assertEquals(32765, gagal(rakit(listOf(Entri("_gagal.txt", pas)))))
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", pas + b("a")))))) // 65537: tidak dibaca
    }

    @Test fun laporanMetodeTidakDikenal() {
        val teks = b("judul\na.mp4\n")
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", teks, metodeCen = 12))))) // bzip2
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", teks, metodeCen = 9))))) // deflate64
    }

    @Test fun laporanDeflateRusak() {
        val teks = b("judul\n" + "berkas.mp4\n".repeat(50))
        val rusak = rakit(listOf(Entri("_gagal.txt", teks, isiTersimpan = ByteArray(20) { 0xFF.toByte() }, metodeCen = 8)))
        assertEquals(-1, gagal(rusak))
        val utuh = deflateMentah(teks)
        val terpotong = rakit(
            listOf(Entri("_gagal.txt", teks, isiTersimpan = utuh.copyOf(utuh.size / 2), metodeCen = 8))
        )
        assertEquals(-1, gagal(terpotong))
    }

    @Test fun laporanHeaderLokalSalahAtauDataLewatEof() {
        val teks = b("judul\na.mp4\n")
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", teks, tandaLokal = 0xFF034b50)))))
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", teks, offCen = 4))))) // offset tidak menunjuk header lokal
        // ukuran tersimpan diklaim jauh lebih besar dari isi berkas (tapi di bawah batas laporan)
        assertEquals(-1, gagal(rakit(listOf(Entri("_gagal.txt", teks, compCen = 60000)))))
    }

    @Test fun laporanHeaderLokalBedaDariCen() {
        // letak data dihitung dari panjang nama+extra header lokal; nama lokalnya sendiri tidak diverifikasi
        val bytes = rakit(listOf(Entri("_gagal.txt", b("judul\na.mp4\nb.mp4\n"), namaLokal = "x.txt", extraLokal = ByteArray(8))))
        assertEquals(2, gagal(bytes))
    }

    @Test fun laporanKembarTerakhirMenang() {
        val satu = Entri("_gagal.txt", b("judul\na.mp4\n"))
        val tiga = Entri("_gagal.txt", b("judul\na.mp4\nb.mp4\nc.mp4\n"))
        assertEquals(3, gagal(rakit(listOf(satu, tiga))))
        // TEMUAN: laporan kembar terakhir yang jenuh zip64 tidak mengosongkan laporan pertama yang terbaca;
        // jumlah gagalnya dari laporan lama, padahal ukuran entry di daftar dari yang terakhir
        val jenuh = Entri("_gagal.txt", b("judul\na.mp4\nb.mp4\nc.mp4\n"), compCen = 0xFFFFFFFF)
        val bytes = rakit(listOf(satu, jenuh))
        assertEquals(b("judul\na.mp4\nb.mp4\nc.mp4\n").size.toLong(), daftar(bytes).entries["_gagal.txt"])
        assertEquals(1, gagal(bytes))
    }

    @Test fun laporanDeflateMengembangTerlaluBesar() {
        // isi mengembang > 1 MB dari data tersimpan kecil: ditolak, bukan ditampung sampai habis memori
        val teks = b("judul\n" + "a\n".repeat(600_000))
        val bytes = rakit(listOf(Entri("_gagal.txt", teks, metode = 8)))
        val ukuranTersimpan = daftar(bytes).report!!.size
        assertTrue("tersimpan $ukuranTersimpan harus di bawah batas laporan", ukuranTersimpan in 1..65536)
        assertEquals(-1, gagal(bytes))
    }

    // ---------- ZipDirectory.matched ----------

    @Test fun matchedNamaDanUkuran() {
        val d = daftar(
            rakit(
                listOf(
                    Entri("a.mp4", b("12345")),
                    Entri("b.mp4", b("1"), rawCen = 0xFFFFFFFF), // ukuran tidak diketahui (-1)
                    Entri("c.mp4", ByteArray(0)),
                )
            )
        )
        val harapan = listOf(
            "a.mp4" to 5L, // pas
            "a.mp4" to 6L, // ukuran beda
            "b.mp4" to 999L, // v0.36.562: ukuran di zip tidak diketahui: TIDAK cocok (dulu dianggap cocok)
            "c.mp4" to 0L, // ukuran harapan tidak diketahui: cukup ada
            "c.mp4" to 5L, // ada tapi kosong, harapan 5: tidak cocok
            "d.mp4" to 1L, // tidak ada
            "a.mp4" to 5L, // harapan kembar dihitung dua kali
        )
        assertEquals(3, ZipDirectory.matched(d, harapan))
        // v0.36.581: -2 = wajib ada isinya (HLS/DASH); entry kosong dan ukuran tak diketahui tidak cocok
        assertEquals(1, ZipDirectory.matched(d, listOf("a.mp4" to -2L, "b.mp4" to -2L, "c.mp4" to -2L)))
        assertEquals(0, ZipDirectory.matched(d, emptyList()))
    }

    // ---------- ZipFreshProof (v0.36.814) ----------

    @Test fun buktiZipHasilDariByteBukanMetadataUkuran() {
        val d = daftar(
            rakit(
                listOf(
                    Entri("Glitch.mp3", ByteArray(5)),
                    Entri("Larung.lrc", ByteArray(3)),
                    Entri("Limerence.lrc", ByteArray(2)),
                )
            )
        )
        val harapan = listOf("Glitch.mp3" to 5L, "Larung.lrc" to 3L, "Limerence.lrc" to 2L)
        assertNull(ZipFreshProof.reason(d, harapan) { true })
        // CRC rusak tetap gagal walau daftar isi cocok
        assertEquals("CRC/struktur zip tidak terbukti", ZipFreshProof.reason(d, harapan) { false })
        // mismatch menyebut entry pertama yang tidak cocok; CRC tidak dibaca percuma
        var crcDibaca = false
        val alasan = ZipFreshProof.reason(d, listOf("Glitch.mp3" to 6L)) { crcDibaca = true; true }
        assertEquals("entry rencana tidak cocok 0/1: Glitch.mp3 harap 6 ada 5", alasan)
        assertEquals(false, crcDibaca)
        assertEquals("zip hasil kosong", ZipFreshProof.reason(ZipRead.Listing(emptyMap()), emptyList()) { true })
        assertEquals("penutup zip belum terbaca", ZipFreshProof.reason(ZipRead.Unfinished, harapan) { true })
        assertEquals("daftar isi zip rusak atau zip64", ZipFreshProof.reason(ZipRead.Unreadable, harapan) { true })
        assertEquals("hasil bukan zip", ZipFreshProof.reason(ZipRead.NotZip, harapan) { true })
    }

    @Test fun buktiZipHasilLewatAliranBerurutan() {
        val bytes = rakit(listOf(Entri("Glitch.lrc", ByteArray(776))))
        assertNull(ZipFreshProof.streamReason(bytes.inputStream(), listOf("Glitch.lrc" to 776L)))
        assertEquals(
            "entry rencana tidak cocok 0/1: Glitch.lrc harap 775 ada 776",
            ZipFreshProof.streamReason(bytes.inputStream(), listOf("Glitch.lrc" to 775L)),
        )
        assertEquals("zip hasil kosong", ZipFreshProof.streamReason(ByteArray(0).inputStream(), emptyList()))
    }

    @Test fun retryBuktiZipHasilSuksesTetapNull() {
        // null = terbukti; pembungkus retry tidak boleh mengubahnya jadi alasan gagal
        var panggilan = 0
        var tidur = 0
        assertNull(ZipFreshProof.retry(sleep = { tidur++ }) { panggilan++; null })
        assertEquals(1, panggilan)
        assertEquals(0, tidur)
        // gagal sekali lalu terbukti: alasan pertama tidak menempel
        val hasil = ArrayDeque(listOf<String?>("belum terbaca", null))
        assertNull(ZipFreshProof.retry(sleep = { tidur++ }) { hasil.removeFirst() })
        assertEquals(1, tidur)
        // semua gagal: alasan terakhir yang kembali, tidur hanya di antara percobaan
        tidur = 0
        var gagal = 0
        assertEquals("alasan 3", ZipFreshProof.retry(sleep = { tidur++ }) { "alasan ${++gagal}" })
        assertEquals(2, tidur)
    }

    // ---------- ZipDownloader.peekEntryNames ----------

    @Test fun intipNamaDanBatas() {
        val bytes = zipAsli("_gagal.txt" to "judul\na.mp4\n", "a.mp4" to "1", "b.mp4" to "22", "c.mp4" to "333")
        assertEquals(listOf("a.mp4", "b.mp4"), intip(bytes, 2)) // laporan tidak menghabiskan batas
        assertEquals(listOf("a.mp4", "b.mp4", "c.mp4"), intip(bytes, 99))
        assertEquals(emptyList<String>(), intip(bytes, 0))
        assertEquals(emptyList<String>(), intip(bytes, -1))
    }

    @Test fun intipZipTerpotong() {
        val lokal = gabung(
            bytesLokal(Entri("a.txt", b("halo!"))).bytes, // 40 byte
            bytesLokal(Entri("b.txt", ByteArray(1000) { 'x'.code.toByte() })).bytes,
        )
        // terpotong di tengah isi entry kedua: kedua nama sudah sempat terbaca
        assertEquals(listOf("a.txt", "b.txt"), intip(lokal.copyOf(85), 10))
        // terpotong di header lokal entry kedua: hanya nama pertama
        assertEquals(listOf("a.txt"), intip(lokal.copyOf(60), 10))
        // terpotong di header pertama / bukan zip / kosong: tidak ada nama
        assertEquals(emptyList<String>(), intip(lokal.copyOf(20), 10))
        assertEquals(emptyList<String>(), intip(b("bukan zip sama sekali, hanya teks"), 10))
        assertEquals(emptyList<String>(), intip(ByteArray(0), 10))
    }

    @Test fun intipKembarFolderDanDeskriptor() {
        // baca sekuensial: nama kembar dan entry folder ikut, data descriptor bertanda maupun tidak tetap dilewati
        val lokal = gabung(
            bytesLokal(Entri("a.txt", b("1"))).bytes,
            bytesLokal(Entri("a.txt", b("22"))).bytes,
            bytesLokal(Entri("Dir/", ByteArray(0))).bytes,
            bytesLokal(Entri("c.txt", b("isi c"), metode = 8, deskriptor = true)).bytes,
            bytesLokal(Entri("d.txt", b("isi d"), metode = 8, deskriptor = true, deskriptorTanda = false)).bytes,
        )
        assertEquals(listOf("a.txt", "a.txt", "Dir/", "c.txt", "d.txt"), intip(lokal, 10))
    }

    // ---------- ZipDownloader.plan (nama entry) ----------

    @Test fun rencanaKeepFolders() {
        val berkas = listOf(
            berkas("Induk/Album/a.mp4"),
            berkas("Induk/Album/Sub/b.mp4"),
            berkas("Induk/Album/Lain/b.mp4"), // nama sama, folder beda: tidak bentrok
            berkas("Lain/c.mp4"), // di luar folder share: apa adanya
            berkas("/Induk/Album/d.mp4"), // garis miring depan membuat awalan share tidak cocok
            berkas("Induk\\Album\\e.mp4"), // backslash dinormalisasi
            berkas("Induk/Album/Sub/../f.mp4"), // ".." dibuang, folder sebelumnya tetap
            berkas("Induk/Album/./g.mp4"),
            berkas("Induk/Album/_gagal.txt"), // di dalam folder: bukan laporan, tidak digeser
        )
        assertEquals(
            listOf(
                "Album/a.mp4", "Album/Sub/b.mp4", "Album/Lain/b.mp4", "Lain/c.mp4",
                "Induk/Album/d.mp4", "Album/e.mp4", "Album/Sub/f.mp4", "Album/g.mp4", "Album/_gagal.txt",
            ),
            rencana("Induk/Album", berkas),
        )
    }

    @Test fun rencanaFlatDanCadanganLaporan() {
        val berkas = listOf(
            berkas("Sub/a.mp4"), berkas("Lain/a.mp4"), berkas("a.mp4"),
            berkas("Sub/_gagal.txt"), berkas("Lain/_gagal.txt"),
        )
        assertEquals(
            listOf("a.mp4", "a (2).mp4", "a (3).mp4", "_gagal (2).txt", "_gagal (3).txt"),
            rencana("Album", berkas, keepFolders = false),
        )
        // mode folder tidak menulis laporan: nama _gagal.txt tidak dicadangkan
        assertEquals(
            listOf("_gagal.txt", "_gagal (2).txt"),
            rencana("Album", listOf(berkas("_gagal.txt"), berkas("Sub/_gagal.txt")), keepFolders = false, reserveReport = false),
        )
        // di akar zip (tanpa folder share) laporan tetap dicadangkan walau keepFolders
        assertEquals(listOf("_gagal (2).txt"), rencana("", listOf(berkas("_gagal.txt"))))
    }

    @Test fun rencanaFlatJalurAnehJatuhKeNama() {
        val berkas = listOf(
            berkas("Sub/", nama = "x.bin"),
            berkas("..", nama = ""),
            berkas("", nama = "y.bin"),
            berkas("Sub/..", nama = "z.bin"),
        )
        assertEquals(listOf("x.bin", "file", "y.bin", "z.bin"), rencana("Album", berkas, keepFolders = false))
    }

    @Test fun rencanaStabilDariSeluruhShare() {
        val semua = listOf(berkas("Sub/a.mp4"), berkas("Lain/a.mp4"), berkas("Sub/b.mp4"))
        // nama tidak bergantung centangan/urutan pilihan: dihitung atas seluruh share
        assertEquals(listOf("a (2).mp4"), rencana("Album", listOf(semua[1]), keepFolders = false, all = semua))
        assertEquals(
            listOf("b.mp4", "a.mp4"),
            rencana("Album", listOf(semua[2], semua[0]), keepFolders = false, all = semua),
        )
        // file yang tidak ada di daftar seluruh share mendapat nama sesudah semua nama share
        assertEquals(listOf("a (3).mp4"), rencana("Album", listOf(berkas("Baru/a.mp4")), keepFolders = false, all = semua))
        // v0.36.122: path yang sama persis dua kali di pilihan = satu file saja (dulu dua entry bernama sama,
        // yang ditolak zip hasil); dengan atau tanpa `all` hasilnya sama
        assertEquals(
            listOf("a.mp4"),
            rencana("Album", listOf(semua[0], semua[0]), keepFolders = false, all = semua),
        )
        assertEquals(listOf("a.mp4"), rencana("Album", listOf(semua[0], semua[0]), keepFolders = false))
    }

    @Test fun rencanaJudulAneh() {
        assertEquals(listOf("Album/a.mp4"), rencana("", listOf(berkas("/Album/a.mp4"))))
        assertEquals(listOf("a.mp4"), rencana("", listOf(berkas("a.mp4"))))
        assertEquals(listOf("Album/a.mp4"), rencana("/", listOf(berkas("Album/a.mp4"))))
        assertEquals(listOf("Album/a.mp4"), rencana("Album/", listOf(berkas("Album/a.mp4"))))
        // file yang path-nya persis nama folder share
        assertEquals(listOf("Album"), rencana("Album", listOf(berkas("Album", nama = "Album"))))
        // karakterisasi: path "Album/" menyisakan rel kosong, jatuh ke nama file lalu tetap diberi awalan folder
        assertEquals(listOf("Album/Album"), rencana("Album", listOf(berkas("Album/", nama = "Album"))))
        assertEquals(listOf("file"), rencana("", listOf(berkas("../..", nama = ""))))
    }
}
