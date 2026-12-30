package app.dumulbungkus

import app.dumulbungkus.browser.tab.FbTrack
import app.dumulbungkus.browser.sniff.HitNames
import app.dumulbungkus.browser.tab.SniffHit
import app.dumulbungkus.browser.sniff.SniffKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.251: penamaan temuan dan pemasangan trek suara dikunci, supaya pemindahan dari BrowserActivity tidak mengubah hasilnya. */
class HitNamesTest {
    @Test fun judulMembuangEmbelEmbelFacebook() {
        assertEquals("Resep nasi (720p)", HitNames.fbTitle("Resep nasi | Facebook", "720p"))
        assertEquals("Resep nasi (360p)", HitNames.fbTitle("  Resep nasi - Facebook ", "360p"))
        assertEquals("Resep nasi (HD)", HitNames.fbTitle("Resep nasi", "HD"))
    }

    @Test fun judulKosongJadiFacebook() {
        assertEquals("Facebook (720p)", HitNames.fbTitle("", "720p"))
        assertEquals("Facebook (720p)", HitNames.fbTitle("| Facebook", "720p"))
    }

    @Test fun suaraDipilihYangUrutanTerlihatnyaPalingDekat() {
        val tracks = listOf(
            FbTrack("a1", "https://x/a1", true, "audio", 1),
            FbTrack("v1", "https://x/v1", false, "720p", 2),
            FbTrack("v2", "https://x/v2", false, "360p", 5),
            FbTrack("a2", "https://x/a2", true, "audio", 6),
        )
        assertEquals("https://x/a1", HitNames.audioFor(tracks, SniffHit("https://x/v1", SniffKind.FBDASH, "", "v1", 1)))
        assertEquals("https://x/a2", HitNames.audioFor(tracks, SniffHit("https://x/v2", SniffKind.FBDASH, "", "v2", 2)))
    }

    @Test fun tanpaSuaraAtauTrekTakDikenalNull() {
        val onlyVideo = listOf(FbTrack("v1", "https://x/v1", false, "720p", 1))
        assertNull(HitNames.audioFor(onlyVideo, SniffHit("https://x/v1", SniffKind.FBDASH, "", "v1", 1)))
        assertNull(HitNames.audioFor(emptyList(), SniffHit("https://x/z", SniffKind.FBDASH, "", "z", 1)))
    }

    @Test fun namaTemuanFbdashPakaiJudulSelainItuUjungAlamat() {
        val fb = SniffHit("https://video.fbcdn.net/o1/v/t2/f2/m69/abc.mp4", SniffKind.FBDASH, "", "k", 1)
        assertEquals("abc.mp4", HitNames.name(fb)) // judul kosong: ujung alamat
        fb.title = "Resep nasi (720p)"
        assertEquals("Resep nasi (720p)", HitNames.name(fb))
        val other = SniffHit("https://cdn.example.com/a/film%20satu.mp4", SniffKind.values().first { it != SniffKind.FBDASH }, "", "k2", 2)
        other.title = "diabaikan"
        assertEquals("film satu.mp4", HitNames.name(other))
    }

    /** v0.36.765 */
    @Test fun namaDariJudulHalaman() {
        val hls = SniffHit("https://x/index.m3u8", SniffKind.HLS, "", "k", 1).apply { pageTitle = "Judul"; quality = "720p" }
        assertEquals("VIDEO 720p · Judul", HitNames.row(hls))
        val file = SniffHit("https://x/lagu%20satu.mp3", SniffKind.AUDIO, "", "a", 2).apply { pageTitle = "Judul" }
        assertEquals("AUDIO · lagu satu.mp3", HitNames.row(file))
        val link = app.dumulbungkus.core.MediaName.mark("https://x/index.mp4", "Judul (720p)")
        assertEquals("Judul (720p).mp4", app.dumulbungkus.core.MediaName.apply(link, "index.mp4"))
        val marked = app.dumulbungkus.core.HlsMark.mark("https://x/v.m3u8", "Judul (720p)")
        assertEquals(true, app.dumulbungkus.core.HlsMark.isMarked(marked))
        assertEquals("Judul (720p)", app.dumulbungkus.core.MediaName.ofHls(marked))
    }
}
