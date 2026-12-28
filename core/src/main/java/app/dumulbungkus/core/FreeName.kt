package app.dumulbungkus.core

/**
 * v0.36.673 (batch refactor 10, O2): cari nama bebas satu pintu.
 *
 * Salinan lama beda-beda dan perbedaan itu dipertahankan, bukan diseragamkan:
 * - [Konteks.DAUN]: daun berkas SAF, titik di awal nama (`.hidden`) bukan ekstensi.
 * - [Konteks.PATH_ZIP]: path entri zip, titik sesudah `/` terakhir adalah ekstensi
 *   walau daunnya `.hidden` (perilaku lama ZipNames.unique).
 * - [Konteks.PATH_LIST]: path daftar extractor/salinan lama, daun `.hidden` bukan ekstensi.
 * Nomor mulai (1 tempel/zip, 2 unduhan), label (`2` vs `lama`/`lama 2`), batas
 * percobaan, dan akibat kehabisan (gagal vs nama terakhir apa adanya) tetap
 * keputusan pemanggil; di sini hanya urutan kandidat + cek terpakainya.
 * Cek terpakai bisa himpunan (persis/huruf-kecil) atau tanya penyedia per
 * kandidat (`findFile`), urutan dan jumlah ceknya sama seperti salinan lama.
 */
object FreeName {
    enum class Konteks { DAUN, PATH_ZIP, PATH_LIST }

    /** `05.mp4` nomor 2 jadi `05 (2).mp4`; label bebas untuk bentuk `(lama)`. */
    fun numbered(name: String, n: Int, konteks: Konteks = Konteks.DAUN, label: (Int) -> String = { it.toString() }): String {
        val dot = name.lastIndexOf('.')
        val slash = name.lastIndexOf('/')
        val adaEkstensi = when (konteks) {
            Konteks.DAUN -> dot > 0
            Konteks.PATH_ZIP -> dot > slash
            Konteks.PATH_LIST -> dot > slash + 1
        }
        val base = if (adaEkstensi) name.substring(0, dot) else name
        val ext = if (adaEkstensi) name.substring(dot) else ""
        return "$base (${label(n)})$ext"
    }

    /** Bentuk batang+ekstensi eksplisit (`base` boleh bertitik/kosong): `base (2).ext`. */
    fun stemNumbered(base: String, ext: String, n: Int, label: (Int) -> String = { it.toString() }): String =
        "$base (${label(n)}).$ext"

    /** Kandidat batang+ekstensi: `base.ext` bila [termasukAsli], lalu bernomor mulai [mulai]. */
    fun kandidatStem(
        base: String,
        ext: String,
        mulai: Int = 2,
        termasukAsli: Boolean = true,
        label: (Int) -> String = { it.toString() },
    ): Sequence<String> = sequence {
        if (termasukAsli) yield("$base.$ext")
        var n = mulai
        while (true) {
            yield(stemNumbered(base, ext, n, label))
            n++
        }
    }

    /** Label penyisihan FolderSink/zip lama: 1 = `lama`, lalu `lama 2`, dst. */
    fun labelLama(n: Int): String = if (n == 1) "lama" else "lama $n"

    /**
     * Urutan kandidat: [name] sendiri bila [termasukAsli], lalu bernomor mulai
     * [mulai]. Tidak memeriksa apa pun; [bebas] yang memeriksa berurutan.
     */
    fun kandidat(
        name: String,
        mulai: Int = 2,
        konteks: Konteks = Konteks.DAUN,
        termasukAsli: Boolean = true,
        label: (Int) -> String = { it.toString() },
    ): Sequence<String> = sequence {
        if (termasukAsli) yield(name)
        var n = mulai
        while (true) {
            yield(numbered(name, n, konteks, label))
            n++
        }
    }

    /**
     * Kandidat pertama yang tidak [terpakai], diperiksa berurutan paling banyak
     * [maksCek] kandidat (null = tanpa batas). Habis = null; pemanggil yang
     * memutuskan gagal atau memakai nama terakhir apa adanya, persis lama.
     */
    fun bebas(kandidat: Sequence<String>, maksCek: Int? = null, terpakai: (String) -> Boolean): String? {
        var cek = 0
        for (c in kandidat) {
            if (maksCek != null && cek >= maksCek) return null
            cek++
            if (!terpakai(c)) return c
        }
        return null
    }
}
