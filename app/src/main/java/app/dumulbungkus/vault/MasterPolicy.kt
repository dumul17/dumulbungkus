package app.dumulbungkus.vault

/** v0.36.395 (password manager, batch 2): syarat kata sandi utama (lebih ketat dari Backup yang cukup 6). */
object MasterPolicy {
    const val MIN_LENGTH = 10

    /** Alasan kata sandi utama ditolak, atau null kalau memenuhi syarat. */
    fun problem(master: CharArray): String? =
        if (master.size < MIN_LENGTH) "Kata sandi utama minimal $MIN_LENGTH karakter" else null
}
