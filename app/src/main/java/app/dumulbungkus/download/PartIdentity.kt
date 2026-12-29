package app.dumulbungkus.download

import android.content.Context
import org.json.JSONObject

/**
 * v0.35.43: identitas sisa unduhan (`.part`) mode folder, disimpan di SharedPreferences privat app (bukan di folder
 * unduhan, jadi folder tetap bersih). Satu catatan per `.part`: kunci = folder tujuan + nama file, isi = kunci link
 * share ([Sources.keyOf]), path file di share, dan ukuran asli. `.part` hanya diteruskan kalau identitasnya cocok.
 * `.part` tanpa catatan (dari versi lama, atau data app terhapus) = [Verdict.UNKNOWN]: masih diteruskan seperti dulu
 * (dialognya menyusul di v0.35.44).
 */
object PartIdentity {
    private const val FILE = "part_identity"
    private const val MAX_MEMORY = 300

    // v0.36.654: identitas .part penyamaran hanya hidup di memori proses. Kuncinya sama
    // bentuknya dengan catatan persisten, tetapi ruangnya terpisah: catatan normal tidak
    // dibaca, ditimpa, dipindah, atau dihapus oleh unduhan penyamaran.
    private val memory = LinkedHashMap<String, Id>()

    private fun copy(id: Id) = Id(id.link, id.path, id.size, id.validator, id.validatorSource, id.trusted)

    @Synchronized
    fun getMemory(key: String): Id? = memory[key]?.let { copy(it) }

    @Synchronized
    fun putMemory(key: String, id: Id) {
        memory.remove(key)
        memory[key] = copy(id)
        while (memory.size > MAX_MEMORY) memory.remove(memory.keys.first())
    }

    @Synchronized
    fun removeMemory(key: String) {
        memory.remove(key)
    }

    @Synchronized
    fun moveMemory(from: String, to: String) {
        val id = memory.remove(from) ?: return
        memory.remove(to)
        memory[to] = id
    }

    class Id(
        val link: String,
        val path: String,
        val size: Long,
        var validator: String? = null,
        var validatorSource: String? = null,
        /**
         * v0.36.662: catatan ditulis sesudah karantina warisan `.p.part` ada,
         * jadi byte part bentuk ambigu yang menunjuk catatan ini terbukti
         * ditulis jalur normal, bukan sisa privat lama. Catatan lama tanpa
         * penanda tidak dipercaya untuk bentuk ambigu itu saja.
         */
        val trusted: Boolean = false,
    )

    enum class Verdict { SAME, DIFFERENT, UNKNOWN }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(ctx: Context, key: String): Id? {
        val raw = prefs(ctx).getString(key, null) ?: return null
        return try {
            val o = JSONObject(raw)
            Id(o.getString("link"), o.getString("path"), o.optLong("size", 0L), o.optString("validator").takeIf { it.isNotEmpty() }, o.optString("validatorSource").takeIf { it.isNotEmpty() }, o.optInt("v", 0) >= 2)
        } catch (_: Exception) {
            null
        }
    }

    fun put(ctx: Context, key: String, id: Id) {
        val o = JSONObject().put("link", id.link).put("path", id.path).put("size", id.size).put("v", 2)
        id.validator?.let { o.put("validator", it) }
        id.validatorSource?.let { o.put("validatorSource", it) }
        prefs(ctx).edit().putString(key, o.toString()).apply()
    }

    fun remove(ctx: Context, key: String) {
        if (prefs(ctx).contains(key)) prefs(ctx).edit().remove(key).apply()
    }

    /** Pindahkan catatan ke kunci baru (`.part` diganti nama). */
    fun move(ctx: Context, from: String, to: String) {
        val raw = prefs(ctx).getString(from, null) ?: return
        prefs(ctx).edit().remove(from).putString(to, raw).apply()
    }

    /** v0.36.736: gerbang hapus `.part`: tanpa catatan, tanpa tag, atau file lain = jangan dihapus. */
    fun milikFileIni(saved: Id?, now: Id?): Boolean = now != null && verdict(saved, now) == Verdict.SAME

    /** Ukuran 0 (belum diketahui) di salah satu sisi tidak dianggap beda. */
    fun verdict(saved: Id?, now: Id): Verdict = when {
        saved == null -> Verdict.UNKNOWN
        saved.link == now.link && saved.path == now.path &&
            (saved.size == now.size || saved.size <= 0L || now.size <= 0L) -> Verdict.SAME
        else -> Verdict.DIFFERENT
    }
}
