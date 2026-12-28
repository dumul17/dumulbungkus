package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class DataExtractionRulesTest {
    private fun appMain(): File {
        val m = AkarSumber.akarSemua().map { File(it, "../../../AndroidManifest.xml") }.firstOrNull { it.isFile }
        return checkNotNull(m) { "AndroidManifest.xml :app tidak ketemu" }.parentFile
    }

    @Test fun cadanganDanTransferDikecualikanSemuaDomain() {
        val manifest = File(appMain(), "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        assertTrue(manifest.contains("android:dataExtractionRules=\"@xml/data_extraction_rules\""))
        val rules = File(appMain(), "res/xml/data_extraction_rules.xml").readText()
        assertTrue(rules.contains("<cloud-backup>"))
        assertTrue(rules.contains("<device-transfer>"))
        for (domain in listOf("root", "file", "database", "sharedpref", "external", "device_root", "device_file", "device_database", "device_sharedpref")) {
            val exclude = "<exclude domain=\"$domain\" path=\".\" />"
            assertTrue("domain $domain harus dikecualikan dua kali", rules.split(exclude).size - 1 == 2)
        }
    }
}
