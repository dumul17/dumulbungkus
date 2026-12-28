package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.336: karakterisasi tiga pekerjaan latar Berkas yang keluar dari layar utama (bedah BerkasScreen batch 13):
 * [launchRemux], [launchAudio] (BerkasConvert.kt) dan [launchPaste] (BerkasClip.kt). Semuanya butuh SAF, Toast, dan scope
 * global, jadi pagar sumber (gaya BerkasDialogsTest): urutan kejadian yang pernah diputuskan, dan satu-satunya sambungan ke
 * layar ([onFinished], tadinya `rev++` di tempat yang sama).
 */
class BerkasLaunchTest {
    private fun dir(): File = AkarSumber.folder("ui")

    private fun code(name: String): String = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }.joinToString("\n")

    private fun remux(): String = code("BerkasConvert.kt").substringAfter("fun launchRemux(").substringBefore("fun launchAudio(")
    private fun audio(): String = code("BerkasConvert.kt").substringAfter("fun launchAudio(")
    private fun paste(): String = code("BerkasClip.kt").substringAfter("fun launchPaste(")

    @Test fun layarTidakMemilikiLagiBadanPekerjaan() {
        val s = code("BerkasScreen.kt")
        for (n in listOf(
            "scope.launch {\n                    val res = try {", "BerkasRemux.scope", "BerkasClip.scope", "pasteItems(", "remuxEntry(",
            "audioEntry(", "return@start", "berkas_remux_busy", "berkas_paste_into_self", "berkas_moved_many", "berkas_audio_done",
        )) {
            assertFalse(n, n in s)
        }
    }

    @Test fun layarHanyaMemanggilDenganRevNaik() {
        val s = code("BerkasScreen.kt")
        assertTrue("val startRemux: (Entry) -> Unit = { m -> launchRemux(ctx, t, m) { rev++ } }" in s)
        assertTrue("val startAudio: (Entry) -> Unit = { m -> launchAudio(ctx, t, m) { rev++ } }" in s)
        assertTrue("launchPaste(ctx, t, dest, stack) { rev++ }" in s)
        assertTrue("val dest = curId ?: return@paste" in s)
    }

    @Test fun pekerjaanTetapDiScopeGlobal() {
        val c = code("BerkasConvert.kt")
        assertEquals(2, Regex("""BerkasRemux\.scope\.launch \{""").findAll(c).count())
        assertEquals(1, Regex("""BerkasClip\.scope\.launch \{""").findAll(code("BerkasClip.kt")).count())
        assertTrue(Regex("""internal fun launchRemux\(ctx: Context, t: Uri, m: Entry, onFinished: \(\) -> Unit\)""").containsMatchIn(c))
        assertTrue(Regex("""internal fun launchAudio\(ctx: Context, t: Uri, m: Entry, onFinished: \(\) -> Unit\)""").containsMatchIn(c))
        assertTrue("internal fun launchPaste(ctx: Context, t: Uri, dest: String, stack: List<Pair<String, String>>, onFinished: () -> Unit)" in code("BerkasClip.kt"))
    }

    /** Satu pekerjaan saja: yang kedua ditolak dengan toast; judul dialog dan pesan beda antara MP4 dan suara. */
    @Test fun remuxDanAudioBedaHanyaDiPesanDanPekerjanya() {
        val r = remux()
        val a = audio()
        for (b in listOf(r, a)) {
            assertEquals(1, Regex("""if \(BerkasRemux\.name != null\) \{""").findAll(b).count())
            assertTrue("R.string.berkas_remux_busy" in b)
            assertTrue("BerkasRemux.name = m.name" in b)
            assertTrue("BerkasRemux.pct = 0" in b)
            assertTrue("BerkasRemux.job = job" in b)
            assertTrue("R.string.berkas_remux_cancelled" in b)
            assertTrue("if (res.ok || res.cancelled) Toast.LENGTH_SHORT else Toast.LENGTH_LONG" in b)
            assertEquals(1, Regex("""onFinished\(\)""").findAll(b).count())
            // pekerjaan selesai: nama dan job dikosongkan dulu, baru daftar dibaca ulang
            assertTrue(Regex("""BerkasRemux\.job = null\s+onFinished\(\)""").containsMatchIn(b))
        }
        assertTrue("BerkasRemux.audio = false" in r && "remuxEntry(" in r && "R.string.berkas_remux_fail" in r && "R.string.berkas_remux_done" in r)
        assertTrue("BerkasRemux.audio = true" in a && "audioEntry(" in a && "R.string.berkas_audio_fail" in a && "R.string.berkas_audio_done" in a)
        assertFalse("audioEntry(" in r)
        assertFalse("remuxEntry(" in a)
    }

    @Test fun tempelAturanDanUrutanTetap() {
        val p = paste()
        assertTrue("if (BerkasClip.pasting || items.isEmpty()) return" in p)
        assertTrue("items.any { it.isDir && (it.docId == dest || stack.any { s -> s.first == it.docId }) }" in p)
        assertTrue("R.string.berkas_paste_into_self" in p)
        assertTrue("PasteResult(0, items.size, 0, false)" in p)
        // v0.36.688: Salin maupun Potong yang sukses keluar dari papan klip; papan klip yang diganti
        // selagi menempel (gen berubah) tidak disentuh
        assertTrue("if (gen == BerkasClip.gen) BerkasClip.drop(res.doneIds)" in p)
        assertFalse("op == ClipOp.CUT && gen == BerkasClip.gen" in p)
        assertEquals(1, Regex("""onFinished\(\)""").findAll(p).count())
        assertTrue(Regex("""BerkasClip\.drop\(res\.doneIds\)\s+val kept = res\.failed > 0\s+onFinished\(\)""").containsMatchIn(p))
        assertTrue(p.indexOf("BerkasClip.pasting = true") < p.indexOf("BerkasClip.scope.launch"))
        assertTrue("BerkasClip.pasting = false" in p)
    }

    /** v0.36.688: empat pintu sukses (Potong bawaan/manual, Salin bawaan/manual) sama-sama mencatat doneIds. */
    @Test fun tempelEmpatPintuSuksesMencatatSelesai() {
        val c = code("BerkasClip.kt")
        assertEquals(4, Regex("""doneIds\.add\(it\.docId\)""").findAll(c).count())
        assertFalse("movedIds" in c)
    }
}
