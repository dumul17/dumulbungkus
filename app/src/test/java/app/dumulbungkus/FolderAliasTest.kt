package app.dumulbungkus
class FolderAliasTest {
    @org.junit.Test fun aliasHanyaDihapusKalauTerbuktiKosong() {
        val s = AkarSumber.berkas("download/FolderSink.kt").readText()
        org.junit.Assert.assertEquals(1, s.lines().count { it.trim() == "if (SafFinal.namaAnak(ctx, created.uri)?.isEmpty() == true && runCatching { created.delete() }.getOrDefault(false)) {" })
        org.junit.Assert.assertEquals(1, s.split("""        if (old == null && !SafFinal.finalBebasDi(ctx, dir.uri, finalName)) {
            target = freeNumbered(dir, finalName)
        }""").size - 1)
        // v0.36.798: cek sesudah-minggir harus sebelum hapus/sisihkan file lama;
        // part baru dilepas sesudah rename final sukses.
        val mulai = s.indexOf("override fun completeFile(): CompletedFile? {")
        val selesai = s.indexOf("private fun recordLedger", mulai)
        org.junit.Assert.assertTrue(mulai >= 0 && selesai > mulai)
        val complete = s.substring(mulai, selesai)
        val cek = complete.indexOf("val bolehSentuhOld = SafFinal.finalBebasSesudahMinggirDi(ctx, dir.uri, finalName, oldName)")
        val cabang = complete.indexOf("""            } else if (!bolehSentuhOld) {
                target = freeNumbered(dir, finalName)""")
        org.junit.Assert.assertTrue(cek >= 0)
        org.junit.Assert.assertTrue(cabang > cek)
        org.junit.Assert.assertTrue(cabang < complete.indexOf("} else if (ukuran(old) == 0L || sameContent(old, f)) {"))
        org.junit.Assert.assertTrue(cabang < complete.indexOf("if (!old.delete()) throw failure()"))
        org.junit.Assert.assertTrue(cabang < complete.indexOf("if (!old.renameTo(newName)) throw failure()"))
        org.junit.Assert.assertEquals(1, complete.lines().count { it.trim().startsWith("part = null") })
        org.junit.Assert.assertEquals(1, complete.lines().count { it.trim().startsWith("part = null // v0.36.798") })
        org.junit.Assert.assertTrue(complete.indexOf("val actual = SafFinal.renamePart(ctx, dir, f, target)") < complete.indexOf("part = null // v0.36.798"))
    }

    // v0.36.802 (M7): .dash satu bagian tidak boleh renameTo langsung melewati cek nama final
    @org.junit.Test fun dashSatuBagianLewatRenamePart() {
        val s = AkarSumber.berkas("download/FolderRemux.kt").readText()
        val mulai = s.indexOf("if (parts.size < 2) {")
        val selesai = s.indexOf("val d = dir.createFile(", mulai)
        org.junit.Assert.assertTrue(mulai >= 0 && selesai > mulai)
        val satu = s.substring(mulai, selesai)
        org.junit.Assert.assertTrue("val actual = mp4?.let { publish(dir, src, it) }" in satu)
        org.junit.Assert.assertFalse("renameTo(" in satu)
    }
}
