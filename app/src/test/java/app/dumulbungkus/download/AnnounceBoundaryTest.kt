package app.dumulbungkus.download

import app.dumulbungkus.AkarSumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.666 (batch refactor 3, O1): announce MediaStore satu pintu SafFinal.publish/removed/Pending.
 * Berkas yang memutasi dokumen SAF (DocumentsContract delete/rename/create/move/copy,
 * DocumentFile createFile/createDirectory) wajib mengumumkan lewat pintu itu, kecuali
 * pengecualian beralasan di bawah. Mutasi baru yang diam = merah di sini, bukan ditemukan
 * sebagai entri hantu 0 B di app lain berbulan-bulan kemudian.
 */
class AnnounceBoundaryTest {

    private val mutasi = Regex(
        """DocumentsContract\.(delete|rename|create|move|copy)Document|\.createFile\(|\.createDirectory\(""",
    )

    // DocumentFile.delete()/renameTo() bentuknya sama dengan File, jadi hanya
    // dihitung mutasi SAF di berkas yang memang mengimpor DocumentFile.
    private val mutasiDocumentFile = Regex("""\.delete\(\)|\.renameTo\(""")

    private fun memutasiSaf(isi: String): Boolean =
        mutasi.containsMatchIn(isi) ||
            ("import androidx.documentfile.provider.DocumentFile" in isi && mutasiDocumentFile.containsMatchIn(isi))

    /** Pengecualian sadar: mutasi di sini diumumkan pemanggil/pemilik alurnya, bukan di titik buatnya. */
    private val pengecualian = mapOf(
        // zip kosong dibuat di tengah persiapan; diumumkan DownloadService sesudah terbukti
        // utuh, atau removed sesudah dibuang (QueueControl/TargetProbe) — mengumumkan zip
        // 0 B yang masih ditulis justru melahirkan entri hantu yang mau dicegah batch ini
        "download/AutoZipFlow.kt" to "diumumkan DownloadService sesudah final",
        // storage tidak boleh mengimpor SafFinal (arah modul); discardIfEmpty melapor Boolean
        // dan pemanggil di app yang mengumumkan removed
        "storage/SafPerms.kt" to "pemanggil app mengumumkan dari hasil Boolean",
        // v0.36.673 (batch refactor 10): pintu publishPart/pendingPart/renamePart itu sendiri
        "download/SafFinal.kt" to "pintu publishPart itu sendiri, mengumumkan di dalam",
    )

    private fun kode(berkas: AkarSumber.Berkas): String =
        berkas.file.readLines().filterNot {
            val t = it.trim()
            t.startsWith("*") || t.startsWith("//") || t.startsWith("/*")
        }.joinToString("\n")

    @Test fun mutasiSafWajibLewatSafFinal() {
        val pelanggar = ArrayList<String>()
        val mutasiDitemukan = HashSet<String>()
        for (berkas in AkarSumber.semuaBerkas()) {
            val isi = kode(berkas)
            if (!memutasiSaf(isi)) continue
            mutasiDitemukan.add(berkas.jalur)
            val lewatPintu = "SafFinal.publish(" in isi || "SafFinal.removed(" in isi || "SafFinal.Pending(" in isi ||
                "SafFinal.publishPart(" in isi || "SafFinal.pendingPart(" in isi
            if (!lewatPintu && berkas.jalur !in pengecualian) pelanggar.add(berkas.jalur)
        }
        assertEquals(
            "mutasi SAF tanpa announce SafFinal.publish/removed/Pending (atau pengecualian beralasan)",
            emptyList<String>(),
            pelanggar.sorted(),
        )
        // allowlist tidak boleh basi: pengecualian yang sudah tidak memutasi wajib dicabut
        assertEquals(
            "pengecualian announce basi",
            emptyList<String>(),
            pengecualian.keys.filter { it !in mutasiDitemukan }.sorted(),
        )
    }

    @Test fun announceMentahTidakDipakaiPemanggil() {
        val pelanggar = AkarSumber.semuaBerkas()
            .filter { "SafFinal.announce(" in kode(it) }
            .map { it.jalur }
        assertEquals(emptyList<String>(), pelanggar)
        // pintunya sendiri tetap ada dan oldDisplayName publish wajib disebut eksplisit
        val safFinal = kode(AkarSumber.semuaBerkas().first { it.jalur == "download/SafFinal.kt" })
        assertTrue("fun publish(" in safFinal && "oldDisplayName: String?," in safFinal)
        assertTrue("fun removed(" in safFinal && "class Pending(" in safFinal)
    }

    @Test fun hapusDanRenameFolderMengumumkanPohonnya() {
        val berkas = AkarSumber.semuaBerkas()
        val clip = kode(berkas.first { it.jalur == "ui/BerkasClip.kt" })
        val ops = kode(berkas.first { it.jalur == "ui/BerkasOps.kt" })
        // helper pohon dipakai bersama pindah/hapus/rename, bukan salinan per operasi
        assertTrue("internal fun announceTree(" in clip && "parent: Uri?" in clip)
        assertTrue("internal fun collectRemoved(" in clip)
        // hapus: kumpulkan sebelum deleteDocument, tembak hanya sesudah sukses
        val kumpulHapus = ops.indexOf("collectRemoved(ctx, tree, uri, parentUri(tree, e), e.name, e.mime, gone)")
        val hapus = ops.indexOf("DocumentsContract.deleteDocument(ctx.contentResolver, uri)")
        assertTrue(kumpulHapus in 0 until hapus)
        assertTrue(ops.indexOf("gone.forEach { it.fire(ctx) }", hapus) > hapus)
        // rename folder: kumpulkan pohon lama sebelum renameDocument, lalu
        // tembak pohon lama dan umumkan pohon baru; file biasa tetap publish
        val kumpulRename = ops.indexOf("if (e.isDir) collectRemoved(ctx, tree, uri, parentUri(tree, e), e.name, e.mime, gone)")
        val rename = ops.indexOf("DocumentsContract.renameDocument(ctx.contentResolver, uri, newName)")
        assertTrue(kumpulRename in 0 until rename)
        val tembakLama = ops.indexOf("gone.forEach { it.fire(ctx) }", rename)
        val umumBaru = ops.indexOf("announceTree(ctx, tree, u, parentUri(tree, e), newName, e.mime)", rename)
        assertTrue(tembakLama > rename && umumBaru > tembakLama)
        assertTrue("SafFinal.publish(ctx, u, parentUri(tree, e), SafFinal.actualName(ctx, u, newName), entryMime(e), e.name)" in ops)
    }
}
