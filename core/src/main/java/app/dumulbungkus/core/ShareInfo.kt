package app.dumulbungkus.core

data class ShareInfo(
    val title: String,
    val files: List<RemoteFile>,
    val debug: String = "",
    /**
     * Seluruh file share (v0.35.18), diisi kalau [files] hanya sebagian yang dipilih. Nama file di tujuan dihitung
     * atas seluruh share (`ZipDownloader.plan`) supaya tidak berubah mengikuti centangan: dua file bernama sama di
     * subfolder berbeda (mode tanpa struktur folder) selalu mendapat nama yang sama di unduhan bertahap.
     */
    val all: List<RemoteFile>? = null,
    /**
     * v0.36.683: daftar hasil Cek tidak lengkap (terpotong batas, folder gagal, entri dilewati/ditahan).
     * Dulu fakta ini hanya hidup di [debug] yang tidak ditampilkan, jadi subset terlihat utuh dan sisa file
     * hilang senyap. UI wajib menampilkannya di kepala hasil; kosong = tidak ada yang diketahui hilang.
     */
    val warnings: List<Warning> = emptyList(),
) {
    /** Satu sebab daftar tidak lengkap. [count] 0 hanya untuk [Kind.TRUNCATED] yang jumlah hilangnya tidak diketahui. */
    data class Warning(val kind: Kind, val count: Int = 0) {
        init { require(count >= 0) { "count peringatan negatif" } }
        enum class Kind { TRUNCATED, FOLDER_FAILED, SKIPPED, BLOCKED, NO_LINK, NATIVE }
    }

    companion object {
        /**
         * Gabungkan peringatan sejenis; nol untuk jenis berjumlah dibuang. Truncasi tak diketahui (0) menang
         * atas jumlah sebagian yang diketahui, supaya angka yang ditampilkan tidak mengaku total.
         */
        fun warningsOf(vararg items: Warning?): List<Warning> =
            items.filterNotNull()
                .filter { it.kind == Warning.Kind.TRUNCATED || it.count > 0 }
                .groupBy { it.kind }
                .map { (kind, group) ->
                    val count = if (kind == Warning.Kind.TRUNCATED && group.any { it.count == 0 }) 0 else group.sumOf { it.count }
                    Warning(kind, count)
                }
    }
}
