package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import app.dumulbungkus.download.SafFinal
import app.dumulbungkus.storage.SafPerms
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
 */
internal object PickerExport {

    sealed interface HasilTulis {
        object Ok : HasilTulis
        class Gagal(val pesan: String?) : HasilTulis
    }

    /** Tulis [bytes] ke [uri] pemilih ("wt" memotong isi lama). BLOKIR: panggil dari IO. */
    fun tulis(ctx: Context, uri: Uri, bytes: ByteArray, galatStreamKosong: String?): HasilTulis =
        try {
            val stream = ctx.contentResolver.openOutputStream(uri, "wt")
            if (stream == null) {
                if (galatStreamKosong != null) throw IOException(galatStreamKosong)
                HasilTulis.Gagal(null)
            } else {
                stream.use { it.write(bytes) }
                val actualSize = runCatching {
                    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst() && !c.isNull(0)) c.getLong(0).takeIf { it >= 0L } else null
                    }
                }.getOrNull()
                if (!SafFinal.writtenSizeOk(bytes.size.toLong(), actualSize)) {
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
            HasilTulis.Gagal(e.message ?: e.javaClass.simpleName)
        }

    /**
     * Proses mati selagi pemilih terbuka: berkas kosong buatan pemilih dibuang dan
     * diumumkan hilang; berkas berisi tidak disentuh. BLOKIR: panggil dari IO.
     */
    fun buangSisaPemilih(ctx: Context, uri: Uri) {
        if (SafPerms.discardIfEmpty(ctx, uri)) SafFinal.removed(ctx, uri)
    }
}
