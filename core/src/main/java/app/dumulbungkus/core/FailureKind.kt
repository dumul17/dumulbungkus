package app.dumulbungkus.core

/**
 * v0.36.672 (batch refactor 9): taksonomi gagal HTTP satu pintu, berkonteks seperti [BodyVerdict].
 * Kode yang sama artinya beda per jalur dan perbedaan itu dipertahankan, bukan diseragamkan:
 * - [Konteks.UNDUH]: 403/410 = alamat bertanda tangan mungkin kedaluwarsa ([Jenis.KEDALUWARSA]),
 *   pemicu baca-ulang share di LinkRefresh. 401/404/429/5xx bukan kedaluwarsa.
 * - [Konteks.CEK]: 401/403 = ditolak, 404/410 = tidak ada, 429 = terlalu sering; pesan ramahnya
 *   tetap milik pemanggil (DirectExtractor playlist vs file beda string, jenisnya sama).
 * - [Konteks.API]: hanya 429 dan 5xx yang layak diulang (Pixeldrain getJson); sisanya galat
 *   berbentuk yang dijelaskan server, bukan diulang buta.
 *
 * Tabel jeda juga satu pintu: [backoffMs] 1,5 detik kali jumlah kegagalan sejauh ini (1-based),
 * persis tangga lama unduh/probe/Pixeldrain/Drive/TeraBox yang indeksnya beda-beda tapi
 * nilainya sama (1500, 3000). [retryAfterMs] pindah dari PixeldrainLinks apa adanya.
 * Fungsi ini hanya mengklasifikasi; tidur, refresh, dan menyerah tetap milik pemanggil.
 */
object FailureKind {
    enum class Jenis { KEDALUWARSA, DITOLAK, TIDAK_ADA, TERLALU_SERING, SEMENTARA, LAIN }

    enum class Konteks { UNDUH, CEK, API }

    fun ofHttp(code: Int, konteks: Konteks): Jenis = when (konteks) {
        Konteks.UNDUH -> when (code) {
            403, 410 -> Jenis.KEDALUWARSA
            429 -> Jenis.TERLALU_SERING
            408, in 500..599 -> Jenis.SEMENTARA
            else -> Jenis.LAIN
        }
        Konteks.CEK -> when (code) {
            401, 403 -> Jenis.DITOLAK
            404, 410 -> Jenis.TIDAK_ADA
            429 -> Jenis.TERLALU_SERING
            else -> Jenis.LAIN
        }
        Konteks.API -> when {
            code == 429 -> Jenis.TERLALU_SERING
            code >= 500 -> Jenis.SEMENTARA
            else -> Jenis.LAIN
        }
    }

    /** Jenis ini layak dicoba lagi sesudah jeda di konteks API (429/5xx Pixeldrain). */
    fun bolehUlangApi(code: Int): Boolean =
        ofHttp(code, Konteks.API).let { it == Jenis.TERLALU_SERING || it == Jenis.SEMENTARA }

    /** Jeda antar percobaan: [gagalKe] = sudah berapa kali gagal (1 = kegagalan pertama). */
    fun backoffMs(gagalKe: Int): Long = 1500L * gagalKe

    /** Lama tunggu (ms) dari header `Retry-After` berbentuk detik, dibatasi paling lama 30 detik; selain itu 0 (pakai jeda bawaan). */
    fun retryAfterMs(header: String?): Long {
        val sec = header?.trim()?.toLongOrNull() ?: return 0L
        return if (sec <= 0L) 0L else minOf(sec, 30L) * 1000L
    }
}
