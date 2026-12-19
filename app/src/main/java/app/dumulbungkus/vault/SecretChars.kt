package app.dumulbungkus.vault

/**
 * v0.36.397 (password manager, batch 3): menutup kewajiban "master CharArray belum di-wipe" dari batch 2. [Vault.create]/[Vault.unlock]/
 * [Vault.changeMaster] menerima `CharArray` dan sengaja tidak menimpanya (itu milik pemanggil); pemanggil UI memberi kata sandi lewat
 * [use] sehingga salinan `CharArray` SELALU ditimpa nol sesudah dipakai, termasuk kalau blok melempar. Best-effort JVM yang jujur:
 * `String` dari kolom teks Compose tidak bisa ditimpa (tak bisa diubah, menunggu GC), jadi yang ditutup di sini hanya salinan
 * `CharArray` yang kita buat sendiri; UI mengosongkan kolom buka-kunci segera setelah submit, dan state layar lain dibuang begitu layarnya hilang, supaya `String`-nya cepat bisa dibuang.
 */
object SecretChars {
    inline fun <T> use(secret: String, block: (CharArray) -> T): T {
        val chars = secret.toCharArray()
        try {
            return block(chars)
        } finally {
            chars.fill('\u0000')
        }
    }
}
