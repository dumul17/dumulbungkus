package app.dumulbungkus

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.36.237 (Fase 5): pemindahan terakhir ke `download/`, `browser/`, `ui/`. Di root hanya `SearchWidget`, sengaja:
 * nama komponennya dipegang launcher (widget yang sudah terpasang hilang kalau diganti) dan dipakai `upd.sh`.
 */
class RootPackageBoundaryTest {
    private fun dir(): File {
        val d = listOf("src/main/java/app/dumulbungkus", "app/src/main/java/app/dumulbungkus").map { File(it) }.firstOrNull { it.isDirectory }
        return checkNotNull(d) { "sumber tidak ketemu dari ${File(".").absolutePath}" }
    }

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
        assertEquals(listOf("AutoZipFlow.kt", "Bandwidth.kt", "BatteryGate.kt", "BeginGate.kt", "CheckState.kt", "ChunkedTransport.kt", "DialogSlot.kt", "DownloadFlow.kt", "DownloadGuards.kt", "DownloadHub.kt", "DownloadLauncher.kt", "DownloadService.kt", "EngineSeam.kt", "EngineWire.kt", "EntrySink.kt", "ErrorMessages.kt", "FlowUi.kt", "FolderLedger.kt", "FolderRemux.kt", "FolderSink.kt", "FolderSummaries.kt", "FolderTarget.kt", "HlsTransport.kt", "Integrity.kt", "Lane.kt", "LinkRefresh.kt", "NameClash.kt", "NameClashSetting.kt", "NetworkCheck.kt", "Notifications.kt", "OldZipCleanup.kt", "ParallelCooldown.kt", "PartIdentity.kt", "PauseGate.kt", "PendingDialog.kt", "PrepareSlot.kt", "QueueControl.kt", "QueueDedup.kt", "ResumeCheck.kt", "ResumeFlow.kt", "ResumeFolder.kt", "ResumeJob.kt", "ResumeState.kt", "RetryState.kt", "ScheduleGate.kt", "SequentialTransport.kt", "ShareScan.kt", "SpeedMeter.kt", "SpeedText.kt", "StartFlow.kt", "SubmitFlow.kt", "TargetProbe.kt", "ZipDirectory.kt", "ZipDownloader.kt", "ZipNames.kt", "ZipTargets.kt"), kt("download").map { it.name }.sorted())
        assertEquals(listOf("AdPicker.kt", "AdRulesDialogs.kt", "AdblockSheet.kt", "AutoUnmute.kt", "BarCustomize.kt", "BottomBar.kt", "BrowserActivity.kt", "BrowserBar.kt", "BrowserContent.kt", "BrowserDialogs.kt", "BrowserLifecycle.kt", "BrowserMenu.kt", "BrowserPanels.kt", "BrowserStartup.kt", "BrowserStore.kt", "BrowserTools.kt", "DiagReport.kt", "DownloadPrompt.kt", "DownloadSettingsText.kt", "FbHomeWatch.kt", "FindBar.kt", "FrameGuard.kt", "FrameRef.kt", "FullscreenVideo.kt", "HeldWebs.kt", "HitDownloads.kt", "HitListAdapter.kt", "HitListDialog.kt", "HitNames.kt", "HitProbe.kt", "HitThumbs.kt", "ImeWatch.kt", "Incognito.kt", "IncognitoTabs.kt", "InlineFile.kt", "InlineSaver.kt", "LinkActions.kt", "LinkPanel.kt", "MediaPolicy.kt", "MediaSniffer.kt", "NavGuard.kt", "NightMode.kt", "PageActions.kt", "PageAutoplay.kt", "PageChrome.kt", "PageEvents.kt", "PageGuards.kt", "PageModes.kt", "PageRecovery.kt", "PageSaver.kt", "PageScripts.kt", "PageTranslate.kt", "ParkedWeb.kt", "PinchZoom.kt", "PopupBar.kt", "PopupWindows.kt", "PullRefresh.kt", "PureMoves.kt", "RequestTap.kt", "SaveFolder.kt", "ScanGate.kt", "ScriptBridges.kt", "ScriptHandles.kt", "ScriptRegistry.kt", "SearchWidgetActivity.kt", "SniffCollector.kt", "SniffHeaders.kt", "SniffViews.kt", "StartPage.kt", "SuggestPanel.kt", "SuggestRow.kt", "SwipeBar.kt", "TabAgent.kt", "TabOps.kt", "TapGate.kt", "UrlTools.kt", "UserAgents.kt", "WebBanner.kt", "WebFactory.kt", "ZoomPanel.kt"), kt("browser").map { it.name }.sorted())
    }
}
