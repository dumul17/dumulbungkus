package app.dumulbungkus.browser.sniff

import app.dumulbungkus.core.MediaName
import app.dumulbungkus.browser.tab.FbTrack
import app.dumulbungkus.browser.tab.SniffHit

/**
 * v0.36.251 (pecah BrowserActivity, langkah 2): penamaan dan pemasangan temuan sniffer, dipindah dari [BrowserActivity]
 * jadi fungsi murni (tanpa WebView) supaya bisa dites. Perilaku tidak berubah.
 */
object HitNames {
    /** Judul halaman tanpa embel-embel situs, ditambah kualitas: "Judul (720p)". Dipakai di daftar dan sebagai nama file. */
    fun fbTitle(pageTitle: String, label: String): String {
        val page = pageTitle.trim()
            .removeSuffix("| Facebook").removeSuffix("- Facebook").trim()
            .ifEmpty { "Facebook" }
        return "$page ($label)"
    }

    /** Trek suara yang paling dekat urutan terlihatnya dengan trek video [h], atau null (belum terlihat atau video tanpa suara). */
    fun audioFor(tracks: List<FbTrack>, h: SniffHit): String? {
        val v = tracks.firstOrNull { !it.audio && it.key == h.key } ?: return null
        return tracks.filter { it.audio }.minByOrNull { Math.abs(it.seq - v.seq) }?.url
    }

    /** Nama temuan untuk daftar dan spanduk: judul untuk FBDASH, selain itu ujung alamatnya. */
    fun name(h: SniffHit): String = when {
        h.kind == SniffKind.FBDASH && h.title.isNotEmpty() -> h.title
        usesTitle(h) -> h.pageTitle
        else -> MediaSniffer.displayName(h.url)
    }

    /** v0.36.765: HLS selalu pakai judul halaman; file biasa hanya kalau nama dari alamatnya tidak bercerita. */
    fun usesTitle(h: SniffHit): Boolean =
        h.pageTitle.isNotEmpty() && (h.kind == SniffKind.HLS || (h.kind.direct && h.kind != SniffKind.FBDASH && MediaName.generic(MediaSniffer.displayName(h.url))))

    /** Baris atas daftar Temuan: jenis (VIDEO/AUDIO) dan resolusi di depan, lalu nama. */
    fun row(h: SniffHit): String {
        val kind = if (h.kind == SniffKind.AUDIO) "AUDIO" else "VIDEO"
        val q = if (h.quality.isEmpty()) "" else " ${h.quality}"
        return "$kind$q · ${name(h)}"
    }
}
