package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.237 (Fase 5): pemindahan terakhir ke `download/`, `browser/`, `ui/`. Di root hanya `SearchWidget`, sengaja:
 * nama komponennya dipegang launcher (widget yang sudah terpasang hilang kalau diganti) dan dipakai `upd.sh`.
 * v0.36.375 (batch 7): `browser/` dipecah jadi subpackage ads/page/shell/sniff/tab/tools; di akarnya tinggal berkas Activity + siklus hidup.
 */
class RootPackageBoundaryTest {
    private fun dir(): File = AkarSumber.folder()

    private fun kt(sub: String) = File(dir(), sub).listFiles().orEmpty().filter { it.extension == "kt" }

    @Test fun rootHanyaSearchWidget() {
        assertEquals(listOf("SearchWidget.kt"), kt("").map { it.name })
    }

    @Test fun paketSesuaiFolder() {
        for (p in listOf("browser", "download", "ui")) {
            for (f in kt(p)) assertEquals(f.name, "package app.dumulbungkus.$p", f.readLines().first { it.startsWith("package ") })
        }
    }

    @Test fun isiDownloadDanBrowserLengkap() {
        assertEquals(listOf("AutoZipFlow.kt", "Bandwidth.kt", "BatteryGate.kt", "BeginGate.kt", "CheckState.kt", "ChunkedTransport.kt", "DialogSlot.kt", "DirectLanePick.kt", "DownloadFlow.kt", "DownloadGuards.kt", "DownloadHub.kt", "DownloadLauncher.kt", "DownloadService.kt", "EngineSeam.kt", "EngineWire.kt", "EntrySink.kt", "ErrorMessages.kt", "FlowUi.kt", "FolderLedger.kt", "FolderRemux.kt", "FolderSink.kt", "FolderSummaries.kt", "FolderTarget.kt", "HlsTransport.kt", "Integrity.kt", "Lane.kt", "LinkRefresh.kt", "NamaPenyimpanan.kt", "NameClash.kt", "NameClashSetting.kt", "NetworkCheck.kt", "Notifications.kt", "OldZipCleanup.kt", "OrderedParallelFetcher.kt", "ParallelCooldown.kt", "PartIdentity.kt", "PartNames.kt", "PauseGate.kt", "PendingDialog.kt", "PrepareSlot.kt", "QueueControl.kt", "QueueDedup.kt", "ResumeCheck.kt", "ResumeFlow.kt", "ResumeFolder.kt", "ResumeJob.kt", "ResumeState.kt", "RetryState.kt", "SafFinal.kt", "ScheduleGate.kt", "SequentialTransport.kt", "ShareScan.kt", "SpeedMeter.kt", "SpeedText.kt", "StartFlow.kt", "SubmitFlow.kt", "TargetProbe.kt", "TotalSpeed.kt", "ZipDirectory.kt", "ZipDownloader.kt", "ZipNames.kt", "ZipTargets.kt"), kt("download").map { it.name }.sorted())
        assertEquals(listOf("BrowserActivity.kt", "BrowserLifecycle.kt", "BrowserStartup.kt", "CatatanBrowser.kt", "ImeWatch.kt", "SearchWidgetActivity.kt"), kt("browser").map { it.name }.sorted())
    }

    /** v0.36.375 (batch 7): `browser/` dipecah jadi subpackage; isi tiap folder dan package di berkasnya dikunci di sini. */
    private val subBrowser = mapOf(
        "ads" to listOf("AdPicker.kt", "AdRulesDialogs.kt", "AdServiceWorker.kt", "AdblockPanel.kt", "AdblockSheet.kt", "PrivacySheet.kt"),
        "page" to listOf("AppLink.kt", "AppLinkGate.kt", "AutoUnmute.kt", "CaptureScript.kt", "FbHomeWatch.kt", "FrameGuard.kt", "FrameRef.kt", "FullscreenVideo.kt", "HeldWebs.kt", "MediaPolicy.kt", "NavGuard.kt", "NightMode.kt", "PageActions.kt", "PageAutoplay.kt", "PageChrome.kt", "PageEvents.kt", "PageGuards.kt", "PageModes.kt", "PageRecovery.kt", "PageScripts.kt", "PageTranslate.kt", "ParkedWeb.kt", "PinchZoom.kt", "PullRefresh.kt", "RequestTap.kt", "TapGate.kt", "UaHints.kt", "UserAgents.kt", "WebFactory.kt"),
        "shell" to listOf("AutofillPrompt.kt", "BarCustomize.kt", "BottomBar.kt", "BrowserBar.kt", "BrowserContent.kt", "BrowserDialogs.kt", "BrowserGlass.kt", "BrowserMenu.kt", "BrowserPanels.kt", "CapturePrompt.kt", "FindBar.kt", "LinkActions.kt", "LinkPanel.kt", "PopupBar.kt", "PopupWindows.kt", "StartPage.kt", "SuggestPanel.kt", "SuggestRow.kt", "SwipeBar.kt", "UrlTools.kt", "VaultUnlockDialog.kt", "ZoomPanel.kt"),
        "sniff" to listOf("DownloadPrompt.kt", "DownloadSettingsText.kt", "HitDownloads.kt", "HitListAdapter.kt", "HitListDialog.kt", "HitNames.kt", "HitProbe.kt", "HitThumbs.kt", "InlineFile.kt", "InlineSaver.kt", "MediaSniffer.kt", "PageSaver.kt", "SaveFolder.kt", "ScanGate.kt", "SniffCollector.kt", "SniffViews.kt"),
        "tab" to listOf("BrowserStore.kt", "Incognito.kt", "IncognitoTabs.kt", "TabAgent.kt", "TabContext.kt", "TabOps.kt"),
        "tools" to listOf("BrowserTools.kt", "DiagReport.kt", "HostWatch.kt", "NavVerdict.kt", "PopupBurst.kt", "PureMoves.kt") // v0.36.670: NavVerdict batch refactor 7
    )

    @Test fun browserHanyaPunyaSubpackageYangDikenal() {
        assertEquals(subBrowser.keys.sorted(), File(dir(), "browser").listFiles().orEmpty().filter { it.isDirectory }.map { it.name }.sorted())
    }

    @Test fun isiSubpackageBrowserLengkapDanPackageSesuaiFolder() {
        for ((sub, isi) in subBrowser) {
            assertEquals(sub, isi, kt("browser/$sub").map { it.name }.sorted())
            for (f in kt("browser/$sub")) assertEquals(f.name, "package app.dumulbungkus.browser.$sub", f.readLines().first { it.startsWith("package ") })
        }
    }
}
