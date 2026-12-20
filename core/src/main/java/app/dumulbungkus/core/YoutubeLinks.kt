package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Batch 1 YouTube (branch): pengenal videoId murni dari alamat halaman.
 * Hanya host YouTube persis/subdomain yang dikenal; host mirip (`youtube.com.evil.example`,
 * `notyoutube.com`) ditolak. Tanpa jaringan, tanpa cookie.
 */
object YoutubeLinks {
    private val ID = Regex("[A-Za-z0-9_-]{11}")
    private val HOSTS = setOf(
        "youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com",
        "youtube-nocookie.com", "www.youtube-nocookie.com",
    )

    fun videoId(url: String): String? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (u.scheme != "http" && u.scheme != "https") return null
        val host = u.host.lowercase()
        val seg = u.pathSegments.filter { it.isNotEmpty() }
        val id = when {
            host == "youtu.be" -> seg.firstOrNull()
            host !in HOSTS -> return null
            seg.firstOrNull() == "watch" -> u.queryParameter("v")
            seg.size >= 2 && seg[0] in setOf("shorts", "live", "embed", "v") -> seg[1]
            else -> return null
        } ?: return null
        return id.takeIf { ID.matches(it) }
    }

    fun isYoutube(url: String): Boolean = videoId(url) != null
}
