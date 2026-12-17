package app.dumulbungkus.ui

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.335: karakterisasi tiga dialog layar utama Berkas yang dipindah (bedah BerkasScreen batch 12, bagian pertama).
 * Semuanya Compose, jadi pagar sumber (gaya BerkasSheetsTest): rumah barunya, dialog yang tidak boleh ditutup sembarangan,
 * dan urutan di callback pemilihan link `.part`.
 */
class BerkasDialogsTest {
    private fun dir(): File = listOf("src/main/java/app/dumulbungkus/ui", "app/src/main/java/app/dumulbungkus/ui")
        .map { File(it) }.firstOrNull { it.isDirectory } ?: error("sumber tidak ketemu dari ${File(".").absolutePath}")

    private fun code(name: String): List<String> = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }

    private fun dialogs(): String = code("BerkasDialogs.kt").joinToString("\n")
    private fun screen(): String = code("BerkasScreen.kt").joinToString("\n")

    @Test fun layarTidakMemilikiLagiIsiTigaDialog() {
        val s = screen()
        for (n in listOf(
            "berkas_part_pick_title", "berkas_part_pick_msg", "berkas_pasting", "berkas_remux_title", "berkas_audio_title",
            "berkas_remux_note", "berkas_audio_note", "LinearProgressIndicator(", "CircularProgressIndicator(",
        )) {
            assertFalse(n, n in s)
        }
        val d = dialogs()
        for (n in listOf("berkas_part_pick_title", "berkas_pasting", "berkas_remux_title", "berkas_audio_note")) {
            assertTrue(n, n in d)
        }
    }

    @Test fun pemanggilTetapDiLayarSatuKali() {
        val s = screen()
        assertEquals(1, Regex("""PartPickDialog\(""").findAll(s).count())
        assertEquals(1, Regex("""RemuxProgressDialog\(n\)""").findAll(s).count())
        assertEquals(1, Regex("""PastingDialog\(\)""").findAll(s).count())
        assertTrue("BerkasRemux.name?.let { n ->" in s)
        assertTrue("if (BerkasClip.pasting) {" in s)
    }

    @Test fun visibilitasInternalDanSatuFungsiPerDialog() {
        val t = code("BerkasDialogs.kt")
        for (n in listOf("internal fun PartPickDialog(", "internal fun RemuxProgressDialog(", "internal fun PastingDialog(")) {
            assertEquals(n, 1, t.count { n in it })
        }
    }

    /** Dialog progres tidak boleh ditutup dengan ketuk di luar atau Kembali; remux hanya bisa dibatalkan lewat tombol Batal. */
    @Test fun dialogProgresTidakBisaDitutupSembarangan() {
        val d = dialogs()
        assertEquals(2, Regex("""onDismissRequest = \{\}""").findAll(d).count())
        assertTrue("TextButton(onClick = { BerkasRemux.job?.cancel() })" in d)
        assertTrue("progress = { BerkasRemux.pct / 100f }" in d)
        assertTrue("if (BerkasRemux.audio) R.string.berkas_audio_title else R.string.berkas_remux_title" in d)
        assertTrue("if (BerkasRemux.audio) R.string.berkas_audio_note else R.string.berkas_remux_note" in d)
    }

    @Test fun pilihLinkPartTetapMemakaiKandidatDanTombolBatal() {
        val d = dialogs()
        assertTrue("pk.cands.forEach { c ->" in d)
        assertTrue("onClick = { onPick(c) }" in d)
        assertTrue("onDismissRequest = onDismiss," in d)
        assertTrue("dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.btn_cancel)) } }" in d)
        assertTrue("confirmButton = {}," in d)
        assertTrue("""Text(c.title.ifEmpty { c.link }, maxLines = 2, overflow = TextOverflow.Ellipsis)""" in d)
    }

    /** Memilih link: dialog ditutup dulu, lalu lembar aksi singkat dengan Lanjutkan memakai catatan yang dipilih. */
    @Test fun urutanCallbackPilihLinkTetap() {
        val s = screen()
        assertTrue(Regex("""onPick = \{ c ->\s+partPick = null\s+sheet = SheetReq\(pk\.e, false, c\)""").containsMatchIn(s))
        assertTrue("onDismiss = { partPick = null }," in s)
    }
}
