package app.dumulbungkus.ui

import app.dumulbungkus.AkarSumber
import app.dumulbungkus.R
import android.provider.DocumentsContract
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.337: karakterisasi dialog konfirmasi hapus dan handler Ganti nama / Buat baru Berkas yang keluar dari layar utama
 * (bedah BerkasScreen batch 14). Penyusunan ulang daftar hasil cari ([hitsAfterDelete], [hitsAfterRename],
 * [hitsAfterDeleteMany]) murni dan dites langsung; sisanya butuh SAF, Toast, dan Compose, jadi pagar sumber (gaya BerkasLaunchTest).
 */
class BerkasConfirmTest {
    private val dirMime = DocumentsContract.Document.MIME_TYPE_DIR

    private fun f(name: String, parentPath: String = "", id: String = "id-$parentPath/$name") =
        Entry(id, name, "video/mp4", 7L, 11L, 3).also {
            it.parentPath = parentPath
            it.parentId = "p-$parentPath"
        }

    private fun d(name: String, parentPath: String = "") =
        Entry("id-$parentPath/$name", name, dirMime, -1L, 0L, 0).also { it.parentPath = parentPath }

    // ---- bagian murni ----

    @Test fun hapusSatuMembuangHanyaDocIdItu() {
        val a = f("a.mp4")
        val b = f("b.mp4")
        assertEquals(listOf(b), hitsAfterDelete(listOf(a, b), a))
        assertEquals(listOf(a, b), hitsAfterDelete(listOf(a, b), f("c.mp4")))
    }

    @Test fun gantiNamaMenggantiEntryDanMembawaJalurInduk() {
        val a = f("a.mp4", "Film")
        val b = f("b.mp4", "Film")
        val out = hitsAfterRename(listOf(a, b), a, "baru.mp4", "id-baru")
        assertEquals(2, out.size)
        val r = out[0]
        assertEquals("id-baru", r.docId)
        assertEquals("baru.mp4", r.name)
        assertEquals(a.mime, r.mime)
        assertEquals(a.size, r.size)
        assertEquals(a.modified, r.modified)
        assertEquals(a.flags, r.flags)
        assertEquals("Film", r.parentPath)
        assertEquals(a.parentId, r.parentId)
        assertTrue(out[1] === b)
    }

    @Test fun gantiNamaTanpaIdBaruMembuangEntryDariDaftar() {
        val a = f("a.mp4")
        val b = f("b.mp4")
        assertEquals(listOf(b), hitsAfterRename(listOf(a, b), a, "baru.mp4", null))
    }

    @Test fun hapusBanyakMembuangYangTerhapusDanIsiFolderYangTerhapus() {
        val film = d("Film")
        val anak = f("a.mp4", "Film")
        val cucu = f("b.mp4", "Film / S1")
        val lain = f("c.mp4", "Musik")
        val gagal = f("d.mp4", "Musik")
        val out = hitsAfterDeleteMany(listOf(film, anak, cucu, lain, gagal), listOf(film, lain), setOf(film.docId, lain.docId))
        assertEquals(listOf(gagal), out)
    }

    @Test fun folderYangGagalDihapusTidakMembuangIsinya() {
        val film = d("Film")
        val anak = f("a.mp4", "Film")
        val out = hitsAfterDeleteMany(listOf(film, anak), listOf(film), emptySet())
        assertEquals(listOf(film, anak), out)
    }

    /** v0.36.590: teks dialog Hapus sisa mengikuti isi daftar; kosong tidak pernah membuka dialog, jatuh ke campuran. */
    @Test fun teksDialogSisaMengikutiIsiDaftar() {
        assertEquals(R.string.berkas_sisa_msg_part, sisaMsgRes(hasZip = false, hasPart = true))
        assertEquals(R.string.berkas_sisa_msg_zip, sisaMsgRes(hasZip = true, hasPart = false))
        assertEquals(R.string.berkas_sisa_msg, sisaMsgRes(hasZip = true, hasPart = true))
        assertEquals(R.string.berkas_sisa_msg, sisaMsgRes(hasZip = false, hasPart = false))
    }

