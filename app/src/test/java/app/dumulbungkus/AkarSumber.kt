package app.dumulbungkus

import java.io.File

/**
 * v0.36.373 (multi-module, langkah 1): SATU-SATUNYA tempat test mencari akar sumber `src/main/java/app/dumulbungkus`.
 * Sebelumnya 70 test masing-masing menebak `listOf("src/main/java/...", "app/src/main/java/...")` dari direktori kerja, jadi begitu
 * sumber terbelah jadi beberapa modul Gradle (`:core`, `:app`, ...) semuanya ikut pecah. Sekarang:
 * - [akarSemua] = semua akar sumber di repo (mis. `app/src/main/java/app/dumulbungkus`, kelak juga `core/src/main/java/...`);
 * - pagar yang memindai seluruh pohon ([PackageGraphBoundaryTest], [PackageDirectionTest], [ImporLintasPackageTest], ratchet) memakai
 *   [semuaBerkas] / [kt] yang menggabung semua akar, jadi pindah berkas antar-modul tidak mengubah hasil pindaian;
 * - test yang cuma membaca satu folder/berkas memakai [folder] / [folderOrNull] / [berkas] (akar pertama yang punya folder/berkas itu).
 *
 * Urutan pencarian: properti sistem [PROPERTI] (daftar akar dipisah [File.pathSeparator]) kalau terisi; kalau tidak, naik dari direktori
 * kerja ke akar repo (folder pertama yang punya `settings.gradle(.kts)`), lalu ambil `<repo>/src/main/java/app/dumulbungkus` dan
 * `<repo>/<modul>/src/main/java/app/dumulbungkus` (modul urut nama). Tanpa `settings.gradle` ketemu, dipakai folder terdekat yang berisi akar.
 * Nol perubahan produksi.
 */
object AkarSumber {
    /** Properti sistem pengganti pencarian otomatis: akar-akar dipisah [File.pathSeparator]. */
    const val PROPERTI = "dumul.sumber"

    private const val RELATIF = "src/main/java/app/dumulbungkus"

    /** Satu berkas sumber beserta [akar] pemiliknya. */
    class Berkas(val akar: File, val file: File) {
        /** Jalur relatif ke [akar] dengan pemisah `/` (sama di semua OS), contoh `ui/BerkasScreen.kt`. */
        val jalur: String = file.relativeTo(akar).path.replace(File.separatorChar, '/')

        /** Folder pertama jalur (nama package), atau `root` untuk berkas yang langsung di akar. */
        val paket: String = jalur.substringBefore('/', "").ifEmpty { "root" }

        override fun toString(): String = jalur
    }

    private val ditemukan: List<File> by lazy { cari(System.getProperty(PROPERTI), File(".").canonicalFile) }

    /** Murni (bisa dites): akar dari [properti] kalau terisi, kalau tidak dicari dari [mulai] ke atas. Kosong kalau tak ada. */
    internal fun cari(properti: String?, mulai: File): List<File> {
        if (!properti.isNullOrBlank()) {
            return properti.split(File.pathSeparatorChar).filter { it.isNotBlank() }.map { File(it).absoluteFile }.filter { it.isDirectory }
        }
        val naik = generateSequence(mulai.absoluteFile) { it.parentFile }.take(8).toList()
        val repo = naik.firstOrNull { File(it, "settings.gradle.kts").isFile || File(it, "settings.gradle").isFile }
        for (basis in if (repo != null) listOf(repo) else naik) {
            val hasil = akarDi(basis)
            if (hasil.isNotEmpty()) return hasil
        }
        return emptyList()
    }

    private fun akarDi(basis: File): List<File> {
        val langsung = File(basis, RELATIF).takeIf { it.isDirectory }
        val anak = basis.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }
            .map { File(it, RELATIF) }.filter { it.isDirectory }
        return listOfNotNull(langsung) + anak
    }

    /** Semua akar sumber (urut: akar repo dulu, lalu modul menurut nama). Gagal jelas kalau tidak ada satu pun. */
    fun akarSemua(): List<File> {
        check(ditemukan.isNotEmpty()) {
            "akar sumber tidak ketemu dari ${File(".").absolutePath} (atau atur -D$PROPERTI=<akar1>${File.pathSeparator}<akar2>)"
        }
        return ditemukan
    }

    /** Akar pertama: buat test yang memang hanya mengenal satu akar. */
    fun akar(): File = akarSemua().first()

    /** Folder [sub] (kosong = akarnya sendiri) di akar pertama yang punya folder itu, atau null. */
    fun folderOrNull(sub: String = ""): File? =
        ditemukan.map { if (sub.isEmpty()) it else File(it, sub) }.firstOrNull { it.isDirectory }

    /** Sama dengan [folderOrNull] tapi gagal jelas kalau tidak ada. */
    fun folder(sub: String = ""): File = checkNotNull(folderOrNull(sub)) {
        "folder sumber '$sub' tidak ketemu dari ${File(".").absolutePath} (akar: $ditemukan)"
    }

    /** Berkas menurut jalur relatif (`ui/BerkasScreen.kt`), dicari di semua akar; gagal jelas kalau tidak ada. */
    fun berkas(jalur: String): File = checkNotNull(akarSemua().map { File(it, jalur) }.firstOrNull { it.isFile }) {
        "berkas sumber '$jalur' tidak ketemu di $ditemukan"
    }

    /** Semua `.kt` di bawah [sub] (kosong = seluruh akar) pada [akar] yang diberikan, urut jalur. Dipakai [semuaBerkas] dan test pemindai. */
    fun berkasDi(akar: List<File>, sub: String = ""): List<Berkas> = akar.flatMap { a ->
        val d = if (sub.isEmpty()) a else File(a, sub)
        d.walkTopDown().filter { it.isFile && it.extension == "kt" }.map { Berkas(a, it) }.toList()
    }.sortedBy { it.jalur }

    /** Semua `.kt` di bawah [sub] dari SEMUA akar sumber, urut jalur. */
    fun semuaBerkas(sub: String = ""): List<Berkas> = berkasDi(akarSemua(), sub)

    /** Bentuk berkas polos dari [semuaBerkas], pengganti `dir().walkTopDown().filter { it.extension == "kt" }`. */
    fun kt(sub: String = ""): Sequence<File> = semuaBerkas(sub).asSequence().map { it.file }
}
