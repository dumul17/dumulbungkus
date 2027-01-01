package app.dumulbungkus

import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.download.ZipDirectory
import app.dumulbungkus.download.ZipNames
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.106: [ZipNames]. */
class ZipNamesTest {
    @Test fun reportNameIsReserved() {
        val used = ZipNames.newUsed()
        assertEquals("_gagal (2).txt", ZipNames.unique("_gagal.txt", used))
        assertEquals("_gagal (3).txt", ZipNames.unique("_gagal.txt", used))
    }

    @Test fun reportNameInsideFolderIsNotACollision() {
        val used = ZipNames.newUsed()
        assertEquals("Album/_gagal.txt", ZipNames.unique("Album/_gagal.txt", used))
    }

    @Test fun duplicatesGetNumbered() {
        val used = ZipNames.newUsed()
        assertEquals("a.mp4", ZipNames.unique("a.mp4", used))
        assertEquals("a (2).mp4", ZipNames.unique("a.mp4", used))
        assertEquals("a (3).mp4", ZipNames.unique("a.mp4", used))
        assertEquals("Dir/b.v2.txt", ZipNames.unique("Dir/b.v2.txt", used))
        assertEquals("Dir/b.v2 (2).txt", ZipNames.unique("Dir/b.v2.txt", used))
    }

    @Test fun dotInFolderIsNotAnExtension() {
        val used = ZipNames.newUsed()
        assertEquals("v1.2/data", ZipNames.unique("v1.2/data", used))
        assertEquals("v1.2/data (2)", ZipNames.unique("v1.2/data", used))
    }

    @Test fun reportNameMatchesZipDirectory() {
        assertEquals(ZipDirectory.REPORT_NAME, "_gagal.txt")
    }

    @Test fun folderModeDoesNotReserveReportName() {
        // v0.36.109: mode folder tidak menulis laporan, jadi file asli bernama _gagal.txt memakai namanya sendiri
        val used = ZipNames.newUsed(reserveReport = false)
        assertEquals("_gagal.txt", ZipNames.unique("_gagal.txt", used))
        assertEquals("_gagal (2).txt", ZipNames.unique("_gagal.txt", used))
    }

    private fun f(path: String, name: String = path.substringAfterLast('/'), source: String = "terabox") =
        RemoteFile(path = path, name = name, size = 1, dlink = "x", source = source)

