package app.dumulbungkus.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.132: trek suara/subtitle terpisah di playlist master dan penyambung potongan WebVTT. */
class HlsRenditionTest {
    private val master = """
        #EXTM3U
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en",URI="audio/en/index.m3u8"
        #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Muxed",LANGUAGE="id"
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Indonesia",LANGUAGE="id",URI="subs/id/index.m3u8"
        #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="subs",NAME="Indonesia",LANGUAGE="id",URI="subs/id/index.m3u8"
        #EXT-X-MEDIA:TYPE=CLOSED-CAPTIONS,GROUP-ID="cc",NAME="CC",INSTREAM-ID="CC1"
        #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,AUDIO="aud",SUBTITLES="subs"
        v720/index.m3u8
    """.trimIndent()

    @Test fun renditionsKeepOnlyTracksWithOwnPlaylist() {
        val r = HlsParser.parseRenditions(master, "https://cdn.example/v/master.m3u8")
        assertEquals(2, r.size) // tanpa URI, CLOSED-CAPTIONS, dan alamat kembar tidak ikut
        assertEquals("AUDIO", r[0].type)
        assertEquals("https://cdn.example/v/audio/en/index.m3u8", r[0].url)
        assertEquals("English", r[0].title())
        assertEquals("SUBTITLES", r[1].type)
        assertEquals("https://cdn.example/v/subs/id/index.m3u8", r[1].url)
    }

    @Test fun twoLanguagesSharingOneUrlAreBothKept() {
        // v0.36.169 (audit #6): dulu dedup per alamat saja, jadi bahasa kedua hilang dari pilihan
        val r = HlsParser.parseRenditions(
            "#EXTM3U\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Indonesia\",LANGUAGE=\"id\",URI=\"a.m3u8\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"a\",NAME=\"Melayu\",LANGUAGE=\"ms\",URI=\"a.m3u8\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"b\",NAME=\"Indonesia\",LANGUAGE=\"id\",URI=\"a.m3u8\"\n" + // kelompok lain mengulang trek yang sama
                "#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO=\"a\"\nv.m3u8\n#EXT-X-STREAM-INF:BANDWIDTH=2,AUDIO=\"b\"\nw.m3u8",
            "https://x/m.m3u8",
        )
        assertEquals(listOf("Indonesia", "Melayu"), r.map { it.title() })
    }

    @Test fun lowercaseAttributeNamesAreRecognised() {
        val r = HlsParser.parseRenditions(
            "#EXTM3U\n#EXT-X-MEDIA:type=AUDIO,group-id=\"a\",name=\"Eng\",language=\"en\",uri=\"e.m3u8\"",
            "https://x/m.m3u8",
        )
        assertEquals("Eng", r.single().title())
        assertEquals("https://x/e.m3u8", r.single().url)
    }

    @Test fun orphanTracksAreDroppedOnlyWhenTheTypeIsReferenced() {
        val withRefs = HlsParser.parseRenditions(
            "#EXTM3U\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"used\",NAME=\"Dipakai\",URI=\"u.m3u8\"\n" +
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"orphan\",NAME=\"Yatim\",URI=\"o.m3u8\"\n" +
                "#EXT-X-STREAM-INF:BANDWIDTH=1,AUDIO=\"used\"\nv.m3u8",
            "https://x/m.m3u8",
        )
        assertEquals(listOf("Dipakai"), withRefs.map { it.title() })
        // tidak ada kualitas yang merujuk kelompok subtitle: subtitle dibiarkan (jangan menyaring tanpa dasar)
        val subsKept = HlsParser.parseRenditions(
            "#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"s\",NAME=\"Id\",URI=\"s.m3u8\"\n#EXT-X-STREAM-INF:BANDWIDTH=1\nv.m3u8",
            "https://x/m.m3u8",
        )
        assertEquals(1, subsKept.size)
    }

    @Test fun titleFallsBackToLanguage() {
        val r = HlsParser.parseRenditions(
            "#EXTM3U\n#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"s\",LANGUAGE=\"fr\",URI=\"fr.m3u8\"",
            "https://x/m.m3u8",
        )
        assertEquals("fr", r.single().title())
    }

    @Test fun subtitlePlaylistIsNoLongerAProblem() {
        val text = "#EXTM3U\n#EXT-X-TARGETDURATION:10\n#EXTINF:10,\nseg0.vtt\n#EXTINF:10,\nseg1.vtt\n#EXT-X-ENDLIST"
        val m = HlsParser.parseMedia(text, "https://x/subs/index.m3u8")
        assertNull(m.problem)
        assertEquals("vtt", m.ext)
        assertEquals(2, m.units.size)
    }

    @Test fun mergeKeepsFirstHeaderOnly() {
        val a = "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000\n\n00:00:01.000 --> 00:00:02.000\nHalo\n"
        val b = "WEBVTT\nX-TIMESTAMP-MAP=MPEGTS:900000,LOCAL:00:00:00.000\n\n00:00:11.000 --> 00:00:12.000\nDunia\n"
        val out = String(HlsVtt.merge(listOf(a.toByteArray(), b.toByteArray())))
        assertEquals(1, Regex("WEBVTT").findAll(out).count())
        assertEquals(1, Regex("X-TIMESTAMP-MAP").findAll(out).count())
        assertTrue(out.startsWith("WEBVTT"))
        assertTrue(out.indexOf("Halo") < out.indexOf("Dunia"))
    }

