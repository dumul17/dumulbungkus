package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.226 (Fase 4, P4c langkah 1): `BrowserStore` (ingatan browser) tidak boleh memegang `WebView`; WebView titipan tinggal di
 * [ParkedWeb] dan hanya [BrowserActivity] yang menyentuhnya. Pagar sumber (gaya [PrefsBoundaryTest]): kalau merah, jangan
 * balikkan `WebView` ke `BrowserStore`; kalau pemakai baru butuh WebView titipan, lewatkan lewat `BrowserActivity`.
 */
class BrowserStoreBoundaryTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

    private fun code(f: File): List<String> = f.readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun kt() = dir().walkTopDown().filter { it.extension == "kt" }

    @Test fun browserStoreTidakTahuWebView() {
        assertEquals(emptyList<String>(), code(File(dir(), "browser/BrowserStore.kt")).filter { "WebView" in it || "android.webkit" in it })
    }

    @Test fun tidakAdaYangMemakaiParkedLama() {
        assertEquals(emptyList<String>(), kt().flatMap { f -> code(f).filter { "BrowserStore.parked" in it }.asSequence() }.toList())
    }

    @Test fun hanyaBrowserActivityMenyentuhWebViewTitipan() {
        val users = kt().filter { it.name != "ParkedWeb.kt" }.filter { f -> code(f).any { "ParkedWeb" in it } }.map { it.name }.sorted().toList()
        assertEquals(listOf("BrowserActivity.kt"), users)
    }
}
