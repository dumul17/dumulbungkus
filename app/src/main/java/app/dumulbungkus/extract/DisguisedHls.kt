package app.dumulbungkus.extract

import app.dumulbungkus.adblock.UrlFast
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

/**
 * v0.36.56: playlist HLS yang disamarkan. Sebagian situs menamai playlist-nya `.css`, `.txt`, `.jpg`, atau tanpa ekstensi supaya
 * lolos dari pengintai ([MediaSniffer] hanya melihat alamat). Yang tampak jelas hanya potongan (`.ts`, `.m4s`) dan kunci (`.key`).
 *
 * Cara kerja: permintaan subresource biasa (bukan media, bukan halaman utama) dicatat sebentar di [note] (alamat + Referer saja).
 * Begitu terlihat potongan atau kunci HLS dan halaman belum punya temuan HLS, calon-calon itu dicek sekali: 128 byte awal
 * (`Range`), dan hanya yang diawali `#EXTM3U` dijadikan temuan HLS. Tidak ada balasan yang disimpan atau dijalankan.
 * Bagian murni (tanpa Android) ada di [isCandidate], [isSegmentLike], [looksLikePlaylist].
 */
object DisguisedHls {
    private const val RING = 40
    const val MAX_FOUND = 3

    private val SEGMENT_LIKE = setOf("ts", "m4s", "cmfv", "cmfa", "mts", "key")

    /** Ekstensi samaran yang mungkin berisi teks playlist. */
    private val TEXTY = setOf("", "css", "txt", "js", "json", "php", "bin", "dat", "aspx", "cgi")

    /** Samaran gambar: dicoba hanya kalau yang di atas tidak membuahkan hasil (halaman video penuh gambar kecil). */
    private val IMAGEY = setOf("jpg", "jpeg", "png", "gif", "webp", "ico")

    class Cand(val url: String, val referer: String, val image: Boolean)

    private val ring = ArrayList<Cand>()

    private fun ext(url: String): String? {
        UrlFast.rawExt(url)?.let { return it } // v0.36.113: hot path: tanpa parse HttpUrl; null = jalur penuh di bawah
        val u = url.toHttpUrlOrNull() ?: return null
        if (u.scheme != "http" && u.scheme != "https") return null
        return u.pathSegments.lastOrNull().orEmpty().substringAfterLast('.', "").lowercase(Locale.ROOT)
    }

    /** v0.36.113: ekstensi alamat (huruf kecil), null kalau bukan http(s). Dihitung sekali per permintaan, lalu dipakai [isSegmentLikeExt] dan [isCandidateExt]. */
    fun extOf(url: String): String? = ext(url)

    /** Potongan atau kunci HLS: tanda bahwa halaman ini memutar HLS. */
    fun isSegmentLike(url: String): Boolean = ext(url) in SEGMENT_LIKE

    fun isSegmentLikeExt(e: String): Boolean = e in SEGMENT_LIKE

    /** Bisa jadi playlist yang disamarkan (ekstensi samaran, atau tanpa ekstensi). */
    fun isCandidate(url: String): Boolean {
        val e = ext(url) ?: return false
        return isCandidateExt(e)
    }

    fun isCandidateExt(e: String): Boolean = e in TEXTY || e in IMAGEY

    /** Awal isi berupa playlist HLS (boleh didahului BOM atau spasi). */
    fun looksLikePlaylist(head: ByteArray): Boolean {
        var i = 0
        if (head.size >= 3 && head[0] == 0xEF.toByte() && head[1] == 0xBB.toByte() && head[2] == 0xBF.toByte()) i = 3
        while (i < head.size && (head[i] == ' '.code.toByte() || head[i] == '\n'.code.toByte() || head[i] == '\r'.code.toByte() || head[i] == '\t'.code.toByte())) i++
        val tag = "#EXTM3U".toByteArray(Charsets.US_ASCII)
        if (head.size - i < tag.size) return false
        for (k in tag.indices) if (head[i + k] != tag[k]) return false
        return true
    }

    fun note(url: String, referer: String) {
        val e = ext(url) ?: return
        note(url, referer, e)
    }

    /** v0.36.113: [e] = [extOf] alamat itu (pemanggil sudah punya, tidak parse lagi). */
    fun note(url: String, referer: String, e: String) {
        synchronized(ring) {
            ring.add(Cand(url, referer, e in IMAGEY))
            while (ring.size > RING) ring.removeAt(0)
        }
    }

    fun reset() = synchronized(ring) { ring.clear() }

    /**
     * Urutan pemeriksaan, yang lama dulu (master biasanya diminta sebelum playlist kualitas): samaran teks (paling banyak 12
     * terbaru), lalu samaran gambar (paling banyak 8 terbaru). Dua kelompok dipisah: kelompok gambar hanya jalan kalau kelompok
     * teks tidak menemukan apa-apa ([checkAll]).
     */
    fun snapshot(): Pair<List<Cand>, List<Cand>> = synchronized(ring) {
        ring.filter { !it.image }.takeLast(12) to ring.filter { it.image }.takeLast(8)
    }

    /** Satu pemeriksaan: 128 byte awal alamat [c] dengan [headers]. Memblokir (utas latar). */
    fun isPlaylist(client: OkHttpClient, c: Cand, headers: Map<String, String>): Boolean = try {
        val req = Request.Builder().url(c.url)
            .apply { for ((n, v) in headers) header(n, v) }
            .header("Accept-Encoding", "identity")
            .header("Range", "bytes=0-127")
            .build()
        client.newCall(req).execute().use { r ->
            if (r.code != 200 && r.code != 206) {
                false
            } else {
                val s = r.body?.byteStream()
                if (s == null) {
                    false
                } else {
                    val buf = ByteArray(64)
                    var n = 0
                    while (n < buf.size) {
                        val k = s.read(buf, n, buf.size - n)
                        if (k < 0) break
                        n += k
                    }
                    looksLikePlaylist(buf.copyOf(n))
                }
            }
        }
    } catch (_: Exception) {
        false
    }

    /** Periksa semua calon: kelompok teks dulu, kelompok gambar bila belum ada hasil. [onFound] dipanggil di utas latar. */
    fun checkAll(
        client: OkHttpClient,
        groups: Pair<List<Cand>, List<Cand>>,
        headersOf: (Cand) -> Map<String, String>,
        alive: () -> Boolean,
        onFound: (Cand) -> Unit,
    ) {
        var found = 0
        for (g in listOf(groups.first, groups.second)) {
            if (found > 0) break
            for (c in g) {
                if (!alive()) return
                if (isPlaylist(client, c, headersOf(c))) {
                    onFound(c)
                    if (++found >= MAX_FOUND) return
                }
            }
        }
    }
}
