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
)
