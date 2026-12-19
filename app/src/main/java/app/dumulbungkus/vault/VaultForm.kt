package app.dumulbungkus.vault

/**
 * v0.36.397 (password manager, batch 3): validasi dan normalisasi isian form entri vault, murni dan bisa diuji di JVM. UI hanya
 * menampilkan hasilnya; keputusan sah/tidak ada di sini. Aturan:
 * - judul: dipangkas, tidak boleh kosong;
 * - alamat situs: kosong = entri tanpa situs web (tidak pernah ikut autofill). Terisi tanpa skema (`github.com`) dilengkapi `https://`;
 *   sisanya HARUS lolos [VaultOrigin.of] (https kanonik), jadi `http://...` ditolak, bukan diam-diam dinaikkan ke https;
 * - nama pengguna: dipangkas; kata sandi: TIDAK dipangkas atau diubah sama sekali (spasi di ujung bisa bagian dari sandi), hanya tidak boleh kosong;
 * - semua batas panjang mengikuti [VaultEntry]. [Vault.add]/[Vault.update] tetap memeriksa ulang lewat [VaultEntry.problem].
 */
object VaultForm {
    enum class Field { Title, Origin, Username, Password, Notes }

    class Fields(val title: String, val origin: String?, val username: String, val password: String, val notes: String)

    sealed class Result {
        class Ok(val fields: Fields) : Result()
        class Bad(val field: Field, val message: String) : Result()
    }

    fun validate(title: String, originRaw: String, username: String, password: String, notes: String): Result {
        val t = title.trim()
        if (t.isEmpty()) return Result.Bad(Field.Title, "Judul tidak boleh kosong")
        if (t.length > VaultEntry.MAX_TITLE) return Result.Bad(Field.Title, "Judul terlalu panjang")
        val origin = normalizeOrigin(originRaw)
        if (origin is OriginResult.Bad) return Result.Bad(Field.Origin, origin.message)
        val u = username.trim()
        if (u.length > VaultEntry.MAX_USERNAME) return Result.Bad(Field.Username, "Nama pengguna terlalu panjang")
        if (password.isEmpty()) return Result.Bad(Field.Password, "Kata sandi tidak boleh kosong")
        if (password.length > VaultEntry.MAX_PASSWORD) return Result.Bad(Field.Password, "Kata sandi terlalu panjang")
        if (notes.length > VaultEntry.MAX_NOTES) return Result.Bad(Field.Notes, "Catatan terlalu panjang")
        val o = (origin as OriginResult.Ok).origin
        return Result.Ok(Fields(t, o, u, password, notes))
    }

    sealed class OriginResult {
        class Ok(val origin: String?) : OriginResult()
        class Bad(val message: String) : OriginResult()
    }

    /** Kosong -> `Ok(null)`; selain itu origin https kanonik atau `Bad`. */
    fun normalizeOrigin(raw: String): OriginResult {
        val t = raw.trim()
        if (t.isEmpty()) return OriginResult.Ok(null)
        if (t.length > VaultEntry.MAX_ORIGIN) return OriginResult.Bad("Alamat situs terlalu panjang")
        val withScheme = if (t.contains("://")) t else "https://$t"
        val o = VaultOrigin.of(withScheme)
            ?: return OriginResult.Bad("Alamat situs harus https dan valid (contoh: https://contoh.com). http, IP v6, dan titik di ujung host tidak diterima")
        if (o.length > VaultEntry.MAX_ORIGIN) return OriginResult.Bad("Alamat situs terlalu panjang")
        return OriginResult.Ok(o)
    }
}
