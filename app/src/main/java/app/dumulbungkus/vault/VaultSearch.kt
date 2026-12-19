package app.dumulbungkus.vault

/**
 * v0.36.397 (password manager, batch 3): urutan dan pencarian daftar entri (murni). Pencarian hanya menyentuh judul, nama pengguna,
 * dan alamat situs: kata sandi dan catatan TIDAK ikut dicari, supaya mengetik di kolom cari tidak bisa dipakai menebak isi rahasia
 * dan tidak ada sorotan hasil yang membocorkannya ke layar. Semua kata yang diketik (dipisah spasi) harus cocok, huruf besar/kecil
 * diabaikan.
 */
object VaultSearch {
    /** Urut judul (abaikan besar/kecil), lalu yang terakhir diubah dulu. */
    fun sorted(entries: List<VaultEntry>): List<VaultEntry> =
        entries.sortedWith(compareBy<VaultEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenByDescending { it.updatedAt }.thenBy { it.id })

    fun filter(entries: List<VaultEntry>, query: String): List<VaultEntry> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val all = sorted(entries)
        if (words.isEmpty()) return all
        return all.filter { e ->
            val hay = listOf(e.title, e.username, e.origin ?: "").joinToString("\n").lowercase()
            words.all { it in hay }
        }
    }

    /** Alamat untuk ditampilkan: host (plus port bukan bawaan) tanpa `https://`; kosong kalau entri tanpa situs. */
    fun display(origin: String?): String = origin?.removePrefix("https://") ?: ""
}
