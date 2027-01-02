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
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "jalur = { PathLabel(a.pending, if (dest.isNotBlank() && dest.removeSuffix(\".zip\") != a.pending.label) dest else \"\") },"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "PreparingCard(label = a.pending.label, jalur = { PathLabel(a.pending) })"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "PathLabel(p)"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "Box(modifier = Modifier.weight(1f, fill = false)) { jalur() }"))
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
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "Box(modifier = Modifier.weight(1f, fill = false)) { jalur() }"))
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
class SubfolderLaneZipTest {
    @org.junit.Test fun zipOtomatisDanChipBeranda() {
        val auto = AkarSumber.berkas("download/AutoZipFlow.kt").readText()
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "val m = ZipTargets.matchLane(dir, lane, name, if (incognito) emptyList() else Sessions.load(ctx).filter { !it.folder }, link, keep) { probe.looksLikeZip(it.uri) }" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "val tujuan = ZipTargets.ensureLaneDir(ctx, dir, lane)" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "tujuan.createFile(\"application/zip\", probe.freeZipName(tujuan, name))?.uri" })
        org.junit.Assert.assertFalse("dir.createFile(\"application/zip\"" in auto)
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "ZipTargets.ensureLaneDir(ctx, dir, SubfolderLane.dari(files.map { it.source }))?.let { tujuan ->" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "home.createFile(\"application/zip\", probe.freeZipName(home, retryZipName(usable.uri)))?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "tujuan.createFile(\"application/zip\", name)?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "tujuan.createFile(\"application/zip\", probe.uniqueZipName(tujuan, name))?.takeIf { SafFinal.terbuktiKosongUri(ctx, it.uri) }" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "} else if (ZipTargets.urutKandidat(isi, name) { it }.isEmpty()) {" })
        org.junit.Assert.assertEquals(1, auto.lines().count { it.trim() == "val lane = SubfolderLane.dari(info.files.map { it.source })" })
        val zip = AkarSumber.berkas("download/ZipTargets.kt").readText()
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "return root.findFile(lane)?.takeIf { it.isDirectory }" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "laneDir(root, lane)?.let { return it }" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "val made = root.createDirectory(lane ?: return root) ?: return null" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "if (made.name.equals(lane, ignoreCase = true)) {" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "if (SafFinal.namaAnak(ctx, made.uri)?.isEmpty() == true && runCatching { made.delete() }.getOrDefault(false)) {" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "val tempat = if (lane == null) listOf(root) else listOfNotNull(laneDir(root, lane), root)" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "SafFinal.publish(ctx, made.uri, root.uri, made.name, null, null)" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "SafFinal.removed(ctx, made.uri, root.uri, made.name)" })
        org.junit.Assert.assertEquals(1, zip.lines().count { it.trim() == "?: NamaPenyimpanan(root.uri.authority).cariFolder(root.listFiles().associateBy { it.name.orEmpty() }, lane) { it.isDirectory }" })
        val scan = AkarSumber.berkas("download/ShareScan.kt").readText()
        org.junit.Assert.assertEquals(1, scan.lines().count { it.trim() == "val m = ZipTargets.matchLane(dir, lane, zipName, sessions, link, keep) { f ->" })
        org.junit.Assert.assertEquals(1, scan.lines().count { it.trim() == "else if (toFolder) scanFolder(ctx, info, keep) else scanZip(ctx, link, zipName, askZip, keep, busyZips, SubfolderLane.dari(info.files.map { it.source }))" })
    }
}

class SubfolderLaneHasilTest {
    @org.junit.Test fun labelHasil() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "val sub = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }) else null // v0.36.791"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "(d as? DownloadUi.Finished)?.subfolder?.let {"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "finish(lane, item, DownloadUi.Finished(total, failedCount, retry, merged = p.merge != null, toFolder = p.toFolder, subfolder = sub))"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "val hasil = if (sub == null) text else text + \"\\n\" + getString(R.string.done_subfolder, sub)"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "Text(text = stringResource(R.string.done_subfolder, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)"))
    }
}

class SubfolderLaneRiwayatTest {
    @org.junit.Test fun labelRiwayat() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "val subLane = if (p.toFolder) SubfolderLane.dari(p.info.files.map { it.source }).orEmpty() else \"\" // v0.36.792"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "if (!incognito && Sessions.setStatus(this, p.uri.toString(), p.toFolder, p.link, status, failedN, subLane, sorot)) DownloadHub.touchSessions()"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "if (s.subfolder.isEmpty()) \"\" else \" · \" + stringResource(R.string.done_subfolder, s.subfolder),"))
        org.junit.Assert.assertEquals(1, hitung("storage/Sessions.kt", "subfolder = o.optString(\"subfolder\"),"))
        org.junit.Assert.assertEquals(1, hitung("storage/Sessions.kt", "save(ctx, all.map { if (hit(it)) it.copy(status = status, failedCount = failed, subfolder = subfolder, sorot = sorot) else it })"))
        org.junit.Assert.assertEquals(1, hitung("storage/Sessions.kt", ".apply { if (s.subfolder.isNotEmpty()) put(\"subfolder\", s.subfolder) }"))
    }
}

// v0.36.793: remux ikut folder `.part` (sudah di subfolder lane); simpanan langsung browser tetap di root (Direct)
class SubfolderLaneRemuxBrowserTest {
    private fun baca(f: String) = AkarSumber.berkas(f).readText()
    private fun hitung(f: String, baris: String) = baca(f).lines().count { it.trim() == baris }

