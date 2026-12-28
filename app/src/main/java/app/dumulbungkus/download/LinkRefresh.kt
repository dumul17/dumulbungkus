package app.dumulbungkus.download

import app.dumulbungkus.core.FailureKind
import app.dumulbungkus.core.RemoteFile


/**
 * v0.36.125: aturan murni untuk "perbarui alamat unduh di tengah unduhan". Alamat unduh bertanda tangan (TeraBox dlink)
 * kedaluwarsa kalau unduhan memakan waktu lama: server menjawab 403 atau 410 pada permintaan berikutnya. Pengunduh lalu
 * membaca ulang daftar file dari link share ([Extractor.refreshFiles]) dan lanjut dari byte terakhir dengan alamat baru,
 * tanpa menghabiskan jatah percobaan file itu.
 */
object LinkRefresh {
    /** Paling banyak berapa kali satu file memperbarui alamatnya. Lewat dari ini = gagal seperti biasa (bukan kedaluwarsa, tapi ditolak). */
    const val MAX_PER_FILE = 2

    /** Jarak minimal antar dua pembacaan ulang daftar share (daftar seluruh share bisa ratusan file: jangan dibaca tiap file). */
    const val MIN_GAP_MS = 15_000L

    /** Alamat hasil pembacaan ulang dipakai file-file berikutnya selama ini; sesudahnya dianggap basi juga. */
    const val CACHE_TTL_MS = 20L * 60_000L

    /** Balasan yang berarti "alamat ini sudah tidak berlaku" (bukan 401/429/5xx: itu urusan percobaan ulang biasa). */
    fun isExpiry(code: Int): Boolean =
        FailureKind.ofHttp(code, FailureKind.Konteks.UNDUH) == FailureKind.Jenis.KEDALUWARSA

    /** Boleh membaca ulang daftar share sekarang? [lastAt] = kapan terakhir dibaca (0 = belum pernah). */
    fun mayRefetch(now: Long, lastAt: Long): Boolean = lastAt == 0L || now - lastAt >= MIN_GAP_MS

    /**
     * v0.36.150 (audit #3): paling banyak berapa kali satu file menunggu jeda baca-ulang berlalu (tanpa memakai jatah percobaan).
     * Dibatasi supaya share yang terus menolak tidak membuat file menunggu tanpa ujung.
     */
    const val MAX_WAITS = 2

    /** Sisa jeda sebelum daftar share boleh dibaca ulang lagi, dalam ms (0 = sudah boleh; [lastAt] 0 = belum pernah dibaca). */
    fun gapLeft(now: Long, lastAt: Long): Long = if (lastAt == 0L) 0L else (MIN_GAP_MS - (now - lastAt)).coerceIn(0L, MIN_GAP_MS)

    /** Boleh menunggu jeda baca-ulang lagi untuk file yang sudah [done] kali menunggu? */
    fun mayWait(done: Int): Boolean = done < MAX_WAITS

    /** Boleh memperbarui lagi untuk file yang sudah [done] kali memperbarui? */
    fun mayRefresh(done: Int): Boolean = done < MAX_PER_FILE

    /**
     * File yang sama di [fresh]: lewat fsid dulu; kalau tidak ketemu, lewat path. Keduanya hanya kalau isinya tidak jelas berbeda
     * ([sameContent]). v0.36.135: dulu path saja yang dicocokkan, sehingga file yang diganti pemiliknya di share (fsid dan/atau
     * ukuran berubah) selagi `.part` sudah separuh disambung jadi satu file "utuh" dari dua file berbeda. v0.36.145 (audit #4):
     * cabang fsid juga cek ukuran, karena fsid bisa bertahan walau isi file diganti. Null = tidak ketemu.
     */
    fun find(fresh: List<RemoteFile>, old: RemoteFile): RemoteFile? {
        if (old.fsid.isNotEmpty()) fresh.firstOrNull { it.fsid == old.fsid && sameContent(old, it) }?.let { return it }
        return fresh.firstOrNull { it.path == old.path && sameContent(old, it) }
    }

    /** Dua RemoteFile sepath dianggap file yang sama kecuali fsid-nya (dua-duanya ada) atau ukurannya (dua-duanya pasti) berbeda. */
    fun sameContent(old: RemoteFile, cand: RemoteFile): Boolean {
        if (old.fsid.isNotEmpty() && cand.fsid.isNotEmpty() && old.fsid != cand.fsid) return false
        val bothKnown = !old.sizeUnknown && !cand.sizeUnknown && old.size > 0L && cand.size > 0L
        return !bothKnown || old.size == cand.size
    }

    /** Kunci cache hasil pembacaan ulang: fsid kalau ada (path kembar di satu share tidak saling menimpa), kalau tidak path. */
    fun cacheKey(f: RemoteFile): String = if (f.fsid.isNotEmpty()) "id:" + f.fsid else "path:" + f.path

    /**
     * Hanya alamat yang benar-benar berbeda yang berguna: alamat sama = server menolak, bukan kedaluwarsa. v0.36.148 (audit #13):
     * kandidat juga harus [sameContent] dengan [old]. Jalur cache (`cachedFresh`) mengambil kandidat langsung dari kunci path/fsid tanpa
     * lewat [find], jadi tanpa cek ini file yang isinya diganti (fsid tetap, ukuran berubah; atau path kembar tanpa fsid) masih lolos.
     */
    fun usable(old: RemoteFile, candidate: RemoteFile?): RemoteFile? =
        candidate?.takeIf { it.dlink.isNotEmpty() && it.dlink != old.dlink && sameContent(old, it) }
}
