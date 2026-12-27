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
 *
 * v0.36.593: pembersihan catatan persisten jadi LRU sungguhan. Dulu [save] membuang SEMUA catatan yang tidak
 * dipakai sesi ini begitu jumlah kunci melewati 30, jadi unduhan HLS yang dijeda lama kehilangan catatannya
 * hanya karena ada 30-an unduhan lain sesudahnya, lalu Lanjutkan mulai dari nol dan `.part` lama disisihkan.
 * Sekarang cap waktu pakai terakhir disimpan di kunci `<key>:used` (diperbarui saat catatan dibaca/ditulis),
 * dan yang dibuang hanya yang paling lama tidak dipakai sampai tersisa [PERSIST_MAX] catatan. Catatan lama
 * tanpa kunci `:used` diperlakukan paling tua (migrasi: tetap terbaca, baru tersingkir sesudah 200 catatan
 * yang lebih baru); versi lama mengabaikan kunci `:used` seperti kunci `:crc`. Catatan yang dipakai sesi ini
 * (lane lain yang masih jalan) tidak pernah dibuang, jadi cap bisa terlampaui sementara selama sesi itu.
 * Unduhan selesai tetap menghapus catatannya ([clear] dari HlsTransport saat COMPLETE), termasuk cap waktunya.
 */
object HlsIndex {
    private var prefs: android.content.SharedPreferences? = null
    private const val MEM_MAX = 200
    internal const val PERSIST_MAX = 200
    private const val USED_SUFFIX = ":used"

    /**
     * v0.36.660: awalan kunci catatan HLS penyamaran. Kunci berawalan ini hanya hidup di memori:
     * tidak pernah ditulis/dibaca SharedPreferences, tidak berbagi catatan dengan unduhan biasa
     * bernama/link sama, dan penyelesaian penyamaran tidak menghapus bukti resume biasa.
     * Jeda/lanjut dalam proses yang sama tetap jalan; proses mati = catatan hilang, sejalan
     * identitas `.ppart` penyamaran yang juga hanya memori (654/659).
     */
    const val PRIVATE_PREFIX = "penyamaran:"

    fun privateKey(key: String): String = if (key.startsWith(PRIVATE_PREFIX)) key else PRIVATE_PREFIX + key

    private fun isPrivate(key: String): Boolean = key.startsWith(PRIVATE_PREFIX)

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
    fun keyOf(name: String, units: List<HlsUnit>, identity: String = ""): String =
        digestKey(name, units, identity, legacy = false, tokenPath = false)

    /**
     * v0.36.640 r2: kunci persis sebelum 640 (tanpa identitas tujuan dan tanpa kunci/IV), hanya untuk
     * migrasi sekali catatan unduhan yang sedang dijeda saat update. Playlist polos mode zip memang
     * sudah memakai kunci ini; folder dan playlist terenkripsi dulu berbagi catatan yang sama.
     */
    fun legacyKeyOf(name: String, units: List<HlsUnit>): String =
        digestKey(name, units, "", legacy = true, tokenPath = false)

    /**
     * v0.36.640 r2: identitas longgar untuk token di path CDN (`/hls/<token>/seg1.ts`). Jumlah
     * potongan, nama file terakhir, range, method/nama kunci, dan IV harus sama; host dan direktori
     * token boleh berganti saat retry. Ini bukan kunci catatan: catatan tetap dipindah ke [keyOf]
     * playlist baru dan CRC prefix tetap yang memverifikasi byte batas sebelum ekor ditulis.
     * r3: [variantSign] tanda varian master ikut diikat. Direktori 720p dan 1080p sama-sama
     * terbuang oleh nama file terakhir, dan verifikasi CRC batas (644) tidak bisa membedakan
     * varian yang segmen batasnya identik,
     * jadi ganti varian di batas segmen dulu lolos sebagai campuran yang dinyatakan selesai.
     */
    fun tokenKeyOf(name: String, units: List<HlsUnit>, identity: String = "", variantSign: String = ""): String =
        digestKey(name, units, identity, legacy = false, tokenPath = true, variantSign = variantSign)

