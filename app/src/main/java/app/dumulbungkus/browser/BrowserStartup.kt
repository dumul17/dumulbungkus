package app.dumulbungkus.browser

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.WebView
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.browser.tab.TabPlan
import app.dumulbungkus.storage.SniffHeaders

/** v0.36.291: rute awal browser saat WebView baru dibuat (bukan WebView titipan). Murni supaya bisa dites. */
internal sealed class StartRoute {
    /** Keadaan WebView berhasil dipulihkan dari `savedInstanceState`. */
    object Restored : StartRoute()

    /** Alamat dari luar (widget cari); [newTab] = tab aktif sudah berisi, jadi ditambah tab dulu. */
    class Given(val url: String, val newTab: Boolean) : StartRoute()

    class Load(val url: String) : StartRoute()

    object Blank : StartRoute()

    /**
     * v0.36.671 (batch refactor 8): wadah keadaan WebView. Keputusan simpan/pulih per wadah
     * memang beda dan jadi parameter eksplisit, bukan disamakan:
     * - [BUNDLE_SISTEM]: selamat dari kematian proses, jadi keadaan penyamaran tidak boleh
     *   masuk dan hanya dipulihkan untuk tab biasa berpenanda (Bundle warisan tanpa penanda
     *   ditolak: isinya bisa keadaan penyamaran dari versi lama).
     * - [BEKU_MEMORI]: state menempel objek tab itu sendiri di memori proses (pindah tab);
     *   penyamaran boleh, identitasnya tab pemiliknya sendiri.
     * - [UNDO]: catatan tab tertutup; penyamaran tidak pernah dicatat.
     */
    enum class Wadah { BUNDLE_SISTEM, BEKU_MEMORI, UNDO }


    companion object {
        /** Penanda Bundle sistem: keadaan WebView di dalamnya milik tab biasa, bukan penyamaran. */
        const val STATE_WEB_STATE_NORMAL = "webStateNormal"

        fun canSave(wadah: Wadah, incognito: Boolean): Boolean = when (wadah) {
            Wadah.BUNDLE_SISTEM, Wadah.UNDO -> !incognito
            Wadah.BEKU_MEMORI -> true
        }

        fun canRestore(wadah: Wadah, normalMarker: Boolean, incognito: Boolean): Boolean = when (wadah) {
            Wadah.BUNDLE_SISTEM -> normalMarker && !incognito
            Wadah.BEKU_MEMORI -> true
            Wadah.UNDO -> !incognito
        }

        /** [restoreState] dicoba paling dulu; [lastPage] hanya dibaca kalau memang tidak ada tab tersimpan. */
        fun pick(
            restoreState: () -> Boolean,
            given: String?,
            tabUrl: String,
            tabCount: Int,
            maxTabs: Int,
            tabsRestored: Boolean,
            lastPage: () -> String,
        ): StartRoute = when {
            restoreState() -> Restored
            given != null -> Given(given, newTab = tabUrl.isNotEmpty() && tabCount < maxTabs)
            tabUrl.startsWith("http") -> Load(tabUrl)
            else -> {
                // halaman terakhir hanya untuk pemasangan lama yang belum punya tab tersimpan; selain itu halaman tab baru
                val last = if (tabsRestored) "" else lastPage()
                if (last.startsWith("http")) Load(last) else Blank
            }
        }
    }
}

/**
 * v0.36.291: rute hidup parked/restore dipindah dari [BrowserActivity.onCreate], urutan langkahnya sama. [attach] menyiapkan tab dan
 * WebView (titipan atau baru), [route] memilih isi pertama sesudah tampilan terpasang. Keadaan tetap milik Activity lewat [Host].
 */
internal class BrowserStartup(private val context: Context, private val host: Host) {
    interface Host {
        var web: WebView
        var pageUrl: String

        /** Ambil WebView titipan sekaligus kosongkan titipannya. */
        fun takeParked(): WebView?

        fun curTab(): BrowserStore.Tab

        fun createWeb(): WebView

        fun applyAgent()

        /** Pasang izin AutoUnmute, klien WebView, dan susunan bar bawah. */
        fun attach()

        fun setUrlText(url: String)

        fun showStart(on: Boolean)

        fun resumeParked()

        fun openGiven(url: String, forceNormal: Boolean = false)

        fun watchParkedEmpty(w: WebView)

        fun applyRestoredAutoplay()

        fun go(input: String)

        fun persistTabs()
    }

    class Attached(val parked: WebView?, val tabsRestored: Boolean)

