package app.dumulbungkus

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.684: salinan manual diverifikasi ukurannya dan ekspor pemilih isinya sebelum
 * diumumkan; Potong tidak boleh menghapus asal di atas salinan terpotong.
 * SAF tidak bisa dijalankan di unit test, jadi urutan wiring-nya dipagari di sini.
 */
class OutwardCopyTest {

    private fun kode(path: String): String = AkarSumber.berkas(path).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }.joinToString("\n")

    private fun posisi(teks: String, penanda: String): Int {
        val i = teks.indexOf(penanda)
        assertTrue("hilang: $penanda", i >= 0)
        return i
    }

    @Test fun salinanManualDiverifikasiSebelumRenameDanHapusAsal() {
        val clip = kode("ui/BerkasClip.kt")
        val salin = posisi(clip, "val copied = input.use { i -> output.use { o -> i.copyTo(o, 256 * 1024) } }")
        val asal = posisi(clip, "if (srcSize != null && copied != srcSize) throw IOException(\"salinan terpotong\")")
        val tujuan = posisi(clip, "if (!SafFinal.writtenSizeOk(copied, documentSize(ctx, dst))) throw IOException(\"ukuran salinan tidak cocok\")")
        val rename = posisi(clip, "done = SafFinal.pendingPart(ctx, dst, destParent, finalName, mime, partActual, pending)")
        assertTrue(salin < asal && asal < tujuan && tujuan < rename)
        // asal hanya dihapus sesudah copyManual terbukti sukses
        val move = clip.substringAfter("private fun moveByCopy(")
        assertTrue(
            posisi(move, "val copy = copyManual(ctx, tree, item.docId, item.name, item.mime, dest, pending) ?: return Pindah.GAGAL") <
                posisi(move, "removed = DocumentsContract.deleteDocument(ctx.contentResolver, src)"),
        )
    }

    // v0.36.805 (#2): Potong tidak menghapus asal kalau ukurannya tidak bisa dibuktikan
    @Test fun potongTanpaUkuranMenyimpanAsal() {
        val move = kode("ui/BerkasClip.kt").substringAfter("private fun moveByCopy(")
        val cek = posisi(move, "if (!semuaBerukuran(ctx, tree, item.docId, item.mime)) {")
        val simpan = posisi(move, "return Pindah.SISA_ASAL")
        val hapus = posisi(move, "removed = DocumentsContract.deleteDocument(ctx.contentResolver, src)")
        assertTrue(cek < simpan && simpan < hapus)
    }

    @Test fun eksporPemilihDiverifikasiLaluDiumumkan() {
        val picker = kode("ui/PickerExport.kt")
        val tulis = posisi(picker, "stream.use { it.write(bytes) }")
        val verifikasi = posisi(picker, "if (!isiSama(bytes, balik)) {")
        val umumkan = posisi(picker, "SafFinal.publish(ctx, uri, null, displayName, runCatching { ctx.contentResolver.getType(uri) }.getOrNull(), null)")
        val ok = posisi(picker, "HasilTulis.Ok")
        assertTrue(tulis < verifikasi && verifikasi < umumkan && umumkan < ok)
        assertTrue("veto ukuran muncul lagi", "writtenSizeOk" !in picker)
    }
}
