package app.dumulbungkus

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import app.dumulbungkus.ui.PickerExport
import java.io.File
import org.junit.Test

/**
 * Batch refactor 11 (O5/O6): ekspor pemilih bertiga lewat PickerExport, updater satu
 * ambil+parse, cek tag/changelog satu skrip. Pagar pemasangan per jalur (pelajaran 670):
 * tabel/pintu baru tidak cukup, pemanggilnya dikunci satu-satu.
 */
class PickerExportBoundaryTest {

    private fun kode(path: String) = AkarSumber.berkas(path).readText()

    private fun hitung(path: String, teks: String) =
        Regex(Regex.escape(teks)).findAll(kode(path)).count()

    @Test fun tiapKartuEksporMemakaiPickerExport() {
        for (kartu in listOf("ui/BackupCard.kt", "ui/TemaCard.kt", "ui/VaultTransfer.kt")) {
            assertEquals("$kartu tulis", 1, hitung(kartu, "PickerExport.tulis("))
            assertEquals("$kartu buang sisa", 1, hitung(kartu, "PickerExport.buangSisaPemilih("))
            assertFalse("$kartu tidak menulis stream sendiri", kode(kartu).contains("openOutputStream"))
            assertFalse("$kartu tidak membuang sisa sendiri", kode(kartu).contains("discardIfEmpty"))
        }
        // beda rasa lama: cadangan/tema pesan galat stream kosong, vault cukup gagal
        assertTrue(kode("ui/BackupCard.kt").contains("R.string.br_backup_write_fail"))
        assertTrue(kode("ui/TemaCard.kt").contains("R.string.br_tema_write_fail"))
        assertTrue(kode("ui/VaultTransfer.kt").contains("galatStreamKosong = null"))
        // CSV hanya impor, tidak pernah keluar lewat pintu ekspor
        assertFalse(kode("ui/PickerExport.kt").contains("csv", ignoreCase = true))
    }

    @Test fun updaterSatuAmbilSatuKepala() {
        val u = kode("storage/Updater.kt")
        assertEquals(2, Regex("fetchReleases\\(\\)").findAll(u).count() - 1) // definisi + cek + lonceng
        assertEquals(1, Regex("api\\.github\\.com").findAll(u).count())
        assertEquals(1, Regex("X-GitHub-Api-Version").findAll(u).count())
        assertTrue(u.contains("kepalaRilis(o, includeBeta)"))
        assertEquals(1, Regex("optBoolean\\(\"draft\"\\)").findAll(u).count())
    }

    @Test fun cekRilisSatuSkripDuaJob() {
        val repo = generateSequence(AkarSumber.akar().absoluteFile) { it.parentFile }.take(10)
            .first { File(it, ".github/workflows/build.yml").isFile }
        val wf = File(repo, ".github/workflows/build.yml").readText()
        assertEquals(2, Regex("cek-rilis\\.sh").findAll(wf).count())
        assertFalse(wf.contains("tidak sama dengan versionName v"))
        val skrip = File(repo, "scripts/cek-rilis.sh").readText()
        assertTrue(skrip.contains("changelogs/\${VC}.txt"))
        assertTrue(skrip.contains("-ge 500"))
    }

    @Test fun eksporDibacaBalikDanParsialDibuang() {
        // v0.36.694: berhasil hanya kalau isi tujuan terbukti sama persis; gagal sesudah
        // stream dibuka membuang berkas parsial bernama final
        assertTrue(PickerExport.isiSama(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3)))
        assertFalse(PickerExport.isiSama(byteArrayOf(1, 2, 3), byteArrayOf(1, 2)))
        assertFalse(PickerExport.isiSama(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 3, 4)))
        assertFalse(PickerExport.isiSama(byteArrayOf(1, 2, 3), byteArrayOf(1, 2, 4)))
        assertFalse(PickerExport.isiSama(byteArrayOf(1, 2, 3), null))
        val k = kode("ui/PickerExport.kt")
        fun posisi(penanda: String): Int {
            val i = k.indexOf(penanda)
            assertTrue("penanda hilang: $penanda", i >= 0)
            return i
        }
        assertTrue(posisi("isiSama(bytes, balik)") < posisi("SafFinal.publish("))
        assertTrue(posisi("mulaiTulis = true") < posisi("stream.use { it.write(bytes) }"))
        assertTrue("if (mulaiTulis) hapusParsial(ctx, uri)" in k)
        assertTrue(posisi("mulaiTulis = false") < posisi("SafFinal.publish("))
        assertTrue("DocumentsContract.deleteDocument" in k)
    }
}