    @Test fun namaKembarDiFolderIndukTerdeteksi() {
        val a = f("foto.jpg", "sub")
        val b = f("liburan.jpg", "sub")
        assertEquals(true, namaTerpakai(listOf(a, b), a.docId, "Liburan.JPG"))
        assertEquals(true, namaTerpakai(listOf(a, f("x.mp4.part", "sub")), a.docId, "x.mp4"))
        assertEquals(false, namaTerpakai(listOf(a, b), a.docId, "Foto.jpg"))
        assertEquals(false, namaTerpakai(listOf(a, b), a.docId, "baru.jpg"))
        assertEquals(null, namaTerpakai(null, a.docId, "baru.jpg"))
    }

    // ---- pagar sumber ----

    private fun dir(): File = AkarSumber.folder("ui")

    private fun code(name: String): String = File(dir(), name).readLines().filterNot {
        val t = it.trim()
        t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
    }.joinToString("\n")

    private fun confirm(): String = code("BerkasConfirm.kt")
    private fun screen(): String = code("BerkasScreen.kt")

    @Test fun layarTidakMemilikiLagiBadanDialogDanHandler() {
        val s = screen()
        for (n in listOf(
            "AlertDialog(", "deleteEntry(", "deleteMany(", "renameEntry(", "createEntry(",
            "forgetPartIdentity(", "Sessions.removeSession", "berkas_delete_title", "berkas_part_del_title", "berkas_sisa_title",
            "berkas_deleted_many", "berkas_deleted_some", "berkas_name_part", "berkas_name_exists", "berkas_rename_fail",
            "berkas_create_fail", "berkas_created", "goneDirs",
        )) {
            assertFalse(n, n in s)
        }
    }

    @Test fun layarMemanggilTiapDialogSatuKaliDenganCallbackSama() {
        val s = screen()
        for (n in listOf("ConfirmDeleteDialog(", "PartDeleteDialog(", "SisaDeleteDialog(", "ConfirmManyDialog(")) {
            assertEquals(n, 1, Regex(Regex.escape(n)).findAll(s).count())
        }
        assertEquals(1, Regex(Regex.escape("launchRename(")).findAll(s).count())
        assertEquals(1, Regex(Regex.escape("launchCreate(")).findAll(s).count())
        // state layar ditulis di callback, sama seperti dulu: daftar disusun ulang dulu, baru rev naik
        assertEquals(2, Regex("""hits = hitsAfterDelete\(hits, e\)\s+rev\+\+""").findAll(s).count())
        assertTrue(Regex("""hits = hitsAfterRename\(hits, e, n, newId\)\s+rev\+\+""").containsMatchIn(s))
        assertTrue(Regex("""hits = hitsAfterDeleteMany\(hits, list, r\.okIds\)\s+exitSelect\(\)\s+rev\+\+""").containsMatchIn(s))
        assertTrue(Regex("""onDone = \{\s+sisaOnly = false\s+rev\+\+""").containsMatchIn(s))
        assertTrue("launchCreate(ctx, t, scope, curId, n, folder, entries) { rev++ }" in s)
        assertTrue(Regex("""onConfirm = \{ n ->\s+renaming = null\s+launchRename\(""").containsMatchIn(s))
        assertTrue(Regex("""onConfirm = \{ n, folder ->\s+creating = false\s+launchCreate\(""").containsMatchIn(s))
        // daftar sisa dibaca saat dikonfirmasi, bukan saat dialog dibuat
        assertTrue("entries = { entries }," in s)
        assertTrue("val list = pruneNested(picked.values)" in s)
    }

    @Test fun visibilitasInternalDanPembantuLayarTerbuka() {
        val c = confirm()
        for (n in listOf(
            "internal fun ConfirmDeleteDialog(", "internal fun PartDeleteDialog(", "internal fun SisaDeleteDialog(",
            "internal fun ConfirmManyDialog(", "internal fun launchRename(", "internal fun launchCreate(",
            "internal fun hitsAfterDelete(", "internal fun hitsAfterRename(", "internal fun hitsAfterDeleteMany(", "internal fun sisaMsgRes(",
        )) {
            assertEquals(n, 1, Regex(Regex.escape(n)).findAll(c).count())
        }
        val s = screen()
        assertTrue("internal fun writingNow(" in s)
        assertTrue("internal fun partToast(" in s)
        assertFalse("private fun writingNow(" in s)
        assertFalse("private fun partToast(" in s)
    }

