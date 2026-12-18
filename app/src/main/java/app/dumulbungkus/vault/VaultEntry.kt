package app.dumulbungkus.vault

/**
 * v0.36.395 (password manager, batch 2): satu entri vault. [origin] null = entri tanpa situs web (mis. untuk aplikasi lain):
 * boleh disimpan, tidak pernah ikut autofill. Kalau ada, harus origin https kanonik ([VaultOrigin.of]).
 */
data class VaultEntry(
    val id: String,
    val title: String,
    val origin: String?,
    val username: String,
    val password: String,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** Alasan entri tidak sah (pesan pendek buat UI), atau null kalau sah. */
    fun problem(): String? {
        if (!ID_RE.matches(id)) return "id entri tidak sah"
        if (title.isBlank()) return "judul tidak boleh kosong"
        if (title.length > MAX_TITLE) return "judul terlalu panjang"
        if (origin != null) {
            if (origin.length > MAX_ORIGIN) return "alamat situs terlalu panjang"
            if (VaultOrigin.of(origin) != origin) return "alamat situs harus origin https yang valid"
        }
        if (username.length > MAX_USERNAME) return "nama pengguna terlalu panjang"
        if (password.isEmpty()) return "kata sandi tidak boleh kosong"
        if (password.length > MAX_PASSWORD) return "kata sandi terlalu panjang"
        if (notes.length > MAX_NOTES) return "catatan terlalu panjang"
        return null
    }

    companion object {
        const val MAX_TITLE = 200
        const val MAX_ORIGIN = 300
        const val MAX_USERNAME = 320
        const val MAX_PASSWORD = 1024
        const val MAX_NOTES = 8192
        private val ID_RE = Regex("[0-9a-f]{32}")
    }
}
