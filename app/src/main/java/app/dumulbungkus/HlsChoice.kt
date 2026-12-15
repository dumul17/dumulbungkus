package app.dumulbungkus

import android.content.Context
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Satu pilihan kualitas untuk user: [variant] dari playlist master, beserta hasil membaca playlist medianya ([media]; hanya yang
 * bisa diunduh yang sampai ke layar, jadi di layar tidak pernah null).
 */
class HlsChoice(
    val variant: HlsVariant,
    val media: HlsMedia?,
    /** v0.36.132: teks pilihan untuk trek tambahan (hanya audio, subtitle). Null = pilihan kualitas video biasa. */
    val extraLabel: String? = null,
    /** v0.36.132: "video" (kualitas biasa), "audio" (trek suara terpisah), atau "sub" (subtitle WebVTT). */
    val kind: String = "video",
) {
    /**
     * Perkiraan ukuran file hasil (byte) = laju bit x durasi; 0 = tidak bisa diperkirakan. BANDWIDTH di playlist adalah laju
     * puncak, jadi angkanya cenderung sedikit di atas ukuran sebenarnya (itu arah yang aman untuk perkiraan ruang kosong).
     */
    val sizeEstimate: Long = run {
        val d = media?.durationSec ?: 0.0
        if (variant.bandwidth > 0L && d > 0.0) (variant.bandwidth / 8.0 * d).toLong() else 0L
    }

    /** Teks satu baris untuk daftar pilihan, mis. "720p · 2.4 Mbps · ≈ 350 MB". */
    fun label(): String {
        if (extraLabel != null) return extraLabel
        val b = StringBuilder(variant.label())
        if (sizeEstimate > 0L) b.append(" · ≈ ").append(formatSize(sizeEstimate))
        if (variant.audioSeparate) b.append(" · tanpa suara")
        return b.toString()
    }
}