    private fun digestKey(
        name: String,
        units: List<HlsUnit>,
        identity: String,
        legacy: Boolean,
        tokenPath: Boolean,
        variantSign: String = "",
    ): String {
        val md = MessageDigest.getInstance("SHA-1")
        md.update(name.toByteArray())
        if (variantSign.isNotEmpty()) {
            md.update(0)
            md.update("variant:$variantSign".toByteArray())
        }
        if (identity.isNotEmpty()) {
            md.update(0)
            // v0.36.640: catatan terikat tujuan pemanggil; unduhan sama ke folder lain
            // tidak lagi berbagi ukuran/CRC dan penyelesaian satu tidak menghapus catatan salinan lain.
            // Identitas kosong mempertahankan kunci lama playlist polos (mode zip).
            md.update(identity.toByteArray())
        }
        md.update(units.size.toString().toByteArray())
        for (u in units) {
            md.update(0)
            md.update(urlPart(u.url, tokenPath).toByteArray())
            md.update("|${u.rangeStart}|${u.rangeLen}".toByteArray())
            if (!legacy) {
                // v0.36.640: rotasi kunci/IV pada URL segmen yang sama adalah identitas lain.
                // Tanpa ini segmen selesai dilewati dan ekor hasil dekripsi kunci baru disambung
                // ke prefix kunci lama. Query kunci tetap diabaikan seperti query segmen (token sesi).
                val k = u.key
                if (k != null) {
                    md.update("|key:${k.method}:${urlPart(k.url, tokenPath)}".toByteArray())
                    k.iv?.let { md.update(it) }
                }
                u.iv?.let { md.update("|iv:".toByteArray()); md.update(it) }
            }
        }
        return md.digest().joinToString("") { String.format("%02x", it) }
    }

    /** Path penuh tanpa query, atau nama file terakhir saja untuk [tokenKeyOf]; tanpa nama file, path penuh tetap dipakai. */
    private fun urlPart(url: String, tokenPath: Boolean): String {
        val path = url.substringBefore('?')
        if (!tokenPath) return path
        return path.substringAfterLast('/').ifEmpty { path }
    }

    /** Ada catatan ukuran atau CRC untuk [key] (di memori sesi ini atau persisten). */
    fun hasRecord(key: String): Boolean =
        mem.containsKey(key) || memPrefix.containsKey(key) ||
            (!isPrivate(key) && (prefs?.contains(key) == true || prefs?.contains(key + CRC_SUFFIX) == true))

    /**
     * v0.36.640 r2: pindahkan catatan [from] ke [to] sekali, tanpa menimpa catatan tujuan yang
     * sudah ada. Dipakai migrasi kunci lama sesudah update dan token path berganti saat retry.
     * Catatan sumber dihapus sesudah salinannya tersimpan; gagal/ tujuan sudah punya catatan =
     * tidak ada yang diubah.
     */
    fun migrate(from: String, to: String, size: Int): Boolean = synchronized(this) {
        if (from == to || hasRecord(to) || !hasRecord(from)) return@synchronized false
        val sizes = load(from, size)
        val prefix = loadPrefix(from)
        save(to, sizes)
        if (prefix != null) savePrefix(to, prefix)
        clear(from)
        true
    }

    fun load(key: String, size: Int): LongArray {
        val out = LongArray(size) { -1L }
        val saved = mem[key] ?: (if (isPrivate(key)) null else prefs?.getString(key, null))?.let { s ->
            s.split(',').map { it.toLongOrNull() ?: -1L }.toLongArray()
        }?.also { mem[key] = it } // v0.36.108: dibaca = dipakai sesi ini, dilindungi dari pembersihan di save()
        if (saved != null) {
            for (i in 0 until minOf(size, saved.size)) out[i] = saved[i]
            touch(key) // v0.36.593: dibaca = baru dipakai, jadi yang paling akhir tersingkir LRU
        }
        return out
    }

    fun save(key: String, sizes: LongArray) {
        mem[key] = sizes.copyOf()
        if (isPrivate(key)) return // v0.36.660: catatan penyamaran tidak masuk disk
        val p = prefs ?: return
        // catatan baru ikut dihitung sebelum dibuang, supaya sesudah simpan jumlahnya tidak cap+1
        val all: Map<String, *> = if (p.contains(key)) p.all else p.all + (key to "")
        val ed = p.edit()
        // v0.36.593: buang hanya yang paling lama tidak dipakai sampai tersisa PERSIST_MAX catatan;
        // yang dipakai sesi ini (lane lain yang masih jalan) dan catatan ini sendiri tidak ikut dibuang.
        val sessionKeys = synchronized(mem) { mem.keys.toSet() }
        for (victim in evictKeys(all, protected = sessionKeys + key)) {
            ed.remove(victim).remove(victim + CRC_SUFFIX).remove(victim + USED_SUFFIX)
        }
        ed.putString(key, sizes.joinToString(","))
        ed.putLong(key + USED_SUFFIX, nextUsed(all))
        ed.apply()
    }

