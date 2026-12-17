package app.dumulbungkus.core

/** Id sumber bawaan (TeraBox): dipakai [RemoteFile] dan `Sources.DEFAULT_ID`. */
const val DEFAULT_SOURCE_ID = "terabox"

/** Satu file hasil parse. [path] sudah termasuk struktur folder, mis. "/Album/foto1.jpg". */
data class RemoteFile(
    val path: String,
    val name: String,
    val size: Long,
    /** Alamat unduh dari sumbernya (TeraBox: dlink). Cara memakainya ditentukan `Extractor.resolveDownload`. */
    val dlink: String,
    /** URL thumbnail (foto/video). Kosong kalau sumbernya tidak menyediakan. */
    val thumb: String = "",
    /** `LinkSource.id` sumbernya, supaya unduhan (termasuk Coba ulang dan Lanjutkan) memilih `Extractor` yang benar. */
    val source: String = DEFAULT_SOURCE_ID,
    /** Ukuran belum diketahui (diukur menyusul lewat `Extractor.fillSizes`); [size] 0 belum berarti file kosong. */
    val sizeUnknown: Boolean = false,
    /** v0.35.99: id file di sumbernya (TeraBox: fs_id), dipakai untuk streaming HLS. Kosong = tidak diketahui. */
    val fsid: String = "",
) {
    /**
     * v0.36.205: jenis media, dibaca SEKALI dari [dlink] saat objek dibangun. Properti badan, bukan parameter konstruktor:
     * `copy(dlink = ...)` memanggil konstruktor lagi jadi jenisnya ikut dihitung ulang, tidak bisa basi atau lupa diisi.
     * Alamat berpenanda tetap disimpan apa adanya di riwayat dan catatan Lanjutkan; hanya pembacanya yang berpindah ke sini.
     */
    val kind: MediaKind = MediaKind.of(dlink)
}