    @org.junit.Test fun remuxMemakaiFolderTempatPart() {
        // asal `dir`: semua pintu `.part` (termasuk begin) lewat tempat(), bukan nama mentah
        org.junit.Assert.assertEquals(4, hitung("download/FolderSink.kt", "val parts = split(tempat(name))"))
        org.junit.Assert.assertEquals(1, hitung("download/FolderSink.kt", "val dir = dirFor(parts.dropLast(1))"))
        org.junit.Assert.assertEquals(1, hitung("download/FolderSink.kt", "partDir = dir"))
        org.junit.Assert.assertEquals(1, hitung("download/FolderSink.kt", "val dir = partDir ?: return null"))
        org.junit.Assert.assertEquals(1, hitung("download/FolderSink.kt", "return CompletedFile(dir, actual, recordLedger(curName, dir, actual))"))
        org.junit.Assert.assertEquals(1, hitung("download/FolderRemux.kt", "val dir = done?.dir ?: return"))
        // remux tidak boleh membuka root sendiri
        org.junit.Assert.assertFalse("fromTreeUri" in baca("download/FolderRemux.kt"))
    }

    @org.junit.Test fun simpananBrowserTetapDiRoot() {
        listOf("SaveFolder.kt", "InlineSaver.kt", "PageSaver.kt", "HitDownloads.kt").forEach {
            val s = baca("browser/sniff/$it")
            org.junit.Assert.assertFalse(it, "SubfolderLane" in s)
            org.junit.Assert.assertFalse(it, "createDirectory" in s)
        }
        // pintu tulis simpanan langsung: berkas dibuat di root folder pilihan
        org.junit.Assert.assertEquals(1, hitung("browser/sniff/SaveFolder.kt", "root.createFile(\"application/octet-stream\", SafFinal.partName(finalName, private)) // v0.36.681: blob/data/halaman penyamaran .ppart"))
        // HitDownloads mengantre lewat DirectExtractor, jadi lane-nya root
        org.junit.Assert.assertEquals(1, hitung("browser/sniff/HitDownloads.kt", "val extractor = DirectExtractor(rememberHeaders = { from, to ->"))
        // info dari listener (tanpa probe) tidak lewat extractor: sumbernya juga harus Direct
        org.junit.Assert.assertEquals(1, hitung("core/DirectLinks.kt", "source = DirectSource.id,"))
        org.junit.Assert.assertNull(app.dumulbungkus.core.SubfolderLane.nama(app.dumulbungkus.core.DirectSource.id))
    }
}

// v0.36.794: kartu Antrean ramping; baris meta/rincian digabung, ukuran kartu bersama diturunkan
class KartuAntreanRampingTest {
    private fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }

    @org.junit.Test fun ukuranDanBarisGabungan() {
        org.junit.Assert.assertEquals(1, hitung("ui/UiExtras.kt", "internal val CardPad = 8.dp"))
        org.junit.Assert.assertEquals(1, hitung("ui/UiExtras.kt", "internal val CardMin = 96.dp"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "state.paused && p.total > 1 -> add(stringResource(R.string.progress_paused_title, p.index, p.total))"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "text = rincian.joinToString(\" · \"),"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "ringJalan = pr.total > 1 || pr.remuxPercent >= 0,"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "painterResource(if (state.paused) R.drawable.ic_play_circle else R.drawable.ic_pause_circle),"))
        // v0.36.797: ring ikon = progres per file, bukan keseluruhan
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "pr.index > 0 && pr.fileTotal > 0 -> pr.filePercent / 100f"))
        org.junit.Assert.assertEquals(1, hitung("ui/DownloadJobCard.kt", "progress = if (!preparing && p.overallTotal > 0) p.overallPercent / 100f else null, // v0.36.831: total sebagian tetap bilah pasti, bukan animasi menyiapkan"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "jalur = { PathLabel(a.pending, if (dest.isNotBlank() && dest.removeSuffix(\".zip\") != a.pending.label) dest else \"\") },"))
    }
}

// v0.36.795: ketuk ikon kartu lompat ke file tujuan di tab Berkas
class TujuanBerkasTest {
    @org.junit.Test fun segmenFolderLane() {
        org.junit.Assert.assertEquals(
            listOf("drive", "Album") to "Glitch.lrc",
            app.dumulbungkus.ui.segmenTujuan("drive", "/Album/Glitch.lrc"),
        )
        org.junit.Assert.assertEquals(
            emptyList<String>() to "video.mp4",
            app.dumulbungkus.ui.segmenTujuan("", "video.mp4"),
        )
        org.junit.Assert.assertEquals(
            listOf("terabox") to "",
            app.dumulbungkus.ui.segmenTujuan("terabox", ""),
        )
    }

    @org.junit.Test fun pintuKetukIkon() {
        fun hitung(f: String, baris: String) = AkarSumber.berkas(f).readText().lines().count { it.trim() == baris }
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "onClick = { bukaPending(a.pending) },"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "QueuedCard(item = q, onRemove = { onRemoveQueued(q.id) }, onOpenIcon = { bukaPending(q.pending) })"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "leading = { MediaIcon(r.paths, onClick = onOpenIcon) },"))
        org.junit.Assert.assertEquals(1, hitung("ui/AntreanScreen.kt", "MediaIcon(s.paths, onClick = onOpenIcon)"))
        org.junit.Assert.assertEquals(1, hitung("ui/ComposeHostActivity.kt", "onOpenBerkas = { goTo(HostTab.Berkas.ordinal) },"))
        org.junit.Assert.assertEquals(1, hitung("download/DownloadService.kt", "destUri = p.uri,"))
    }
}
