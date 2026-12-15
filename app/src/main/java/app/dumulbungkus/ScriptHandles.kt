package app.dumulbungkus

import java.util.WeakHashMap

/**
 * v0.36.172 (Fase 1a, registry skrip JS): satu skrip awal dokumen = nama unik, isi, dan origin tempat ia berlaku.
 * Nama dipakai sebagai kunci pegangan per WebView, jadi tidak boleh kosong atau berspasi.
 */
class ScriptEntry(val name: String, val js: String, val origins: Set<String>) {
    init {
        require(name.isNotBlank() && name.none { it.isWhitespace() }) { "nama skrip kosong atau berspasi: '$name'" }
        require(js.isNotBlank()) { "isi skrip kosong: $name" }
        require(origins.isNotEmpty()) { "origin skrip kosong: $name" }
    }
}

/**
 * v0.36.172 (Fase 1a): pembukuan pegangan skrip per WebView, tanpa satu pun tipe Android supaya bisa diuji unit.
 * Pemasangan nyata ([add]) dan pelepasan ([drop]) disuntik dari luar ([ScriptRegistry] untuk WebView sungguhan).
 *
 * Aturan yang dijaga, sama dengan perilaku lama tiap objek skrip (mis. PinchZoom sebelum v0.36.172):
 * - nama yang sudah terpasang di WebView itu diabaikan (aman dipanggil berulang), tanpa memanggil [add] lagi;
 * - [add] yang gagal (melempar atau mengembalikan null) tidak dicatat, jadi boleh dicoba lagi;
 * - [drop] yang melempar tidak menahan pelepasan skrip lain.
 * Kuncinya WebView lemah (WeakHashMap), jadi WebView yang dibuang tidak tertahan di sini. Dipanggil dari thread utama saja.
 */
class ScriptHandles<W : Any, H : Any>(
    private val add: (W, ScriptEntry) -> H?,
    private val drop: (H) -> Unit,
) {
    private val byWeb = WeakHashMap<W, MutableMap<String, H>>()

    /** true = terpasang sekarang; false = sudah ada atau gagal dipasang. */
    fun install(w: W, e: ScriptEntry): Boolean {
        if (byWeb[w]?.containsKey(e.name) == true) return false
        val h: H? = try {
            add(w, e)
        } catch (_: Exception) {
            null
        }
        if (h == null) return false
        byWeb.getOrPut(w) { LinkedHashMap() }[e.name] = h
        return true
    }

    fun isInstalled(w: W, name: String): Boolean = byWeb[w]?.containsKey(name) == true

    fun names(w: W): Set<String> = byWeb[w]?.keys?.toSet() ?: emptySet()

    /** Lepas satu skrip dari [w]. true = ada dan sudah dilepas. */
    fun remove(w: W, name: String): Boolean {
        val mine = byWeb[w] ?: return false
        val h = mine.remove(name) ?: return false
        if (mine.isEmpty()) byWeb.remove(w)
        try {
            drop(h)
        } catch (_: Exception) {
        }
        return true
    }

    /** Lepas semua skrip milik [w]; mengembalikan berapa yang dicoba dilepas. */
    fun removeAll(w: W): Int {
        val mine = byWeb.remove(w) ?: return 0
        var n = 0
        for (h in mine.values) {
            n++
            try {
                drop(h)
            } catch (_: Exception) {
            }
        }
        return n
    }
}
