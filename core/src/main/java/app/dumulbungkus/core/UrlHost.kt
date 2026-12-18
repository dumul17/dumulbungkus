package app.dumulbungkus.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** v0.36.349: normalisasi alamat dan ambil host, verbatim dari `UrlSuggest` supaya [LinkClean] tidak bergantung ke browser. */
object UrlHost {
    /** Alamat tanpa skema, tanpa "www.", tanpa garis miring penutup, huruf kecil: dipakai untuk membandingkan. */
    fun norm(u: String): String = u.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    fun hostOf(u: String): String = norm(u).substringBefore('/').substringBefore('?').substringBefore('#')

    /** v0.36.359: "skema://host[:port]" dari [url], atau null kalau bukan alamat http(s). Dulu `FrameRef.webOrigin`. */
    fun webOrigin(url: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        return u.scheme + "://" + u.host + if (u.port != HttpUrl.defaultPort(u.scheme)) ":" + u.port else ""
    }
}
