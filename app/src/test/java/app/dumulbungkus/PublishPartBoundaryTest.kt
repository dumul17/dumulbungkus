package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.673 (batch refactor 10, O2): pagar pemasangan publishPart/nama bebas per jalur.
 * Isi FreeName dikunci FreeNameTest di core; pagar ini mengunci jalur mana memakai
 * pintu/konteks mana, supaya rename `.part` baru yang menyalin pola lama atau
 * konteks nama tertukar (mulai 1 tempel vs mulai 2 unduhan) merah, bukan senyap.
 */
class PublishPartBoundaryTest {
    private fun hitung(berkas: String, pola: String): Int =
        Regex(pola).findAll(AkarSumber.berkas(berkas).readText()).count()

    @Test fun renamePartSatuPintuSafFinal() {
        // renameDocument hanya di pintu SafFinal + rename manual user BerkasOps
        for (berkas in AkarSumber.semuaBerkas()) {
            if ("DocumentsContract.renameDocument" in berkas.file.readText()) {
                assertEquals(
                    berkas.jalur,
                    true,
                    berkas.jalur == "download/SafFinal.kt" || berkas.jalur == "ui/BerkasOps.kt",
                )
            }
        }
        // pintu publish: simpan browser + konversi manual 2 + zip lama
        assertEquals(1, hitung("browser/sniff/SaveFolder.kt", """SafFinal\.publishPart\("""))
        assertEquals(2, hitung("ui/BerkasConvert.kt", """SafFinal\.publishPart\("""))
        assertEquals(1, hitung("download/OldZipCleanup.kt", """SafFinal\.publishPart\("""))
        // tempel salin manual: pengumuman ditunda, bukan publish langsung
        assertEquals(1, hitung("ui/BerkasClip.kt", """SafFinal\.pendingPart\("""))
        // DocumentFile: FolderSink final + FolderRemux helper, umumkan tetap pemanggil
        assertEquals(1, hitung("download/FolderSink.kt", """SafFinal\.renamePart\("""))
        assertEquals(1, hitung("download/FolderRemux.kt", """SafFinal\.renamePart\("""))
        // nama aktual penyedia satu pintu, salinan query lama habis
        assertEquals(0, hitung("ui/BerkasClip.kt", """actualPasteName"""))
        assertEquals(0, hitung("ui/BerkasConvert.kt", """private fun actualName"""))
        assertEquals(0, hitung("ui/BerkasOps.kt", """actualEntryName"""))
    }

    @Test fun tiapJalurMemakaiKonteksNamaBebasnya() {
        // konteks path: zip entri vs daftar extractor/salinan lama tidak tertukar
        assertEquals(1, hitung("download/ZipNames.kt", """FreeName\.Konteks\.PATH_ZIP"""))
        assertEquals(1, hitung("extract/DriveExtractor.kt", """FreeName\.Konteks\.PATH_LIST"""))
        assertEquals(1, hitung("extract/PixeldrainExtractor.kt", """FreeName\.Konteks\.PATH_LIST"""))
        assertEquals(2, hitung("download/ZipDownloader.kt", """FreeName\.Konteks\.PATH_LIST"""))
        // mulai 1: tempel + zip gabungan; label lama: FolderSink aside + zip lama
        assertEquals(1, hitung("ui/BerkasClip.kt", """mulai = 1"""))
        assertEquals(1, hitung("download/TargetProbe.kt", """mulai = 1"""))
        assertEquals(1, hitung("download/FolderSink.kt", """FreeName::labelLama"""))
        assertEquals(2, hitung("download/ZipDownloader.kt", """FreeName::labelLama"""))
        // batas percobaan per jalur persis lama
        assertEquals(1, hitung("download/FolderRemux.kt", """maksCek = 98"""))
        assertEquals(1, hitung("ui/BerkasConvert.kt", """maksCek = 998"""))
        assertEquals(1, hitung("ui/BerkasClip.kt", """maksCek = 999"""))
        assertEquals(1, hitung("download/FolderSink.kt", """maksCek = 998"""))
        assertEquals(1, hitung("download/FolderSink.kt", """maksCek = 999"""))
    }
}