    @Test fun zipNameUsesShareTitle() {
        val info = ShareInfo("Album Foto", listOf(f("a.jpg"), f("b.jpg")))
        assertEquals("Album Foto.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameSkipsTitleThatIsAFileName() {
        // v0.35: title TeraBox kadang nama salah satu file; pakai folder teratas
        val info = ShareInfo("002.mp4", listOf(f("Seri/001.mp4"), f("Seri/002.mp4")))
        assertEquals("Seri.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameFallsBackToSourceId() {
        val info = ShareInfo("", listOf(f("a.jpg", source = "pixeldrain"), f("b.jpg", source = "pixeldrain")))
        assertEquals("pixeldrain.zip", ZipNames.fileName(info))
    }

    @Test fun zipNameReplacesIllegalChars() {
        val info = ShareInfo("a:b*c?d", listOf(f("x.jpg"), f("y.jpg")))
        assertEquals("a_b_c_d.zip", ZipNames.fileName(info))
    }

    // ---- v0.36.575 (M13 + NB-L7): nama aktual SAF dan kunci target ----

    @Test fun safSegmentMenggantiKarakterTerlarang() {
        assertEquals("a_b.mp4", ZipNames.safSegment("a:b.mp4"))
        assertEquals("a_b.mp4", ZipNames.safSegment("a?b.mp4")) // dua rencana, satu nama aktual
        assertEquals("video (2).mp4", ZipNames.safSegment("video (2).mp4")) // nama sah tidak disentuh
        assertEquals("Album_1/a_b.mp4", ZipNames.safPath("Album:1/a?b.mp4"))
    }

    private val bersama = app.dumulbungkus.download.NamaPenyimpanan("com.android.externalstorage.documents")

    @Test fun findDirPersisDuluLaluTanpaBedaHuruf() {
        // v0.36.586 (M13): nilai berakhiran -dir = folder; nilai dibedakan supaya urutan terbukti
        val kids = mapOf(
            "film" to "film-dir", "Musik" to "Musik-dir", "musik" to "musik-dir", "Foto" to "Foto-file",
        )
        assertEquals("film-dir", bersama.cariFolder(kids, "Film") { it.endsWith("-dir") })
        assertEquals("musik-dir", bersama.cariFolder(kids, "musik") { it.endsWith("-dir") })
        // dua folder beda huruf dan tidak ada yang persis: ambigu, jangan menebak dari urutan map
        assertEquals(null, bersama.cariFolder(kids, "MUSIK") { it.endsWith("-dir") })
        assertEquals(null, bersama.cariFolder(kids, "foto") { it.endsWith("-dir") })
        assertEquals("folder.", ZipNames.safSegment("folder."))
    }

    @Test fun blockingFileMenyebutBerkasPenghalangFolder() {
        // v0.36.591: nilai berakhiran -file = berkas; folder tidak pernah dilaporkan penghalang
        val kids = mapOf(
            "pict" to "pict-file", "Film" to "Film-dir", "Musik" to "Musik-file", "musik" to "musik-file",
        )
        assertEquals("pict", ZipNames.blockingFile(kids, "pict") { it.endsWith("-file") })
        assertEquals("pict", ZipNames.blockingFile(kids, "Pict") { it.endsWith("-file") })
        assertEquals(null, ZipNames.blockingFile(kids, "film") { it.endsWith("-file") })
        assertEquals(null, ZipNames.blockingFile(kids, "album") { it.endsWith("-file") })
        // beberapa berkas beda huruf: sebut nama rencana, jangan menebak dari urutan map
        assertEquals("MUSIK", ZipNames.blockingFile(kids, "MUSIK") { it.endsWith("-file") })
        // berkas persis + folder beda huruf tunggal: folder sah itu yang dipakai (findDir
        // jalan duluan di FolderSink), berkasnya tidak dilaporkan sebagai penghalang
        val campur = mapOf("pict" to "pict-file", "Pict" to "Pict-dir")
        assertEquals("Pict-dir", bersama.cariFolder(campur, "pict") { it.endsWith("-dir") })
    }

    @Test fun folderTargetsDashSelaluMengunciMp4DanPecahan() {
        // .dash jadi MP4 tanpa saklar convert/autoMp4 (FolderRemux.afterDash tidak ikut gerbang ts)
        val t = ZipNames.folderTargets(listOf("Film.dash"), convertMp4 = false, autoMp4 = false)
        assertEquals(
            setOf(
                "Film.dash", "Film.dash.part", "Film.dash.ppart", "Film.dash.p.part",
                "Film.mp4", "Film video.mp4", "Film suara.m4a",
            ), t,
        )
    }

    @Test fun folderTargetsTsHanyaKalauConvertDanAutoMp4() {
        assertEquals(
            setOf("Seri/ep.ts", "Seri/ep.ts.part", "Seri/ep.ts.ppart", "Seri/ep.ts.p.part"),
            ZipNames.folderTargets(listOf("Seri/ep.ts"), convertMp4 = true, autoMp4 = false),
        )
        assertEquals(
            setOf("Seri/ep.ts", "Seri/ep.ts.part", "Seri/ep.ts.ppart", "Seri/ep.ts.p.part"),
            ZipNames.folderTargets(listOf("Seri/ep.ts"), convertMp4 = false, autoMp4 = true),
        )
        assertEquals(
            setOf("Seri/ep.ts", "Seri/ep.ts.part", "Seri/ep.ts.ppart", "Seri/ep.ts.p.part", "Seri/ep.mp4"),
            ZipNames.folderTargets(listOf("Seri/ep.ts"), convertMp4 = true, autoMp4 = true),
        )
    }

    @Test fun rencanaFolderMembedakanNamaYangSamaSesudahSanitasi() {
        val info = ShareInfo("s", listOf(f("a:b.mp4"), f("a?b.mp4")))
        assertEquals(listOf("a:b.mp4", "a?b (2).mp4"), ZipNames.planNames(info, keepFolders = false, reserveReport = false))
        // tujuan zip tidak berubah
        assertEquals(listOf("a:b.mp4", "a?b.mp4"), ZipNames.planNames(info, keepFolders = false, reserveReport = true))
    }

    @Test fun rencanaFolderMembedakanNamaYangCumaBedaHuruf() {
        val info = ShareInfo("s", listOf(f("A.mp4"), f("a.mp4")))
        assertEquals(listOf("A.mp4", "a (2).mp4"), ZipNames.planNames(info, keepFolders = false, reserveReport = false))
        // tujuan zip tidak berubah
        assertEquals(listOf("A.mp4", "a.mp4"), ZipNames.planNames(info, keepFolders = false, reserveReport = true))
    }

    @Test fun rencanaFolderMenyaringNamaFinalBentukSisa() {
        // v0.36.662: final x.ppart/x.part di folder diberi penanda, entri zip tetap
        val info = ShareInfo("s", listOf(f("x.ppart"), f("y.part"), f("z.mp4")))
        assertEquals(
            listOf("x.ppart (berkas)", "y.part (berkas)", "z.mp4"),
            ZipNames.planNames(info, keepFolders = false, reserveReport = false),
        )
        assertEquals(
            listOf("x.ppart", "y.part", "z.mp4"),
            ZipNames.planNames(info, keepFolders = false, reserveReport = true),
        )
        // kunci target: privat x memesan x.ppart, jadi final x.ppart bentrok
        val privat = ZipNames.folderTargets(listOf("x"), convertMp4 = false, autoMp4 = false)
        val finalPpart = ZipNames.folderTargets(listOf("x.ppart"), convertMp4 = false, autoMp4 = false)
        assertTrue(privat.intersect(finalPpart).isNotEmpty())
    }

    @Test fun finalLeafMemindahAngkaKembarKeDepanEkstensi() {
        assertEquals("a.mp4", ZipNames.finalLeaf("a.mp4", "a.mp4.part"))
        assertEquals("a (1).mp4", ZipNames.finalLeaf("a.mp4", "a.mp4 (1).part"))
        assertEquals("a.mp4", ZipNames.finalLeaf("a.mp4", "a.mp4.ppart"))
        assertEquals("a (1).mp4", ZipNames.finalLeaf("a.mp4", "a.mp4 (1).ppart"))
        assertEquals("a.mp4", ZipNames.finalLeaf("a.mp4", "a.mp4.pa"))
        assertEquals("a.mp4", ZipNames.finalLeaf("a.mp4", null))
    }

    // ---- v0.36.601: zip-slip root share dan bentuk nama lawan ----

    @Test fun rootShareTitikTidakJadiAwalanEntry() {
        // dulu: "../nama.txt" (zip dan folder), "./nama.txt", "C:/nama.txt"
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo("..", listOf(f("../nama.txt"))), true, true))
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo("..", listOf(f("../nama.txt"))), true, false))
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo("a/../..", listOf(f("a/../../nama.txt"))), true, true))
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo(".", listOf(f("./nama.txt"))), true, true))
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo("..\\..", listOf(f("..\\..\\nama.txt"))), true, true))
        assertEquals(listOf("C_/nama.txt"), ZipNames.planNames(ShareInfo("C:", listOf(f("C:/nama.txt"))), true, true))
        // root sah tidak berubah
        assertEquals(listOf("Album/nama.txt"), ZipNames.planNames(ShareInfo("Album", listOf(f("Album/nama.txt"))), true, true))
    }

    @Test fun fallbackDanFlatTidakMeneruskanPathMentah() {
        // dulu semuanya "../evil.txt" / ".."
        assertEquals(listOf("evil.txt"), ZipNames.planNames(ShareInfo("", listOf(f("..", "../evil.txt"))), true, true))
        assertEquals(listOf("file"), ZipNames.planNames(ShareInfo("", listOf(f("", ".."))), true, true))
        assertEquals(listOf("evil.txt"), ZipNames.planNames(ShareInfo("", listOf(f("..", "../evil.txt"))), false, true))
        assertEquals(listOf("x.txt"), ZipNames.planNames(ShareInfo("", listOf(f("a/..", "x.txt"))), false, true))
        assertEquals(listOf("nama.txt"), ZipNames.planNames(ShareInfo("", listOf(f("Album/nama.txt"))), false, true))
    }

    @Test fun safeEntryPathDanSafMenolakSegmenTitik() {
        assertEquals("x.txt", ZipNames.safeEntryPath("../x.txt"))
        assertEquals("x.txt", ZipNames.safeEntryPath("..\\x.txt"))
        assertEquals("abs/x.txt", ZipNames.safeEntryPath("/abs/x.txt"))
        assertEquals("C_/x.txt", ZipNames.safeEntryPath("C:/x.txt"))
        assertEquals("x.txt", ZipNames.safeEntryPath(".. /x.txt")) // bentuk titik/spasi: Windows bisa melipatnya jadi ".."
        assertEquals("a/x.txt", ZipNames.safeEntryPath("a/../../x.txt"))
        assertEquals("file", ZipNames.safeEntryPath(".."))
        // nama sah tidak disentuh
        assertEquals("a:b.mp4", ZipNames.safeEntryPath("a:b.mp4"))
        assertEquals(".hidden/folder.", ZipNames.safeEntryPath(".hidden/folder."))
        assertEquals("_/x.txt", ZipNames.safPath("../x.txt"))
        assertEquals("_", ZipNames.safSegment(".."))
        assertEquals("_", ZipNames.safSegment("."))
        assertEquals(setOf("_/x.ts", "_/x.ts.part", "_/x.ts.ppart", "_/x.ts.p.part", "_/x.mp4"), ZipNames.folderTargets(listOf("../x.ts"), true, true))
        // nama zip dari judul ".." jatuh ke id sumber, bukan "...zip"
        assertEquals("terabox.zip", ZipNames.fileName(ShareInfo("..", listOf(f("a.jpg"), f("b.jpg")))))
        assertEquals("", ZipNames.shareName(ShareInfo("002.mp4", listOf(f("../001.mp4"), f("../002.mp4")))))
    }

    @Test fun folderTargetsNamaAktualBentrokTertangkap() {
        val a = ZipNames.folderTargets(listOf("a:b.mp4"), convertMp4 = true, autoMp4 = true)
        val b = ZipNames.folderTargets(listOf("a?b.mp4"), convertMp4 = true, autoMp4 = true)
        assertEquals(setOf("a_b.mp4", "a_b.mp4.part", "a_b.mp4.ppart", "a_b.mp4.p.part"), a)
        assertEquals(a, b)
    }

    @Test fun judulBerakhiranZipTidakDobel() {
        assertEquals("data.zip", ZipNames.fileName(ShareInfo("data.zip", listOf(f("data.zip")))))
        assertEquals("data.zip", ZipNames.fileName(ShareInfo("data.ZIP", listOf(f("data.ZIP")))))
    }
}

