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
 *
 * Penutup Medium sweep v646 (siklus alias): header+pemilik dibaca sebagai satu snapshot atomik ([headersAndOwner], satu
 * kunci) supaya cookie pemilik lama tidak pernah dipasangkan dengan pemilik baru hasil Cek bersamaan; alias tidak lagi
 * destruktif — entri langsung di alamat varian dan alias hidup ke pemilik lain tidak ditimpa Cek master lain yang
 * spekulatif (semua varian dialiaskan sebelum user memilih), hanya pilihan eksplisit ([rememberAlias] `force`) yang
 * boleh memindahkan alias; [put] kosong memutus alias yang menunjuk ke pemilik itu supaya sniff ulang dengan akun lain
 * tidak menghidupkan alias lama.
 *
 * Penutup Medium sweep v648 (alias menggantung warisan): state dari versi lama/JSON header rusak bisa berisi alias
 * yang pemiliknya sudah tidak ada, siklus, atau rantai lewat perantara. Setiap [load] membersihkannya sebelum jalur
 * mana pun membaca/menulis: alias yang tidak ter-resolve ke entri langsung dibuang, alias di alamat berentri langsung
 * dibuang, dan rantai diratakan ke pemilik akhir. Jadi sniff ulang pemilik yang hilang dengan akun lain tidak pernah
 * menghidupkan turunan lama, dan perantara yang kelak dapat entri sendiri tidak merebut turunan pemilik akhir.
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

    /**
     * Keadaan satu profil: entri langsung + alias. Profil penyamaran memakai peta memori apa adanya; profil persisten
     * dibaca dari JSON lalu ditulis balik utuh ([save]) hanya bila berubah, supaya jalur baca dan jalur anti-destruktif
     * yang menolak menimpa tidak mengacak urutan/isi titipan yang sudah ada.
     */
    private class State(
        val headers: LinkedHashMap<String, Map<String, String>>,
        val aliases: LinkedHashMap<String, String>,
    )

    private fun load(ctx: Context, memoryOnly: Boolean): State {
        if (memoryOnly) return State(mem, memAlias).also { purgeAliases(it) }
        val headers = LinkedHashMap<String, Map<String, String>>()
        val all = readAll(ctx)
        // keys() bisa null di mockable android.jar unit test; tanpa penjagaan ini baca persisten melempar NPE.
        val allKeys: Iterator<String>? = all.keys()
        while (allKeys?.hasNext() == true) {
            val k = allKeys.next()
            val o = all.optJSONObject(k) ?: continue
            val entry = LinkedHashMap<String, String>()
            val names: Iterator<String>? = o.keys()
            while (names?.hasNext() == true) {
                val n = names.next()
                val v = o.optString(n).orEmpty()
                if (v.isNotEmpty()) entry[n] = v
            }
            if (entry.isNotEmpty()) headers[k] = entry
        }
        val aliases = LinkedHashMap<String, String>()
        val aliasJson = readAliases(ctx)
        val aliasKeys: Iterator<String>? = aliasJson.keys()
        while (aliasKeys?.hasNext() == true) {
            val k = aliasKeys.next()
            val v = aliasJson.optString(k).orEmpty()
            if (v.isNotEmpty()) aliases[k] = v
        }
        return State(headers, aliases).also { purgeAliases(it) }
    }

    /**
     * Buang alias warisan/rusak yang tidak ter-resolve ke entri langsung (menggantung, siklus, ke diri sendiri),
     * buang alias redundan di alamat yang sudah punya entri langsung, dan ratakan rantai ke pemilik akhir.
     * Urutan alias yang selamat dipertahankan. Dipanggil di setiap [load] kedua profil: jalur baca persisten tidak
     * menulis balik, tetapi keadaan bersih yang sama selalu terbaca; tulisan berikutnya menyimpan hasil bersihnya.
     */
    private fun purgeAliases(state: State) {
        for (k in state.aliases.keys.toList()) {
            if (k in state.headers) {
                state.aliases.remove(k)
                continue
            }
            val (headers, ultimate) = resolve(state, k)
            if (headers.isEmpty() || ultimate == k) state.aliases.remove(k) else state.aliases[k] = ultimate
        }
    }

    private fun save(ctx: Context, state: State, memoryOnly: Boolean) {
        if (memoryOnly) return // peta memori sudah berubah di tempat
        val all = JSONObject()
        for ((k, entry) in state.headers) {
            val o = JSONObject()
            for ((n, v) in entry) o.put(n, v)
            all.put(k, o)
        }
        val aliases = JSONObject()
        for ((k, v) in state.aliases) aliases.put(k, v)
        prefs(ctx).edit().putString(KEY, all.toString()).putString(KEY_ALIAS, aliases.toString()).apply()
    }

    /**
     * Header + pemilik akhir untuk kunci [k] dari [state] yang sama. Entri langsung selalu menang atas alias di alamat
     * yang sama (keadaan warisan/rusak tidak boleh membuang titipan sendiri); rantai alias diikuti sampai pemilik
     * langsungnya, siklus atau ujung menggantung = header kosong dengan pemilik alamat awal (rahasia tidak bocor,
     * saringan per tujuan memakai alamat itu sendiri).
     */
    private fun resolve(state: State, k: String): Pair<Map<String, String>, String> {
        state.headers[k]?.let { return it to k }
        val seen = HashSet<String>()
        var cur = k
        while (true) {
            if (!seen.add(cur)) return emptyMap<String, String>() to k
            val next = state.aliases[cur] ?: return emptyMap<String, String>() to cur
            cur = next
            state.headers[cur]?.let { return it to cur }
        }
    }

    /** Putus semua alias yang rantainya mencapai [target] (termasuk alias di [target] sendiri). */
    private fun severAliasesTo(state: State, target: String) {
        val buang = state.aliases.keys.filter { start ->
            if (start == target) return@filter true
            val seen = HashSet<String>()
            var cur = start
            var kena = false
            while (seen.add(cur)) {
                val next = state.aliases[cur] ?: break
                if (next == target) { kena = true; break }
                cur = next
            }
            kena
        }
        for (k in buang) state.aliases.remove(k)
    }

    /**
     * Inti [putAlias] atas [state]; true bila keadaan berubah. Anti-destruktif: entri langsung di [k] tidak pernah
     * dihapus/ditimpa alias, alias hidup ke pemilik lain hanya dipindah bila [force] (pilihan eksplisit user), dan
     * alias ke pemilik tanpa entri langsung ditolak (menggantung = bisa bangkit ke cookie akun lain nanti). Alias
     * disimpan rata ke pemilik akhir, bukan ke perantara, jadi pemilik berubah jadi alias tidak menggantungkan turunan.
     */
    private fun putAliasState(state: State, k: String, ownerKey: String, force: Boolean): Boolean {
        if (ownerKey == k) return false // alias ke diri sendiri akan menghapus entri header pemiliknya
        if (k in state.headers) return false
        val (ownerHeaders, ultimate) = resolve(state, ownerKey)
        if (ownerHeaders.isEmpty() || ultimate == k) return false
        val (existingHeaders, existingUltimate) = resolve(state, k)
        if (existingHeaders.isNotEmpty() && existingUltimate != ultimate && !force) return false
        state.aliases.remove(k) // masuk lagi di ujung = paling baru
        state.aliases[k] = ultimate
        // Sesudah purge alias selalu rata ke entri langsung, jadi alias tergusur cap tidak punya
        // dependan yang bisa menggantung; membuangnya saja cukup.
        while (state.aliases.size > MAX_ALIAS) state.aliases.remove(state.aliases.keys.first())
        return true
    }

    /** [memoryOnly]: tab penyamaran; header tidak ditulis ke disk, dan hilang bersama sesi penyamaran atau proses app. */
    @Synchronized
    fun put(ctx: Context, url: String, headers: Map<String, String>, memoryOnly: Boolean = false) {
        val k = keyOf(url)
        val cleaned = clean(headers)
        val state = load(ctx, memoryOnly)
        if (cleaned.isEmpty()) {
            // Titipan basi dibuang, bukan disimpan; alias ke pemilik ini ikut diputus supaya sniff ulang alamat yang
            // sama (mis. akun lain) tidak menghidupkan turunan lama ke cookie baru.
            state.headers.remove(k)
            severAliasesTo(state, k)
        } else {
            // purge di load() sudah membuang alias menggantung/rantai, jadi tidak ada alias yang
            // menunjuk ke alamat bukan pemilik langsung; entri baru di sini tidak menghidupkan turunan lama.
            state.headers.remove(k) // masuk lagi di ujung = paling baru
            state.headers[k] = cleaned
            state.aliases.remove(k) // entri sendiri menggantikan alias lama di alamat ini
            while (state.headers.size > MAX) {
                val oldest = state.headers.keys.first()
                state.headers.remove(oldest)
                severAliasesTo(state, oldest)
            }
        }
        save(ctx, state, memoryOnly)
    }

    /**
     * v0.36.646: [url] turunan (varian/rendition) memakai header pemilik di [ownerUrl] tanpa menyalinnya.
     * [ownerUrl] kosong membuang alias di alamat ini saja (entri langsung tidak disentuh). Selain itu anti-destruktif
     * seperti [putAliasState]: Cek master lain tidak menghapus titipan varian yang sudah antre/jeda; [force] hanya
     * untuk pilihan yang benar-benar diantrekan user.
     */
    @Synchronized
    fun putAlias(ctx: Context, url: String, ownerUrl: String, memoryOnly: Boolean = false, force: Boolean = false) {
        val k = keyOf(url)
        val state = load(ctx, memoryOnly)
        val changed = if (ownerUrl.isEmpty()) state.aliases.remove(k) != null
            else putAliasState(state, k, keyOf(ownerUrl), force)
        if (changed) save(ctx, state, memoryOnly)
    }

    /**
     * Titipkan [to] sebagai alias pemilik header [from] dalam satu kunci: snapshot sumber dan penulisan alias tidak
     * bisa disela Cek bersamaan (dua Cek A<->B tidak lagi membentuk siklus yang menghapus kedua entri). Sumber tanpa
     * header: spekulatif ([force] false, Cek Beranda mengalias semua varian) tidak memutus titipan yang sudah ada;
     * pilihan eksplisit ([force] true) memutus alias lama di [to] supaya unduhan pilihan itu tidak memakai cookie
     * pemilik sebelumnya. Entri langsung di [to] selalu dipertahankan.
     */
    @Synchronized
    fun rememberAlias(ctx: Context, from: String, to: String, memoryOnly: Boolean = false, force: Boolean = false) {
        val fromKey = keyOf(from)
        val toKey = keyOf(to)
        if (fromKey == toKey) return
        val state = load(ctx, memoryOnly)
        val (headers, ultimate) = resolve(state, fromKey)
        val changed = if (headers.isEmpty()) force && state.aliases.remove(toKey) != null
            else putAliasState(state, toKey, ultimate, force)
        if (changed) save(ctx, state, memoryOnly)
    }

    /**
     * Snapshot atomik header titipan [url] + alamat pemilik akhirnya, dibaca di bawah satu kunci dari keadaan yang
     * sama. Semua jalur yang menyaring header per tujuan wajib memakai ini, bukan [get] lalu [ownerOf] terpisah:
     * di antara dua panggilan itu Cek bersamaan bisa memindah alias, dan cookie pemilik lama lolos ke host pemilik
     * baru yang se-situs dengan alamat tujuan. Profil penyamaran ([memoryOnly]) hanya membaca memori, profil biasa
     * hanya persisten — cookie satu profil tidak pernah dipakai unduhan profil lain untuk URL yang sama.
     */
    @Synchronized
    fun headersAndOwner(ctx: Context, url: String, memoryOnly: Boolean = false): Pair<Map<String, String>, String> {
        val (headers, owner) = resolve(load(ctx, memoryOnly), keyOf(url))
        return LinkedHashMap(headers) to owner
    }

    /** Alamat pemilik header untuk [url]: pemilik akhir aliasnya, atau [url] sendiri kalau entri langsung/tidak ada. */
    @Synchronized
    fun ownerOf(ctx: Context, url: String, memoryOnly: Boolean = false): String =
        headersAndOwner(ctx, url, memoryOnly).second

    /** Header yang dititipkan untuk [url] dari profil yang sama, atau kosong. */
    @Synchronized
    fun get(ctx: Context, url: String, memoryOnly: Boolean = false): Map<String, String> =
        headersAndOwner(ctx, url, memoryOnly).first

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
