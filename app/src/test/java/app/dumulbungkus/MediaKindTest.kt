package app.dumulbungkus

import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.media.DashMark
import app.dumulbungkus.media.HlsMark
import app.dumulbungkus.media.MediaKind
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.205: [RemoteFile.kind] menggantikan pembacaan penanda `#hls`/`#dash=` di engine, ledger, dan alur unduh. Test ini
 * mengunci dua risiko: jenis basi sesudah `copy()` atau restore (alamat berpenanda dari riwayat/catatan dibangun lagi jadi
 * [RemoteFile]), dan titik parse lama yang tumbuh lagi.
 */
class MediaKindTest {
    private val hls = "https://x.example/v/index.m3u8#hls"
    private val dash = "https://x.example/v.mp4#dash=%7B%22a%22%3A%22%22%7D"
    private val plain = "https://x.example/v.mp4"

    private fun rf(dlink: String) = RemoteFile(path = "/v.mp4", name = "v.mp4", size = 10L, dlink = dlink)

    @Test fun kindFollowsMarkerInDlink() {
        assertEquals(MediaKind.HLS, rf(hls).kind)
        assertEquals(MediaKind.DASH, rf(dash).kind)
        assertEquals(MediaKind.PLAIN, rf(plain).kind)
        assertEquals(MediaKind.PLAIN, rf("").kind)
    }

    @Test fun unrelatedFragmentsStayPlain() {
        // penanda hanya `#hls` persis atau `#dash=` di depan; fragment lain (mis. posisi putar) bukan penanda
        assertEquals(MediaKind.PLAIN, rf("https://x.example/v.mp4#t=10").kind)
        assertEquals(MediaKind.PLAIN, rf("https://x.example/v.mp4#hlsx").kind)
        assertEquals(MediaKind.PLAIN, rf("https://x.example/v.mp4#dash").kind)
    }

    @Test fun kindAgreesWithOldMarkerReaders() {
        // perilaku lama dikunci: kind == hasil HlsMark/DashMark untuk semua bentuk alamat
        for (u in listOf(hls, dash, plain, "", "https://x.example/#t=1", "https://x.example/v#hls=1")) {
            val k = rf(u).kind
            assertEquals(u, DashMark.isMarked(u), k == MediaKind.DASH)
            assertEquals(u, HlsMark.isMarked(u), k == MediaKind.HLS)
            assertEquals(u, k != MediaKind.PLAIN, k.sizeIsEstimate)
        }
    }

    @Test fun copyKeepsKindForOtherFieldsAndRecomputesForDlink() {
        val f = rf(hls)
        // jalur yang dipakai app: ukuran terukur (MainViewModel), pindah lane (DownloadFlow/DownloadLauncher)
        assertEquals(MediaKind.HLS, f.copy(size = 99L, sizeUnknown = false).kind)
        assertEquals(MediaKind.HLS, f.copy(source = "lane-2").kind)
        // dlink diganti: jenis ikut berganti, tidak menempel pada objek lama
        assertEquals(MediaKind.PLAIN, f.copy(dlink = plain).kind)
        assertEquals(MediaKind.DASH, rf(plain).copy(dlink = dash).kind)
    }

    @Test fun markedLinkRestoredFromHistoryYieldsSameKind() {
        // riwayat/catatan Lanjutkan menyimpan alamat berpenanda; dibangun lagi (restore) jenisnya harus sama
        for (f in listOf(rf(hls), rf(dash), rf(plain))) {
            assertEquals(f.kind, rf(f.dlink).kind)
            assertEquals(f.kind, MediaKind.of(f.dlink))
        }
        assertEquals(MediaKind.HLS, rf(HlsMark.mark(plain)).kind)
        assertEquals(plain, HlsMark.plain(rf(HlsMark.mark(plain)).dlink))
    }

    @Test fun preselectUsesKind() {
        val many = listOf(rf(hls), rf(hls).copy(path = "/b.mp4"))
        assertEquals(setOf("/v.mp4"), HlsMark.preselect(many))
        assertEquals(null, HlsMark.preselect(listOf(rf(hls), rf(dash))))
    }

    /**
     * Ratchet: pembaca penanda pada [RemoteFile.dlink] hanya satu ([MediaKind.of]). `isMarked(` di `DirectExtractor` membaca
     * alamat masukan (string, belum jadi [RemoteFile]). Berkas lain tidak boleh menambah; baca [RemoteFile.kind].
     */
    @Test fun markerParsingStaysInOnePlace() {
        val dir = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.first { it.isDirectory }
        val re = Regex("(HlsMark|DashMark)\\.isMarked\\s*\\(")
        val allowed = mapOf("MediaKind.kt" to 2, "DirectExtractor.kt" to 2)
        for (f in dir.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            var n = 0
            f.forEachLine { line ->
                val t = line.trim()
                if (!(t.startsWith("*") || t.startsWith("//") || t.startsWith("/*"))) n += re.findAll(line).count()
            }
            val max = allowed[f.name] ?: 0
            assertTrue("${f.name}: $n pembaca penanda > batas $max; pakai RemoteFile.kind", n <= max)
        }
    }
}
