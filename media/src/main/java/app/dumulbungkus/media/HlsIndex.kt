package app.dumulbungkus.media

import android.content.Context
import java.security.MessageDigest

/**
 * Ukuran tiap potongan setelah diunduh dan dibuka (byte), per unduhan, supaya Lanjutkan tahu potongan mana yang berisi byte
 * ke-N di file `.part` tanpa mengunduh ulang semuanya. Di memori, dan di SharedPreferences kalau [init] sudah dipanggil
 * (service unduhan memanggilnya). Ukuran -1 = belum diketahui; negatif lain = deklarasi Content-Length yang
 * belum terbukti EOF (v0.36.570 NB-M2, disimpan -ukuran-1): hanya perkiraan, bukan pembanding/lewati potongan.
 *
 * v0.36.572: selain ukuran, CRC32 byte potongan batas yang sudah tertulis disimpan terpisah di kunci `<key>:crc`
 * ([Prefix]: indeks potongan, panjang prefix, CRC-nya). Ukuran saja tidak bisa membedakan potongan yang berubah
 * jadi lebih kecil dari deklarasi lama tapi masih lebih panjang dari byte tertulis, atau sama ukuran beda isi:
 * ekor versi baru tersambung ke prefix versi lama dan berkas campuran dinyatakan lengkap. Saat Lanjutkan,
 * potongan batas diunduh ulang dari awal, jadi CRC prefix yang dilewati bisa dicocokkan sebelum ekor apa pun
 * ditulis. Format ukuran lama tidak berubah: catatan lama tanpa kunci `:crc` tetap terbaca (tanpa verifikasi
 * isi, seperti sebelumnya), dan versi lama yang membaca catatan baru mengabaikan kunci tambahannya.
 */
object HlsIndex {
    private var prefs: android.content.SharedPreferences? = null
    private const val MEM_MAX = 40