    fun clear(key: String) {
        mem.remove(key)
        memPrefix.remove(key)
        if (!isPrivate(key)) prefs?.edit()?.remove(key)?.remove(key + CRC_SUFFIX)?.remove(key + USED_SUFFIX)?.apply()
    }

    /** Cap waktu pakai terakhir [key] diperbarui; hanya untuk catatan yang memang ada, jangan bikin kunci yatim. */
    private fun touch(key: String) {
        if (isPrivate(key)) return
        val p = prefs ?: return
        if (!p.contains(key)) return
        p.edit().putLong(key + USED_SUFFIX, nextUsed(p.all)).apply()
    }

    /**
     * Cap berikutnya: jam dinding, tapi tidak pernah mundur/menyamai cap yang sudah ada, supaya urutan
     * pakai tetap terbaca walau banyak catatan disentuh di milidetik yang sama atau jam HP digeser mundur.
     */
    private fun nextUsed(all: Map<String, *>): Long {
        var max = 0L
        for ((k, v) in all) if (k.endsWith(USED_SUFFIX)) {
            val t = usedOf(v)
            if (t > max) max = t
        }
        return maxOf(System.currentTimeMillis(), max + 1L)
    }

    private fun usedOf(v: Any?): Long = when (v) {
        is Long -> v
        is Int -> v.toLong()
        is String -> v.toLongOrNull() ?: 0L
        else -> 0L
    }

    /**
     * v0.36.593: kunci dasar catatan yang harus dibuang supaya tersisa [cap] catatan, yang paling lama
     * tidak dipakai duluan. Catatan lama tanpa cap `:used` bernilai 0 = paling tua. [protected] (dipakai
     * sesi ini) tidak pernah dibuang walau cap terlampaui. Kunci `:crc`/`:used` bukan catatan tersendiri;
     * yang yatim (dasarnya sudah tidak ada) ikut dibersihkan supaya tidak menumpuk, kecuali dasarnya
     * sedang dipakai sesi ini (catatannya bisa baru akan ditulis lane itu).
     */
    internal fun evictKeys(all: Map<String, *>, protected: Set<String>, cap: Int = PERSIST_MAX): List<String> {
        val bases = all.keys.filter { !it.endsWith(CRC_SUFFIX) && !it.endsWith(USED_SUFFIX) }
        val out = ArrayList<String>()
        for (k in all.keys) {
            val base = when {
                k.endsWith(CRC_SUFFIX) -> k.removeSuffix(CRC_SUFFIX)
                k.endsWith(USED_SUFFIX) -> k.removeSuffix(USED_SUFFIX)
                else -> continue
            }
            if (base !in bases && base !in protected) out.add(k)
        }
        val excess = bases.size - cap
        if (excess <= 0) return out
        val victims = bases
            .filter { it !in protected }
            .sortedWith(compareBy({ usedOf(all[it + USED_SUFFIX]) }, { it }))
            .take(excess)
        out.addAll(victims)
        return out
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
        (memPrefix[key] ?: (if (isPrivate(key)) null else prefs?.getString(key + CRC_SUFFIX, null))?.let { parsePrefix(it) }?.also { memPrefix[key] = it })
            ?.also { touch(key) }

    /** Simpan catatan prefix; null = hapus (tidak ada prefix yang perlu diverifikasi). */
    fun savePrefix(key: String, prefix: Prefix?) {
        if (prefix == null || prefix.len <= 0L) {
            memPrefix.remove(key)
            if (!isPrivate(key)) prefs?.edit()?.remove(key + CRC_SUFFIX)?.apply()
            return
        }
        memPrefix[key] = prefix
        if (!isPrivate(key)) prefs?.edit()?.putString(key + CRC_SUFFIX, "${prefix.index}:${prefix.len}:${prefix.crc}")?.apply()
        touch(key)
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
