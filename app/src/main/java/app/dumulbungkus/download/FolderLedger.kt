package app.dumulbungkus.download

import android.content.Context
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.MediaKind
import app.dumulbungkus.core.RemoteFile
import java.security.MessageDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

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

    /** Nama yang hampir pasti tanda tangan/token/kedaluwarsa. Nama pendek generik (`s`, `e`, `t`, `key`, `hash`, `time`) sengaja tidak ada. */
    private val VOLATILE_PARAMS = setOf(
        "token", "sig", "signature", "exp", "expires", "expire", "expiry", "key-pair-id", "policy", "hmac", "md5",
        "auth", "authorization", "access_token", "hdnts", "hdnea", "validfrom", "validto", "nonce", "_nc_ht", "efg", "ccb",
    )

    /** Pendamping tanda tangan Azure SAS: hanya volatil kalau URL-nya juga membawa `sig`. */
    private val SAS_COMPANIONS = setOf("se", "st", "sv", "sp", "sr", "spr", "skoid", "sktid", "skt", "ske", "sks", "skv")

    /** Parameter yang membedakan file: tidak pernah dibuang, seberapa panjang pun nilainya. */
    private val IDENTIFYING_PARAMS = setOf(
        "id", "v", "vid", "video", "videoid", "file", "filename", "fname", "name", "path", "p", "f", "url", "u", "src", "source",
        "asset", "assetid", "media", "mediaid", "item", "itemid", "resource", "doc", "docid", "fid", "fileid", "stream", "track",
        "quality", "res", "format", "itag", "lang", "episode", "ep", "season", "part", "page", "q",
    )

    private val UUID = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$")

    /** Nilai yang tampak seperti token acak: panjang, huruf besar+kecil+angka (bukan UUID atau hex murni yang lazim jadi id). */
    private fun looksLikeToken(v: String): Boolean {
        if (v.length < 24 || UUID.matches(v)) return false
        if (!v.all { it.isLetterOrDigit() || it in "-_.%=+/~" }) return false
        return v.any { it.isUpperCase() } && v.any { it.isLowerCase() } && v.any { it.isDigit() }
    }

    /**
     * v0.36.159 (audit #1 putaran 6): kunci link sumber langsung ([DirectSource.keyOf]) memuat seluruh alamat; URL CDN bertanda tangan
     * berganti token tiap sniff, jadi unduh ulang file yang sama dianggap file baru. Untuk identitas catatan dibuang parameter yang
     * jelas tanda tangan/token/kedaluwarsa: nama di [VOLATILE_PARAMS], berawalan `x-amz`/`x-goog`/`x-ms`, pendamping SAS bila ada
     * `sig`, atau nilai acak campuran huruf besar/kecil/angka sepanjang ≥ 24. v0.36.161: parameter bernama pembeda ([IDENTIFYING_PARAMS])
     * dan UUID tidak pernah dibuang hanya karena panjang; nama generik pendek tidak lagi dianggap volatil. Sisanya diurutkan.
     * Kunci sumber lain (TeraBox, Drive, Pixeldrain) sudah stabil dan tidak diubah.
     */
    fun stableLink(link: String): String {
        if (!link.startsWith("direct:")) return link
        val u = link.removePrefix("direct:").toHttpUrlOrNull() ?: return link
        val names = (0 until u.querySize).map { u.queryParameterName(it).lowercase() }
        val signed = "sig" in names || "signature" in names
        val kept = ArrayList<Pair<String, String>>()
        for (i in 0 until u.querySize) {
            val n = u.queryParameterName(i)
            val v = u.queryParameterValue(i).orEmpty()
            val ln = n.lowercase()
            val volatile = when {
                ln in IDENTIFYING_PARAMS -> false
                ln in VOLATILE_PARAMS || ln.startsWith("x-amz") || ln.startsWith("x-goog") || ln.startsWith("x-ms") -> true
                signed && ln in SAS_COMPANIONS -> true
                else -> looksLikeToken(v)
            }
            if (!volatile) kept.add(n to v)
        }
        val b = u.newBuilder().fragment(null).query(null)
        for ((n, v) in kept.sortedWith(compareBy({ it.first }, { it.second }))) b.addQueryParameter(n, v)
        return "direct:" + b.build().toString()
    }

    enum class Proof { NONE, DONE, STALE }

    /** Nama akhir [leaf] adalah hasil unduhan untuk nama rencana [plannedLeaf]: sama, atau `.ts`/`.dash` yang diubah jadi `.mp4`? (bukan varian `(N)`) */
    fun sameTarget(plannedLeaf: String, leaf: String): Boolean {
        if (leaf == plannedLeaf) return true
        val dot = plannedLeaf.lastIndexOf('.')
        if (dot <= 0) return false
        val ext = plannedLeaf.substring(dot + 1).lowercase()
        return (ext == "ts" || ext == "dash") && leaf == plannedLeaf.substring(0, dot) + ".mp4"
    }

    /**
     * v0.36.161: apakah file ini dilewati? Menghormati pilihan eksplisit user tanpa membuang integritas catatan:
     * - catatan utuh ([Proof.DONE]) melewati di semua mode, kecuali Timpa: Timpa hanya melewati kalau berkas yang terbukti ada di nama
     *   rencananya ([targetOk]); varian `(N)` dari sesi Ganti nama tidak membuat Timpa membatalkan permintaan user;
     * - Lewati: nama sudah dipakai berkas berisi = lewati, apa pun catatannya;
     * - catatan ada tapi basi ([Proof.STALE], berkasnya hilang/diganti) memveto tebakan ukuran: tidak dilewati;
     * - tanpa catatan: tebakan lama nama+ukuran pasti ([exactSize]) tetap berlaku (berkas dari sebelum catatan ada; Lanjutkan).
     * [nameTaken] dan [exactSize] malas karena memeriksa folder.
     */
    fun skip(clash: NameClash, proof: Proof, targetOk: Boolean, nameTaken: () -> Boolean, exactSize: () -> Boolean): Boolean {
        if (proof == Proof.DONE && (clash != NameClash.OVERWRITE || targetOk)) return true
        if (clash == NameClash.SKIP && nameTaken()) return true
        if (proof == Proof.STALE) return false
        return exactSize()
    }

    /** Pembeda isi dari satu path sumber yang sama: DASH dengan suara dan tanpa suara adalah dua hasil berbeda. */
    fun variant(f: RemoteFile): String = when (f.kind) {
        MediaKind.DASH -> if (DashMark.parse(f.dlink)?.audio != null) "dash+a" else "dash-a"
        MediaKind.HLS -> "hls"
        MediaKind.PLAIN -> ""
    }

    /** Ukuran yang dipakai di kunci: "?" = perkiraan (HLS/DASH, ukuran belum diukur), tidak ikut menentukan identitas. */
    fun key(tree: String, link: String, path: String, size: Long, estimated: Boolean, plannedName: String, variant: String = ""): String {
        val md = MessageDigest.getInstance("SHA-256")
        for (part in listOf(tree, stableLink(link), path, if (estimated) "?" else size.toString(), plannedName, variant)) {
            md.update(part.toByteArray(Charsets.UTF_8))
            md.update(0)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** HLS/DASH atau ukuran belum diketahui: ukurannya perkiraan, tidak boleh dibandingkan. */
    fun estimated(f: RemoteFile): Boolean = f.sizeUnknown || f.kind.sizeIsEstimate

    /**
     * v0.36.645: hanya HLS/DASH yang sisa `.part`-nya boleh disambung tanpa ukuran pasti
     * hanya dari jenisnya. File plain ukuran-tak-diketahui (chunked tanpa Content-Length)
     * tanpa validator kuat tidak punya bukti versi: menyambungnya menempel ekor versi baru
     * ke prefix lama, jadi mulai dari nol dan sisa lama disisihkan `(lama)`, sejalan
     * [trackable]. Pengecualian plain bervalidator kuat dinilai [FolderSink.partialSize]
     * dari catatan `.part`-nya, lalu dibuktikan lagi lewat `If-Range` saat request jalan.
     */
    fun resumeEstimated(f: RemoteFile): Boolean = f.kind.sizeIsEstimate

    /**
     * v0.36.178: bolehkah file ini punya catatan? Tidak untuk file biasa (bukan HLS/DASH) yang ukurannya belum diketahui. Kunci
     * ber-"?" tidak membedakan versi: zip repo GitHub (`codeload`, tanpa Content-Length) bernama dan berlink sama walau isinya sudah
     * berganti, sehingga catatan lama dianggap bukti file sudah ada dan unduhan dilewati diam-diam. Tanpa catatan, unduhan jalan dan
     * [FolderSink.complete] yang membandingkan isi. HLS/DASH tetap dicatat: ukurannya selalu perkiraan dan tanpa catatan tiap unduh ulang
     * menumpuk salinan `(N)`.
     */
    fun trackable(f: RemoteFile): Boolean = !f.sizeUnknown || f.kind.sizeIsEstimate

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
