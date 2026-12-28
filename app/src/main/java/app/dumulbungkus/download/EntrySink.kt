package app.dumulbungkus.download

import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// v0.36.196 (Fase 3b-1): kontrak tujuan tulis engine ([EntrySink], [ZipSink], [ResumeLostException]) dipindah verbatim dari
// ZipDownloader.kt supaya engine dan sink punya berkas sendiri. Tidak ada perubahan isi atau perilaku.

/**
 * v0.36.104: [EntrySink.begin] diminta melanjutkan dari byte tertentu, tapi sisa (.part) hilang atau lebih pendek sejak dicek.
 * Bukan galat tulis: pemanggil mengulang file itu dari awal, tidak membatalkan seluruh batch.
 */
class ResumeLostException(message: String) : IOException(message)

/** Tujuan tulis satu file hasil unduhan: entry di dalam zip, atau file di dalam folder. */
interface EntrySink {
    /** Besar sisa unduhan file [name] dari sesi sebelumnya (0 = mulai dari awal). Hanya mode folder yang menyimpan sisa. */
    fun partialSize(name: String, size: Long): Long = 0L

    /** v0.36.640: identitas tujuan resume (folder+link+nama); kosong = hanya nama/playlist yang membedakan catatan HLS. */
    fun resumeIdentity(name: String): String = ""

    /** v0.36.660: unduhan penyamaran; catatan resume HLS-nya hanya memori, tidak berbagi dengan biasa. */
    fun resumePrivate(): Boolean = false

    /** Masih bisakah file [name] dilanjutkan dari byte [at]? Mode folder: .part harus ada dan tidak lebih pendek dari [at]. Mode zip: selalu ya. */
    fun validResume(name: String, at: Long): Boolean = true

    /** v0.36.587 (M11): validator versi `.part` sesi lalu beserta tag sumbernya; hanya mode folder yang menyimpannya. */
    fun partialValidator(name: String): Pair<String, String?>? = null

    /**
     * v0.36.587 (M11): catat validator versi yang sedang ditulis di memori saja. Catatan di disk
     * baru ditulis [begin] saat `.part` benar-benar dibuka, supaya request yang gagal sebelum
     * begin tidak menimpa identitas `.part` lama milik link lain.
     */
    fun saveValidator(name: String, validator: String?, source: String?) {}

    /** v0.35.43: identitas file [name] di share ([path], [size] asli); dipanggil sebelum [partialSize] dan [begin]. Mode zip: tidak dipakai. */
    fun tag(name: String, path: String, size: Long, estimated: Boolean = false, variant: String = "", tracked: Boolean = true) {}

    /** Mulai file bernama [name] (boleh berisi "/" untuk subfolder); [resumeAt] > 0: teruskan sisa yang ada mulai byte itu. */
    fun begin(name: String, resumeAt: Long = 0L)

    /**
     * v0.36.626: mulai ulang file yang isi utuhnya sudah di memori ([whole], mis. VTT gabungan).
     * Sisa lama yang terbukti prefix persis dari [whole] dipakai ulang (dipotong, ditulis ulang)
     * tanpa disisihkan jadi `(lama)`; beda isi tetap disisihkan seperti [begin] dari 0.
     * v0.36.640 r2: sisa `.vtt` yang diterima partialSize tidak pernah dipercaya dari ukurannya
     * saja; implementasi wajib memverifikasi prefix itu lawan [whole] atau menulis [whole] utuh
     * dari nol, tidak menyambung suffix baru ke prefix lama yang belum terbukti.
     */
    fun beginFresh(name: String, whole: ByteArray) = begin(name, 0L)
    fun write(b: ByteArray, off: Int, len: Int)

    /** Tutup file yang sedang dibuka, utuh atau terpotong (sisa yang terpotong tetap disimpan). */
    fun end()

    /** File yang barusan ditutup sudah utuh: jadikan hasil akhir (mode folder: ganti nama dari .part). */
    fun complete() {}
}

/**
 * v0.36.623 (M-C): validator versi byte satu entry zip, disimpan di komentar entry DAN extra field lokal.
 * Komentar hanya ada di central directory, jadi [java.util.zip.ZipInputStream] tidak pernah membacanya
 * (zip terpotong bahkan tidak punya central directory); extra field ada di header lokal dan terbaca
 * aliran. Keduanya ditulis supaya alat lain melihat komentarnya dan Lanjutkan dari zip lama bisa
 * membuktikan entry rencana masih satu versi dengan server sebelum menyalin/menyambungnya.
 * Format muatan: `DBV1\n<tag sumber>\n<validator>`.
 */
internal object ZipEntryValidator {
    private const val EXTRA_ID = 0xDB01
    private const val PREFIX = "DBV1\n"
    private const val MAX_PAYLOAD = 512

