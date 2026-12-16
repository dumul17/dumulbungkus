package app.dumulbungkus

import app.dumulbungkus.extract.RemoteFile
import app.dumulbungkus.media.FileKind
import app.dumulbungkus.media.MediaKind
import app.dumulbungkus.media.fileKind
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.206: `RemoteFile.kind` (anggota, [MediaKind]) dan jenis menurut ekstensi ([RemoteFile.fileKind], [FileKind]) harus
 * tetap dua hal terpisah. Dulu extension bernama `kind` tertutup anggota baru dan build pecah.
 */
class FileKindTest {
    private fun rf(name: String, dlink: String) = RemoteFile(path = "/$name", name = name, size = 10L, dlink = dlink)

    @Test fun fileKindFollowsExtensionNotMarker() {
        val f = rf("v.mp4", "https://x.example/v.mp4#hls")
        assertEquals(FileKind.VIDEO, f.fileKind)
        assertEquals(MediaKind.HLS, f.kind)
        assertEquals(FileKind.PHOTO, rf("a.png", "https://x.example/a.png").fileKind)
        assertEquals(null, rf("data.bin", "https://x.example/data.bin").fileKind)
    }
}
