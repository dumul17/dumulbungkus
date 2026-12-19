package app.dumulbungkus.vault

import java.security.MessageDigest

/**
 * v0.36.397 (password manager, batch 3): keputusan pembersihan clipboard (murni, tanpa Android). Sesudah vault menaruh teks rahasia
 * di clipboard, [placed] mencatat sidik SHA-256-nya (bukan teksnya) dan tenggat [ttlMs] (30 detik). Saat tenggat tiba, pemanggil
 * memberi isi clipboard sekarang ke [evaluate]:
 * - sama persis dengan yang ditaruh -> [Action.Clear] (hanya itu yang boleh dibersihkan);
 * - beda (user menyalin hal lain) atau clipboard sudah kosong -> [Action.Keep], catatan dibuang, clipboard orang lain tidak disentuh;
 * - tidak bisa dibaca (Android 10+ melarang baca clipboard dari app yang tidak sedang di depan) -> [Action.Retry], catatan tetap
 *   ada dan dievaluasi lagi saat app kembali ke depan ([due] menyatakan tenggatnya sudah lewat).
 * Hanya satu catatan: menyalin lagi menggantikan yang lama (clipboard memang sudah tertimpa).
 */
class ClipGuard(
    private val clock: () -> Long,
    val ttlMs: Long = DEFAULT_TTL_MS,
) {
    enum class Action { Clear, Keep, Retry }

    private var hash: ByteArray? = null
    private var deadline = 0L

    @Synchronized
    fun placed(text: String) {
        hash = sha(text)
        deadline = clock() + ttlMs
    }

    @Synchronized
    fun hasPending(): Boolean = hash != null

    /** True kalau ada catatan dan tenggatnya sudah lewat. */
    @Synchronized
    fun due(): Boolean = hash != null && clock() >= deadline

    /** Sisa waktu ke tenggat (0 kalau lewat atau tidak ada catatan). */
    @Synchronized
    fun remainingMs(): Long = if (hash == null) 0L else maxOf(0L, deadline - clock())

    /** [current] = teks clipboard sekarang (null = kosong atau tidak ada teks); [readable] = apakah app boleh membacanya sekarang. */
    @Synchronized
    fun evaluate(current: String?, readable: Boolean): Action {
        val h = hash ?: return Action.Keep
        if (!readable) return Action.Retry
        hash = null
        if (current == null) return Action.Keep
        return if (MessageDigest.isEqual(h, sha(current))) Action.Clear else Action.Keep
    }

    private fun sha(s: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))

    companion object {
        const val DEFAULT_TTL_MS = 30_000L
    }
}
