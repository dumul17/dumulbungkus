package app.dumulbungkus.browser.shell

import android.content.res.ColorStateList
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tools.BarDefaults
import app.dumulbungkus.core.ActivePalette

/** Ukuran dan pudar tombol bar bawah (murni, supaya bisa dites). */
internal object BarMetrics {
    /** Padding tiap tombol: makin banyak tombol ([count] 3 atau lebih), makin rapat supaya kolom alamat tetap lebar. */
    fun padFor(count: Int, density: Float): Int = ((if (count >= 3) 8 else 10) * density).toInt()

    /** Maju pudar kalau tidak ada halaman di depan. */
    fun forwardAlpha(can: Boolean): Float = if (can) 1f else 0.35f
}

/**
 * v0.36.269 (pecah BrowserActivity, blok menu/bar langkah 2): tombol bar bawah yang bisa disesuaikan (v0.36.99) dipindah apa
 * adanya dari [BrowserActivity]. [slots] = wadah tombol di kiri kolom alamat; daftar tombolnya ([MenuDef]) dirakit
 * [BrowserMenu] dan diteruskan Activity lewat [Host.defs]. Utas utama saja.
 */
internal class BottomBar(
    private val a: AppCompatActivity,
    private val slots: LinearLayout,
    private val host: Host,
) {
    interface Host {
        /** Semua tombol yang bisa ditaruh di bar ([BrowserMenu.barDefs]); [bookmarked] menentukan ikon bintang. */
        fun defs(bookmarked: Boolean): List<MenuDef>

        /** WebView sudah ada (belum ada selama [BrowserActivity.onCreate] belum sampai ke sana). */
        fun ready(): Boolean

        fun canGoForward(): Boolean

        fun pageUrl(): String?

        /** Activity belum selesai atau hancur. */
        fun alive(): Boolean
    }

    private val buttons = LinkedHashMap<String, ImageButton>()

    /** Ikon Kembali dan Maju yang tidak berubah, supaya [updateState] tidak membangun seluruh daftar menu hanya untuk dua tombol itu. */
    private val staticDefs: Map<String, MenuDef> by lazy {
        mapOf(
            "kembali" to MenuDef("kembali", a.getString(R.string.br_browser_back), BrowserPanels.MenuItem(R.drawable.ic_arrow_back, a.getString(R.string.br_browser_back)) {}),
            "maju" to MenuDef("maju", a.getString(R.string.br_browser_forward), BrowserPanels.MenuItem(R.drawable.ic_arrow_forward, a.getString(R.string.br_browser_forward)) {}),
        )
    }

    /** Pasang ulang tombol di [slots] sesuai susunan simpanan (paling banyak [BarCustomize.MAX_BAR_SLOTS], dari kiri). */
    fun rebuild() {
        val ids = host.defs(false).map { it.id }
        val (used, _) = BrowserStore.barLayout(a, ids, BarDefaults.hidden(ids))
        val show = used.take(BarCustomize.MAX_BAR_SLOTS)
        val pad = BarMetrics.padFor(show.size, a.resources.displayMetrics.density)
        slots.removeAllViews()
        buttons.clear()
        for (id in show) {
            val b = ImageButton(a).apply {
                background = null
                setPadding(pad, pad, pad, pad)
                setOnClickListener {
                    host.defs(false).firstOrNull { it.id == id }?.item?.onClick?.invoke()
                    postDelayed({ if (host.alive()) updateState() }, 350) // status nyala/mati menyusul aksinya
                }
                setOnLongClickListener {
                    host.defs(false).firstOrNull { it.id == id }?.let { BrowserToast.makeText(a, it.name, Toast.LENGTH_SHORT).show() }
                    true
                }
            }
            buttons[id] = b
            slots.addView(b)
        }
        updateState()
    }

    /** Ikon, warna nyala, dan pudarnya Maju untuk tombol bar bawah yang tampil. */
    fun updateState() {
        if (!host.ready() || buttons.isEmpty()) return
        // v0.36.478: tinta/aktif dari palet aktif, bukan XML sistem (navbar pucat 477).
        val ink = ActivePalette.current.onSurface.toInt()
        val primary = ActivePalette.current.primary.toInt()
        buttons["maju"]?.let {
            val can = host.canGoForward()
            it.isEnabled = can
            it.alpha = BarMetrics.forwardAlpha(can)
        }
        val bm = buttons.containsKey("tambah_bookmark") && host.pageUrl()?.let { BrowserStore.isBookmarked(a, it) } == true
        val defs = if (buttons.keys.all { it == "kembali" || it == "maju" }) null else host.defs(bm).associateBy { it.id }
        for ((id, b) in buttons) {
            val item = (defs?.get(id) ?: staticDefs[id])?.item ?: continue
            b.setImageResource(item.icon)
            b.imageTintList = ColorStateList.valueOf(if (item.active) primary else ink)
            b.contentDescription = item.label
        }
    }
}
