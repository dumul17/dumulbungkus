package app.dumulbungkus.core

/** v0.36.79: "Salin tautan yang bersih": buang parameter pelacak (utm_*, fbclid, gclid, ...) dari sebuah alamat. */
object LinkClean {
    private val EXACT = setOf(
        "fbclid", "gclid", "gclsrc", "dclid", "msclkid", "mc_eid", "mc_cid", "igshid", "igsh", "yclid", "_ga", "_gl",
        "wbraid", "gbraid", "ttclid", "twclid", "ref_src", "s_kwcid", "ocid",
    )

    /** `si` = penanda bagikan milik YouTube dan Spotify; di situs lain bisa berarti hal lain, jadi tidak disentuh. */
    private val SI_HOSTS = listOf("youtube.com", "youtu.be", "spotify.com")

    fun clean(url: String): String {
        val hashAt = url.indexOf('#')
        val frag = if (hashAt >= 0) url.substring(hashAt) else ""
        val noFrag = if (hashAt >= 0) url.substring(0, hashAt) else url
        val q = noFrag.indexOf('?')
        if (q < 0) return url
        val base = noFrag.substring(0, q)
        val host = UrlHost.hostOf(base)
        val dropSi = SI_HOSTS.any { host == it || host.endsWith(".$it") }
        val keep = noFrag.substring(q + 1).split('&').filter { p ->
            if (p.isEmpty()) return@filter false
            val k = p.substringBefore('=').lowercase()
            !(k.startsWith("utm_") || k in EXACT || (dropSi && k == "si"))
        }
        return base + (if (keep.isEmpty()) "" else "?" + keep.joinToString("&")) + frag
    }
}
