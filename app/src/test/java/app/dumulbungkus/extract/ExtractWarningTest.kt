package app.dumulbungkus.extract

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.683: truncasi/gagal sebagian Drive, TeraBox (native + web), Pixeldrain wajib sampai peringatan
 * ShareInfo dan ditampilkan kepala hasil, bukan hanya debug yang tidak ditampilkan.
 */
class ExtractWarningTest {
    private fun src(paket: String, nama: String): String =
        File(checkNotNull(AkarSumber.folderOrNull(paket)), nama).readText()

    private fun posisi(teks: String, penanda: String): Int {
        val i = teks.indexOf(penanda)
        assertTrue("hilang: $penanda", i >= 0)
        return i
    }

    @Test fun tigaExtractorDanJalurWebMemperingatkan() {
        val drive = src("extract", "DriveExtractor.kt")
        posisi(drive, "warnings = ShareInfo.warningsOf(")
        posisi(drive, "ShareInfo.Warning.Kind.FOLDER_FAILED, crawl.errors")
        posisi(drive, "ShareInfo.Warning.Kind.NATIVE, crawl.natives")
        posisi(drive, "val cut = body?.source()?.request(BODY_PARSE_MAX + 1L) == true")
        posisi(drive, "bodyTruncated = cut")

        val tera = src("extract", "TeraBoxExtractor.kt")
        posisi(tera, "warnings = ShareInfo.warningsOf(")
        posisi(tera, "ShareInfo.Warning.Kind.FOLDER_FAILED, stats.folderFailed")
        posisi(tera, "ShareInfo.Warning.Kind.SKIPPED, stats.skippedDirs")
        posisi(tera, "ShareInfo.Warning.Kind.NO_LINK, stats.noDlink")
        assertTrue("folder berulang bukan isi hilang", "stats.skippedDirs++" in tera)

        val pixel = src("extract", "PixeldrainExtractor.kt")
        posisi(pixel, "warnings = ShareInfo.warningsOf(")
        posisi(pixel, "ShareInfo.Warning.Kind.TRUNCATED, arr.length() - count")
        posisi(pixel, "ShareInfo.Warning.Kind.BLOCKED, blocked")
        posisi(pixel, "if (e == null) { skipped++; continue }")

        val web = src("extract", "WebFetchActivity.kt")
        posisi(web, "warnings = parseWebWarnings(o)")
        posisi(web, "warnDir: dirErrors.length, warnNoLink: stats.nodl, warnPage: stats.pageBad")
        posisi(web, "stats.pageBad++")
        val headless = src("extract", "HeadlessFetch.kt")
        posisi(headless, "warnings = parseWebWarnings(o)")

        val header = src("ui", "ResultHeader.kt")
        posisi(header, "WarningLines(warnings)")
        posisi(header, "R.string.share_warn_title")
        val unduh = src("ui", "UnduhScreen.kt")
        posisi(unduh, "warnings = chk.info?.warnings.orEmpty()")
    }
}
