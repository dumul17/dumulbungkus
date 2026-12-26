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
 *
 * v0.36.646: alamat turunan (varian/rendition HLS) tidak lagi menyalin header master jadi entri sendiri: satu Cek master
 * dulu menitipkan sampai 21 salinan cookie melawan [MAX]=30 dan menggusur titipan antre/jeda lain, dan salinan itu basi
 * saat cookie master berotasi. Sekarang turunan hanya alias ([putAlias]) ke alamat pemilik header; [get] mengikuti alias
 * ke entri pemilik yang selalu paling baru, dan [ownerOf] memberi alamat pemilik untuk menyaring header per tujuan
 * (jalur A->B->A: cookie hanya dikirim ke situs pemilik). Alias dibatasi [MAX_ALIAS], jauh lebih longgar karena isinya
 * hanya pasangan alamat, tanpa cookie.
 */
object SniffHeaders {
    private const val PREF = "dumulbungkus_sniff"
    private const val KEY = "headers"
    private const val KEY_LAST = "last_url"
    private const val KEY_ALIAS = "aliases"
    private const val MAX = 30
    private const val MAX_ALIAS = 300

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    /** Kunci alamat: sama untuk simpan dan baca (HttpUrl menormalkan bentuknya), tanpa #fragment. */
    fun keyOf(url: String): String =
        url.trim().toHttpUrlOrNull()?.newBuilder()?.fragment(null)?.build()?.toString() ?: url.trim()

    /** v0.36.xx: header unduhan dari tab penyamaran: hanya di memori proses, tidak pernah ke SharedPreferences (cookie tidak tersimpan di disk). */
    private val mem = LinkedHashMap<String, Map<String, String>>()
    private val memAlias = LinkedHashMap<String, String>()

    @Synchronized
    fun clearMemory() {
        mem.clear()
        memAlias.clear()
    }

    private fun clean(headers: Map<String, String>): Map<String, String> =
        headers.filter { (_, v) -> v.isNotEmpty() && v.all { it == '\t' || it in ' '..'~' } }

    /** [memoryOnly]: tab penyamaran; header tidak ditulis ke disk, dan hilang bersama sesi penyamaran atau proses app. */
    @Synchronized
    fun put(ctx: Context, url: String, headers: Map<String, String>, memoryOnly: Boolean = false) {
        val k = keyOf(url)
        val cleaned = clean(headers)
        if (memoryOnly) {
            mem.remove(k)
            memAlias.remove(k) // entri sendiri menggantikan alias lama; kosong = titipan basi dibuang, bukan disimpan
            if (cleaned.isNotEmpty()) mem[k] = cleaned
            while (mem.size > MAX) {
                val oldest = mem.keys.first()
                mem.remove(oldest)
                memAlias.entries.removeAll { it.value == oldest }
            }
            return
        }
        val all = readAll(ctx)
        all.remove(k) // masuk lagi di ujung = paling baru
        if (cleaned.isNotEmpty()) {
            val o = JSONObject()
            for ((n, v) in cleaned) o.put(n, v)
            all.put(k, o)
        }
        val aliases = readAliases(ctx)
        aliases.remove(k)
        while (all.length() > MAX) {
            val oldest = all.keys().asSequence().firstOrNull() ?: break
            all.remove(oldest)
            for (a in aliases.keys().asSequence().filter { aliases.optString(it) == oldest }.toList()) aliases.remove(a)
        }
        prefs(ctx).edit().putString(KEY, all.toString()).putString(KEY_ALIAS, aliases.toString()).apply()
    }

    /**
     * v0.36.646: [url] turunan (varian/rendition) memakai header pemilik di [ownerUrl] tanpa menyalinnya.
     * Menimpa alias lama selalu (titipan basi tidak dipertahankan); [ownerUrl] kosong membuang alias.
     */
    @Synchronized
    fun putAlias(ctx: Context, url: String, ownerUrl: String, memoryOnly: Boolean = false) {
        val k = keyOf(url)
        // v0.36.646: alias ke diri sendiri akan menghapus entri header pemiliknya; abaikan.
        if (ownerUrl.isNotEmpty() && keyOf(ownerUrl) == k) return
        if (memoryOnly) {
            memAlias.remove(k)
            if (ownerUrl.isNotEmpty()) {
                mem.remove(k) // alias menggantikan salinan lama di alamat ini
                memAlias[k] = keyOf(ownerUrl)
                while (memAlias.size > MAX_ALIAS) memAlias.remove(memAlias.keys.first())
            }
            return
        }
        val aliases = readAliases(ctx)
        aliases.remove(k)
        val all = readAll(ctx)
        if (ownerUrl.isNotEmpty()) {
            all.remove(k)
            aliases.put(k, keyOf(ownerUrl))
            while (aliases.length() > MAX_ALIAS) {
                val oldest = aliases.keys().asSequence().firstOrNull() ?: break
                aliases.remove(oldest)
            }
        }
        prefs(ctx).edit().putString(KEY, all.toString()).putString(KEY_ALIAS, aliases.toString()).apply()
    }

    /** v0.36.646: alamat pemilik header untuk [url]: target aliasnya, atau [url] sendiri kalau entri langsung. */
    @Synchronized
    fun ownerOf(ctx: Context, url: String, memoryOnly: Boolean = false): String {
        val k = keyOf(url)
        // orEmpty: optString bisa null (mockable android.jar di unit test mengembalikan nilai bawaan);
        // tanpa itu isNotEmpty melempar NPE padahal alias memang tidak ada.
        val alias = if (memoryOnly) memAlias[k] else readAliases(ctx).optString(k).orEmpty().takeIf { it.isNotEmpty() }
        return alias ?: k
    }

    /**
     * Header yang dititipkan untuk [url] dari profil yang sama, atau kosong. v0.36.632: profil
     * penyamaran ([memoryOnly]) hanya membaca memori, profil biasa hanya persisten — cookie satu
     * profil tidak pernah dipakai unduhan profil lain untuk URL yang sama.
     */
    @Synchronized
    fun get(ctx: Context, url: String, memoryOnly: Boolean = false): Map<String, String> {
        if (memoryOnly) return mem[ownerOf(ctx, url, memoryOnly = true)] ?: emptyMap()
        val o = readAll(ctx).optJSONObject(ownerOf(ctx, url)) ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (n in o.keys()) out[n] = o.optString(n).orEmpty()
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
        prefs(ctx).edit().remove(KEY).remove(KEY_ALIAS).apply()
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

    private fun readAliases(ctx: Context): JSONObject =
        try {
            JSONObject(prefs(ctx).getString(KEY_ALIAS, null) ?: "{}")
        } catch (_: Exception) {
            JSONObject()
        }
}
