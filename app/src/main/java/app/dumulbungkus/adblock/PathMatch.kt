package app.dumulbungkus.adblock

/**
 * v0.36.119: path alamat untuk pencocokan aturan iklan ([AdBlock.shouldBlock], [AdRules.pathHitLow]) tanpa
 * mengalokasi string huruf kecil baru per permintaan, dan pencocok banyak pola dalam satu lintasan.
 * Hasilnya harus PERSIS sama dengan cara lama (`url.substringBefore('?').substringBefore('#').lowercase()`
 * lalu `contains`/`endsWith` per pola): ini hot path, tapi keputusan blokir tidak boleh berubah karenanya.
 */
object LowPath {
    /**
     * Pandangan atas path huruf kecil: isinya `text[0, end)`. Kalau alamatnya sudah huruf kecil semua, [text]
     * adalah alamat aslinya dan [end] menandai awal query/fragment, jadi tidak ada string baru sama sekali.
     */
    class View(val text: String, val end: Int)

    /**
     * Path [url] tanpa query/fragment, huruf kecil.
     *
     * Cara lama memotong di '?' lalu di '#'; hasilnya sama dengan memotong di yang pertama muncul dari
     * keduanya, jadi satu lintasan cukup. Kalau potongannya ASCII dan tidak ada huruf besar, `lowercase()`
     * atasnya adalah identitas (huruf kecil ASCII memetakan dirinya sendiri), jadi string aslinya dipakai
     * apa adanya. Ada huruf besar atau karakter non-ASCII = jatuh ke `lowercase()` yang sama persis dengan
     * cara lama, termasuk kasus seperti 'İ' yang mengembang jadi dua karakter dan 'K' (Kelvin) yang menjadi
     * 'k': keputusan untuk alamat semacam itu tidak berubah sedikit pun, hanya tidak ikut jalur tanpa alokasi.
     */
    fun of(url: String): View {
        var lower = false
        for (i in url.indices) {
            val c = url[i]
            if (c == '?' || c == '#') {
                return if (lower) lowered(url, i) else View(url, i)
            }
            if (c in 'A'..'Z' || c.code > 127) lower = true
        }
        return if (lower) lowered(url, url.length) else View(url, url.length)
    }

    private fun lowered(url: String, end: Int): View {
        val s = url.substring(0, end).lowercase()
        return View(s, s.length)
    }
}

/**
 * v0.36.119: pencocok banyak pola substring dalam SATU lintasan (Aho-Corasick kecil), menggantikan
 * `for (k in pola) if (p.contains(k))` yang memindai ulang path untuk tiap pola.
 *
 * [contains]: cocok di mana saja di path. [tails]: cocok hanya kalau pola berakhir tepat di akhir path,
 * persis semantik `endsWith` lama (jadi `/analytics/tr` tidak menangkap `/analytics/trends`).
 * Pola kosong mengikuti semantik lama juga: `contains("")` dan `endsWith("")` selalu true.
 * Pola dibangun sekali (aturan bawaan tetap; aturan pengguna di-cache per snapshot di [AdRules]),
 * sesudah itu [matches] hanya membaca, aman dipakai bersamaan dari banyak utas WebView.
 */
class PathMatcher(contains: List<String>, tails: List<String>) {
    private class Node {
        val next = HashMap<Char, Int>()
        var fail = 0
        var containsHit = false // ada pola contains yang berakhir di sini (atau lewat rantai fail)
        var tailHit = false // ada pola tail yang berakhir di sini (atau lewat rantai fail)
    }

    private val nodes = ArrayList<Node>().apply { add(Node()) } // simpul 0 = akar

    /** Pola kosong ada: cocok untuk path apa pun, termasuk path kosong. */
    private val always: Boolean

    /** Huruf pertama pola apa pun (ASCII): di akar, karakter di luar ini tidak perlu dicari di peta transisi. */
    private val rootChars = BooleanArray(128)

    init {
        var empty = false
        for (p in contains) if (p.isEmpty()) empty = true else insert(p, tail = false)
        for (p in tails) if (p.isEmpty()) empty = true else insert(p, tail = true)
        always = empty
        buildFailures()
    }

    private fun insert(p: String, tail: Boolean) {
        if (p[0].code < 128) rootChars[p[0].code] = true
        var v = 0
        for (c in p) {
            val nxt = nodes[v].next[c]
            v = if (nxt != null) {
                nxt
            } else {
                nodes.add(Node())
                nodes[v].next[c] = nodes.size - 1
                nodes.size - 1
            }
        }
        if (tail) nodes[v].tailHit = true else nodes[v].containsHit = true
    }

    /** Tautan fail (BFS) dan pewarisan tanda cocok dari simpul fail, supaya pola yang tumpang tindih tetap ketemu. */
    private fun buildFailures() {
        val queue = ArrayDeque<Int>()
        for ((_, u) in nodes[0].next) {
            nodes[u].fail = 0
            queue.addLast(u)
        }
        while (queue.isNotEmpty()) {
            val v = queue.removeFirst()
            val f = nodes[nodes[v].fail]
            if (f.containsHit) nodes[v].containsHit = true
            if (f.tailHit) nodes[v].tailHit = true
            for ((c, u) in nodes[v].next) {
                var w = nodes[v].fail
                while (w != 0 && c !in nodes[w].next) w = nodes[w].fail
                nodes[u].fail = nodes[w].next[c] ?: 0
                queue.addLast(u)
            }
        }
    }

    /** True kalau ada pola [contains] di `text[0, end)` atau ada pola [tails] yang berakhir tepat di [end]. */
    fun matches(text: String, end: Int): Boolean {
        if (always) return true
        var v = 0
        for (i in 0 until end) {
            val c = text[i]
            if (v == 0 && c.code < 128 && !rootChars[c.code]) continue // tidak ada pola yang mulai dengan huruf ini
            while (v != 0 && c !in nodes[v].next) v = nodes[v].fail
            v = nodes[v].next[c] ?: 0
            val node = nodes[v]
            if (node.containsHit) return true
            if (i == end - 1 && node.tailHit) return true
        }
        return false
    }
}
