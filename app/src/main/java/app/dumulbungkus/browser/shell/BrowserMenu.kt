package app.dumulbungkus.browser.shell

import android.webkit.WebView
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tools.BrowserTools

/**
 * v0.36.277: menu browser dan daftar tombolnya (menu + bar bawah yang bisa disesuaikan), dipindah apa adanya dari
 * [BrowserActivity] (pecah BrowserActivity). Keadaan halaman/tab dibaca hidup lewat [Host] dan tiap aksi diteruskan ke
 * Activity, jadi urutan item, id simpanan, ikon, label, dan status nyala tidak berubah. Layar penyesuaiannya tetap
 * [BarCustomize]; tombol bar bawahnya tetap [BottomBar] (daftarnya dari [barDefs] di sini).
 */
internal class BrowserMenu(
    private val activity: AppCompatActivity,
    private val host: Host,
) {
    interface Host {
        /** WebView tab aktif (dibaca hidup: tab bisa berganti). */
        val web: WebView
        val translatorActive: Boolean
        val desktop: Boolean
        val customUa: Boolean
        val sniffOn: Boolean
        val pageHost: String

        fun newTab()
        fun toggleTranslate()
        fun showHistory()
        fun showBookmarks()
        fun toggleBookmark()
        fun showSearchEngine()
        fun toggleNight()
        fun showClearData()
        fun savePage()
        fun reloadPage()
        fun openFind()
        fun showZoom()
        fun showSource()
        fun toggleDesktop()
        fun showUserAgent()
        fun toggleSniff()
        fun showAdblock()
        fun showPrivacy()
        fun openVault()
        fun addShortcut()
        fun choosePickFolder()
        fun showSettings()
        fun openQueue()
        fun goHome()
        fun shareUrl()
        fun copyPageUrl()
        fun closeBrowser()
        fun goBackOrLeave()
        fun applyAutoplayForHistory(delta: Int)
        fun rebuildBar()
    }

    // ---------- menu, minimalkan, riwayat, setelan (v0.36.5) ----------

    fun show() {
        val bookmarked = host.web.url?.let { BrowserStore.isBookmarked(activity, it) } == true
        val defs = menuDefs(bookmarked)
        val (used, _) = BrowserStore.menuLayout(activity, defs.map { it.id }, BarCustomize.MENU_DEFAULT_HIDDEN)
        val byId = defs.associateBy { it.id }
        // item activity.getString(R.string.br_customize_menu_title) selalu ada di ujung dan tidak bisa disembunyikan, supaya jalan kembali ke pengaturan tidak pernah hilang
        val items = used.mapNotNull { byId[it]?.item } +
            BrowserPanels.MenuItem(R.drawable.ic_widgets, activity.getString(R.string.br_customize_menu_title)) { customizeMenu(defs) } +
            BrowserPanels.MenuItem(R.drawable.ic_settings, activity.getString(R.string.br_customize_bar_title)) { customizeBar() }
        BrowserPanels.showMenu(activity, items, onPower = { host.closeBrowser() })
    }

    /** Urutan di sini = susunan bawaan (halaman 1 lalu halaman 2). Jangan ubah id yang sudah ada: id dipakai di simpanan. */
    fun menuDefs(bookmarked: Boolean, night: Boolean = BrowserStore.nightMode(activity)): List<MenuDef> = listOf(
        MenuDef("tab_baru", activity.getString(R.string.br_browser_new_tab), BrowserPanels.MenuItem(R.drawable.ic_add, activity.getString(R.string.br_browser_new_tab)) { host.newTab() }),
        MenuDef("terjemah", activity.getString(R.string.br_menu_translate), BrowserPanels.MenuItem(R.drawable.ic_translate, activity.getString(R.string.br_menu_translate), host.translatorActive) { host.toggleTranslate() }),
        MenuDef("riwayat", activity.getString(R.string.br_browser_history), BrowserPanels.MenuItem(R.drawable.ic_history, activity.getString(R.string.br_browser_history)) { host.showHistory() }),
        MenuDef("bookmark", activity.getString(R.string.br_browser_bookmark), BrowserPanels.MenuItem(R.drawable.ic_bookmark_border, activity.getString(R.string.br_browser_bookmark)) { host.showBookmarks() }),
        MenuDef(
            "tambah_bookmark",
            activity.getString(R.string.br_menu_add_bookmark),
            BrowserPanels.MenuItem(
                if (bookmarked) R.drawable.ic_star else R.drawable.ic_star_border,
                if (bookmarked) activity.getString(R.string.br_menu_remove_bookmark) else activity.getString(R.string.br_menu_add_bookmark),
                bookmarked,
            ) { host.toggleBookmark() },
        ),
        // v0.36.411: pintu ke brankas password dipindah dari tab Lainnya ke menu browser (seperti Chrome/Brave); buka layar vault sendiri
        MenuDef("password", activity.getString(R.string.br_menu_password), BrowserPanels.MenuItem(R.drawable.ic_key, activity.getString(R.string.br_menu_password)) { host.openVault() }),
        // v0.36.47: empat tombol baru, di halaman pertama setelah bookmark
        MenuDef("mesin_cari", activity.getString(R.string.br_search_engine_title), BrowserPanels.MenuItem(R.drawable.ic_travel_explore, activity.getString(R.string.br_search_engine_title)) { host.showSearchEngine() }),
        MenuDef(
            "malam",
            activity.getString(R.string.br_menu_night_day),
            BrowserPanels.MenuItem(
                if (night) R.drawable.ic_wb_sunny else R.drawable.ic_brightness_2,
                if (night) activity.getString(R.string.br_browser_day_mode) else activity.getString(R.string.br_browser_night_mode),
                night,
            ) { host.toggleNight() },
        ),
        MenuDef("hapus_data", activity.getString(R.string.br_clear_data_title), BrowserPanels.MenuItem(R.drawable.ic_delete_forever, activity.getString(R.string.br_clear_data_title)) { host.showClearData() }),
        MenuDef("simpan", activity.getString(R.string.br_menu_save_page), BrowserPanels.MenuItem(R.drawable.ic_save, activity.getString(R.string.br_browser_save)) { host.savePage() }),
        MenuDef("muat_ulang", activity.getString(R.string.br_menu_reload), BrowserPanels.MenuItem(R.drawable.ic_refresh, activity.getString(R.string.br_menu_reload)) { host.reloadPage() }),
        MenuDef("cari", activity.getString(R.string.br_menu_find_in_page), BrowserPanels.MenuItem(R.drawable.ic_search, activity.getString(R.string.br_menu_find_in_page)) { host.openFind() }),
        MenuDef(
            "zoom",
            activity.getString(R.string.br_menu_zoom_page),
            BrowserPanels.MenuItem(R.drawable.ic_zoom_in, activity.getString(R.string.br_menu_zoom_page), host.web.settings.textZoom != 100) { host.showZoom() },
        ),
        MenuDef("sumber", activity.getString(R.string.br_menu_view_source), BrowserPanels.MenuItem(R.drawable.ic_code, activity.getString(R.string.br_menu_view_source)) { host.showSource() }),
        MenuDef("log", activity.getString(R.string.br_menu_net_log), BrowserPanels.MenuItem(R.drawable.ic_swap_vert, activity.getString(R.string.br_menu_net_log)) { BrowserTools.showNetLog(activity, host.pageHost) }),
        MenuDef("desktop", activity.getString(R.string.br_menu_desktop_mode), BrowserPanels.MenuItem(R.drawable.ic_desktop, activity.getString(R.string.br_menu_desktop_mode), host.desktop) { host.toggleDesktop() }),
        MenuDef("agen", activity.getString(R.string.br_browser_user_agent), BrowserPanels.MenuItem(R.drawable.ic_phone, activity.getString(R.string.br_browser_user_agent), host.customUa) { host.showUserAgent() }),
        MenuDef("pengintai", activity.getString(R.string.br_browser_media_sniffer), BrowserPanels.MenuItem(R.drawable.ic_videocam, activity.getString(R.string.br_browser_media_sniffer), host.sniffOn) { host.toggleSniff() }),
        MenuDef("adblock", activity.getString(R.string.br_menu_adblock), BrowserPanels.MenuItem(R.drawable.ic_shield, activity.getString(R.string.br_menu_adblock), AdBlock.enabled) { host.showAdblock() }),
        // v0.36.462: privasi punya menu sendiri; menyala kalau empat perlindungan bawaan-nyala semuanya nyala
        MenuDef(
            "privasi",
            activity.getString(R.string.br_menu_privacy),
            BrowserPanels.MenuItem(R.drawable.ic_lock, activity.getString(R.string.br_menu_privacy), Privacy.block3p && Privacy.optOut && Privacy.noRtc && Privacy.stripParams) { host.showPrivacy() },
        ),
        // v0.36.413: "Isi password" tidak lagi di menu (id isi_password dihapus; susunan simpanan membuang id tak dikenal). Isi lewat bar native yang muncul saat kolom login difokus.
        MenuDef("pintasan", activity.getString(R.string.br_menu_add_shortcut), BrowserPanels.MenuItem(R.drawable.ic_apps, activity.getString(R.string.br_menu_add_shortcut)) { host.addShortcut() }),
        MenuDef("folder", activity.getString(R.string.br_browser_save_folder), BrowserPanels.MenuItem(R.drawable.ic_folder, activity.getString(R.string.br_browser_save_folder)) { host.choosePickFolder() }),
        MenuDef("setelan", activity.getString(R.string.br_menu_download_settings), BrowserPanels.MenuItem(R.drawable.ic_tune, activity.getString(R.string.br_menu_download_settings)) { host.showSettings() }),
        MenuDef("antrean", activity.getString(R.string.br_menu_download_queue), BrowserPanels.MenuItem(R.drawable.ic_download, activity.getString(R.string.br_menu_download_queue)) { host.openQueue() }),
        // id "layar_utama" dipertahankan (dipakai di simpanan Sesuaikan menu); sejak v0.36.35 isinya Beranda browser (tab kosong), bukan layar utama app
        MenuDef("layar_utama", activity.getString(R.string.br_menu_home), BrowserPanels.MenuItem(R.drawable.ic_home, activity.getString(R.string.br_menu_home)) { host.goHome() }),
        // bawaan tersembunyi: baru muncul kalau ditambahkan lewat Sesuaikan menu
        MenuDef("bagikan", activity.getString(R.string.br_browser_share), BrowserPanels.MenuItem(R.drawable.ic_share, activity.getString(R.string.br_browser_share)) { host.shareUrl() }),
        MenuDef("salin_link", activity.getString(R.string.br_menu_copy_link), BrowserPanels.MenuItem(R.drawable.ic_content_copy, activity.getString(R.string.br_menu_copy_link)) { host.copyPageUrl() }),
    )

    // ---------- bar bawah yang bisa disesuaikan (v0.36.99) ----------

    /** Semua tombol yang bisa ditaruh di bar bawah: Kembali, Maju, lalu semua item menu. Id disimpan, jangan diubah. */
    fun barDefs(bookmarked: Boolean = false): List<MenuDef> = listOf(
        MenuDef("kembali", activity.getString(R.string.br_browser_back), BrowserPanels.MenuItem(R.drawable.ic_arrow_back, activity.getString(R.string.br_browser_back)) { host.goBackOrLeave() }),
        MenuDef("maju", activity.getString(R.string.br_browser_forward), BrowserPanels.MenuItem(R.drawable.ic_arrow_forward, activity.getString(R.string.br_browser_forward)) {
            if (host.web.canGoForward()) {
                host.applyAutoplayForHistory(1) // v0.36.169 (audit #10)
                host.web.goForward()
            }
        }),
    ) + menuDefs(bookmarked)

    /** Bawaan bar: hanya Kembali dan Maju; item lain (termasuk yang baru di versi berikutnya) tidak tampil sampai ditambahkan user. */
    /** Layar Sesuaikan bar bawah ([BarCustomize.bar]); [BottomBar.rebuild] dijalankan tiap susunan berubah. */
    fun customizeBar() = BarCustomize.bar(activity, barDefs(false)) { host.rebuildBar() }

    /** v0.36.32: layar Sesuaikan menu ([BarCustomize.menu]). */
    private fun customizeMenu(defs: List<MenuDef>) = BarCustomize.menu(activity, defs)
}
