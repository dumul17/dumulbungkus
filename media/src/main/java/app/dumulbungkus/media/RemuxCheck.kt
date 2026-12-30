package app.dumulbungkus.media


/**
 * v0.36.105: pemeriksa ukuran untuk pengubahan `.ts` ke `.mp4` ([TsMp4], [TsRemux]). Murni (tanpa Android), jadi gampang diuji.
 *
 * Sesudah MP4 jadi, `.ts` sumber dihapus. Karena itu "MP4 ada" tidak cukup: panjang tiap tahap harus cocok dengan yang
 * direncanakan, kalau tidak MP4-nya terpotong dan file asli hilang bersamanya. Null = sah; selain itu alasan penolakan.
 */
object RemuxCheck {
    /**
     * v0.36.242: file sementara dan MP4 tujuan hidup bersamaan, jadi satu volume butuh dua kali [srcSize].
     * [dstFree] < 0 = tidak diketahui, tidak diperiksa.
     */
    fun spaceProblem(cacheFree: Long, dstFree: Long, sameVolume: Boolean, srcSize: Long): String? {
        if (srcSize <= 0L) return null
        val mb = srcSize / (1024 * 1024)
        return when {
            cacheFree < (if (sameVolume) srcSize * 2 else srcSize) ->
                "ruang penyimpanan tidak cukup (butuh sekitar ${if (sameVolume) mb * 2 else mb} MB)"
            dstFree in 0L until srcSize -> "ruang di folder tujuan tidak cukup (butuh sekitar $mb MB)"
            else -> null
        }
    }

    /** Kebutuhan dan sisa ruang di tempat yang paling sempit ([needed] dan [free] dalam byte). */
    class Shortage(val needed: Long, val free: Long)

    /**
     * v0.36.367: aturan yang sama dengan [spaceProblem], tapi mengembalikan angkanya supaya user bisa diberi tahu butuh berapa dan
     * tersisa berapa SEBELUM pengubahan dimulai. Null = cukup (atau [dstFree] tidak diketahui).
     */
    fun shortage(cacheFree: Long, dstFree: Long, sameVolume: Boolean, srcSize: Long): Shortage? {
        if (srcSize <= 0L) return null
        val needCache = if (sameVolume) srcSize * 2 else srcSize
        return when {
            cacheFree < needCache -> Shortage(needCache, maxOf(cacheFree, 0L))
            dstFree in 0L until srcSize -> Shortage(srcSize, dstFree)
            else -> null
        }
    }

    /**
     * v0.36.562 (M12): remux hanya jadi kalau ada sampel VIDEO yang benar-benar tertulis. Dulu cukup sampel apa pun,
     * jadi sumber terpotong yang trek videonya terbaca tapi sampelnya tidak keluar menghasilkan MP4 suara saja lalu
     * sumbernya dihapus. Null = ada sampel video; selain itu alasan penolakan.
     */
    fun videoProblem(videoWritten: Long, written: Long): String? =
        if (videoWritten > 0L) null else "tidak ada sampel video yang terbaca (tertulis $written sampel suara)"

