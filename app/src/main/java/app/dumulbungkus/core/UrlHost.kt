package app.dumulbungkus.core

/** v0.36.349: normalisasi alamat dan ambil host, verbatim dari `UrlSuggest` supaya [LinkClean] tidak bergantung ke browser. */
object UrlHost {
    /** Alamat tanpa skema, tanpa "www.", tanpa garis miring penutup, huruf kecil: dipakai untuk membandingkan. */
    fun norm(u: String): String = u.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    fun hostOf(u: String): String = norm(u).substringBefore('/').substringBefore('?').substringBefore('#')
}
