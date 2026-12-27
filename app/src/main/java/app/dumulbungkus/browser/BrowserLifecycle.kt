package app.dumulbungkus.browser

import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import app.dumulbungkus.browser.page.AutoUnmute
import app.dumulbungkus.browser.page.FbHomeWatch
import app.dumulbungkus.browser.page.FrameRef
import app.dumulbungkus.browser.page.HeldWebs
import app.dumulbungkus.browser.page.MediaHold
import app.dumulbungkus.browser.sniff.SniffCollector
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.download.DownloadLauncher
import app.dumulbungkus.vaultsession.VaultHolder

/**
 * v0.36.287: isi siklus hidup [BrowserActivity] (onPause, onResume, onTrimMemory, onDestroy) dipindah apa adanya; urutan dengan
 * `super.*` tetap diputuskan Activity. Yang menyentuh field layar (layar penuh, pemilih berkas, kolam probe, penerjemah, spanduk,
 * unduhan) dan titipan [ParkedWeb] tinggal di Activity lewat [Host]; WebView yang dititipkan dilepas lewat [HeldWebs.park].
 * onSaveInstanceState dan onNewIntent tetap di Activity (hanya menyentuh Bundle/Intent miliknya).
 */
internal class BrowserLifecycle(
    private val host: Host,
    private val collector: SniffCollector,
    private val heldWebs: HeldWebs,
    private val fbHome: FbHomeWatch<WebView>,
) {
    interface Host {
        val web: WebView
        val webReady: Boolean
        val onStart: Boolean
        val closing: Boolean
        val tapOk: () -> Boolean

        /** v0.36.451: onCreate berhenti lebih awal (link TeraBox dikirim ke layar utama): belum ada WebView atau layar yang perlu dilepas. */
        val forwarded: Boolean get() = false

        fun syncTab()
        fun persistTabs()

        /** Layar penuh keluar, pemilih berkas dibatalkan, kolam probe dan penerjemah dimatikan, spanduk popup dan unduhan dilepas (urutan itu). */
        fun releaseScreen()

        /** Ditutup lewat X: simpanan [BrowserStore] direset dan titipan [ParkedWeb] dikosongkan. */
        fun resetStore()

        /** Titipan [ParkedWeb] dikosongkan hanya kalau masih [w] (proses render-nya mati). */
        fun clearParkedIf(w: WebView?)

        /** Dititipkan hidup di [ParkedWeb]. */
        fun park(w: WebView)
    }

    fun paused() {
        // v0.36.407: catat masuk latar buat kunci otomatis vault (opsi "Tidak" tetap kedaluwarsa di latar lama/layar mati)
        try { VaultHolder.get(host.web.context).autoLock.onBackground() } catch (_: Exception) {}
        // video tidak boleh terus berbunyi saat layar ditinggalkan; cookie disimpan ke disk
        // v0.36.137: dijeda eksplisit dulu; lewat sini juga WebView yang nanti dititipkan di ParkedWeb.view (onDestroy menyusul)
        MediaHold.pause(host.web)
        host.web.onPause()
        fbHome.cancel() // v0.36.240: probe tidak boleh menembak selagi halaman dijeda
        CookieManager.getInstance().flush()
        host.syncTab() // alamat/judul terbaru (halaman satu-layar berganti alamat tanpa onPageFinished)
        host.persistTabs()
    }

    fun resumed() {
        // v0.36.563 (M9): antrean unduhan yang ditolak foreground service saat app di latar dimulai lagi
        try { DownloadLauncher.resumeQueued(host.web.context) } catch (_: Exception) {}
        // v0.36.407: balik ke depan lewat batas latar/waktu = vault dikunci sebelum halaman dipakai lagi
        try {
            val vault = VaultHolder.get(host.web.context)
            vault.autoLock.onForeground()
            vault.lockIfExpired()
        } catch (_: Exception) {}
        host.web.onResume()
        // v0.36.157: onPause menyalakan penjaga ([MediaHold.pause]). v0.36.169 (audit #10): kalau Beranda masih menutupi halaman,
        // penjaganya tetap menyala; [showStart] melepasnya begitu halaman semula tampil lagi.
        if (!host.onStart) MediaHold.release(host.web)
        // v0.36.148 (audit #1 antrean): onCreate saja tidak cukup. Activity lain yang sempat memasang izinnya lalu hancur melepasnya
        // (current jadi null) selagi activity ini masih hidup; tanpa dipasang lagi di sini AutoUnmute mati sampai activity dibuat ulang.
        AutoUnmute.permit.set(host.tapOk)
        if (host.webReady) fbHome.arm(host.web) // v0.36.240: balik dari app lain, feed bisa nyangkut skeleton
    }

    /** v0.36.98: memori sempit: WebView tab pembuka yang ditahan dibuang dulu (tab-nya tetap bisa dipulihkan dari keadaan bekunya). */
    @Suppress("DEPRECATION")
    fun trim(level: Int) {
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW &&
            level < android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
        ) {
            heldWebs.dropAll()
        }
    }

    fun destroyed() {
        if (host.forwarded) return // v0.36.451: activity ini ditutup dari onCreate; host.web (lateinit) belum ada
        AutoUnmute.permit.clear(host.tapOk) // v0.36.144: tidak menahan activity ini; tidak menghapus izin activity yang lebih baru
        heldWebs.dropAll() // v0.36.98
        if (FrameRef.onMedia === collector.mediaFromFrame) FrameRef.onMedia = null
        host.releaseScreen()
        if (!host.closing) host.syncTab()
        val web = host.web
        (web.parent as? ViewGroup)?.removeView(web)
        if (host.closing) {
            host.resetStore()
            web.destroy()
            Incognito.wipe(web.context) // ditutup lewat X: sesi penyamaran berakhir
        } else {
            // minimalkan: WebView dititipkan hidup; klien dan konteks activity dilepas supaya activity ini bisa dibuang
            heldWebs.park(web) { v ->
                host.clearParkedIf(v)
                HeldWebs.destroyQuietly(v)
            }
            host.park(web)
        }
    }
}
