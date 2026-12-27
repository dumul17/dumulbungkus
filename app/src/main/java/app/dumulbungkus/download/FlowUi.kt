package app.dumulbungkus.download

import app.dumulbungkus.core.ShareInfo
import kotlinx.coroutines.Job

/** Hasil langkah "Cek": sedang memuat, berhasil (info), atau gagal (error ramah + detail teknis). */
data class CheckUi(
    val loading: Boolean = false,
    val info: ShareInfo? = null,
    val error: String? = null,
    val detail: String? = null,
    val needsWeb: Boolean = false, // sumber (yang needsLogin) minta verifikasi: ambil daftar file lewat halaman web
    val relogin: Boolean = false, // v0.35.66: sesi login bermasalah (tanpa link unduhan): galat menawarkan tombol Login ulang
    val incognito: Boolean = false, // v0.36.658: hasil Cek Grab penyamaran; thumbnailnya tidak masuk cache Coil
)

/**
 * v0.35.55: persiapan unduhan antara pemilih lokasi dan masuk antrean (cek ruang, cek isi folder). Tampil sebagai kartu
 * di Antrean. [stage]: id string tahap yang berjalan; [job]: coroutine persiapan, dibatalkan lewat tombol Batal kartu.
 */
data class PrepareUi(val id: Long, val label: String, val stage: Int, val job: Job?)
