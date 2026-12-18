package app.dumulbungkus.browser.sniff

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
    fun name(h: SniffHit): String =
        if (h.kind == SniffKind.FBDASH && h.title.isNotEmpty()) h.title else MediaSniffer.displayName(h.url)
}
