package app.dumulbungkus.script

import java.util.WeakHashMap

/**
 * v0.36.183 (Fase 1e): satu jembatan JS -> Kotlin lewat WebMessageListener = nama objek di halaman dan origin yang boleh memakainya.
 * Batas origin sekarang tercatat di satu tempat dan dijaga di sini: origin `*` (semua situs dan frame) hanya boleh untuk nama di
 * [WIDE_ALLOWED]; jembatan baru yang ingin `*` harus menambah nama itu di sini dengan sadar (dan test inventaris ikut berubah).
 */
class BridgeEntry(val name: String, val origins: Set<String>) {
    init {
        require(name.isNotBlank() && name.none { it.isWhitespace() }) { "nama jembatan kosong atau berspasi: '$name'" }
        require(origins.isNotEmpty()) { "origin jembatan kosong: $name" }
        require("*" !in origins || origins.size == 1) { "origin '*' tidak boleh dicampur: $name" }
        require("*" !in origins || name in WIDE_ALLOWED) { "jembatan '$name' tidak boleh berorigin '*'" }
    }

    companion object {
        /**
         * Jembatan yang memang harus menerima pesan dari semua origin/frame: asal frame media (`FrameRef`), area gulir dalam
         * (`InnerScroll`), dan capture kredensial vault (`CaptureScript`, v0.36.400 batch 5 — keputusan keamanan sadar:
         * situs login mana pun harus bisa mengirim, jadi setiap situs/iframe bisa memanggilnya langsung; yang menjaga hanya
         * validasi native `isMainFrame` + `sourceOrigin` https + prompt user, dan jembatannya satu arah tanpa balasan).
         */
        val WIDE_ALLOWED: Set<String> = setOf("dumulFrame", "dumulScroll", "dumulVault")
    }
}

/**
 * v0.36.183 (Fase 1e): pembukuan jembatan terpasang per WebView, tanpa tipe Android (bisa diuji unit), seperti [ScriptHandles].
 * [add] memasang sungguhan (melempar kalau gagal; nama yang sudah ada di WebView itu juga melempar di androidx.webkit, jadi di sini
 * nama terpasang diabaikan tanpa memanggil [add]); [drop] melepas. Kuncinya WebView lemah. Utas utama saja.
 */
class BridgeHandles<W : Any, L : Any>(
    private val add: (W, BridgeEntry, L) -> Unit,
    private val drop: (W, String) -> Unit,
) {
    private val byWeb = WeakHashMap<W, MutableMap<String, BridgeEntry>>()

    /** true = terpasang sekarang; false = sudah ada (diabaikan) atau gagal dipasang (tidak dicatat, boleh dicoba lagi). */
    fun install(w: W, e: BridgeEntry, listener: L): Boolean {
        if (byWeb[w]?.containsKey(e.name) == true) return false
        try {
            add(w, e, listener)
        } catch (_: Exception) {
            return false
        }
        byWeb.getOrPut(w) { LinkedHashMap() }[e.name] = e
        return true
    }

    fun isInstalled(w: W, name: String): Boolean = byWeb[w]?.containsKey(name) == true

    fun names(w: W): Set<String> = byWeb[w]?.keys?.toSet() ?: emptySet()

    /** Lepas jembatan [name] dari [w]. true = ada dan sudah dicoba dilepas (pelepasan yang melempar tetap dianggap terlepas dari catatan). */
    fun remove(w: W, name: String): Boolean {
        val mine = byWeb[w] ?: return false
        mine.remove(name) ?: return false
        if (mine.isEmpty()) byWeb.remove(w)
        try {
            drop(w, name)
        } catch (_: Exception) {
        }
        return true
    }
}
