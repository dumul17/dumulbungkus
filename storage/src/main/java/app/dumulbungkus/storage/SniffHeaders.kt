package app.dumulbungkus.storage

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * v0.36.0: header (User-Agent, Referer, Cookie) milik temuan browser mini (`BrowserActivity`), disimpan per alamat file.
 *
 * Banyak CDN menolak (403) permintaan yang tidak membawa Referer atau cookie halaman asalnya. Browser mini menitipkan header itu
 * di sini sebelum menyerahkan link ke alur unduh biasa; `DirectExtractor` membacanya lagi saat Cek dan tiap percobaan unduh
 * (termasuk Lanjutkan setelah app dimatikan, makanya disimpan di SharedPreferences, bukan di memori). Dibatasi [MAX] alamat
 * terakhir supaya cookie situs lain tidak menumpuk.
 */
object SniffHeaders {
    private const val PREF = "dumulbungkus_sniff"
    private const val KEY = "headers"
    private const val KEY_LAST = "last_url"
    private const val MAX = 30

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** Kunci alamat: sama untuk simpan dan baca (HttpUrl menormalkan bentuknya), tanpa #fragment. */
    fun keyOf(url: String): String =
        url.trim().toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build()?.toString() ?: url.trim()

    /** v0.36.xx: header unduhan dari tab penyamaran: hanya di memori proses, tidak pernah ke SharedPreferences (cookie tidak tersimpan di disk). */
    private val mem = LinkedHashMap<String, Map<String, String>>()

    @Synchronized
    fun clearMemory() = mem.clear()

    private fun clean(headers: Map<String, String>): Map<String, String> =
        headers.filter { (_, v) -> v.isNotEmpty() && v.all { it == '\t' || it in ' '..'~' } }

    /** [memoryOnly]: tab penyamaran; header tidak ditulis ke disk, dan hilang bersama sesi penyamaran atau proses app. */
    @Synchronized
    fun put(ctx: Context, url: String, headers: Map<String, String>, memoryOnly: Boolean = false) {
        if (memoryOnly) {
            val k = keyOf(url)
            mem.remove(k)
            mem[k] = clean(headers)
            while (mem.size > MAX) mem.remove(mem.keys.first())
            return
        }
        val all = readAll(ctx)
        val k = keyOf(url)
        all.remove(k) // masuk lagi di ujung = paling baru
        val o = JSONObject()
        // OkHttp menolak header berisi karakter di luar ASCII tercetak (IllegalArgumentException): nilai begitu dibuang
        for ((n, v) in headers) if (v.isNotEmpty() && v.all { it == '\t' || it in ' '..'~' }) o.put(n, v)
        all.put(k, o)
        while (all.length() > MAX) {
            val oldest = all.keys().asSequence().firstOrNull() ?: break
            all.remove(oldest)
        }
        prefs(ctx).edit().putString(KEY, all.toString()).apply()
    }

    /**
     * Header yang dititipkan untuk [url] dari profil yang sama, atau kosong. v0.36.632: profil
     * penyamaran ([memoryOnly]) hanya membaca memori, profil biasa hanya persisten — cookie satu
     * profil tidak pernah dipakai unduhan profil lain untuk URL yang sama.
     */
    @Synchronized
    fun get(ctx: Context, url: String, memoryOnly: Boolean = false): Map<String, String> {
        if (memoryOnly) return mem[keyOf(url)] ?: emptyMap()
        val o = readAll(ctx).optJSONObject(keyOf(url)) ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (n in o.keys()) out[n] = o.optString(n)
        return out
    }

    /** Halaman terakhir yang dibuka di browser mini, supaya kembali ke sana setelah menyerahkan link ke antrean. */
    fun lastPage(ctx: Context): String = prefs(ctx).getString(KEY_LAST, "") ?: ""

    fun setLastPage(ctx: Context, url: String) {
        prefs(ctx).edit().putString(KEY_LAST, url).apply()
    }

    /**
     * v0.36.612: buang header titipan persisten saja (salinan cookie/Referer). Dipanggil jalur hapus cookie,
     * BUKAN hapus riwayat: unduhan antre/jeda yang masih butuh header itu tidak boleh kena 403 gara-gara
     * user hanya menghapus riwayat. Header tab penyamaran di memori tidak ikut ([clearMemory] sendiri).
     */
    @Synchronized
    fun clearHeaders(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    /** v0.36.612: buang halaman terakhir saja ([KEY_LAST]); ini data riwayat, header titipan tidak ikut. */
    @Synchronized
    fun clearLastPage(ctx: Context) {
        prefs(ctx).edit().remove(KEY_LAST).apply()
    }

    private fun readAll(ctx: Context): JSONObject =
        try {
            JSONObject(prefs(ctx).getString(KEY, null) ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
}
