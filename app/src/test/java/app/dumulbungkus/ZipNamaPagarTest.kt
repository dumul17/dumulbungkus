package app.dumulbungkus

import app.dumulbungkus.download.TargetProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.799 (M5+M6): nama zip dari daftar yang terbukti terbaca, dan zip lama tidak dihapus sebelum namanya bebas. */
class ZipNamaPagarTest {
    @Test fun namaZipDariDaftar() {
        assertEquals("x.zip", TargetProbe.zipBebas(emptyList(), "x.zip"))
        assertEquals("x (1).zip", TargetProbe.zipBebas(listOf("X.zip"), "x.zip"))
        assertEquals("x (2).zip", TargetProbe.zipBebas(listOf("x.zip", "X (1).ZIP"), "x.zip"))
    }

    @Test fun daftarGagalBukanFolderKosong() {
        val probe = AkarSumber.berkas("download/TargetProbe.kt").readText()
        assertEquals(1, probe.lines().count { it.trim() == "SafFinal.namaAnak(ctx, dir.uri) ?: throw IOException(\"daftar folder zip gagal dibaca\")" })
        val auto = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        assertTrue("if (tujuan == null || isi == null) {\n                AutoZip.Failed\n" in auto)
    }

    @Test fun zipLamaDicekSebelumDihapus() {
        val s = AkarSumber.berkas("download/OldZipCleanup.kt").readText()
        val badan = s.substring(s.indexOf("private suspend fun replaceOldZip("), s.indexOf("private fun indukZip("))
        val cek = badan.indexOf("SafFinal.finalBebasSesudahMinggirDi(ctx, dir, finalName, nama)")
        val berhenti = badan.indexOf("say(R.string.zip_keep_both, long = true)\n            return\n")
        val hapus = badan.indexOf("DocumentsContract.deleteDocument(resolver, old)")
        assertTrue(cek >= 0 && berhenti > cek && hapus > berhenti)
        assertTrue("SafFinal.publishPart(ctx, fresh, folder, finalName, \"application/zip\", tempName)" in badan)
    }
}
