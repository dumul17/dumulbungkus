package app.dumulbungkus.browser

import java.util.WeakHashMap

/**
 * v0.36.172 (Fase 1a, registry skrip JS): satu skrip awal dokumen = nama unik, isi, dan origin tempat ia berlaku.
 * Nama dipakai sebagai kunci pegangan per WebView, jadi tidak boleh kosong atau berspasi.
 */
class ScriptEntry(val name: String, val js: String, val origins: Set<String>, val stopJs: String? = null) {
    init {
        require(name.isNotBlank() && name.none { it.isWhitespace() }) { "nama skrip kosong atau berspasi: '$name'" }
        require(js.isNotBlank()) { "isi skrip kosong: $name" }
        require(origins.isNotEmpty()) { "origin skrip kosong: $name" }
        require(stopJs == null || stopJs.isNotBlank()) { "stopJs kosong: $name" }
    }

    /**
     * v0.36.174: sama isi = JS dan himpunan origin persis sama (nama tidak ikut dibandingkan). Dasar [ScriptHandles.sync]
     * untuk memutuskan skrip yang sudah terpasang masih terkini atau harus diganti.
     */
    fun sameContent(o: ScriptEntry): Boolean = js == o.js && origins == o.origins // stopJs turunan isi, tidak ikut dibandingkan
}

/** v0.36.174: hasil [ScriptHandles.sync]. */
enum class SyncResult {
    /** Belum ada, sekarang terpasang. */
    INSTALLED,

    /** Sudah ada dengan isi/origin berbeda; yang baru terpasang, yang lama dilepas. */
    REPLACED,

    /** Sudah ada dengan isi sama; tidak ada yang disentuh. */
    UNCHANGED,

    /** Diminta tidak ada (entri null) dan sebelumnya ada; sudah dilepas. */
    REMOVED,

    /** Diminta tidak ada dan memang tidak ada. */
    ABSENT,

    /** Pemasangan gagal. Kalau sebelumnya ada versi lama, versi lama TETAP terpasang (basi): pemanggil yang memutuskan. */
    FAILED,
}

/**
 * v0.36.172 (Fase 1a): pembukuan pegangan skrip per WebView, tanpa satu pun tipe Android supaya bisa diuji unit.
 * Pemasangan nyata ([add]) dan pelepasan ([drop]) disuntik dari luar ([ScriptRegistry] untuk WebView sungguhan).
 *
 * Aturan yang dijaga, sama dengan perilaku lama tiap objek skrip (mis. PinchZoom sebelum v0.36.172):
 * - [install]: nama yang sudah terpasang di WebView itu diabaikan APA PUN isinya (aman dipanggil berulang), tanpa memanggil [add] lagi.
 *   Cocok untuk skrip yang isinya tetap. Skrip yang isinya bergantung setelan harus lewat [sync], bukan [install];
 * - [add] yang gagal (melempar atau mengembalikan null) tidak dicatat, jadi boleh dicoba lagi;
 * - [drop] yang melempar tidak menahan pelepasan skrip lain.
 * Kuncinya WebView lemah (WeakHashMap), jadi WebView yang dibuang tidak tertahan di sini. Dipanggil dari thread utama saja.
 */
class ScriptHandles<W : Any, H : Any>(
    private val add: (W, ScriptEntry) -> H?,
    private val drop: (H) -> Unit,
) {
    private class Slot<H>(val entry: ScriptEntry, val handle: H)

    private val byWeb = WeakHashMap<W, MutableMap<String, Slot<H>>>()

    private fun tryAdd(w: W, e: ScriptEntry): H? = try {
        add(w, e)
    } catch (_: Exception) {
        null
    }

    /** true = terpasang sekarang; false = sudah ada (isi apa pun, tidak dibandingkan) atau gagal dipasang. */
    fun install(w: W, e: ScriptEntry): Boolean {
        if (byWeb[w]?.containsKey(e.name) == true) return false
        val h = tryAdd(w, e) ?: return false
        byWeb.getOrPut(w) { LinkedHashMap() }[e.name] = Slot(e, h)
        return true
    }

    /**
     * v0.36.174: samakan [name] di [w] dengan keadaan yang diminta. [e] null = skrip itu harus tidak ada.
     * Entri yang sama isi dibiarkan ([SyncResult.UNCHANGED]); yang beda isi diganti: yang baru dipasang DULU, baru yang lama
     * dilepas, jadi pemasangan yang gagal tidak membuat WebView kehilangan skrip lamanya ([SyncResult.FAILED]).
     * Catatan: skrip awal dokumen hanya berlaku untuk dokumen yang dimuat sesudahnya; halaman yang sudah terbuka tidak berubah,
     * dan interval/pengamat yang sudah hidup di dalamnya tidak ikut mati (itu urusan jalur teardown skrip, bukan registry).
     */
    fun sync(w: W, name: String, e: ScriptEntry?): SyncResult {
        require(e == null || e.name == name) { "nama '$name' tidak sama dengan entri '${e?.name}'" }
        if (e == null) return if (remove(w, name)) SyncResult.REMOVED else SyncResult.ABSENT
        val old = byWeb[w]?.get(name)
        if (old != null && old.entry.sameContent(e)) return SyncResult.UNCHANGED
        val h = tryAdd(w, e) ?: return SyncResult.FAILED
        byWeb.getOrPut(w) { LinkedHashMap() }[name] = Slot(e, h)
        if (old == null) return SyncResult.INSTALLED
        try {
            drop(old.handle)
        } catch (_: Exception) {
        }
        return SyncResult.REPLACED
    }

    /** v0.36.180: apakah keadaan [name] di [w] sudah persis [e] (sama isi dan origin)? [e] null = memang harus tidak ada. Tanpa efek samping. */
    fun matches(w: W, name: String, e: ScriptEntry?): Boolean {
        val cur = byWeb[w]?.get(name)?.entry
        return if (e == null) cur == null else cur != null && cur.sameContent(e)
    }

    /** v0.36.182 (Fase 1d): entri [name] yang sedang terpasang di [w], atau null. Dipakai untuk membaca [ScriptEntry.stopJs] sebelum dilepas. */
    fun entryOf(w: W, name: String): ScriptEntry? = byWeb[w]?.get(name)?.entry

    fun isInstalled(w: W, name: String): Boolean = byWeb[w]?.containsKey(name) == true

    fun names(w: W): Set<String> = byWeb[w]?.keys?.toSet() ?: emptySet()

    /** Lepas satu skrip dari [w]. true = ada dan sudah dilepas. */
    fun remove(w: W, name: String): Boolean {
        val mine = byWeb[w] ?: return false
        val slot = mine.remove(name) ?: return false
        if (mine.isEmpty()) byWeb.remove(w)
        try {
            drop(slot.handle)
        } catch (_: Exception) {
        }
        return true
    }

    /** Lepas semua skrip milik [w]; mengembalikan berapa yang dicoba dilepas. */
    fun removeAll(w: W): Int {
        val mine = byWeb.remove(w) ?: return 0
        var n = 0
        for (slot in mine.values) {
            n++
            try {
                drop(slot.handle)
            } catch (_: Exception) {
            }
        }
        return n
    }
}
