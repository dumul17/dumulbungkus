package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Fase 0 (rencana naik kelas): penjaga keep-rule jembatan JS. R8 yang salah nama metode jembatan hanya merusak build release
 * (debug tetap jalan), jadi CI tidak menangkapnya. Yang dijaga: `proguard-rules.pro` memuat aturan umum berdasarkan anotasi
 * `@JavascriptInterface` (bukan nama kelas), sehingga kelas jembatan boleh pindah package tanpa menyentuh berkas itu.
 * `proguard-android.txt` bawaan sudah memuat aturan yang sama; yang eksplisit ini asuransi bila varian bawaan diganti.
 */
class ProguardGuardTest {
    private fun rules(): String {
        val f = listOf("proguard-rules.pro", "app/proguard-rules.pro").map { File(it) }.firstOrNull { it.isFile }
        checkNotNull(f) { "proguard-rules.pro tidak ketemu dari ${File(".").absolutePath}" }
        // komentar dibuang supaya aturan yang cuma disebut di komentar tidak dianggap ada
        return f.readLines().filterNot { it.trim().startsWith("#") }.joinToString("\n")
    }

    @Test
    fun aturanUmumJavascriptInterfaceAda() {
        val re = Regex("""-keepclassmembers\s+class\s+\*\s*\{[^}]*@android\.webkit\.JavascriptInterface\s+<methods>\s*;""")
        assertTrue("aturan umum -keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; } hilang", re.containsMatchIn(rules()))
    }
}
