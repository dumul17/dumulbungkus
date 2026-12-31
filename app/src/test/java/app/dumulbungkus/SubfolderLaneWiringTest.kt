package app.dumulbungkus
class SubfolderLaneWiringTest {
    @org.junit.Test fun wiring() {
        val s = AkarSumber.berkas("download/DownloadService.kt").readText()
        org.junit.Assert.assertEquals(2, s.lines().count { it.trim() == "sink.lane = SubfolderLane.dari(p.info.files.map { it.source })" })
        val h = AkarSumber.berkas("download/DownloadHub.kt").readText()
        org.junit.Assert.assertEquals(1, h.lines().count { it.trim() == "val lane = SubfolderLane.dari(info.files.map { it.source })" })
    }
}
class SubfolderLaneWiring2Test {
    @org.junit.Test fun pintuLain() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("download/ResumeFolder.kt", "sink.lane = SubfolderLane.dari(info.files.map { it.source })"))
        org.junit.Assert.assertEquals(2, hitung("download/TargetProbe.kt", "sink.lane = SubfolderLane.dari(info.files.map { it.source })"))
        org.junit.Assert.assertEquals(1, hitung("download/TargetProbe.kt", "val lane = SubfolderLane.dari(info.files.map { it.source })"))
        org.junit.Assert.assertEquals(1, hitung("download/ShareScan.kt", "val lane = SubfolderLane.dari(info.files.map { it.source })"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadHub.kt", "return targets.flatMapTo(HashSet()) { listOf(SubfolderLane.jalur(lane, it), it) }"))
    }
}
class SubfolderLaneWiring3Test {
    @org.junit.Test fun pemakaian() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("download/TargetProbe.kt", "sink.lane = lane"))
        org.junit.Assert.assertEquals(1, hitung("download/TargetProbe.kt", "val diLane = hasAt(SubfolderLane.jalur(lane, name), size) ?: return null"))
        org.junit.Assert.assertEquals(1, hitung("download/ShareScan.kt", "var state = lister.stateOf(SubfolderLane.jalur(lane, p.name), f.size)"))
        org.junit.Assert.assertEquals(1, hitung("ui/BerkasSisa.kt", "return s.copy(paths = listOf(rec.path), keepFolders = SubfolderLane.lepas(SubfolderLane.nama(Sources.idOf(s.link)), rel).contains('/'))"))
    }
}
class SubfolderLaneWiring4Test {
    @org.junit.Test fun dirReader() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("download/ResumeFolder.kt", "val reader = DirReader(ctx, tree, sink.lane)"))
        org.junit.Assert.assertEquals(1, hitung("download/TargetProbe.kt", "val reader = DirReader(ctx, tree, lane)"))
        org.junit.Assert.assertEquals(1, hitung("download/TargetProbe.kt", "internal class DirReader(ctx: android.content.Context, private val tree: Uri, private val lane: String? = null) {"))
    }
}
class SubfolderLaneWiring5Test {
    @org.junit.Test fun siblings() {
        val s = AkarSumber.berkas("download/TargetProbe.kt").readText()
        org.junit.Assert.assertEquals(1, s.lines().count { it.trim() == "val parts = ZipNames.safPath(SubfolderLane.jalur(lane, name)).split('/').filter { it.isNotEmpty() } // M13: nama di folder = bentuk SAF" })
    }
}
