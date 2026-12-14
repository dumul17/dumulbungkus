package app.dumulbungkus

/**
 * v0.36.124: apa yang dilakukan mode folder kalau file yang baru selesai diunduh bernama sama dengan file yang sudah ada
 * (isinya beda). Satu pilihan global di Opsi. File yang namanya DAN ukurannya sama tetap dianggap sudah utuh dan dilewati
 * di semua mode (itu yang membuat Lanjutkan dan unduh ulang tidak menggandakan file). Hanya JDK, tanpa Android.
 */
enum class NameClash(val key: String) {
    /** Perilaku lama: yang lama disisihkan jadi `nama (lama).ext`, yang baru memakai nama aslinya. Isi sama = tidak digandakan. */
    AUTO("auto"),

    /** Yang baru diberi nama `nama (2).ext`, yang lama tidak disentuh. */
    RENAME("rename"),

    /** Yang lama diganti setelah yang baru utuh (gagal di tengah = yang lama tetap ada). */
    OVERWRITE("overwrite"),

    /** Yang namanya sudah ada tidak diunduh sama sekali. */
    SKIP("skip");

    companion object {
        /** Kunci tersimpan jadi pilihan; kosong atau tidak dikenal = [AUTO]. */
        fun of(key: String?): NameClash = values().firstOrNull { it.key == key } ?: AUTO

        /** `05.mp4` dan 2 jadi `05 (2).mp4`. Titik di awal nama (`.bashrc`) bukan pemisah ekstensi. */
        fun numbered(name: String, n: Int): String {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            return "$base ($n)$ext"
        }

        /** [candidate] berbentuk `nama (N).ext` untuk [name] (N = angka berapa pun)? */
        fun isVariantOf(candidate: String, name: String): Boolean {
            val dot = name.lastIndexOf('.')
            val base = if (dot > 0) name.substring(0, dot) else name
            val ext = if (dot > 0) name.substring(dot) else ""
            return Regex("^" + Regex.escape(base) + " \\(\\d+\\)" + Regex.escape(ext) + "$").matches(candidate)
        }
    }
}
