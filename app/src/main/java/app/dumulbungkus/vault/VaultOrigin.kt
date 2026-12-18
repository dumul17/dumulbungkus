package app.dumulbungkus.vault

import app.dumulbungkus.core.UrlHost

/**
 * v0.36.395 (password manager, batch 2): origin yang boleh melekat pada entri vault. Hanya `https`, bentuk kanonik dari
 * [UrlHost.webOrigin] (skema + host huruf kecil/punycode + port bukan bawaan, tanpa jalur/userinfo). Ditolak sama sekali:
 * `http`, skema lain, host dengan titik ekor, dan IPv6 (versi pertama; keputusan batch 6 kalau perlu dilonggarkan).
 * Kecocokan origin saat autofill (batch 6) memakai bentuk ini juga, jadi kanonik di sini = persis di sana.
 */
object VaultOrigin {
    /** Origin https kanonik dari [input], atau null kalau bukan alamat https yang diterima. */
    fun of(input: String): String? {
        val t = input.trim()
        if (!t.startsWith("https://", ignoreCase = true)) return null
        val o = UrlHost.webOrigin(t) ?: return null
        if (!o.startsWith("https://")) return null
        val hostPort = o.removePrefix("https://")
        if (hostPort.count { it == ':' } > 1) return null // IPv6 (atau bentuk aneh) belum didukung
        if (hostPort.substringBefore(':').endsWith(".")) return null
        return o
    }
}
