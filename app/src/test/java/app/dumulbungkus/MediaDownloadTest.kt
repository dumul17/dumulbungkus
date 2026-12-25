package app.dumulbungkus

import app.dumulbungkus.browser.sniff.MediaSniffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.101: media langsung diunduh, file lain ditanya dulu ([MediaSniffer.isMediaDownload]). */
class MediaDownloadTest {
    @Test fun mediaByUrlIsNotAsked() {
        assertTrue(MediaSniffer.isMediaDownload("https://cdn.example.com/a/clip.mp4", null, null))
        assertTrue(MediaSniffer.isMediaDownload("https://cdn.example.com/live/index.m3u8?t=1", null, null))
        assertTrue(MediaSniffer.isMediaDownload("https://cdn.example.com/song.MP3", "application/octet-stream", null))
    }

    @Test fun mediaByMimeIsNotAsked() {
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "video/mp4", null))
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "Audio/MPEG; charset=binary", null))
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "application/vnd.apple.mpegurl", null))
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "application/x-mpegURL", null))
    }

    @Test fun mediaByDispositionNameIsNotAsked() {
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/get?id=7", "application/octet-stream", "attachment; filename=\"episode 01.mkv\""))
        assertTrue(MediaSniffer.isMediaDownload("https://x.example.com/get?id=7", null, "attachment; filename*=UTF-8''lagu%20baru.m4a"))
    }

    @Test fun otherFilesAreAsked() {
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/app.apk", "application/vnd.android.package-archive", null))
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "application/octet-stream", "attachment; filename=\"setup.apk\""))
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "application/zip", null))
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/laporan.pdf", "application/pdf", null))
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/dl?id=1", "application/octet-stream", null))
        // .ts bisa TypeScript atau serpihan HLS: hanya MIME yang menentukan
        assertFalse(MediaSniffer.isMediaDownload("https://x.example.com/main.ts", "application/octet-stream", "attachment; filename=\"main.ts\""))
    }

    @Test fun torrentDownloadDikenaliDariMimeNamaDanPath() {
        assertTrue(MediaSniffer.isTorrentDownload("https://x.example.com/dl?id=1", "application/x-bittorrent", null))
        assertTrue(MediaSniffer.isTorrentDownload("https://x.example.com/dl?id=1", "Application/X-BitTorrent; charset=binary", null))
        assertTrue(MediaSniffer.isTorrentDownload("https://x.example.com/dl?id=1", null, "attachment; filename=\"film.torrent\""))
        assertTrue(MediaSniffer.isTorrentDownload("https://x.example.com/film.TORRENT?dl=1", "application/octet-stream", null))
        assertFalse(MediaSniffer.isTorrentDownload("https://x.example.com/unduh?file=film.torrent", "application/octet-stream", null))
        assertFalse(MediaSniffer.isTorrentDownload("https://x.example.com/film.torrent.zip", "application/zip", null))
        assertFalse(MediaSniffer.isTorrentDownload("https://x.example.com/film.mp4", "video/mp4", null))
    }

    @Test fun dispositionName() {
        assertEquals("a b.zip", MediaSniffer.dispositionName("attachment; filename=\"a b.zip\""))
        assertEquals("a.zip", MediaSniffer.dispositionName("attachment; filename=a.zip; size=3"))
        assertEquals("lagu baru.m4a", MediaSniffer.dispositionName("attachment; filename*=UTF-8''lagu%20baru.m4a; filename=\"x.bin\""))
        assertEquals("passwd", MediaSniffer.dispositionName("attachment; filename=\"../../etc/passwd\""))
        assertNull(MediaSniffer.dispositionName("attachment"))
        assertNull(MediaSniffer.dispositionName(null))
    }
}