    /**
     * v0.36.762: sumber `.ts` harus benar-benar berisi video sebelum diproses. Ekstensi saja tidak cukup (TypeScript,
     * halaman HTML, gambar iklan). Sah = ada 0x47 beruntun tiap 188/192 byte (sampah di depan boleh, TS yang disamarkan
     * gambar tetap lolos), atau isinya ternyata MP4 (`ftyp`). Null = sah; selain itu alasan penolakan.
     */
    fun sourceProblem(head: ByteArray): String? {
        if (head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp") return null
        for (step in intArrayOf(188, 192)) {
            for (start in 0 until head.size - step * 4) {
                if ((0..4).all { head[start + it * step] == SYNC }) return null
            }
        }
        return "isi file bukan video (pola MPEG-TS tidak ditemukan)"
    }

    private const val SYNC: Byte = 0x47

    /** Berkas sementara isi sampel ([actual] byte) harus sepanjang [expected] byte yang dihitung penulis. */
    fun tmpProblem(actual: Long, expected: Long): String? =
        if (actual == expected) null else "berkas sementara $actual byte, seharusnya $expected"

    /** Isi sampel yang disalin ke MP4 ([copied] byte) harus seluruhnya, [expected] byte. */
    fun copyProblem(copied: Long, expected: Long): String? =
        if (copied == expected) null else "isi sementara terbaca $copied dari $expected byte"

    /** MP4 di tujuan harus [expected] byte. [actual] < 0 = penyedia tidak melaporkan ukuran: tidak bisa diperiksa, dilewati. */
    fun outputProblem(actual: Long, expected: Long): String? =
        if (actual < 0L || expected < 0L || actual == expected) null else "MP4 hasil $actual byte, seharusnya $expected"

    /**
     * v0.36.457: keputusan ukuran hasil dari BEBERAPA bacaan ([readings] = nama sumber ke ukuran), bukan satu. Kasus nyata: MP4
     * 103.931.034 byte selesai ditulis dan ditutup bersih, tapi `statSize` penyedia SAF masih membaca 0 (ukuran dokumen saat dibuat),
     * lalu pemeriksa menghapus MP4 yang sebenarnya utuh. Aturannya tetap persis: lolos hanya kalau SALAH SATU bacaan sama dengan
     * [expected]; bacaan negatif = penyedia tidak melaporkan, diabaikan, dan kalau semuanya negatif tidak ada yang bisa diperiksa
     * (lolos, sama seperti [outputProblem] satu bacaan). Pesannya memuat semua bacaan supaya "stat basi" dan "memang kosong" bisa
     * dibedakan dari toast/log.
     */
    fun outputProblem(readings: List<Pair<String, Long>>, expected: Long): String? {
        if (expected < 0L) return null
        val known = readings.filter { it.second >= 0L }
        if (known.isEmpty()) return null
        if (known.any { it.second == expected }) return null
        val shown = readings.joinToString(", ") { "${it.first}=${it.second}" }
        return "MP4 hasil ${known.maxOf { it.second }} byte, seharusnya $expected ($shown)"
    }

    /**
     * v0.36.109: periksa kerangka MP4 hasil jalur cadangan (MediaMuxer), yang tidak tahu ukuran akhirnya di muka. Rantai kotak
     * tingkat atas harus pas sampai ujung file ([len] byte), dan harus ada `moov` serta `mdat`. File yang terpotong hampir pasti
     * gagal di sini: kotak terakhirnya meminta lebih banyak byte daripada yang tersisa. [read] membaca tepat n byte di posisi
     * tertentu, atau null kalau tidak bisa. Null = sah; selain itu alasan penolakan.
     */
    fun mp4Problem(len: Long, read: (Long, Int) -> ByteArray?): String? {
        if (len <= 0L) return "MP4 hasil kosong"
        var pos = 0L
        var moov = false
        var mdat = false
        while (pos < len) {
            val h = read(pos, 8) ?: return "kotak MP4 terpotong di byte $pos"
            var size = ((h[0].toLong() and 0xFF) shl 24) or ((h[1].toLong() and 0xFF) shl 16) or
                ((h[2].toLong() and 0xFF) shl 8) or (h[3].toLong() and 0xFF)
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            var head = 8L
            if (size == 1L) {
                // ukuran 64-bit menyusul
                val b = read(pos + 8, 8) ?: return "kotak MP4 terpotong di byte $pos"
                size = 0L
                for (x in b) size = (size shl 8) or (x.toLong() and 0xFF)
                head = 16L
            } else if (size == 0L) {
                size = len - pos // kotak terakhir: sampai akhir file
            }
            if (size < head || size > len - pos) return "kotak '$type' di byte $pos tidak muat (butuh $size, sisa ${len - pos})"
            if (type == "moov") moov = true
            if (type == "mdat") mdat = true
            pos += size
        }
        if (!moov) return "MP4 hasil tanpa moov"
        if (!mdat) return "MP4 hasil tanpa mdat"
        return null
    }
}
