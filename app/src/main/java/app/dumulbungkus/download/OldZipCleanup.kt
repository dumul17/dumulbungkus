package app.dumulbungkus.download

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import app.dumulbungkus.R
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions
import app.dumulbungkus.core.formatSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** v0.36.310: urusan zip lama setelah coba ulang, dipindah verbatim dari [DownloadFlow]. */
internal class OldZipCleanup(
    private val ctx: Context,
    private val probe: TargetProbe,
    private val dialogs: DialogSlot,
    private val workScope: CoroutineScope,
    private val onNotice: (text: CharSequence, long: Boolean) -> Unit,
    private val onSessionsChanged: () -> Unit,
) {
    private val resolver get() = ctx.contentResolver

    private fun say(res: Int, long: Boolean = false) = onNotice(ctx.getText(res), long)

    /**
     * Dipanggil layar untuk tiap hasil unduhan ([ResultItem]). Kalau zip gabungan baru jadi, zip lama tinggal makan
     * ruang: dihapus otomatis kalau user memilih begitu, gabungannya lengkap, dan zip baru ukurannya masuk akal (tidak
     * lebih kecil dari zip lama), selain itu ditanya dulu. Sekali per hasil: [ResultItem.oldZip] dikosongkan dulu supaya
     * tidak ada dialog dobel.
     */
    fun onFinished(r: ResultItem) {
        val old = r.oldZip ?: return
        r.oldZip = null
        val fresh = r.newZip
        r.newZip = null
        val finalName = r.finalZipName
        r.finalZipName = null
        val allOk = (r.state as? DownloadUi.Finished)?.failed == 0
        workScope.launch {
            val oldSize = withContext(Dispatchers.IO) { probe.sizeOf(old) }
            val freshSize = withContext(Dispatchers.IO) { fresh?.let { probe.sizeOf(it) } ?: 0L }
            // v0.36.581: ukuran masuk akal saja tidak cukup; zip baru wajib terbukti bisa dibuka dan berisi,
            // dan tidak boleh dokumen yang sama dengan zip lama, sebelum yang lama diganti/dihapus/ditawarkan hapus
            val proven = fresh != null && !probe.sameDocument(old, fresh) &&
                withContext(Dispatchers.IO) { probe.verifyFreshZip(fresh, emptyList()) == null }
            val safe = fresh != null && safeSize(freshSize, oldSize) && proven
            if (finalName != null && fresh != null && safe && allOk) {
                // zip lama di folder zip tersimpan: diganti zip lengkap yang namanya dikembalikan ke nama asli
                replaceOldZip(old, fresh, finalName)
                return@launch
            }
            if (!proven) {
                // zip baru tidak terbukti: zip lama adalah satu-satunya salinan, jangan ditawarkan untuk dihapus
                say(R.string.old_zip_fail, long = true)
            } else if (autoDeleteAllowed(Prefs.autoDeleteOldZip(ctx), safe, allOk)) {
                deleteOldZip(old)
            } else {
                // nama dan ukuran supaya jelas apa yang dihapus
                val name = withContext(Dispatchers.IO) { probe.displayNameOf(old) } ?: ctx.getString(R.string.old_zip_unnamed)
                val label = if (oldSize > 0) "$name (${formatSize(oldSize)})" else name
                dialogs.offer(PendingDialog.OldZip(old, label, complete = dialogComplete(safe, allOk))) // v0.36.630: teks dialog wajib jujur soal kelengkapan gabungan
            }
        }
    }

    /**
     * Zip gabungan [fresh] sudah lengkap dan masuk akal: hapus zip lama [old], lalu namai zip gabungan [finalName].
     * v0.36.799 (M6): zip lama baru dihapus kalau foldernya ketemu dan [finalName] terbukti bebas sesudah ia hilang.
     * Kalau zip lama tidak bisa dihapus, keduanya dibiarkan (tidak ada yang hilang); kalau nama tidak bisa dikembalikan,
     * zip gabungan tetap ada dengan nama sementaranya.
     */
    private suspend fun replaceOldZip(old: Uri, fresh: Uri, finalName: String) {
        val induk = withContext(Dispatchers.IO) {
            indukZip(old)?.takeIf { (dir, nama) -> SafFinal.finalBebasSesudahMinggirDi(ctx, dir, finalName, nama) }
        }
        if (induk == null) {
            onSessionsChanged()
            say(R.string.zip_keep_both, long = true)
            return
        }
        val (folder, oldName) = induk
        val deleted = withContext(Dispatchers.IO) {
            try {
                DocumentsContract.deleteDocument(resolver, old)
            } catch (_: Exception) {
                false
            }
        }
        if (!deleted) {
            say(R.string.old_zip_fail, long = true)
            return
        }
        Sessions.remove(ctx, old.toString())
        SafFinal.removed(ctx, old, folder, oldName) // v0.36.583: zip lama hilang diumumkan
        val tempName = withContext(Dispatchers.IO) { probe.displayNameOf(fresh) }
        // v0.36.582+583: nama final + sementara diumumkan. v0.36.799: induk dibawa supaya
        // publishPart mengecek ulang nama, dan nama aktual dibaca dari penyedia
        val renamed = withContext(Dispatchers.IO) {
            try {
                SafFinal.publishPart(ctx, fresh, folder, finalName, "application/zip", tempName)
            } catch (_: Exception) {
                null
            }
        }
        if (renamed != null) {
            // catatan zip gabungan pindah ke Uri dan nama barunya supaya Lanjutkan tetap mengenalinya
            val rec = Sessions.load(ctx).firstOrNull { !it.folder && it.zipUri == fresh.toString() }
            if (rec != null) {
                Sessions.remove(ctx, fresh.toString())
                Sessions.add(ctx, rec.copy(zipUri = renamed.first.toString(), zipName = renamed.second))
            }
        }
        onSessionsChanged()
        say(if (renamed != null) R.string.zip_replaced else R.string.zip_rename_fail, long = true)
    }

    /** Folder (root folder zip atau subfolder-nya) yang memuat [old], plus nama berkasnya; null = tidak ketemu. Blokir: thread IO. */
    private fun indukZip(old: Uri): Pair<Uri, String>? {
        return runCatching {
            val root = Prefs.zipFolder(ctx)?.let { probe.usableZipDir(Uri.parse(it)) }
            if (root == null) {
                null
            } else {
                (sequenceOf(root) + root.listFiles().asSequence().filter { it.isDirectory }).firstNotNullOfOrNull { dir ->
                    val nama = dir.listFiles().firstOrNull { probe.sameDocument(it.uri, old) }?.name
                    nama?.let { dir.uri to it }
                }
            }
        }.getOrNull()
    }

    fun delete(d: PendingDialog.OldZip) {
        dialogs.current = null
        deleteOldZip(d.old)
    }

    /** Hapus sekarang dan nyalakan opsi hapus zip lama otomatis (sama dengan checkbox di Opsi). */
    fun always(d: PendingDialog.OldZip) {
        dialogs.current = null
        Prefs.setAutoDeleteOldZip(ctx, true)
        deleteOldZip(d.old)
    }

    fun keep() {
        dialogs.current = null
    }

    private fun deleteOldZip(old: Uri) {
        val ok = try {
            DocumentsContract.deleteDocument(resolver, old)
        } catch (_: Exception) {
            false
        }
        if (ok) {
            SafFinal.removed(ctx, old) // v0.36.583
            Sessions.remove(ctx, old.toString())
            onSessionsChanged()
        }
        say(if (ok) R.string.old_zip_deleted else R.string.old_zip_fail, long = true)
    }

    companion object {
        /** Zip baru dianggap masuk akal: ada isinya dan tidak lebih kecil dari zip lama (kelonggaran 64 KB). */
        fun safeSize(freshSize: Long, oldSize: Long): Boolean = freshSize > 0 && freshSize + 64L * 1024 >= oldSize

        /**
         * v0.36.562 (H4): hapus otomatis hanya kalau gabungannya benar-benar lengkap ([allOk]). Dulu cukup ukuran masuk
         * akal, jadi gabungan yang masih punya file gagal (atau entry korup) bisa menghapus zip lama yang mungkin
         * satu-satunya salinan utuh. Belum lengkap = ditanya dulu seperti biasa, user tetap bisa memilih hapus.
         */
        fun autoDeleteAllowed(pref: Boolean, safe: Boolean, allOk: Boolean): Boolean = pref && safe && allOk

        /** v0.36.630: dialog hanya boleh menyatakan zip lama sudah tercakup bila ukuran masuk akal dan tidak ada file gagal. */
        fun dialogComplete(safe: Boolean, allOk: Boolean): Boolean = safe && allOk
    }
}
