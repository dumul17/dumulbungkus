package app.dumulbungkus.download

/**
 * v0.36.659: satu-satunya penafsir nama berkas sisa unduhan.
 *
 * Suffix privat lama `.p.part` bisa alias dengan part normal: privat `a`
 * dan normal `a.p` sama-sama menghasilkan `a.p.part`, jadi resume normal
 * bisa menyambung byte penyamaran. Suffix privat sekarang `.ppart`:
 * satu ekstensi yang tidak berakhiran `.part`, jadi dua jalur tidak
 * pernah berbagi berkas fisik yang sama dan penomoran penyedia berkas
 * (`a.mp4 (1).ppart`) tetap dikenali sebagai part privat.
 *
 * Berkas `.p.part` warisan versi lama tetap dikenali sebagai part oleh
 * Berkas (bisa dilihat/dihapus manual). Sink privat tidak lagi
 * membuatnya; pemiliknya tidak bisa dibedakan dari part normal `a.p`,
 * yang memang masih mencari nama itu.
 */
internal object PartNames {
    const val PART = ".part"
    const val PRIVATE_PART = ".ppart"
    const val LEGACY_PRIVATE_PART = ".p.part"

    fun suffix(private: Boolean): String = if (private) PRIVATE_PART else PART

    fun partName(finalName: String, private: Boolean = false): String = finalName + suffix(private)

    /** Semua nama sisa yang memesan [finalName]: normal, privat, dan warisan privat lama. */
    fun reservedNames(finalName: String): List<String> =
        listOf(finalName + PART, finalName + PRIVATE_PART, finalName + LEGACY_PRIVATE_PART)

    /**
     * v0.36.736 (M4): nama final [leaf] tidak boleh dipakai kalau nama itu atau salah satu
     * sisa unduhannya sudah ada di [usedLower] (nama isi folder, huruf kecil). Penyedia yang
     * menimpa akan membuka `.part` lama saat kita membuat `.part` bernama sama.
     */
    fun dipakai(leaf: String, usedLower: Set<String>): Boolean =
        leaf.lowercase() in usedLower || reservedNames(leaf).any { it.lowercase() in usedLower }

    /**
     * v0.36.738: satu pencari nama: persis dulu, lalu tanpa membedakan huruf besar-kecil (penyimpanan
     * bersama Android menganggapnya berkas yang sama). Cadangan hanya kalau calonnya tunggal, seperti [ZipNames.findDir].
     */
    fun <T> cariNama(items: List<T>, name: String, namaDari: (T) -> String?): T? {
        val bernama = items.map { it to namaDari(it) }
        bernama.firstOrNull { it.second == name }?.let { return it.first }
        return bernama.filter { it.second.equals(name, ignoreCase = true) }.singleOrNull()?.first
    }

    /** Satu-satunya penyedia yang pasti tidak membedakan huruf besar-kecil. */
    private const val PENYIMPANAN_BERSAMA = "com.android.externalstorage.documents"

    /**
     * v0.36.739: pintu untuk mencari berkas MILIK ORANG (dinyatakan sudah ada, diganti nama, dibuang). Longgar beda
     * huruf hanya di penyimpanan bersama; penyedia lain bisa menyimpan `Video.mp4` dan `video.mp4` sebagai dua berkas,
     * jadi di sana harus persis. [authority] wajib supaya pemanggil baru tidak bisa melupakannya.
     */
    fun <T> cariBerkas(items: List<T>, name: String, authority: String?, namaDari: (T) -> String?): T? =
        if (authority == PENYIMPANAN_BERSAMA) cariNama(items, name, namaDari) else items.firstOrNull { namaDari(it) == name }

    fun isPart(name: String): Boolean =
        name.endsWith(PART, ignoreCase = true) || name.endsWith(PRIVATE_PART, ignoreCase = true)

    /** Part privat bentuk baru saja; warisan `.p.part` ambigu dengan part normal `a.p`. */
    fun isPrivatePart(name: String): Boolean = name.endsWith(PRIVATE_PART, ignoreCase = true)

    /**
     * v0.36.662: berkas sisa bentuk warisan `.p.part` ambigu pemiliknya: bisa
     * sisa privat lama `a` (654-658) atau part normal `a.p`. Pintu normal
     * mengarantinanya (tidak disambung/dihapus buta) kecuali identitasnya
     * terbukti ditulis sesudah karantina ini ada ([PartIdentity.Id.trusted]).
     */
    fun isLegacyAmbiguous(name: String): Boolean = name.endsWith(LEGACY_PRIVATE_PART, ignoreCase = true)

    /** Daun rencana normal yang part-nya berbentuk warisan ambigu (`a.p` -> `a.p.part`). */
    fun planLegacyAmbiguous(leaf: String): Boolean = leaf.endsWith(".p", ignoreCase = true)

    /**
     * v0.36.662: nama final folder tidak boleh masuk namespace sisa unduhan.
     * Final asli `x.ppart`/`x.part` tertukar dengan part privat/normal `x`
     * (dinyatakan utuh oleh part orang, diusir penyisihan, tidak bisa dibuka
     * di Berkas), jadi daunnya diberi penanda `(berkas)` di belakang.
     */
    fun safeFinalLeaf(leaf: String): String = if (isPart(leaf)) "$leaf (berkas)" else leaf

    /** Nama final dari nama part; warisan `.p.part` dibaca sebagai part normal `a.p`. */
    fun baseName(name: String): String = when {
        name.endsWith(PRIVATE_PART, ignoreCase = true) -> name.dropLast(PRIVATE_PART.length)
        name.endsWith(PART, ignoreCase = true) -> name.dropLast(PART.length)
        else -> name
    }

    /**
     * Calon nama final untuk pencocokan Berkas. Warisan `.p.part` ambigu:
     * bisa part normal `a.p` atau part privat lama `a`, jadi dua-duanya
     * dicoba untuk mengenali berkas yang sedang ditulis/sisa, bukan untuk
     * melanjutkan unduhan normal.
     */
    fun baseCandidates(name: String): List<String> {
        val out = ArrayList<String>()
        out.add(baseName(name))
        if (name.endsWith(LEGACY_PRIVATE_PART, ignoreCase = true)) {
            val legacy = name.dropLast(LEGACY_PRIVATE_PART.length)
            if (legacy !in out) out.add(legacy)
        }
        return out
    }
}