    /** Konfirmasi dulu tertutup, baru pekerjaan jalan di scope layar; hasil OK menulis state layar sebelum toast. */
    @Test fun urutanKonfirmasiTutupLaluJalanLaluStateLaluToast() {
        val c = confirm()
        assertEquals(4, Regex("""onDismiss\(\)\s+scope\.launch \{""").findAll(c).count())
        assertTrue(Regex("""OpResult\.OK -> \{\s+onDeleted\(\)\s+GlassToast\.makeText\(ctx, R\.string\.berkas_deleted,""").containsMatchIn(c))
        assertTrue(Regex("""OpResult\.OK -> \{\s+onCreated\(\)\s+GlassToast\.makeText\(ctx, R\.string\.berkas_created,""").containsMatchIn(c))
        assertTrue(Regex("""onDone\(\)\s+val msg = when \{\s+fresh\.isEmpty\(\)""").containsMatchIn(c))
        assertTrue(Regex("""onDeleted\(r\)\s+val denied = r\.ok == 0 && r\.noPermission""").containsMatchIn(c))
        assertTrue("OpResult.OK -> onRenamed(newId)" in c)
    }

    @Test fun hapusPartDicekLagiSaatDikonfirmasi() {
        val c = confirm().substringAfter("fun PartDeleteDialog(").substringBefore("fun SisaDeleteDialog(")
        assertTrue("val writing = writingNow(e, active())" in c)
        assertTrue("partToast(ctx, e, busy, writing)" in c)
        assertTrue("return@launch" in c)
        assertTrue(c.indexOf("writingNow(e, active())") < c.indexOf("deleteEntry(ctx, t, e)"))
        assertTrue("if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, e, Sessions.load(ctx))" in c)
    }

    @Test fun hapusSisaMenghitungUlangDanBerhentiDiIzinDitolak() {
        val c = confirm().substringAfter("fun SisaDeleteDialog(").substringBefore("fun ConfirmManyDialog(")
        assertTrue("entries().orEmpty()," in c)
        assertTrue("DownloadHub.busyZips()," in c)
        assertTrue("DownloadHub.inFlight().any { it.toFolder }," in c)
        assertTrue("if (denied || DownloadHub.inFlight().any { it.toFolder }) {" in c)
        assertTrue("if (r0 == OpResult.OK) Sessions.removeSession(ctx, h.rec)" in c)
        assertTrue("if (r0 == OpResult.OK) forgetPartIdentity(ctx, t, h.e, Sessions.load(ctx))" in c)
        assertTrue("if (denied && ok == 0) Toast.LENGTH_LONG else Toast.LENGTH_SHORT" in c)
        // zip sisa dihapus dulu, baru `.part` sisa
        assertTrue(c.indexOf("for (h in fresh)") < c.indexOf("for (h in freshPart)"))
        assertTrue("nama.take(8)" in c && "nama.size > 8" in c)
        // r2: hitung ulang tidak boleh menambah sisa yang tidak ditampilkan dialog (teksnya mengikuti isi daftar)
        assertTrue(").filter { it.e.docId in sisaIds }" in c)
        assertTrue(").filter { it.e.docId in sisaPartIds }" in c)
    }

    @Test fun gantiNamaDanBuatMenolakPartDanNamaKembar() {
        val c = confirm()
        val r = c.substringAfter("fun launchRename(").substringBefore("fun launchCreate(")
        val k = c.substringAfter("fun launchCreate(")
        // v0.36.767: ganti nama memeriksa folder induk sebenarnya sebelum rename, juga untuk hasil cari rekursif
        assertTrue("listDir(ctx, t, e.parentId)" in r)
        assertTrue("if (taken == false) renameEntry(ctx, t, e, n) else null" in r)
        assertTrue(r.indexOf("namaTerpakai(siblings, e.docId, n)") < r.indexOf("renameEntry("))
        assertTrue("PartNames.isPart(n)" in r)
        // buat baru: semua nama di folder dihitung, folder induk null = diam
        assertTrue("parent == null -> {}" in k)
        assertTrue("entries?.any { it.name.equals(n, ignoreCase = true) } == true" in k)
        assertTrue("PartNames.isPart(n)" in k)
        assertEquals(1, Regex("""scope\.launch \{""").findAll(r).count())
        assertEquals(1, Regex("""scope\.launch \{""").findAll(k).count())
    }
}
