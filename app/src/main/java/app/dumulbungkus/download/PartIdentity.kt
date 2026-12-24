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

    class Id(val link: String, val path: String, val size: Long, var validator: String? = null, var validatorSource: String? = null)

    enum class Verdict { SAME, DIFFERENT, UNKNOWN }

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun get(ctx: Context, key: String): Id? {
        val raw = prefs(ctx).getString(key, null) ?: return null
        return try {
            val o = JSONObject(raw)
            Id(o.getString("link"), o.getString("path"), o.optLong("size", 0L), o.optString("validator").takeIf { it.isNotEmpty() }, o.optString("validatorSource").takeIf { it.isNotEmpty() })
        } catch (_: Exception) {
            null
        }
    }

    fun put(ctx: Context, key: String, id: Id) {
        val o = JSONObject().put("link", id.link).put("path", id.path).put("size", id.size)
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

    /** Ukuran 0 (belum diketahui) di salah satu sisi tidak dianggap beda. */
    fun verdict(saved: Id?, now: Id): Verdict = when {
        saved == null -> Verdict.UNKNOWN
        saved.link == now.link && saved.path == now.path &&
            (saved.size == now.size || saved.size <= 0L || now.size <= 0L) -> Verdict.SAME
        else -> Verdict.DIFFERENT
    }
}
