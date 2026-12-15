package app.dumulbungkus

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Ukuran tiap potongan setelah diunduh dan dibuka (byte), per unduhan, supaya Lanjutkan tahu potongan mana yang berisi byte
 * ke-N di file `.part` tanpa mengunduh ulang semuanya. Di memori, dan di SharedPreferences kalau [init] sudah dipanggil
 * (service unduhan memanggilnya). Ukuran -1 = belum diketahui.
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
        // catatan unduhan yang ditinggalkan tidak menumpuk; yang dipakai sesi ini (lane lain yang masih jalan) tidak ikut dibuang
        if (p.all.size > 30) for (k in p.all.keys) if (k != key && !mem.containsKey(k)) ed.remove(k)
        ed.putString(key, sizes.joinToString(",")).apply()
    }

    fun clear(key: String) {
        mem.remove(key)
        prefs?.edit()?.remove(key)?.apply()
    }
}
