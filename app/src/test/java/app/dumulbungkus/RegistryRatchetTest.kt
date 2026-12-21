package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.183 (Fase 1e): ratchet pemasang skrip/jembatan WebView. Membaca sumber `src/main` dan menghitung panggilan (baris komentar
 * tidak dihitung). Jumlah per berkas boleh TURUN, tidak boleh naik, dan berkas baru tidak boleh muncul: kalau test ini merah, pasang
 * lewat [ScriptRegistry] (skrip awal dokumen, jembatan) atau, untuk `evaluateJavascript`, tambahkan keputusannya ke daftar ini dengan sadar.
 */
class RegistryRatchetTest {
    private fun counts(call: String): Map<String, Int> {
        val re = Regex(Regex.escape(call) + "\\s*\\(")
        val out = sortedMapOf<String, Int>()
        AkarSumber.kt().forEach { f ->
            var n = 0
            f.forEachLine { line ->
                val t = line.trim()
                if (!(t.startsWith("*") || t.startsWith("//") || t.startsWith("/*"))) n += re.findAll(line).count()
            }
            if (n > 0) out[f.name] = n
        }
        return out
    }

    private fun assertNotAbove(call: String, baseline: Map<String, Int>) {
        for ((file, n) in counts(call)) {
            val allowed = baseline[file] ?: 0
            assertTrue("$call di $file: $n > batas $allowed. Pasang lewat ScriptRegistry atau ubah daftar ini dengan sadar.", n <= allowed)
        }
    }

    /** `evaluateJavascript` sekali-jalan yang masih di luar registry (peta §4). Turun = bagus; naik = ditolak. v0.36.238: BrowserActivity 21→22, +1 cek dokumen kosong (ifDocEmpty), keputusan sadar. v0.36.248: jalur simpan blob (4 panggilan) pindah ke InlineSaver: BrowserActivity 22→18, InlineSaver 4. v0.36.253: sapuan dan diagnosa (4 panggilan) pindah ke AdblockSheet: BrowserActivity 18→14. v0.36.257: pauseMedia, releaseMedia, dan probeDoc (3 panggilan) pindah ke PageGuards: BrowserActivity 14→11, PageGuards 3. v0.36.259: Tandai iklan (2 panggilan) pindah ke AdPicker: BrowserActivity 11→9. v0.36.263: Simpan halaman (1 panggilan) pindah ke PageSaver: BrowserActivity 9→8. v0.36.272: pindaian video iklan dan elemen media (2 panggilan) pindah ke SniffCollector: BrowserActivity 8→6. v0.36.276: lihat sumber (1 panggilan) pindah ke PageActions: BrowserActivity 6→5, PageActions 1. v0.36.279: Mode malam (1 panggilan) pindah ke PageModes: BrowserActivity 5→4, PageModes 1. v0.36.286: pemasangan CSS iklan, mode malam, dan kait Blob (4 panggilan) pindah ke PageEvents: BrowserActivity 4→0, PageEvents 4. */
    @Test
    fun evaluateJavascriptTidakBertambah() = assertNotAbove(
        "evaluateJavascript",
        mapOf(
            "PageEvents.kt" to 4, "PageActions.kt" to 1, "PageModes.kt" to 1, "SniffCollector.kt" to 2, "PageSaver.kt" to 1, "AdPicker.kt" to 2, "PageGuards.kt" to 3, "AdblockSheet.kt" to 5, /* v0.36.432: evalTop (daftar Disembunyikan di halaman ini), keputusan sadar */ "InlineSaver.kt" to 4, "PageTranslate.kt" to 3, "WebGet.kt" to 2, "WebFetchActivity.kt" to 1,
            "LoginActivity.kt" to 1, "HeadlessFetch.kt" to 1, "ScriptRegistry.kt" to 1, "AutofillPrompt.kt" to 2, // v0.36.405 batch 6: probe+isi, keputusan sadar
            "YoutubePoToken.kt" to 1, // branch youtube-newpipe: minting BotGuard headless WebView sementara profil terpisah, keputusan sadar
        ),
    )

    /** WebMessageListener hanya dipasang registry; pemanggil memakai [ScriptRegistry.installBridge]. */
    @Test
    fun addWebMessageListenerHanyaDiRegistry() {
        assertEquals(mapOf("ScriptRegistry.kt" to 1), counts("addWebMessageListener"))
    }

    /** Skrip awal dokumen browser hanya lewat registry; sisanya WebView sementara (dihancurkan di akhir). */
    @Test
    fun addDocumentStartJavaScriptTidakBertambah() = assertNotAbove(
        "addDocumentStartJavaScript",
        mapOf("ScriptRegistry.kt" to 1, "WebFetchActivity.kt" to 1, "HeadlessFetch.kt" to 1),
    )

    /** JavascriptInterface: hanya WebView sementara (WebFetch, WebGet, HeadlessFetch, YoutubePoToken branch youtube-newpipe minting BotGuard profil terpisah); browser utama tidak punya. */
    @Test
    fun addJavascriptInterfaceTidakBertambah() = assertNotAbove(
        "addJavascriptInterface",
        mapOf("WebFetchActivity.kt" to 1, "WebGet.kt" to 1, "HeadlessFetch.kt" to 1, "YoutubePoToken.kt" to 1),
    )
}