class ZipNamesNamaTampilTest {
    @org.junit.Test fun namaTampil() {
        org.junit.Assert.assertEquals("a/b.mp4", ZipNames.namaTampil("a/b.dash", true, false))
        org.junit.Assert.assertEquals("a/b.ts", ZipNames.namaTampil("a/b.ts", true, false))
        org.junit.Assert.assertEquals("a/b.mp4", ZipNames.namaTampil("a/b.ts", true, true))
        org.junit.Assert.assertEquals("a_b.mp4", ZipNames.namaTampil("a:b.mp4", true, true))
    }
}

class ZipNamesRingkasPathTest {
    @org.junit.Test fun ringkas() {
        org.junit.Assert.assertEquals("Koleksi Lib…/…/01.mp4", ZipNames.ringkasPath("Koleksi Liburan Keluarga Besar 2026/Rekap/01.mp4"))
        org.junit.Assert.assertEquals("terabox/01.mp4", ZipNames.ringkasPath("terabox/01.mp4"))
    }
}

class ZipNamesHardeningTest {
    @org.junit.Test fun kasus() {
        org.junit.Assert.assertEquals("a/b.mp4", ZipNames.namaTampil("a/b.DASH", false, false))
        org.junit.Assert.assertEquals("01.mp4", ZipNames.ringkasPath("01.mp4"))
        org.junit.Assert.assertEquals("terabox/…/01.mp4", ZipNames.ringkasPath("terabox/Rekap/01.mp4"))
    }
}

class ZipNamesSusunTampilTest {
    @org.junit.Test fun susun() {
        org.junit.Assert.assertEquals("a/b.ts", ZipNames.namaTampil("a/b.ts", false, true))
        org.junit.Assert.assertEquals("abcdefgh…tuvwxyz.mp4", ZipNames.ringkasPath("abcdefghijklmnopqrstuvwxyz.mp4"))
        org.junit.Assert.assertEquals("terabox/01.mp4" to 2, ZipNames.susunTampil(listOf("01.mp4", "02.mp4", "03.mp4"), "terabox"))
        org.junit.Assert.assertNull(ZipNames.susunTampil(emptyList(), "terabox"))
    }
}

class ZipNamesEpisodeTest {
    @org.junit.Test fun episode() {
        org.junit.Assert.assertEquals("Liburan …sode 01.mp4", ZipNames.ringkasPath("Liburan Keluarga Episode 01.mp4"))
        org.junit.Assert.assertEquals("Liburan …sode 02.mp4", ZipNames.ringkasPath("Liburan Keluarga Episode 02.mp4"))
    }
}