    @Test fun mergeDropsCueRepeatedAcrossBoundary() {
        val cue = "00:00:09.000 --> 00:00:11.000\nMelintas batas"
        val a = "WEBVTT\n\n$cue\n"
        val b = "WEBVTT\n\n$cue\n\n00:00:12.000 --> 00:00:13.000\nBaru\n"
        val out = String(HlsVtt.merge(listOf(a.toByteArray(), b.toByteArray())))
        assertEquals(1, Regex("Melintas batas").findAll(out).count())
        assertTrue(out.contains("Baru"))
    }

    @Test fun mergeKeepsSameCueFarApartButDropsBoundaryRepeat() {
        // v0.36.169 (audit #6): dedup hanya terhadap potongan sebelumnya, bukan seluruh berkas
        val same = "00:00:01.000 --> 00:00:02.000\nYa."
        val a = "WEBVTT\n\n$same\n"
        val b = "WEBVTT\n\n00:00:03.000 --> 00:00:04.000\nTengah\n"
        val c = "WEBVTT\n\n$same\n"
        val out = String(HlsVtt.merge(listOf(a.toByteArray(), b.toByteArray(), c.toByteArray())))
        assertEquals(2, Regex("Ya\\.").findAll(out).count())
    }

    @Test fun mergeLongCueAcrossThreeSegmentsAppearsOnce() {
        val cue = "00:00:09.000 --> 00:00:31.000\nPanjang sekali"
        val p = "WEBVTT\n\n$cue\n".toByteArray()
        val out = String(HlsVtt.merge(listOf(p, p, p)))
        assertEquals(1, Regex("Panjang sekali").findAll(out).count())
    }

    @Test fun stripHeaderHandlesLeadingBlankAndHeaderGluedToCue() {
        assertEquals("00:00:01.000 --> 00:00:02.000\nA", HlsVtt.stripHeader("\n\nWEBVTT\n\n00:00:01.000 --> 00:00:02.000\nA"))
        // header langsung disusul cue tanpa baris kosong: cue-nya tidak ikut terbuang
        assertEquals("00:00:01.000 --> 00:00:02.000\nA", HlsVtt.stripHeader("WEBVTT\n00:00:01.000 --> 00:00:02.000\nA"))
        assertEquals("", HlsVtt.stripHeader("WEBVTT"))
        val out = String(HlsVtt.merge(listOf("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nA\n".toByteArray(), "\nWEBVTT\n\n00:00:03.000 --> 00:00:04.000\nB\n".toByteArray())))
        assertEquals(1, Regex("WEBVTT").findAll(out).count())
    }

    @Test fun mergeHandlesCrlfAndMissingHeader() {
        val a = "WEBVTT\r\n\r\n00:00:01.000 --> 00:00:02.000\r\nA\r\n"
        val b = "00:00:03.000 --> 00:00:04.000\nB\n" // potongan tanpa header: dipakai apa adanya
        val out = String(HlsVtt.merge(listOf(a.toByteArray(), b.toByteArray())))
        assertTrue(!out.contains('\r'))
        assertTrue(out.contains("A") && out.contains("B"))
    }

    @Test fun mergeAddsHeaderWhenFirstPartIsEmpty() {
        val out = String(HlsVtt.merge(listOf(ByteArray(0), "WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nX\n".toByteArray())))
        assertTrue(out.startsWith("WEBVTT"))
        assertTrue(out.contains("X"))
    }

    @Test fun mergeIsDeterministicForResume() {
        val parts = listOf("WEBVTT\n\n00:00:01.000 --> 00:00:02.000\nA\n".toByteArray(), "WEBVTT\n\n00:00:03.000 --> 00:00:04.000\nB\n".toByteArray())
        assertTrue(HlsVtt.merge(parts).contentEquals(HlsVtt.merge(parts)))
    }

    // v0.36.157 (audit #4): ekstensi segmen apa adanya dipakai Cek untuk menolak subtitle yang segmennya bukan WebVTT
    @Test fun segExtReportsRawExtension() {
        // ENDLIST sesudah segmen: sejak v0.36.641 segmen sesudah ENDLIST adalah problem, bukan unit
        fun media(seg: String) = HlsParser.parseMedia("#EXTM3U\n#EXTINF:6,\n$seg\n#EXT-X-ENDLIST\n", "https://cdn.example/s/index.m3u8")
        assertEquals("ts", media("a.ts").segExt)
        assertEquals("vtt", media("a.vtt").segExt)
        assertEquals("vtt", media("a.vtt").ext)
        assertEquals("", media("a").segExt) // tanpa ekstensi: ext jatuh ke ts, segExt kosong
        assertEquals("ts", media("a").ext)
        assertEquals("mp4", media("a.m4s").ext)
        assertEquals("m4s", media("a.m4s").segExt)
    }
}
