package app.dumulbungkus.download

/**
 * v0.36.740: satu-satunya pemilik aturan "nama ini berkas/folder yang sama atau bukan" untuk isi folder SAF.
 * Persis selalu menang. Beda huruf dianggap sama hanya di penyimpanan bersama Android; penyedia lain (Termux, Drive, ...)
 * bisa menyimpan `Film` dan `film` sebagai dua benda, jadi di sana harus persis. Cadangan longgar hanya kalau calonnya
 * tunggal, supaya penulis dan probe tidak menunjuk benda berbeda.
 */
internal class NamaPenyimpanan(authority: String?) {
    private val longgar = authority == PENYIMPANAN_BERSAMA

    /** Berkas (atau dokumen apa pun) bernama [name] di [items]. */
    fun <T> cari(items: List<T>, name: String, namaDari: (T) -> String?): T? =
        items.firstOrNull { namaDari(it) == name }
            ?: if (longgar) items.filter { namaDari(it).equals(name, ignoreCase = true) }.singleOrNull() else null

    /** Subfolder [seg] di [kids]; [isDir] menyaring yang bukan folder. */
    fun <V> cariFolder(kids: Map<String, V>, seg: String, isDir: (V) -> Boolean): V? =
        kids[seg]?.takeIf(isDir) ?: if (longgar) kembaranFolder(kids, seg, isDir) else null

    /**
     * Folder beda huruf yang tunggal, tanpa melihat penyedia. HANYA untuk sesudah penyedia sendiri menolak membuat [seg]
     * dengan nama itu (membuat alias `seg (1)`): itu bukti ia tidak membedakan huruf.
     */
    fun <V> kembaranFolder(kids: Map<String, V>, seg: String, isDir: (V) -> Boolean): V? =
        kids.entries.filter { it.key.equals(seg, ignoreCase = true) && isDir(it.value) }.singleOrNull()?.value

    private companion object {
        const val PENYIMPANAN_BERSAMA = "com.android.externalstorage.documents"
    }
}
