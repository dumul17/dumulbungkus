package app.dumulbungkus.core

/** Daftar [LinkSource] yang dikenal (versi murni, tanpa Context). Sumber baru didaftarkan di sini dan di [Extractors]. */
object Sources {
    /** Sumber bawaan: untuk data lama (sebelum ada `source`) dan cadangan kalau link tidak dikenali. */
    const val DEFAULT_ID = DEFAULT_SOURCE_ID

    // DirectSource menerima alamat http(s) apa saja (v0.35.110), jadi HARUS paling akhir: sumber yang lebih khusus menang dulu
    // v0.36.5: jalur tambahan link langsung ditaruh di belakang (tidak menerima link, hanya dipilih lewat RemoteFile.source)
    val all: List<LinkSource> = listOf(TeraBoxSource, DriveSource, PixeldrainSource, DirectSource) + DirectLaneSet.extra

    fun forUrl(url: String): LinkSource? = all.firstOrNull { it.canHandle(url) }

    fun byId(id: String): LinkSource? = all.firstOrNull { it.id == id }

    /** [LinkSource.id] untuk [link] (boleh teks bebas yang memuat link); tidak dikenali = [DEFAULT_ID]. */
    fun idOf(link: String): String = forUrl(clean(link))?.id ?: DEFAULT_ID

    /** Kunci pembanding link; link yang tidak dikenali dihitung seperti dulu (kunci TeraBox), jadi perilakunya tetap. */
    fun keyOf(link: String): String {
        val c = clean(link)
        return (forUrl(c) ?: TeraBoxSource).keyOf(c)
    }

    /** Link ini butuh login? Kosong atau tidak dikenali = ya (sumber bawaan), supaya ikon login tidak hilang tanpa sebab. */
    fun needsLogin(link: String): Boolean = forUrl(clean(link))?.needsLogin ?: true

    private fun clean(link: String): String = (LinkFinder.find(link) ?: link).trim()
}
