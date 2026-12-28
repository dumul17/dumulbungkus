package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.SafPerms
import java.io.ByteArrayOutputStream
import java.io.IOException

/**
 * Satu pintu ekspor lewat pemilih berkas (batch refactor 11, O5): isi disegel pemanggil
 * SEBELUM pemilih dibuka, lalu hasil pemilih ditulis apa adanya di sini.
 *
 * Beda rasa lama dipertahankan: cadangan/tema menyebut pesan galat saat stream kosong
 * ([galatStreamKosong] terisi), vault cukup tahu gagal ([galatStreamKosong] null, pesan
 * galat tidak ditampilkan). v0.36.684: sesudah stream ditutup ukuran tujuan yang
 * dilaporkan penyedia wajib sama dengan byte yang ditulis, lalu hasil final
 * diumumkan lewat SafFinal; ukuran tidak terbaca tidak dijadikan bukti gagal.
 *
 * v0.36.694: ukuran saja tidak cukup. Isi tujuan dibaca balik dan wajib sama persis
 * dengan byte yang ditulis sebelum ekspor dilaporkan berhasil; ukuran yang tidak
 * dilaporkan penyedia tidak lagi diterima tanpa bukti. Berkas hanya dibuang kalau
 * tulisnya gagal atau isinya terbukti beda; baca balik yang gagal dan ukuran basi
 * dari penyedia adalah "tidak tahu", bukan bukti rusak, jadi berkasnya dibiarkan
 * dan user dikabari verifikasinya gagal.
 */
internal object PickerExport {

    sealed interface HasilTulis {
        object Ok : HasilTulis
        class Gagal(val pesan: String?) : HasilTulis
    }

    /** Isi terbaca balik sama persis dengan yang ditulis; null (tidak terbaca) bukan bukti. */
    internal fun isiSama(expected: ByteArray, actual: ByteArray?): Boolean =
        actual != null && expected.contentEquals(actual)

    /** Tulis [bytes] ke [uri] pemilih ("wt" memotong isi lama). BLOKIR: panggil dari IO. */
    fun tulis(ctx: Context, uri: Uri, bytes: ByteArray, galatStreamKosong: String?): HasilTulis {
        var mulaiTulis = false
        return try {
            val stream = ctx.contentResolver.openOutputStream(uri, "wt")
            if (stream == null) {
                // stream tidak pernah dibuka: isi lama tidak disentuh; sisa kosong buatan pemilih dibuang
                if (SafPerms.discardIfEmpty(ctx, uri)) SafFinal.removed(ctx, uri)
                if (galatStreamKosong != null) throw IOException(galatStreamKosong)
                HasilTulis.Gagal(null)
            } else {
                mulaiTulis = true
                stream.use { it.write(bytes) }
                val actualSize = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it >= 0L } else null
                    }
                }.getOrNull()
                val balik = runCatching { bacaBalik(ctx, uri, bytes.size) }.getOrNull()
                if (balik == null) {
                    mulaiTulis = false // belum terbukti rusak: biarkan berkasnya, user dikabari gagal verifikasi
                    throw IOException("isi ekspor tidak bisa diverifikasi")
                }
                if (!isiSama(bytes, balik)) {
                    throw IOException("isi ekspor tidak terbukti sama")
                }
                mulaiTulis = false // isi terbukti sama: kegagalan mengumumkan tidak membuang ekspor yang sehat
                if (!SafFinal.writtenSizeOk(bytes.size.toLong(), actualSize)) {
                    // ukuran basi dari penyedia bukan bukti rusak sesudah isi terbaca sama persis
                    throw IOException("ukuran ekspor tidak cocok")
                }
                val displayName = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
                    }
                }.getOrNull()
                SafFinal.publish(ctx, uri, null, displayName, runCatching { ctx.contentResolver.getType(uri) }.getOrNull(), null)
                HasilTulis.Ok
            }
        } catch (e: Exception) {
            if (mulaiTulis) hapusParsial(ctx, uri)
            HasilTulis.Gagal(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Baca balik tujuan, paling banyak [expectedSize]+1 byte; null kalau tidak bisa dibuka. */
    private fun bacaBalik(ctx: Context, uri: Uri, expectedSize: Int): ByteArray? =
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (out.size() <= expectedSize) {
                val n = input.read(buf, 0, minOf(buf.size, expectedSize + 1 - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }

    /** Buang berkas parsial sesudah kegagalan tulis dan umumkan hilang; gagal buang tidak menutupi galat aslinya. */
    private fun hapusParsial(ctx: Context, uri: Uri) {
        val terhapus = runCatching { DocumentsContract.deleteDocument(ctx.contentResolver, uri) }.getOrDefault(false)
        if (terhapus) SafFinal.removed(ctx, uri)
    }

    /**
     * Proses mati selagi pemilih terbuka: berkas kosong buatan pemilih dibuang dan
     * diumumkan hilang; berkas berisi tidak disentuh. BLOKIR: panggil dari IO.
     */
    fun buangSisaPemilih(ctx: Context, uri: Uri) {
        if (SafPerms.discardIfEmpty(ctx, uri)) SafFinal.removed(ctx, uri)
    }
}
