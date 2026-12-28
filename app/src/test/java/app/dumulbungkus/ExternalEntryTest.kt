package app.dumulbungkus

import app.dumulbungkus.core.ExternalEntry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.671 (batch refactor 8): matriks ExternalEntry per pintu. Extra TeraBox tidak dialihkan,
 * recreate CREATE tidak membuka intent lama, extra menang atas data di pintu browser.
 */
class ExternalEntryTest {
    private val view = ExternalEntry.ACTION_VIEW
    private val tera = "https://terabox.com/s/1AbC_d-9"

    private fun hasil(
        pintu: ExternalEntry.Pintu,
        action: String? = view,
        data: String? = null,
        extra: String? = null,
        forceNormal: Boolean = false,
        recreate: Boolean = false,
    ): String = when (val h = ExternalEntry.decide(pintu, action, data, extra, forceNormal, recreate)) {
        is ExternalEntry.Hasil.Alihkan -> "alih ${h.url}"
        is ExternalEntry.Hasil.Buka -> "buka ${h.url} ${h.forceNormal}"
        ExternalEntry.Hasil.Abaikan -> "abaikan"
    }

    @Test fun alihHanyaDataViewTeraBoxBerbagi() {
        assertEquals("alih $tera", hasil(ExternalEntry.Pintu.ALIH, data = tera))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.ALIH, extra = tera)) // widget tidak dialihkan
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.ALIH, data = "https://terabox.com/"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.ALIH, data = "https://example.com/"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.ALIH, action = null, data = tera))
        // recreate tidak mematikan pengalihan: pintu ini memang tidak membaca recreate
        assertEquals("alih $tera", hasil(ExternalEntry.Pintu.ALIH, data = tera, recreate = true))
    }

    @Test fun createRecreateTidakMembukaIntentLama() {
        assertEquals("buka https://a.com false", hasil(ExternalEntry.Pintu.CREATE, data = "https://a.com"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.CREATE, data = "https://a.com", recreate = true))
        assertEquals("buka https://widget.id true",
            hasil(ExternalEntry.Pintu.CREATE, data = "https://lain.id", extra = "https://widget.id", forceNormal = true))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.CREATE, data = "javascript:alert(1)"))
    }

    @Test fun newIntentExtraMenangDataHanyaView() {
        assertEquals("buka https://widget.id false",
            hasil(ExternalEntry.Pintu.NEW_INTENT, action = null, extra = "https://widget.id"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.NEW_INTENT, action = null, data = "https://a.com"))
        assertEquals("buka https://a.com false",
            hasil(ExternalEntry.Pintu.NEW_INTENT, data = "https://a.com", extra = "bukan alamat"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.NEW_INTENT, data = "intent://x#Intent;scheme=https;end"))
        assertEquals("abaikan", hasil(ExternalEntry.Pintu.NEW_INTENT))
    }

    /** Pelajaran 670: jalur mana memakai pintu mana ikut dikunci, bukan cuma isi gerbangnya. */
    @Test fun tiapJalurMemakaiPintunya() {
        val src = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        for (p in listOf("ALIH", "CREATE", "NEW_INTENT")) {
            assertEquals(p, 1, Regex("""ExternalEntry\.Pintu\.$p\b""").findAll(src).count())
        }
    }
}
