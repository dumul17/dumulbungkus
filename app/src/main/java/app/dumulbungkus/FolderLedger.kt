package app.dumulbungkus

import android.content.Context
import java.security.MessageDigest

/**
 * v0.36.159 (audit #3): catatan permanen "file ini sudah diunduh ke folder itu". Mode folder dulu menganggap file bernama
 * `nama (N).ext` yang ukurannya sama sudah hasil unduhan (Ganti nama), dan HLS/DASH yang ukurannya hanya perkiraan tidak pernah
 * cocok, jadi tiap unduh ulang membuat `nama (3)`, `(4)`, ... Ukuran sama bukan bukti isi sama; sekarang buktinya catatan ini.
 *
 * - Kunci = SHA-256 dari (folder tujuan, kunci link, path file di sumber, ukuran sumber atau "?" kalau cuma perkiraan, nama rencana).
 *   Link, token, dan alamat folder tidak pernah tersimpan mentah. Dua file satu link, atau dua kualitas satu video, tidak saling
 *   mengklaim nama karena path-nya beda.
 * - Nilai = nama akhir di folder itu (setelah ganti nama `(N)` atau ubah ke MP4) dan ukuran akhirnya, plus waktu untuk pemangkasan.
 * - Catatan BUKAN bukti tunggal: [done] benar hanya kalau berkas bernama itu masih ada dengan ukuran persis sama. Dihapus atau
 *   diganti user di luar app = catatan basi diabaikan.
 * - Tanpa catatan = tidak dilewati (berkas dari sebelum fitur ini diunduh ulang sekali).
 * - Jumlahnya dibatasi [MAX_ENTRIES]; yang tertua dibuang. Tab penyamaran tidak menulis (lihat FolderSink.ledger).
 *
 * Murni kecuali [prefsStore]; logikanya diuji lewat [Store] di memori.
 */
object FolderLedger {
    const val MAX_ENTRIES = 400
    private const val PREFS = "folder_ledger"

    class Entry(val leaf: String, val size: Long, val at: Long)

    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun remove(key: String)
        fun all(): Map<String, String>
    }

    /** Ukuran yang dipakai di kunci: -1 = perkiraan (HLS/DASH, ukuran belum diukur), tidak ikut menentukan identitas. */
    fun key(tree: String, link: String, path: String, size: Long, estimated: Boolean, plannedName: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (part in listOf(tree, link, path, if (estimated) "?" else size.toString(), plannedName)) {
            md.update(part.toByteArray(Charsets.UTF_8))
            md.update(0)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** HLS/DASH atau ukuran belum diketahui: ukurannya perkiraan, tidak boleh dibandingkan. */
    fun estimated(f: RemoteFile): Boolean = f.sizeUnknown || HlsMark.isMarked(f.dlink) || DashMark.isMarked(f.dlink)

    fun encode(e: Entry): String = "${e.size}|${e.at}|${e.leaf}"

    fun decode(s: String?): Entry? {
        if (s == null) return null
        val p = s.split('|', limit = 3)
        if (p.size < 3) return null
        val size = p[0].toLongOrNull() ?: return null
        val at = p[1].toLongOrNull() ?: return null
        if (p[2].isEmpty() || size <= 0L) return null
        return Entry(p[2], size, at)
    }

    fun lookup(store: Store, key: String): Entry? = decode(store.get(key))

    /** Catat, lalu pangkas ke [MAX_ENTRIES] (yang rusak dan yang tertua dulu). */
    fun record(store: Store, key: String, entry: Entry) {
        if (entry.leaf.isEmpty() || entry.size <= 0L) return
        store.put(key, encode(entry))
        prune(store)
    }

    fun forget(store: Store, key: String) {
        if (store.get(key) != null) store.remove(key)
    }

    /**
     * Catatan [key] ada DAN berkas bernama itu masih ada dengan ukuran persis sama? [leafSize] = ukuran berkas bernama itu di
     * folder tujuan (null = tidak ada atau tidak terbaca). Tidak ada catatan, atau berkasnya beda ukuran = false.
     */
    fun done(store: Store, key: String, leafSize: (String) -> Long?): Boolean {
        val e = lookup(store, key) ?: return false
        return leafSize(e.leaf) == e.size
    }

    fun prune(store: Store) {
        val all = store.all()
        if (all.size <= MAX_ENTRIES) return
        val ranked = all.entries.sortedBy { decode(it.value)?.at ?: Long.MIN_VALUE } // rusak = paling depan
        for (e in ranked.take(all.size - MAX_ENTRIES)) store.remove(e.key)
    }

    fun prefsStore(ctx: Context): Store {
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return object : Store {
            override fun get(key: String): String? = p.getString(key, null)
            override fun put(key: String, value: String) { p.edit().putString(key, value).apply() }
            override fun remove(key: String) { p.edit().remove(key).apply() }
            override fun all(): Map<String, String> = p.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
        }
    }
}
