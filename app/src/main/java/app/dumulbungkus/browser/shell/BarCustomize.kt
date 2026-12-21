package app.dumulbungkus.browser.shell

import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tools.BarDefaults

/** v0.36.32: satu item menu browser: [id] stabil (disimpan), [name] nama tetap di layar Sesuaikan menu, [item] yang tampil di menu. */
internal class MenuDef(val id: String, val name: String, val item: BrowserPanels.MenuItem)

/**
 * v0.36.268 (pecah BrowserActivity, blok menu/bar langkah 1): layar Sesuaikan menu dan Sesuaikan bar bawah dipindah apa adanya dari
 * [BrowserActivity]. Daftar item ([MenuDef]) dirakit [BrowserMenu]; di sini hanya tampilan
 * penyesuaian dan penyimpanan susunannya ([BrowserStore]).
 */
internal object BarCustomize {
    /** Paling banyak tombol di bar bawah (dari kiri). */
    const val MAX_BAR_SLOTS = 4

    /** Item menu yang tersembunyi bawaannya: baru muncul kalau ditambahkan lewat Sesuaikan menu. */
    val MENU_DEFAULT_HIDDEN = listOf("bagikan", "salin_link")

    /** Layar Sesuaikan bar bawah ([BrowserPanels.showCustomize]): perubahan langsung disimpan dan bar di belakangnya ikut berubah ([rebuild]). */
    fun bar(a: AppCompatActivity, defs: List<MenuDef>, rebuild: () -> Unit) {
        val ids = defs.map { it.id }
        val dflt = BarDefaults.hidden(ids)
        val (used, hidden) = BrowserStore.barLayout(a, ids, dflt)
        BrowserPanels.showCustomize(
            a,
            defs.map { BrowserPanels.MenuEntry(it.id, it.item.icon, it.name) },
            used,
            hidden,
            onChange = { u, h ->
                BrowserStore.saveBarLayout(a, u, h)
                rebuild()
            },
            onReset = {
                BrowserStore.resetBarLayout(a)
                rebuild()
                BrowserStore.barLayout(a, ids, dflt)
            },
            screenTitle = a.getString(R.string.br_customize_bar_title),
            note = a.getString(R.string.br_customize_bar_note, MAX_BAR_SLOTS),
        )
    }

    /** v0.36.32: layar Sesuaikan menu ([BrowserPanels.showCustomize]); perubahan langsung disimpan dan berlaku di menu berikutnya. */
    fun menu(a: AppCompatActivity, defs: List<MenuDef>) {
        val ids = defs.map { it.id }
        val (used, hidden) = BrowserStore.menuLayout(a, ids, MENU_DEFAULT_HIDDEN)
        BrowserPanels.showCustomize(
            a,
            defs.map { BrowserPanels.MenuEntry(it.id, it.item.icon, it.name) },
            used,
            hidden,
            onChange = { u, h -> BrowserStore.saveMenuLayout(a, u, h) },
            onReset = {
                BrowserStore.resetMenuLayout(a)
                BrowserStore.menuLayout(a, ids, MENU_DEFAULT_HIDDEN)
            },
        )
    }
}
