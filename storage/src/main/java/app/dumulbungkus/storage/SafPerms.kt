package app.dumulbungkus.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns

/**
 * v0.36.629: satu pintu izin persisten SAF. Android membatasi jumlah izin persisten per app; dulu izin zip/folder
 * lama tidak pernah dilepas, jadi sesudah kuota penuh izin baru gagal diam-diam dan folder/zip tersimpan hilang
 * sesudah reboot. Sekarang izin yang tidak lagi dirujuk (catatan sesi, folder terakhir, folder zip, folder Berkas,
 * plus [keep] dari pemanggil untuk bahan antrean/gabungan yang belum tercatat) dilepas begitu jumlahnya mendekati
 * batas, dan pengambilan yang ditolak kuota diulang sekali sesudah pelepasan itu.
 */
object SafPerms {
    /** Ambang pelepasan: di bawah batas Android (128), menyisakan ruang untuk izin yang sedang aktif. */
    const val CAP = 96

    /** Murni, diuji: izin [persisted] (tertua dulu) yang boleh dilepas supaya sisanya tidak lebih dari [cap]. */
    fun stale(persisted: List<String>, keep: Set<String>, cap: Int = CAP): List<String> {
        var excess = persisted.size - cap
        if (excess <= 0) return emptyList()
        val out = ArrayList<String>()
        for (uri in persisted) {
            if (excess <= 0) break
            if (!dirujuk(uri, keep)) {
                out.add(uri)
                excess--
            }
        }
        return out
    }

    /** Izin tree juga menaungi dokumen di dalamnya: catatan zip menyimpan alamat dokumen, bukan alamat tree-nya. */
    private fun dirujuk(uri: String, keep: Set<String>): Boolean =
        uri in keep || keep.any { it.startsWith("$uri/document/") }

    /**
     * Buang berkas buatan pemilih HANYA kalau benar-benar 0 B. Pemilih "simpan" juga bisa mengembalikan berkas lama
     * yang dipilih untuk ditimpa; berkas berisi (atau ukurannya tidak terbaca) dibiarkan. Blokir: thread IO.
     */
    /**
     * Hasil: true hanya kalau berkas kosong benar-benar terhapus. Pemanggil di app wajib
     * mengumumkan penghapusan itu (SafFinal.removed); storage tidak bisa mengimpor SafFinal
     * (arah modul), jadi keputusan mengumumkan tidak boleh hilang diam-diam di sini.
     */
    fun discardIfEmpty(ctx: Context, uri: Uri): Boolean {
        return try {
            val size = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
            size == 0L && DocumentsContract.deleteDocument(ctx.contentResolver, uri)
        } catch (_: Exception) {
            // gagal dibuang tidak masalah, berkas kosong saja
            false
        }
    }

    private fun keepSet(ctx: Context, uri: Uri, keep: Set<String>): Set<String> {
        val out = HashSet(keep)
        out.add(uri.toString())
        Prefs.lastFolder(ctx)?.let { out.add(it) }
        Prefs.zipFolder(ctx)?.let { out.add(it) }
        // folder utama penjelajah Berkas (berkas prefs milik ui/BerkasStore; dibaca langsung supaya storage
        // tidak mengimpor ui): izinnya tidak boleh ikut terlepas oleh unduhan
        ctx.getSharedPreferences("berkas_prefs", Context.MODE_PRIVATE).getString("folder", null)?.let { out.add(it) }
        for (s in Sessions.load(ctx)) {
            out.add(s.zipUri)
            if (s.replacedBy.isNotEmpty()) out.add(s.replacedBy)
        }
        return out
    }

    private fun prune(ctx: Context, keep: Set<String>) {
        val resolver = ctx.contentResolver
        val persisted = try {
            resolver.persistedUriPermissions
        } catch (_: Exception) {
            return
        }
        // tertua dulu: izin yang paling lama tidak disentuh yang dilepas lebih dulu
        val sorted = persisted.sortedBy { it.persistedTime }
        val drop = stale(sorted.map { it.uri.toString() }, keep).toHashSet()
        if (drop.isEmpty()) return
        for (p in sorted) {
            if (p.uri.toString() !in drop) continue
            val flags = (if (p.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                (if (p.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
            if (flags == 0) continue
            try {
                resolver.releasePersistableUriPermission(p.uri, flags)
            } catch (_: Exception) {
                // sudah tidak berlaku / penyedia menolak: abaikan, kuota dihitung ulang pengambilan berikutnya
            }
        }
    }

    /**
     * Ambil izin persisten [flags] untuk [uri]; true kalau berhasil. [keep] = alamat lain yang sedang dipakai
     * pemanggil (antrean, sumber gabungan) dan tidak boleh dilepas saat pemangkasan.
     */
    fun take(ctx: Context, uri: Uri, flags: Int, keep: Set<String> = emptySet()): Boolean {
        val resolver = ctx.contentResolver
        val keepAll = keepSet(ctx, uri, keep)
        try {
            resolver.takePersistableUriPermission(uri, flags)
            prune(ctx, keepAll)
            return true
        } catch (_: SecurityException) {
            // kuota penuh atau penyedia menolak: lepas yang tidak dirujuk lalu coba sekali lagi
            prune(ctx, keepAll)
            return try {
                resolver.takePersistableUriPermission(uri, flags)
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            return false
        }
    }
}