    /** v0.36.109: LRU berbatas. Isinya juga penanda "dipakai sesi ini" yang melindungi catatan dari pembersihan di [save]. */
    private val mem: MutableMap<String, LongArray> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, LongArray>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LongArray>?): Boolean = size > MEM_MAX
        },
    )

    fun init(ctx: Context) {
        if (prefs == null) prefs = ctx.applicationContext.getSharedPreferences("hls_index", Context.MODE_PRIVATE)
    }

    /**
     * Kunci tetap untuk unduhan yang sama. v0.36.116: seluruh potongan ikut di-hash (alamat tanpa query, karena token di query
     * berganti tiap sesi, ditambah rentang byte-nya), bukan hanya potongan pertama; dua video bernama sama dengan jumlah potongan
     * sama dan potongan pertama sama (mis. intro bersama) tidak lagi berbagi catatan ukuran.
     */
    fun keyOf(name: String, units: List<HlsUnit>): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(name.toByteArray())
        md.update(units.size.toString().toByteArray())
        for (u in units) {
            md.update(0)
            md.update(u.url.substringBefore('?').toByteArray())
            md.update("|${u.rangeStart}|${u.rangeLen}".toByteArray())
        }
        return md.digest().joinToString("") { String.format("%02x", it) }
    }

    fun load(key: String, size: Int): LongArray {
        val out = LongArray(size) { -1L }
        val saved = mem[key] ?: prefs?.getString(key, null)?.let { s ->
            s.split(',').map { it.toLongOrNull() ?: -1L }.toLongArray()
        }?.also { mem[key] = it } // v0.36.108: dibaca = dipakai sesi ini, dilindungi dari pembersihan di save()
        if (saved != null) for (i in 0 until minOf(size, saved.size)) out[i] = saved[i]
        return out
    }

    fun save(key: String, sizes: LongArray) {
        mem[key] = sizes.copyOf()
        val p = prefs ?: return
        val ed = p.edit()
        // catatan unduhan yang ditinggalkan tidak menumpuk; yang dipakai sesi ini (lane lain yang masih jalan) tidak ikut dibuang.
        // Kunci CRC `<key>:crc` milik catatan yang masih dipakai juga dipertahankan (dasarnya yang dicek ke mem).
        if (p.all.size > 30) for (k in p.all.keys) if (k != key && !mem.containsKey(k.removeSuffix(CRC_SUFFIX))) ed.remove(k)
        ed.putString(key, sizes.joinToString(",")).apply()
    }

    fun clear(key: String) {
        mem.remove(key)
        memPrefix.remove(key)
        prefs?.edit()?.remove(key)?.remove(key + CRC_SUFFIX)?.apply()
    }

    /** CRC32 prefix potongan batas yang sudah tertulis: potongan ke-[index], [len] byte pertamanya, nilai CRC32-nya. */
    class Prefix(val index: Int, val len: Long, val crc: Long)

    private const val CRC_SUFFIX = ":crc"

    private val memPrefix: MutableMap<String, Prefix> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, Prefix>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Prefix>?): Boolean = size > MEM_MAX
        },
    )

    /** Catatan prefix tersimpan, atau null (catatan lama sebelum v0.36.572, atau belum ada byte tertulis). */
    fun loadPrefix(key: String): Prefix? =
        memPrefix[key] ?: prefs?.getString(key + CRC_SUFFIX, null)?.let { parsePrefix(it) }?.also { memPrefix[key] = it }

    /** Simpan catatan prefix; null = hapus (tidak ada prefix yang perlu diverifikasi). */
    fun savePrefix(key: String, prefix: Prefix?) {
        if (prefix == null || prefix.len <= 0L) {
            memPrefix.remove(key)
            prefs?.edit()?.remove(key + CRC_SUFFIX)?.apply()
            return
        }
        memPrefix[key] = prefix
        prefs?.edit()?.putString(key + CRC_SUFFIX, "${prefix.index}:${prefix.len}:${prefix.crc}")?.apply()
    }

    /**
     * v0.36.580 (H5 sisa): byte `.part` terbanyak yang boleh diteruskan apa adanya saat Lanjutkan sesi baru.
     *
     * Catatan ukuran membuktikan batas potongan yang sudah selesai, catatan CRC membuktikan isi prefix potongan
     * batas. Byte sesudah keduanya tidak terverifikasi: catatan bisa tertinggal dari isi `.part` (proses
     * dimatikan paksa di jendela simpan berkala/`apply()` async), catatan bisa hilang, atau catatan pra-572
     * belum punya CRC. Dulu ekor itu diteruskan dan segmen yang menyusut/berubah isi di jendela tersebut bisa
     * tersambung bergeser lalu dinyatakan COMPLETE campuran. Sekarang pemanggil memotong `.part` balik ke
     * batas ini dan mengunduh ulang ekornya: harga paling banyak ekor tak terverifikasi, bukan file campuran.
     *
     * Aturan: potongan berukuran terbukti yang seluruhnya di dalam [done] dilewati; potongan batas hanya
     * diteruskan sampai [Prefix.len] bila catatan CRC-nya menunjuk potongan itu dan tidak melebihi ukuran
     * terbuktinya; tanpa CRC, potongan batas diunduh ulang dari awalnya; tanpa catatan sama sekali hasilnya 0
     * (mulai dari awal). `.part` yang lebih pendek dari catatan dipotong ke awal potongan batas, bukan
     * diteruskan ke lubang di tengah potongan sebelumnya.
     */
    fun verifiedDone(sizes: LongArray, prefix: Prefix?, done: Long): Long {
        if (done <= 0L) return 0L
        var cum = 0L
        for (i in sizes.indices) {
            if (prefix != null && prefix.index == i) {
                if (sizes[i] >= 0L && prefix.len > sizes[i]) return cum // catatan CRC melebihi ukuran terbukti: tidak dipercaya
                return if (prefix.len <= done - cum) cum + prefix.len else cum
            }
            val known = sizes[i]
            if (known < 0L) return cum // potongan batas tanpa ukuran terbukti (provisional/belum diketahui) dan tanpa CRC
            if (known > done - cum) return cum // potongan batas berukuran terbukti tapi isinya belum terverifikasi CRC
            cum += known
        }
        return cum // semua potongan tercatat; ekor di luar total playlist tidak terverifikasi
    }

    /** Uraikan `indeks:panjang:crc`; bentuk rusak/negatif = null (diperlakukan seperti catatan lama, tanpa verifikasi). */
    internal fun parsePrefix(s: String): Prefix? {
        val parts = s.split(':')
        if (parts.size != 3) return null
        val index = parts[0].toIntOrNull() ?: return null
        val len = parts[1].toLongOrNull() ?: return null
        val crc = parts[2].toLongOrNull() ?: return null
        if (index < 0 || len <= 0L || crc < 0L || crc > 0xFFFF_FFFFL) return null
        return Prefix(index, len, crc)
    }
}
