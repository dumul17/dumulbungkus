package app.dumulbungkus

import app.dumulbungkus.core.ThemePalette
import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.760: overlay XML stok OG 447 tidak boleh menyimpang dari token paletnya. */
class OverlayOg447Test {
    private fun mainDir(): java.io.File {
        var d = AkarSumber.berkas("browser/BrowserActivity.kt")
        repeat(5) { d = d.parentFile!! }
        return d
    }

    @Test fun warnaUtamaSamaDenganPalet() {
        val xml = mainDir().resolve("res/values/themes.xml").readText()
        val blok = xml.substringAfter("ThemeOverlay.DumulBungkus.Og447").substringBefore("</style>")
        val p = ThemePalette.Og447
        for ((nama, warna) in listOf(
            "colorPrimary" to p.primary, "colorOnPrimary" to p.onPrimary, "colorSurface" to p.surface,
            "colorOnSurface" to p.onSurface, "colorSurfaceVariant" to p.surfaceVariant,
        )) {
            val hex = "#%06X".format(warna and 0xFFFFFF)
            assertEquals(nama, hex, blok.substringAfter("\"$nama\">").substringBefore("<"))
        }
    }
}
