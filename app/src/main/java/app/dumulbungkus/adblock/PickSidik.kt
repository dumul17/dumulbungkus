package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.core.Site
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

/**
 * v0.36.517: sidik picker BAYANGAN. Awalan path keluarga banner yang disetujui di "Tandai iklan" disimpan bersama host gambar,
 * bentuk slot, dan situs asal; kemunculan cocoknya hanya dihitung untuk Diagnosa. Tidak ada vonis yang membacanya.
 * Sidik ikut aturan path-nya: aturan dihapus = sidik gugur ([keepOnly]). Hitungan pengamatan hanya di RAM; yang disimpan hanya
 * sidik dan tanda kotor (pernah ada contoh-lawan). Pemanggil TIDAK boleh mencatat dari tab penyamaran.
 */
object PickSidik {
    const val MAX = 100
    private const val MAX_SITES = 8
    private const val MAX_LINES = 10
    private const val FILE = "sidik.tsv"
    private val IMAGE = listOf(".gif", ".jpg", ".jpeg", ".png", ".webp", ".avif")
    private val SIZE_RE = Regex("(?<![0-9])([0-9]{2,4})x([0-9]{2,4})(?![0-9])")

    data class Sidik(
        val host: String,
        val prefix: String,
        val w: Int,
        val h: Int,
        val site: String,
        val at: Long,
        val family: Int,
        val dirty: Boolean = false,
    ) {
        val key: String get() = host + prefix
    }

    private class Seen {
        var passed = 0
        var weak = 0
        var held = 0
        var counter = 0
        var last = 0L
        val sites = HashSet<String>(4)
    }

    /** host gambar -> sidiknya; diganti utuh tiap daftar berubah, jadi jalur permintaan membacanya tanpa kunci. */
    @Volatile private var index: Map<String, List<Sidik>> = emptyMap()
    private val seen = HashMap<String, Seen>()
    private var file: File? = null

    val active: Boolean get() = index.isNotEmpty()

    fun all(): List<Sidik> = index.values.flatten()

    fun encode(list: List<Sidik>): String = list.joinToString("\n") {
        listOf(it.host, it.prefix, it.w, it.h, it.site, it.at, it.family, if (it.dirty) 1 else 0).joinToString("\t")
    }

    fun decode(text: String): List<Sidik> = text.lineSequence().mapNotNull { line ->
        val f = line.split('\t')
        if (f.size != 8 || f[0].isEmpty() || f[1].isEmpty()) return@mapNotNull null
        Sidik(
            f[0], f[1], f[2].toIntOrNull() ?: 0, f[3].toIntOrNull() ?: 0, f[4],
            f[5].toLongOrNull() ?: 0L, f[6].toIntOrNull() ?: 0, f[7] == "1",
        )
    }.toList()

    /** Tambah atau perbarui [s]; tanda kotor lama dipertahankan; lewat [MAX] yang tertua gugur. */
    fun merged(cur: List<Sidik>, s: Sidik): List<Sidik> {
        val old = cur.firstOrNull { it.key == s.key }
        val next = cur.filter { it.key != s.key } + s.copy(dirty = s.dirty || old?.dirty == true)
        return next.sortedBy { it.at }.takeLast(MAX)
    }

    @Synchronized
    fun replaceAll(list: List<Sidik>) {
        index = list.groupBy { it.host }
        val keys = list.mapTo(HashSet<String>()) { it.key }
        synchronized(seen) { seen.keys.retainAll(keys) }
    }

    @Synchronized
    fun load(ctx: Context) {
        try {
            val f = File(ctx.applicationContext.filesDir, FILE)
            file = f
            if (f.exists()) replaceAll(decode(f.readText()).takeLast(MAX))
        } catch (_: Exception) {
        }
    }