    fun applyTo(entry: ZipEntry, validator: String?, source: String?) {
        // v0.36.623 r2: validator dikosongkan sebelum byte pertama tertulis = label lama ikut dibuang
        val v = validator?.takeIf { it.isNotEmpty() } ?: run { entry.comment = null; entry.extra = null; return }
        val payload = (PREFIX + source.orEmpty() + "\n" + v).toByteArray(Charsets.UTF_8)
        // v0.36.679: validator kepanjangan tidak muat jadi label; label versi lama wajib
        // ikut dibuang, kalau tidak byte versi baru tertulis berlabel versi lama dan
        // flip-back validator bisa menyatakan file campuran utuh.
        if (payload.size > MAX_PAYLOAD) { entry.comment = null; entry.extra = null; return }
        entry.comment = String(payload, Charsets.UTF_8)
        val extra = ByteArray(4 + payload.size)
        extra[0] = (EXTRA_ID and 0xFF).toByte()
        extra[1] = ((EXTRA_ID ushr 8) and 0xFF).toByte()
        extra[2] = (payload.size and 0xFF).toByte()
        extra[3] = ((payload.size ushr 8) and 0xFF).toByte()
        payload.copyInto(extra, 4)
        entry.extra = extra
    }

    /** Validator + tag sumber dari extra field header lokal; null = tidak ada / tidak sah (zip lama sebelum 623). */
    fun decode(extra: ByteArray?): Pair<String, String?>? {
        if (extra == null) return null
        var p = 0
        while (p + 4 <= extra.size) {
            val id = (extra[p].toInt() and 0xFF) or ((extra[p + 1].toInt() and 0xFF) shl 8)
            val len = (extra[p + 2].toInt() and 0xFF) or ((extra[p + 3].toInt() and 0xFF) shl 8)
            if (p + 4 + len > extra.size) return null
            if (id == EXTRA_ID) {
                if (len > MAX_PAYLOAD) return null
                val text = String(extra, p + 4, len, Charsets.UTF_8)
                if (!text.startsWith(PREFIX)) return null
                val rest = text.substring(PREFIX.length)
                val nl = rest.indexOf('\n')
                if (nl < 0) return null
                val source = rest.substring(0, nl).takeIf { it.isNotEmpty() && it.length <= 64 }
                val v = rest.substring(nl + 1)
                // hanya bentuk yang memang dihasilkan ResumeCheck.validator: ETag kuat/lemah atau tanggal HTTP
                val sah = ResumeCheck.validator(v, null) == v || ResumeCheck.validator(null, v) == v
                return if (sah) v to source else null
            }
            p += 4 + len
        }
        return null
    }
}

/** Menulis ke satu zip yang sedang dialirkan. */
class ZipSink(private val zip: ZipOutputStream, private val privateResume: Boolean = false) : EntrySink {
    override fun resumePrivate(): Boolean = privateResume
    // v0.36.623 (M-C): validator yang tertangkap transport sebelum begin (sekuensial/paralel
    // mencatatnya lewat saveValidator sebelum entry dibuka) menunggu di sini per nama.
    private val pendingValidator = HashMap<String, Pair<String?, String?>>()
    // v0.36.623 r2: header entry ditunda sampai byte pertama ditulis (atau end untuk entry kosong),
    // jadi saveValidator dari percobaan ulang yang ganti sumber sebelum ada byte tertulis masih
    // bisa membetulkan komentar/extra; sesudah putNextEntry label memang terkunci.
    private var pendingEntry: ZipEntry? = null
    private var entryOpen = false

    override fun saveValidator(name: String, validator: String?, source: String?) {
        if (validator == null) pendingValidator.remove(name) else pendingValidator[name] = validator to source
        val e = pendingEntry
        if (e != null && !entryOpen && e.name == ZipNames.safeEntryPath(name)) {
            ZipEntryValidator.applyTo(e, validator, source)
        }
    }

    private fun queue(entry: ZipEntry) {
        if (pendingEntry != null) end() // pertahanan: entry sebelumnya belum ditutup pemanggil
        pendingEntry = entry
        entryOpen = false
    }

    private fun flushEntry() {
        val e = pendingEntry ?: return
        if (!entryOpen) {
            zip.putNextEntry(e)
            entryOpen = true
        }
    }

    // v0.36.601: pertahanan terakhir zip-slip di pintu tulis; nama rencana sudah aman dari
    // ZipNames.planNames, jadi ini hanya menangkap pemanggil yang melewati rencana.
    override fun begin(name: String, resumeAt: Long) {
        val pending = pendingValidator.remove(name)
        beginWithValidator(name, pending?.first, pending?.second)
    }

    /** Entry salinan zip lama yang validatornya sudah terbukti: komentar/extra ikut tertulis lagi. */
    fun beginWithValidator(name: String, validator: String?, source: String?) {
        val entry = ZipEntry(ZipNames.safeEntryPath(name))
        ZipEntryValidator.applyTo(entry, validator, source)
        queue(entry)
    }

    /**
     * Entry luar rencana / salinan (lama): hanya extra validator kita sendiri (0xDB01) yang
     * diteruskan; extra zip alat lain (Zip64 dsb) dibuang, ukurannya dihitung ulang aliran ini.
     */
    fun beginRaw(name: String, extra: ByteArray?) {
        val safe = ZipNames.safeEntryPath(name)
        val entry = ZipEntry(if (name.endsWith('/') || name.endsWith('\\')) "$safe/" else safe)
        // komentar tidak terbaca dari aliran; pulihkan dari extra validator kalau ada
        ZipEntryValidator.decode(extra)?.let { (v, src) -> ZipEntryValidator.applyTo(entry, v, src) }
        queue(entry)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        flushEntry()
        zip.write(b, off, len)
    }

    override fun end() {
        flushEntry()
        if (pendingEntry != null) zip.closeEntry()
        pendingEntry = null
        entryOpen = false
    }
}