    fun attach(forceNormal: Boolean = false): Attached {
        // v0.36.6: WebView hidup lebih lama dari activity (dititipkan saat diminimalkan), jadi dibuat dengan konteks pembungkus
        // yang bisa ditukar: activity dipasang saat browser tampil, dilepas saat dititipkan (tidak membocorkan activity)
        var parked = host.takeParked()
        (parked?.parent as? ViewGroup)?.removeView(parked)
        // v0.36.14: memori kosong (app dimatikan sistem, atau browser ditutup lewat X) -> pulihkan tab dari simpanan
        val restored = BrowserStore.restoreTabs(context)
        if (BrowserStore.tabs.isEmpty()) BrowserStore.tabs.add(BrowserStore.Tab())
        // v0.36.657 (M7): WebView tanpa profil terpisah tidak boleh menghidupkan tab penyamaran sisa versi lama;
        // tabnya dibuang sebelum alamatnya dimuat/ditulis, WebView titipannya ikut dibuang kalau milik tab penyamaran aktif
        if (!Incognito.supported() && BrowserStore.tabs.any { it.incognito }) {
            val before = BrowserStore.tabs.take(BrowserStore.cur + 1).count { !it.incognito }
            if (parked != null && host.curTab().incognito) {
                try { parked.destroy() } catch (_: Exception) { }
                parked = null
            }
            BrowserStore.tabs.removeAll { it.incognito }
            if (BrowserStore.tabs.isEmpty()) BrowserStore.tabs.add(BrowserStore.Tab())
            BrowserStore.cur = (before - 1).coerceIn(0, BrowserStore.tabs.lastIndex)
        }
        // v0.36.41: tidak ada tab penyamaran yang hidup = sisa profil penyamaran (proses dimatikan sistem) dibuang sebelum dipakai lagi
        if (BrowserStore.tabs.none { it.incognito }) Incognito.wipe(context)
        // v0.36.647: profil WebView ditentukan saat dibuat. Permintaan "tab biasa" (login Drive) harus pindah tab dulu,
        // kalau tidak halaman login termuat di WebView profil penyamaran dan cookie-nya tidak terbaca Cek.
        if (parked == null && forceNormal && host.curTab().incognito) {
            // r3: tab biasa kosong dipakai ulang; semua berisi = tambah tab (boleh lewat MAX_TABS),
            // halaman tab biasa terakhir tidak ditimpa login
            val reuse = TabPlan.normalTabForLogin(
                BrowserStore.tabs.map { it.incognito }, BrowserStore.tabs.map { it.url }, BrowserStore.cur,
            )
            if (reuse >= 0) {
                BrowserStore.cur = reuse
            } else {
                BrowserStore.tabs.add(BrowserStore.Tab())
                BrowserStore.cur = BrowserStore.tabs.lastIndex
            }
        }
        host.web = parked ?: host.createWeb()
        if (parked == null && (host.curTab().desktop || host.curTab().ua != 0)) host.applyAgent() // sebelum memuat apa pun
        host.attach()
        return Attached(parked, restored)
    }

    fun route(attached: Attached, given: String?, savedInstanceState: Bundle?, forceNormal: Boolean = false) {
        val parked = attached.parked
        if (parked != null) {
            // dibuka lagi setelah diminimalkan: halaman yang sama, masih hidup (tanpa muat ulang)
            host.pageUrl = parked.url.orEmpty()
            host.setUrlText(host.pageUrl)
            host.showStart(host.pageUrl.isEmpty() && host.curTab().url.isEmpty()) // tab baru yang belum dipakai diminimalkan: halaman tab baru lagi
            host.resumeParked()
            if (given != null) host.openGiven(given, forceNormal) else host.watchParkedEmpty(parked) // v0.36.238: dokumen titipan bisa mengosongkan diri selagi dijeda
            return
        }
        val next = StartRoute.pick(
            restoreState = {
                savedInstanceState != null &&
                    StartRoute.canRestore(
                        StartRoute.Wadah.BUNDLE_SISTEM,
                        savedInstanceState.getBoolean(StartRoute.STATE_WEB_STATE_NORMAL, false),
                        host.curTab().incognito,
                    ) &&
                    host.web.restoreState(savedInstanceState) != null
            },
            given = given,
            tabUrl = host.curTab().url,
            tabCount = BrowserStore.tabs.size,
            maxTabs = BrowserStore.MAX_TABS,
            tabsRestored = attached.tabsRestored,
            lastPage = { SniffHeaders.lastPage(context) },
        )
        when (next) {
            is StartRoute.Restored -> host.applyRestoredAutoplay() // Kembali/Maju dan gulir ikut pulih; v0.36.169: kebijakan autoplay ikut halaman yang dipulihkan
            is StartRoute.Given -> {
                // v0.36.242: WebView masih kosong, jadi tab baru cukup ditambahkan tanpa membekukan yang lama.
                // r3: login Drive (forceNormal) tidak menimpa tab berisi walau penuh: pakai tab biasa kosong
                // lain kalau ada, selain itu tambah tab. Profil WebView sudah biasa (attach memindah tab dulu).
                val reuse = if (forceNormal && host.curTab().url.isNotEmpty()) {
                    TabPlan.normalTabForLogin(
                        BrowserStore.tabs.map { it.incognito }, BrowserStore.tabs.map { it.url }, BrowserStore.cur,
                    )
                } else -1
                if (reuse >= 0) {
                    BrowserStore.cur = reuse
                } else if (next.newTab || (forceNormal && host.curTab().url.isNotEmpty())) {
                    val inc = if (forceNormal || !Incognito.supported()) false else host.curTab().incognito // M7: alamat luar tidak melahirkan tab penyamaran tanpa profil
                    BrowserStore.tabs.add(BrowserStore.Tab().also { it.incognito = inc })
                    BrowserStore.cur = BrowserStore.tabs.lastIndex
                }
                host.go(next.url)
                host.persistTabs()
            }
            is StartRoute.Load -> host.go(next.url) // tab yang tersimpan, atau halaman terakhir pemasangan lama
            is StartRoute.Blank -> host.showStart(true)
        }
    }
}
