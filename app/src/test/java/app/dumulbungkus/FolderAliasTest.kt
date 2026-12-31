package app.dumulbungkus
class FolderAliasTest {
    @org.junit.Test fun aliasHanyaDihapusKalauTerbuktiKosong() {
        val s = AkarSumber.berkas("download/FolderSink.kt").readText()
        org.junit.Assert.assertEquals(1, s.lines().count { it.trim() == "if (SafFinal.namaAnak(ctx, created.uri)?.isEmpty() == true && runCatching { created.delete() }.getOrDefault(false)) {" })
        org.junit.Assert.assertEquals(1, s.split("""        if (old == null && !SafFinal.finalBebasDi(ctx, dir.uri, finalName)) {
            target = freeNumbered(dir, finalName)
        }""").size - 1)
    }
}
