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
class SubfolderLaneRenderTest {
    @org.junit.Test fun render() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "jalur = { PathLabel(a.pending) },"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "PreparingCard(label = a.pending.label, jalur = { PathLabel(a.pending) })"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "PathLabel(p)"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "jalur()"))
    }

    @org.junit.Test fun jalurAntreanDihitungUlangSaatSaklarBerubah() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "val hasil by produceState<Pair<String, Int>?>(p.rencanaTampil, p, rev) {"))
        org.junit.Assert.assertEquals(1, hitung("ui/UnduhScreen.kt", "DownloadHub.segarkanRencana() // saklar MP4 mengubah jalur di kartu Antrean"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "p.autoMp4Jalan = Prefs.autoMp4(this@DownloadService)"))
    }
}
class SubfolderLaneRender2Test {
    @org.junit.Test fun render() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "if (!p.toFolder) return"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "val hasil by produceState<Pair<String, Int>?>(p.rencanaTampil, p, rev) {"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "val shown = ZipNames.ringkasPath(full)"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "jalur()"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "jalur()"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "is DownloadUi.Running -> ProgressCard(state, label, leading, header, jalur, onPause, onCancel)"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadHub.kt", "@Volatile var rencanaTampil: Pair<String, Int>? = null"))
        org.junit.Assert.assertEquals(0, hitung("download/DownloadHub.kt", "fun displayNames(autoMp4: Boolean): List<String> = planNames().map { ZipNames.namaTampil(it, convertMp4, autoMp4) }"))
    }
}
class SubfolderLaneRender3Test {
    @org.junit.Test fun render() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "val first = plan.firstOrNull()?.let { ZipNames.namaTampil(it, p.convertMp4, p.autoMp4Jalan ?: Prefs.autoMp4(ctx)) }"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "val lane = SubfolderLane.dari(p.info.files.map { it.source })"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "ZipNames.susunTampil(listOfNotNull(first), lane)?.let { it.first to plan.size - 1 }.also { p.rencanaTampil = it }"))
        org.junit.Assert.assertEquals(1, hitung("ui/OptionsSheet.kt", "if (toFolder) Text(text = stringResource(R.string.subfolder_per_sumber), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)"))
    }
}