    private fun write() {
        val f = file ?: return
        try {
            val tmp = File(f.path + ".tmp")
            tmp.writeText(encode(all()))
            tmp.renameTo(f)
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun add(ctx: Context, s: Sidik) {
        if (file == null) load(ctx)
        replaceAll(merged(all(), s))
        write()
    }

    /** Buang sidik yang aturan path-nya sudah tidak ada di [paths]. */
    @Synchronized
    fun keepOnly(paths: Collection<String>) {
        val cur = all()
        if (cur.isEmpty()) return
        val next = cur.filter { it.prefix in paths }
        if (next.size == cur.size) return
        replaceAll(next)
        write()
    }

    @Synchronized
    private fun markDirty(key: String) {
        val cur = all()
        if (cur.none { it.key == key && !it.dirty }) return
        replaceAll(cur.map { if (it.key == key) it.copy(dirty = true) else it })
        write()
    }

    /** true = ukuran di nama berkas cocok bentuk slot, false = bertentangan, null = tidak diketahui. */
    private fun shape(s: Sidik, path: String): Boolean? {
        if (s.w <= 0 || s.h <= 0) return null
        val m = SIZE_RE.find(path.substringAfterLast('/')) ?: return null
        val w = m.groupValues[1].toInt()
        val h = m.groupValues[2].toInt()
        if (w <= 0 || h <= 0) return null
        val ratio = (w.toDouble() / h) / (s.w.toDouble() / s.h)
        return abs(w - s.w) <= s.w * 0.2 && abs(ratio - 1.0) <= 0.25
    }

    /**
     * Amati satu permintaan. [blocked] = sudah diblokir aturan aktif (dihitung terpisah), [main] = gambar dibuka sebagai halaman
     * (contoh-lawan), [allowed] = situs halaman dikecualikan pengguna (contoh-lawan). Selain itu hanya pihak ketiga yang dihitung.
     */
    fun observe(url: String, host: String, pageHost: String, blocked: Boolean, main: Boolean, allowed: Boolean, now: Long = System.currentTimeMillis()) {
        val list = index[host] ?: return
        val path = ("/" + url.substringAfter("://").substringAfter('/', "")).substringBefore('?').substringBefore('#').lowercase()
        if (IMAGE.none { path.endsWith(it) }) return
        if (!main && (pageHost.isEmpty() || Site.same(host, pageHost))) return
        for (s in list) {
            if (!path.startsWith(s.prefix)) continue
            val fit = shape(s, path)
            if (fit == false) continue
            val counter = main || allowed
            synchronized(seen) {
                val c = seen.getOrPut(s.key) { Seen() }
                c.last = now
                if (counter) {
                    c.counter++
                } else {
                    if (blocked) {
                        c.held++
                    } else {
                        c.passed++
                        if (fit == null) c.weak++
                    }
                    if (c.sites.size < MAX_SITES) c.sites.add(Site.of(pageHost))
                }
            }
            if (counter && !s.dirty) markDirty(s.key)
        }
    }

    /** Hitungan pengamatan (RAM) dikosongkan bersama riwayat browser; sidiknya tetap. */
    fun clearSeen() {
        synchronized(seen) { seen.clear() }
    }

    /** Bagian Diagnosa, atau "" kalau belum ada sidik. */
    fun report(): String {
        val list = all()
        if (list.isEmpty()) return ""
        val date = SimpleDateFormat("dd/MM HH:mm", Locale.US)
        class Line(val sites: Int, val hits: Int, val text: String)
        val lines = synchronized(seen) {
            list.map { s ->
                val c = seen[s.key]
                val sites = c?.sites?.size ?: 0
                val last = if (c == null) "-" else date.format(Date(c.last))
                val text = s.host + s.prefix + " asal=" + s.site + " keluarga=" + s.family + " cocok=" + (c?.passed ?: 0) +
                    " lemah=" + (c?.weak ?: 0) + " tertahan=" + (c?.held ?: 0) + " situs=" + sites + " lawan=" + (c?.counter ?: 0) +
                    (if (s.dirty) " KOTOR" else "") + " terakhir=" + last
                Line(sites, (c?.passed ?: 0) + (c?.held ?: 0), text)
            }
        }.sortedWith(compareByDescending<Line> { it.sites }.thenByDescending { it.hits }.thenBy { it.text })
        val shown = lines.filter { it.sites >= 2 }.take(MAX_LINES) + lines.filter { it.sites < 2 }.take(MAX_LINES)
        return "--- sidik picker bayangan / shadow picker marks (belum memblokir / not blocking) ---\n" +
            shown.joinToString("") { it.text + "\n" }
    }
}
