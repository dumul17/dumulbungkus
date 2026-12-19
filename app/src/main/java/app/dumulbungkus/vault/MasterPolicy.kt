package app.dumulbungkus.vault

/**
 * v0.36.395 (password manager, batch 2): syarat kata sandi utama (lebih ketat dari Backup yang cukup 6).
 * v0.36.397 (batch 3): [strength], meter kekuatan sederhana untuk layar buat vault. Hanya petunjuk kasar (panjang, ragam jenis karakter,
 * jumlah karakter berbeda), BUKAN penaksir entropi dan BUKAN syarat: satu-satunya syarat tetap [MIN_LENGTH].
 * v0.36.403: [MIN_LENGTH] diturunkan 10 -> 8 atas keputusan Dumul; kata sandi ekspor ikut 8 karena
 * `VaultExport.MIN_PASSWORD` memang menunjuk konstanta ini (satu kebijakan), meter tetap menilai 8-11 karakter lemah.
 */
object MasterPolicy {
    const val MIN_LENGTH = 8

    enum class Strength { TooShort, Weak, Good, Strong }

    fun strength(master: CharArray): Strength {
        if (master.size < MIN_LENGTH) return Strength.TooShort
        val classes = listOf(
            master.any { it.isLowerCase() },
            master.any { it.isUpperCase() },
            master.any { it.isDigit() },
            master.any { !it.isLetterOrDigit() },
        ).count { it }
        val distinct = master.toSet().size
        return when {
            distinct < 5 -> Strength.Weak
            master.size >= 16 && classes >= 2 -> Strength.Strong
            master.size >= 14 && classes >= 3 -> Strength.Strong
            master.size >= 12 && classes >= 2 -> Strength.Good
            else -> Strength.Weak
        }
    }

    /** Alasan kata sandi utama ditolak, atau null kalau memenuhi syarat. */
    fun problem(master: CharArray): String? =
        if (master.size < MIN_LENGTH) "Kata sandi utama minimal $MIN_LENGTH karakter" else null
}
