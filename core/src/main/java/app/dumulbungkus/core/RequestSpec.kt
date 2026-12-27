package app.dumulbungkus.core

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Batch refactor 6: satu pembangun request GET/HEAD. Urutan header dikunci eksplisit:
 * User-Agent (bila ada), Accept-Encoding identity bila [Identity.BEFORE_OWNED], header
 * [owned] apa adanya, identity bila [Identity.AFTER_OWNED] (menang atas owned), Range,
 * If-Range. Perbedaan identity sebelum/sesudah owned adalah perilaku lama yang nyata
 * (PlayProxy vs jalur unduh/probe), dipertahankan per pemanggil, tidak disamakan.
 * [owned] di sini sudah disaring pemanggil per tujuan bila perlu ([OwnedHeaders.forUrl]);
 * spec tidak menyaring ulang supaya header hasil saringan tidak kehilangan pemiliknya diam-diam.
 */
class RequestSpec(
    val url: String,
    val userAgent: String? = null,
    val owned: Map<String, String> = emptyMap(),
    val identity: Identity = Identity.NONE,
    val range: String? = null,
    val ifRange: String? = null,
    val head: Boolean = false,
) {
    enum class Identity { NONE, BEFORE_OWNED, AFTER_OWNED }

    fun build(): Request {
        val b = Request.Builder().url(url)
        if (head) b.head()
        userAgent?.let { b.header("User-Agent", it) }
        if (identity == Identity.BEFORE_OWNED) b.header("Accept-Encoding", "identity")
        for ((n, v) in owned) b.header(n, v)
        if (identity == Identity.AFTER_OWNED) b.header("Accept-Encoding", "identity")
        range?.let { b.header("Range", it) }
        ifRange?.let { b.header("If-Range", it) }
        return b.build()
    }
}

/**
 * Preset klien HTTP batch refactor 6: timeout/guard/redirect eksplisit per preset,
 * nilai persis klien lama tiap jalur. Jalur tanpa guard (Pixeldrain, ExternalPlay,
 * Updater, daftar ekstra, terjemahan) sengaja tidak dimigrasi ke preset ini.
 */
object HttpClients {
    enum class Preset(
        val connectSec: Long,
        val readSec: Long,
        val redirectGuard: Boolean,
        val privateNet: Boolean,
    ) {
        /** Engine unduhan + extractor Drive/TeraBox: 30/60, RedirectGuard. */
        DOWNLOAD(30, 60, redirectGuard = true, privateNet = false),
        /** Probe Direct/SpeedTest: 30/30, RedirectGuard. */
        PROBE(30, 30, redirectGuard = true, privateNet = false),
        /** PlayProxy: 30/60, PrivateNet + RedirectGuard. */
        PLAY(30, 60, redirectGuard = true, privateNet = true),
        /** Probe browser mini: 10/10, PrivateNet + RedirectGuard. */
        PRIVATE_NET_PROBE(10, 10, redirectGuard = true, privateNet = true),
    }

    fun of(preset: Preset): OkHttpClient {
        var b = OkHttpClient.Builder()
        if (preset.redirectGuard) b = RedirectGuard.install(b)
        if (preset.privateNet) b = PrivateNet.install(b)
        return b.connectTimeout(preset.connectSec, TimeUnit.SECONDS)
            .readTimeout(preset.readSec, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
