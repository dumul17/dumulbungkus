package app.dumulbungkus.adblock

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/** v0.36.304: jawaban untuk permintaan yang ditahan, dipindah dari [AdBlock] tanpa mengubah perilaku. */
internal object BlockedResponses {
    interface Env {
        fun hostOf(url: String): String
        fun isAllowed(host: String): Boolean
        fun sameSite(a: String, b: String): Boolean
        fun emptyHit(pageHost: String, url: String): Boolean
    }

    data class Spec(val mime: String, val status: Int, val reason: String, val body: String)

    private val MEDIA_EXT = setOf("mp4", "m3u8", "mpd", "webm", "m4s", "ts", "mp3", "m4a", "aac", "mov", "mkv")

    fun isMedia(url: String): Boolean =
        url.substringBefore('?').substringBefore('#').substringAfterLast('.', "").lowercase() in MEDIA_EXT

    /** Balasan kosong (objek baru tiap kali: aliran datanya sekali pakai). */
    fun empty() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    /**
     * v0.36.70: media dibalas 404, bukan 200 kosong: pemutar situs yang menunggu iklan prerollnya langsung tahu iklannya
     * gagal dan lanjut ke video asli. Selain media tetap [empty].
     */
    fun blocked(url: String): WebResourceResponse {
        if (!isMedia(url)) return empty()
        return WebResourceResponse("text/plain", "UTF-8", 404, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
    }

    /** v0.36.71: true kalau mode bukan 0, situs tidak diizinkan, satu situs, dan aturannya cocok. */
    fun answersEmpty(url: String, pageHost: String, host: String?, enabled: Boolean, mode: Int, env: Env): Boolean {
        if (!enabled || mode == 0 || pageHost.isEmpty() || env.isAllowed(pageHost)) return false
        if (!env.sameSite(host ?: env.hostOf(url), pageHost)) return false
        return env.emptyHit(pageHost, url)
    }

    fun emptySpec(mode: Int): Spec = when (mode) {
        1 -> Spec("text/plain", 204, "No Content", "")
        2 -> Spec("text/plain", 404, "Not Found", "")
        3 -> Spec("application/json", 200, "OK", "[]")
        else -> Spec("application/json", 200, "OK", "{}")
    }

    fun answerEmpty(mode: Int): WebResourceResponse = emptySpec(mode).run {
        WebResourceResponse(mime, "UTF-8", status, reason, emptyMap(), ByteArrayInputStream(body.toByteArray()))
    }
}
