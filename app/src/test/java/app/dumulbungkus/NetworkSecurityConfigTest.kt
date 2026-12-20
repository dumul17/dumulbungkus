package app.dumulbungkus

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/**
 * v0.36.443: HTTP polos hanya boleh ke perangkat ini sendiri (localhost, 127.0.0.1), dikunci dari teks `network_security_config.xml`.
 * Kalau merah karena ada host baru: itu melebarkan jangkauan HTTP polos seluruh app (browser mini, unduhan, ekstraktor), jadi
 * putuskan dulu apakah memang perlu sebelum mengubah daftar di sini.
 */
class NetworkSecurityConfigTest {
    private fun appMain(): File {
        val m = AkarSumber.akarSemua().map { File(it, "../../../AndroidManifest.xml") }.firstOrNull { it.isFile }
        return checkNotNull(m) { "AndroidManifest.xml :app tidak ketemu" }.parentFile
    }

    private fun config(): Element {
        val f = File(appMain(), "res/xml/network_security_config.xml")
        assertTrue("network_security_config.xml tidak ada", f.isFile)
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(f).documentElement
    }

    private fun anak(e: Element, nama: String): List<Element> =
        (0 until e.childNodes.length).map { e.childNodes.item(it) }.filterIsInstance<Element>().filter { it.tagName == nama }

    @Test fun manifestMemasangConfig() {
        val m = File(appMain(), "AndroidManifest.xml").readText()
        assertTrue("android:networkSecurityConfig belum dipasang", "android:networkSecurityConfig=\"@xml/network_security_config\"" in m)
    }

    @Test fun bawaanTetapMelarangHttpPolos() {
        val base = anak(config(), "base-config")
        assertEquals(1, base.size)
        assertEquals("false", base[0].getAttribute("cleartextTrafficPermitted"))
    }

    @Test fun httpPolosHanyaUntukPerangkatSendiri() {
        val boleh = anak(config(), "domain-config").filter { it.getAttribute("cleartextTrafficPermitted") == "true" }
        val host = boleh.flatMap { dc ->
            anak(dc, "domain").map { d ->
                assertEquals("subdomain tidak boleh ikut: ${d.textContent}", "false", d.getAttribute("includeSubdomains"))
                d.textContent.trim()
            }
        }
        assertEquals(setOf("localhost", "127.0.0.1"), host.toSet())
        assertEquals("host dobel", host.size, host.toSet().size)
    }

    @Test fun tidakAdaPelonggaranLain() {
        val teks = File(appMain(), "res/xml/network_security_config.xml").readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
        assertEquals("cleartext true hanya boleh di satu domain-config", 1, Regex("cleartextTrafficPermitted=\"true\"").findAll(teks).count())
        assertTrue("debug-overrides tidak boleh ada", "debug-overrides" !in teks)
        assertTrue("jangkar kepercayaan tambahan tidak boleh ada", "trust-anchors" !in teks)
    }
}
