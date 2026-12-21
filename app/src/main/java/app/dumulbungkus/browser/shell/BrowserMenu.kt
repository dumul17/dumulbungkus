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
        // item "Sesuaikan menu" selalu ada di ujung dan tidak bisa disembunyikan, supaya jalan kembali ke pengaturan tidak pernah hilang
        val items = used.mapNotNull { byId[it]?.item } +
            BrowserPanels.MenuItem(R.drawable.ic_widgets, "Sesuaikan menu") { customizeMenu(defs) } +
            BrowserPanels.MenuItem(R.drawable.ic_settings, "Sesuaikan bar bawah") { customizeBar() }
        BrowserPanels.showMenu(activity, items, onPower = { host.closeBrowser() })
    }

    /** Urutan di sini = susunan bawaan (halaman 1 lalu halaman 2). Jangan ubah id yang sudah ada: id dipakai di simpanan. */
    fun menuDefs(bookmarked: Boolean, night: Boolean = BrowserStore.nightMode(activity)): List<MenuDef> = listOf(
        MenuDef("tab_baru", "Tab baru", BrowserPanels.MenuItem(R.drawable.ic_add, "Tab baru") { host.newTab() }),
        MenuDef("terjemah", "Terjemahkan", BrowserPanels.MenuItem(R.drawable.ic_translate, "Terjemahkan", host.translatorActive) { host.toggleTranslate() }),
        MenuDef("riwayat", "Riwayat", BrowserPanels.MenuItem(R.drawable.ic_history, "Riwayat") { host.showHistory() }),
        MenuDef("bookmark", "Bookmark", BrowserPanels.MenuItem(R.drawable.ic_bookmark_border, "Bookmark") { host.showBookmarks() }),
        MenuDef(
            "tambah_bookmark",
            "Tambah bookmark",
            BrowserPanels.MenuItem(
                if (bookmarked) R.drawable.ic_star else R.drawable.ic_star_border,
                if (bookmarked) "Hapus bookmark" else "Tambah bookmark",
                bookmarked,
            ) { host.toggleBookmark() },
        ),
        // v0.36.411: pintu ke brankas password dipindah dari tab Lainnya ke menu browser (seperti Chrome/Brave); buka layar vault sendiri
        MenuDef("password", "Password", BrowserPanels.MenuItem(R.drawable.ic_key, "Password") { host.openVault() }),
        // v0.36.47: empat tombol baru, di halaman pertama setelah bookmark
        MenuDef("mesin_cari", "Mesin pencari", BrowserPanels.MenuItem(R.drawable.ic_travel_explore, "Mesin pencari") { host.showSearchEngine() }),
        MenuDef(
            "malam",
            "Mode malam/siang",
            BrowserPanels.MenuItem(
                if (night) R.drawable.ic_wb_sunny else R.drawable.ic_brightness_2,
                if (night) "Mode siang" else "Mode malam",
                night,
            ) { host.toggleNight() },
        ),
        MenuDef("hapus_data", "Hapus data", BrowserPanels.MenuItem(R.drawable.ic_delete_forever, "Hapus data") { host.showClearData() }),
        MenuDef("simpan", "Simpan halaman", BrowserPanels.MenuItem(R.drawable.ic_save, "Simpan") { host.savePage() }),
        MenuDef("muat_ulang", "Muat ulang", BrowserPanels.MenuItem(R.drawable.ic_refresh, "Muat ulang") { host.reloadPage() }),
        MenuDef("cari", "Cari di halaman", BrowserPanels.MenuItem(R.drawable.ic_search, "Cari di halaman") { host.openFind() }),
        MenuDef(
            "zoom",
            "Zoom halaman",
            BrowserPanels.MenuItem(R.drawable.ic_zoom_in, "Zoom halaman", host.web.settings.textZoom != 100) { host.showZoom() },
        ),
        MenuDef("sumber", "Lihat sumber", BrowserPanels.MenuItem(R.drawable.ic_code, "Lihat sumber") { host.showSource() }),
        MenuDef("log", "Log jaringan", BrowserPanels.MenuItem(R.drawable.ic_swap_vert, "Log jaringan") { BrowserTools.showNetLog(activity, host.pageHost) }),
        MenuDef("desktop", "Mode desktop", BrowserPanels.MenuItem(R.drawable.ic_desktop, "Mode desktop", host.desktop) { host.toggleDesktop() }),
        MenuDef("agen", "Agen pengguna", BrowserPanels.MenuItem(R.drawable.ic_phone, "Agen pengguna", host.customUa) { host.showUserAgent() }),
        MenuDef("pengintai", "Pengintai media", BrowserPanels.MenuItem(R.drawable.ic_videocam, "Pengintai media", host.sniffOn) { host.toggleSniff() }),
        MenuDef("adblock", "Adblock", BrowserPanels.MenuItem(R.drawable.ic_shield, "Adblock", AdBlock.enabled) { host.showAdblock() }),
        // v0.36.462: privasi punya menu sendiri; menyala kalau empat perlindungan bawaan-nyala semuanya nyala
        MenuDef(
            "privasi",
            "Privasi",
            BrowserPanels.MenuItem(R.drawable.ic_lock, "Privasi", Privacy.block3p && Privacy.optOut && Privacy.noRtc && Privacy.stripParams) { host.showPrivacy() },
        ),
        // v0.36.413: "Isi password" tidak lagi di menu (id isi_password dihapus; susunan simpanan membuang id tak dikenal). Isi lewat bar native yang muncul saat kolom login difokus.
        MenuDef("pintasan", "Tambah pintasan", BrowserPanels.MenuItem(R.drawable.ic_apps, "Tambah pintasan") { host.addShortcut() }),
        MenuDef("folder", "Folder simpan", BrowserPanels.MenuItem(R.drawable.ic_folder, "Folder simpan") { host.choosePickFolder() }),
        MenuDef("setelan", "Setelan unduhan", BrowserPanels.MenuItem(R.drawable.ic_tune, "Setelan unduhan") { host.showSettings() }),
        MenuDef("antrean", "Antrean unduhan", BrowserPanels.MenuItem(R.drawable.ic_download, "Antrean unduhan") { host.openQueue() }),
        // id "layar_utama" dipertahankan (dipakai di simpanan Sesuaikan menu); sejak v0.36.35 isinya Beranda browser (tab kosong), bukan layar utama app
        MenuDef("layar_utama", "Beranda", BrowserPanels.MenuItem(R.drawable.ic_home, "Beranda") { host.goHome() }),
        // bawaan tersembunyi: baru muncul kalau ditambahkan lewat Sesuaikan menu
        MenuDef("bagikan", "Bagikan", BrowserPanels.MenuItem(R.drawable.ic_share, "Bagikan") { host.shareUrl() }),
        MenuDef("salin_link", "Salin link", BrowserPanels.MenuItem(R.drawable.ic_content_copy, "Salin link") { host.copyPageUrl() }),
    )

    // ---------- bar bawah yang bisa disesuaikan (v0.36.99) ----------

    /** Semua tombol yang bisa ditaruh di bar bawah: Kembali, Maju, lalu semua item menu. Id disimpan, jangan diubah. */
    fun barDefs(bookmarked: Boolean = false): List<MenuDef> = listOf(
        MenuDef("kembali", "Kembali", BrowserPanels.MenuItem(R.drawable.ic_arrow_back, "Kembali") { host.goBackOrLeave() }),
        MenuDef("maju", "Maju", BrowserPanels.MenuItem(R.drawable.ic_arrow_forward, "Maju") {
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
