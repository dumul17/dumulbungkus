package app.dumulbungkus.browser.shell

import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import app.dumulbungkus.R
import app.dumulbungkus.browser.tab.BrowserStore
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date

/**
 * v0.36.18: panel browser mini yang disederhanakan ala browser Via, menggantikan PopupMenu dan dialog daftar lama:
 * - [showMenu]: lembar bawah berisi kisi ikon 5 kolom (ikon di atas, nama di bawah), tombol Tutup browser dan Lipat di dasarnya.
 * - [showTabs]: lembar bawah berisi daftar tab satu baris (ikon globe atau hantu, judul, X; geser = tutup, lalu Urungkan), tab aktif berwarna; tombol Tab baru dan Penyamaran di bawahnya.
 * - [showLibrary]: panel layar penuh Bookmark / Riwayat dengan kolom Cari, riwayat dikelompokkan per hari, Hapus semua dan Edit di dasarnya.
 * Semuanya hanya tampilan: aksinya (pindah tab, buka alamat, tutup tab) tetap dikerjakan [BrowserActivity] lewat callback,
 * dan datanya tetap di [BrowserStore].
 */
object BrowserPanels {

    /** Satu kotak di kisi menu. [active] = ikon dan nama berwarna utama (fitur sedang menyala). */
    class MenuItem(
        val icon: Int,
        val label: String,
        val active: Boolean = false,
        val onClick: () -> Unit,
    )

    internal class Look(val a: AppCompatActivity) {
        val dp = a.resources.displayMetrics.density
        val ink = MaterialColors.getColor(a, com.google.android.material.R.attr.colorOnSurface, Color.BLACK)
        val surface = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurface, Color.WHITE)
        val primary = MaterialColors.getColor(a, com.google.android.material.R.attr.colorPrimary, Color.BLUE)
        val variant = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSurfaceVariant, Color.DKGRAY)
        val accent = MaterialColors.getColor(a, com.google.android.material.R.attr.colorSecondary, primary)

        fun px(v: Int): Int = (v * dp).toInt()

        fun text(s: String, size: Float, color: Int = ink): TextView = TextView(a).apply {
            text = s
            textSize = size
            setTextColor(color)
        }

        fun icon(res: Int, color: Int = ink): ImageView = ImageView(a).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(color)
        }

        /** Latar riak bawaan tema, supaya baris dan kotak terasa bisa diketuk. */
        fun pressable(v: View) {
            val tv = TypedValue()
            if (a.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                v.setBackgroundResource(tv.resourceId)
            }
        }

        fun lp(w: Int, h: Int): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h)

        fun lp(w: Int, h: Int, weight: Float): LinearLayout.LayoutParams = LinearLayout.LayoutParams(w, h, weight)
    }

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private fun hostOf(url: String): String =
        try {
            Uri.parse(url).host.orEmpty().removePrefix("www.")
        } catch (_: Exception) {
            ""
        }

    private fun openSheet(dlg: BottomSheetDialog, content: View) {
        dlg.setContentView(content)
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.skipCollapsed = true
        dlg.show()
    }

    // ---------- menu ----------

    /**
     * v0.36.29: kisi menu dibatasi 2 baris x 5 kolom per halaman; sisanya digeser ke samping (ViewPager2) dengan titik halaman
     * di dasar lembar, seperti Via. [onPower] = tombol Tutup browser (ikon daya); tombol panah bawah di sebelahnya hanya melipat lembar.
     */
    fun showMenu(a: AppCompatActivity, items: List<MenuItem>, onPower: () -> Unit) {
        val l = Look(a)
        val dlg = BottomSheetDialog(a)
        val cols = 5
        val pages = items.chunked(cols * 2)
        val rowH = l.px(84)

        fun buildPage(page: List<MenuItem>): View {
            val col = LinearLayout(a).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(MATCH, MATCH)
            }
            for (row in page.chunked(cols)) {
                val r = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
                for (item in row) {
                    val color = if (item.active) l.primary else l.ink
                    val cell = LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(l.px(2), l.px(10), l.px(2), l.px(10))
                        l.pressable(this)
                        contentDescription = item.label
                        setOnClickListener {
                            dlg.dismiss()
                            item.onClick()
                        }
                    }
                    cell.addView(l.icon(item.icon, color), l.lp(l.px(24), l.px(24)))
                    val label = l.text(item.label, 11f, color).apply {
                        gravity = Gravity.CENTER
                        maxLines = 2
                        ellipsize = TextUtils.TruncateAt.END
                    }
                    cell.addView(label, l.lp(MATCH, WRAP).apply { topMargin = l.px(6) })
                    r.addView(cell, l.lp(0, MATCH, 1f))
                }
                // baris yang tidak penuh: sisanya diisi kotak kosong supaya lebar kolom tetap sama
                repeat(cols - row.size) { r.addView(View(a), l.lp(0, 1, 1f)) }
                col.addView(r, l.lp(MATCH, rowH))
            }
            return col
        }

        val pager = ViewPager2(a).apply {
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder =
                    object : RecyclerView.ViewHolder(
                        FrameLayout(a).apply { layoutParams = ViewGroup.LayoutParams(MATCH, MATCH) },
                    ) {}

                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val box = holder.itemView as FrameLayout
                    box.removeAllViews()
                    box.addView(buildPage(pages[position]))
                }

                override fun getItemCount(): Int = pages.size
            }
        }

        val dots = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        // v0.36.31: titik dibuat sekali saja, lalu hanya warnanya yang diganti. Dulu titik dibuang dan dibuat ulang tiap halaman terpilih;
        // pemanggilan pertama jatuh di tengah proses tata letak ViewPager2, jadi titiknya tidak pernah terukur (kosong) sampai digeser
        val dotBgs = pages.indices.map { GradientDrawable().apply { shape = GradientDrawable.OVAL } }
        if (pages.size > 1) {
            for (bg in dotBgs) {
                val d = View(a).apply { background = bg }
                dots.addView(d, l.lp(l.px(6), l.px(6)).apply { setMargins(l.px(4), 0, l.px(4), 0) })
            }
        }
        fun paintDots(sel: Int) {
            dotBgs.forEachIndexed { i, bg -> bg.setColor(if (i == sel) l.ink else ColorUtils.setAlphaComponent(l.ink, 90)) }
        }
        paintDots(0)
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) = paintDots(position)
        })

        val foot = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        // penyeimbang selebar dua tombol di kanan, supaya titik halaman tepat di tengah
        foot.addView(View(a), l.lp(l.px(96), 1))
        foot.addView(dots, l.lp(0, WRAP, 1f))
        fun footBtn(res: Int, desc: String, click: () -> Unit) {
            val b = l.icon(res).apply {
                contentDescription = desc
                setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
                l.pressable(this)
                setOnClickListener {
                    dlg.dismiss()
                    click()
                }
            }
            foot.addView(b, l.lp(l.px(48), l.px(48)))
        }
        footBtn(R.drawable.ic_power, a.getString(R.string.br_panels_close_browser), onPower)
        footBtn(R.drawable.ic_expand_more, a.getString(R.string.br_panels_collapse_menu)) {}

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(l.px(8), l.px(16), l.px(8), l.px(8))
        }
        val rows = if (items.size > cols) 2 else 1
        root.addView(pager, l.lp(MATCH, rowH * rows))
        root.addView(foot, l.lp(MATCH, WRAP).apply { topMargin = l.px(4) })
        openSheet(dlg, root)
    }

    // ---------- sesuaikan menu (v0.36.32) ----------

    /** Satu item yang bisa diatur di layar Sesuaikan menu: [name] = nama tetap (tanpa keadaan seperti "Hapus bookmark"). */
    class MenuEntry(val id: String, val icon: Int, val name: String)

    private const val H1 = "#h1"
    private const val H2 = "#h2"

    /**
     * Layar penuh ala Via: satu kisi berisi kepala 1, item yang tampil di menu, kepala 2, lalu item yang disembunyikan.
     * Seret (tahan dulu) mengatur ulang; menyeret melewati kepala 2 = menyembunyikan / menambahkan. Ketuk item = pindah antar bagian.
     * Setiap perubahan langsung dilaporkan lewat [onChange] (untuk disimpan); [onReset] mengembalikan susunan bawaan.
     */
    fun showCustomize(
        a: AppCompatActivity,
        all: List<MenuEntry>,
        used: List<String>,
        hidden: List<String>,
        onChange: (List<String>, List<String>) -> Unit,
        onReset: () -> Pair<List<String>, List<String>>,
        screenTitle: String? = null, // v0.36.99: dipakai juga untuk bar bawah; null = "Sesuaikan menu" dari resource
        note: String? = null,
    ) {
        val l = Look(a)
        val dlg = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        val byId = all.associateBy { it.id }
        val rows = ArrayList<String>()
        fun fill(u: List<String>, h: List<String>) {
            rows.clear()
            rows.add(H1)
            rows.addAll(u)
            rows.add(H2)
            rows.addAll(h)
        }
        fill(used, hidden)

        fun commit() {
            val h2 = rows.indexOf(H2)
            onChange(rows.subList(1, h2).toList(), rows.subList(h2 + 1, rows.size).toList())
        }

        lateinit var rowsAdapter: RecyclerView.Adapter<RecyclerView.ViewHolder>
        rowsAdapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            override fun getItemViewType(position: Int): Int = if (rows[position].startsWith("#")) 0 else 1

            override fun getItemCount(): Int = rows.size

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                val v: View = if (viewType == 0) {
                    l.text("", 14f).apply {
                        alpha = 0.7f
                        gravity = Gravity.CENTER
                        setPadding(l.px(16), l.px(18), l.px(16), l.px(10))
                        layoutParams = ViewGroup.LayoutParams(MATCH, WRAP)
                    }
                } else {
                    LinearLayout(a).apply {
                        orientation = LinearLayout.VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        setPadding(l.px(2), l.px(10), l.px(2), l.px(10))
                        minimumHeight = l.px(84)
                        l.pressable(this)
                        addView(l.icon(R.drawable.ic_add), l.lp(l.px(24), l.px(24)))
                        addView(
                            l.text("", 11f).apply {
                                gravity = Gravity.CENTER
                                maxLines = 2
                                ellipsize = TextUtils.TruncateAt.END
                            },
                            l.lp(MATCH, WRAP).apply { topMargin = l.px(6) },
                        )
                        layoutParams = ViewGroup.LayoutParams(MATCH, WRAP)
                    }
                }
                return object : RecyclerView.ViewHolder(v) {}
            }

            override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                val id = rows[position]
                val v = holder.itemView
                if (id == H1) {
                    (v as TextView).text = a.getString(R.string.br_customize_hint_shown) +
                        (if (note != null) "\n$note" else "")
                    return
                }
                if (id == H2) {
                    (v as TextView).text = a.getString(R.string.br_customize_hint_hidden)
                    return
                }
                val e = byId[id] ?: return
                val box = v as LinearLayout
                (box.getChildAt(0) as ImageView).apply {
                    setImageResource(e.icon)
                    imageTintList = ColorStateList.valueOf(l.ink)
                }
                (box.getChildAt(1) as TextView).text = e.name
                box.alpha = if (position < rows.indexOf(H2)) 1f else 0.55f
                box.setOnClickListener {
                    val i = holder.adapterPosition
                    if (i == RecyclerView.NO_POSITION || rows[i].startsWith("#")) return@setOnClickListener
                    val h2 = rows.indexOf(H2)
                    val item = rows.removeAt(i)
                    val to = if (i < h2) rows.size else h2 // disembunyikan: ke ujung bawah; ditambahkan: tepat di atas kepala 2
                    rows.add(to, item)
                    notifyItemMoved(i, to)
                    notifyItemChanged(to)
                    commit()
                }
            }
        }

        val grid = GridLayoutManager(a, 5).apply {
            spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                override fun getSpanSize(position: Int): Int = if (rows[position].startsWith("#")) 5 else 1
            }
        }
        val rv = RecyclerView(a).apply {
            layoutManager = grid
            adapter = rowsAdapter
            setPadding(l.px(8), 0, l.px(8), l.px(24))
            clipToPadding = false
        }
        ItemTouchHelper(object : ItemTouchHelper.Callback() {
            override fun getMovementFlags(recyclerView: RecyclerView, vh: RecyclerView.ViewHolder): Int {
                val pos = vh.adapterPosition
                if (pos == RecyclerView.NO_POSITION || rows[pos].startsWith("#")) return 0
                return makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT, 0)
            }

            override fun onMove(recyclerView: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
                val from = vh.adapterPosition
                val to = target.adapterPosition
                if (from == RecyclerView.NO_POSITION || to <= 0) return false // tidak boleh di atas kepala 1
                rows.add(to, rows.removeAt(from))
                rowsAdapter.notifyItemMoved(from, to)
                return true
            }

            override fun canDropOver(recyclerView: RecyclerView, current: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean =
                target.adapterPosition > 0

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}

            override fun clearView(recyclerView: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, vh)
                val pos = vh.adapterPosition
                if (pos != RecyclerView.NO_POSITION) vh.itemView.alpha = if (pos < rows.indexOf(H2)) 1f else 0.55f
                commit()
            }
        }).attachToRecyclerView(rv)

        val title = l.text(screenTitle ?: a.getString(R.string.br_customize_menu_title), 17f).apply {
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
        }
        val resetBtn = l.text(a.getString(R.string.br_customize_reset), 14f).apply {
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener {
                val (u, h) = onReset()
                fill(u, h)
                rowsAdapter.notifyDataSetChanged()
            }
        }
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(4), l.px(4), l.px(8), l.px(4))
        }
        val back = l.icon(R.drawable.ic_arrow_back).apply {
            contentDescription = a.getString(R.string.br_browser_back)
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(back, l.lp(l.px(48), l.px(48)))
        head.addView(title, l.lp(0, WRAP, 1f).apply { leftMargin = l.px(8) })
        head.addView(resetBtn, l.lp(WRAP, WRAP))

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(l.surface)
        }
        root.addView(head, l.lp(MATCH, WRAP))
        root.addView(
            View(a).apply { setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40)) },
            l.lp(MATCH, 1),
        )
        root.addView(rv, l.lp(MATCH, 0, 1f))
        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(l.surface))
            w.statusBarColor = l.surface
            w.navigationBarColor = l.surface
            val light = MaterialColors.isColorLight(l.surface)
            val c = WindowInsetsControllerCompat(w, w.decorView)
            c.isAppearanceLightStatusBars = light
            c.isAppearanceLightNavigationBars = light
        }
        dlg.show()
    }

    // ---------- tab ----------

    /**
     * Daftar tab dibaca langsung dari [BrowserStore] (activity memanggil syncTab dulu). Ketuk baris = [onPick] lalu lembar menutup;
     * X atau geser baris ke samping = [onClose] lalu daftar dibangun ulang di tempat (lembar tetap terbuka); setelah tab ditutup
     * muncul baris "Ditutup: nama tab · Urungkan" ([undoLabel] / [onUndo]). Di dasar: Tab baru ([onNew]) dan Penyamaran ([onNewIncognito]),
     * keduanya lalu menutup lembar; kalau ada tab penyamaran, ada juga "Tutup semua tab penyamaran" ([onCloseIncognito]).
     */
    fun showTabs(
        a: AppCompatActivity,
        onPick: (Int) -> Unit,
        onClose: (Int) -> Unit,
        onNew: () -> Unit,
        onNewIncognito: () -> Unit,
        onCloseIncognito: () -> Unit,
        undoLabel: () -> String?,
        onUndo: () -> Unit,
    ) {
        val l = Look(a)
        val dlg = BottomSheetDialog(a)
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply { addView(list, ViewGroup.LayoutParams(MATCH, WRAP)) }
        val undoBar = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(20), 0, l.px(8), 0)
            visibility = View.GONE
        }
        val undoBtn = l.text(a.getString(R.string.br_tabs_undo), 14f, l.primary).apply {
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(l.px(16), 0, l.px(16), 0)
            l.pressable(this)
        }
        val undoText = l.text("", 14f).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        undoBar.addView(undoText, l.lp(0, WRAP, 1f))
        undoBar.addView(undoBtn, l.lp(WRAP, l.px(48)))
        val closeIncog = l.text(a.getString(R.string.br_tabs_close_all_incognito), 14f, l.primary).apply {
            gravity = Gravity.CENTER
            l.pressable(this)
            setOnClickListener {
                dlg.dismiss()
                onCloseIncognito()
            }
        }

        // v0.36.47: Urungkan hilang sendiri setelah beberapa detik ([BrowserStore.UNDO_MS]); dicek tiap detik selagi lembar terbuka
        val recheck = object : Runnable {
            override fun run() {
                if (undoLabel() == null) undoBar.visibility = View.GONE else undoBar.postDelayed(this, 1000)
            }
        }

        fun render() {
            list.removeAllViews()
            val last = undoLabel()
            undoBar.visibility = if (last != null) View.VISIBLE else View.GONE
            undoBar.removeCallbacks(recheck)
            if (last != null) undoBar.postDelayed(recheck, 1000)
            if (last != null) undoText.text = a.getString(R.string.br_tabs_closed, last)
            closeIncog.visibility = if (BrowserStore.tabs.any { it.incognito }) View.VISIBLE else View.GONE
            BrowserStore.tabs.forEachIndexed { i, t ->
                val isCur = i == BrowserStore.cur
                val color = if (isCur) l.primary else l.ink
                val title = t.title.ifEmpty { hostOf(t.url).ifEmpty { a.getString(R.string.br_browser_new_tab) } }
                val row = LinearLayout(a).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    minimumHeight = l.px(56)
                    setPadding(l.px(20), 0, l.px(8), 0)
                    l.pressable(this)
                    setOnClickListener {
                        dlg.dismiss()
                        onPick(i)
                    }
                }
                row.addView(l.icon(if (t.incognito) R.drawable.ic_incognito else R.drawable.ic_public, color), l.lp(l.px(24), l.px(24)))
                val name = l.text(title, 16f, color).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    if (isCur) typeface = Typeface.DEFAULT_BOLD
                }
                row.addView(name, l.lp(0, WRAP, 1f).apply {
                    leftMargin = l.px(16)
                    rightMargin = l.px(8)
                })
                val x = l.icon(R.drawable.ic_close).apply {
                    contentDescription = a.getString(R.string.br_tabs_close_tab)
                    setPadding(l.px(13), l.px(13), l.px(13), l.px(13))
                    l.pressable(this)
                    setOnClickListener {
                        onClose(i)
                        render()
                    }
                }
                row.addView(x, l.lp(l.px(48), l.px(48)))
                swipeToClose(row) {
                    onClose(i)
                    render()
                }
                list.addView(row, l.lp(MATCH, WRAP))
            }
        }
        undoBtn.setOnClickListener {
            onUndo()
            render()
        }
        render()

        fun pill(label: String, icon: Int, go: () -> Unit) =
            MaterialButton(a, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                text = label
                isAllCaps = false
                setIconResource(icon)
                iconGravity = MaterialButton.ICON_GRAVITY_TEXT_START
                setOnClickListener {
                    dlg.dismiss()
                    go()
                }
            }
        val buttons = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(l.px(16), 0, l.px(16), 0)
            addView(pill(a.getString(R.string.br_browser_new_tab), R.drawable.ic_add, onNew), l.lp(0, l.px(48), 1f).apply { marginEnd = l.px(8) })
            addView(pill(a.getString(R.string.br_tabs_incognito), R.drawable.ic_incognito, onNewIncognito), l.lp(0, l.px(48), 1f).apply { marginStart = l.px(8) })
        }
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, l.px(12), 0, l.px(8))
        }
        root.addView(scroll, l.lp(MATCH, WRAP))
        root.addView(undoBar, l.lp(MATCH, l.px(48)))
        root.addView(closeIncog, l.lp(MATCH, l.px(44)))
        root.addView(buttons, l.lp(MATCH, WRAP).apply { topMargin = l.px(4) })
        openSheet(dlg, root)
    }

    /**
     * Geser baris ke kiri atau kanan melewati sepertiga lebarnya = [onDismiss] (baris meluncur keluar dulu); kurang dari itu
     * baris kembali. Selagi menggeser, gulir dan tarik-turun lembar dimatikan; ketukan biasa tetap sampai ke baris.
     */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun swipeToClose(row: View, onDismiss: () -> Unit) {
        val slop = android.view.ViewConfiguration.get(row.context).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var dragging = false
        row.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX
                    downY = e.rawY
                    dragging = false
                    false
                }
                android.view.MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        // batalkan ketukan yang sedang menunggu (riak, tekan-lama)
                        val cancel = android.view.MotionEvent.obtain(e)
                        cancel.action = android.view.MotionEvent.ACTION_CANCEL
                        v.onTouchEvent(cancel)
                        cancel.recycle()
                    }
                    if (dragging) {
                        v.translationX = dx
                        v.alpha = (1f - Math.abs(dx) / v.width).coerceIn(0.2f, 1f)
                        true
                    } else {
                        false
                    }
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) {
                        false
                    } else {
                        dragging = false
                        val dx = v.translationX
                        if (e.actionMasked == android.view.MotionEvent.ACTION_UP && Math.abs(dx) > v.width / 3f) {
                            v.animate().translationX(if (dx > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(120)
                                .withEndAction { onDismiss() }.start()
                        } else {
                            v.animate().translationX(0f).alpha(1f).setDuration(120).start()
                        }
                        true
                    }
                }
                else -> false
            }
        }
    }

    // ---------- bookmark dan riwayat ----------

    private fun dayLabel(a: AppCompatActivity, t: Long): String = when {
        DateUtils.isToday(t) -> a.getString(R.string.br_history_today)
        DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> a.getString(R.string.br_history_yesterday)
        else -> SimpleDateFormat("d MMM yyyy", a.resources.configuration.locales[0]).format(Date(t))
    }

    /**
     * Panel layar penuh: tab Bookmark | Riwayat, kolom Cari, daftar, lalu Hapus semua (hanya Riwayat) dan Edit (tombol X per baris).
     * Ketuk baris = [onOpen] dengan alamatnya lalu panel menutup.
     */
    fun showLibrary(a: AppCompatActivity, startOnBookmarks: Boolean, onOpen: (String) -> Unit) {
        val l = Look(a)
        val dlg = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        var onBm = startOnBookmarks
        var editing = false
        var query = ""

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(l.surface)
            // supaya kolom Cari tidak langsung merebut fokus dan memunculkan keyboard
            isFocusable = true
            isFocusableInTouchMode = true
        }

        // kepala: panah kembali + dua tab
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(4), l.px(4), l.px(4), l.px(4))
        }
        val back = l.icon(R.drawable.ic_arrow_back).apply {
            contentDescription = a.getString(R.string.br_browser_back)
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(back, l.lp(l.px(48), l.px(48)))
        val tabBm = l.text(a.getString(R.string.br_browser_bookmark), 17f).apply { setPadding(l.px(14), l.px(12), l.px(14), l.px(12)) }
        val tabHis = l.text(a.getString(R.string.br_browser_history), 17f).apply { setPadding(l.px(14), l.px(12), l.px(14), l.px(12)) }
        head.addView(tabBm, l.lp(WRAP, WRAP).apply { leftMargin = l.px(8) })
        head.addView(tabHis, l.lp(WRAP, WRAP))
        root.addView(head, l.lp(MATCH, WRAP))
        root.addView(
            View(a).apply { setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40)) },
            l.lp(MATCH, 1),
        )

        val search = EditText(a).apply {
            hint = a.getString(R.string.br_browser_search)
            setSingleLine()
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT
            setTextColor(l.ink)
            setHintTextColor(ColorUtils.setAlphaComponent(l.ink, 128))
            background = GradientDrawable().apply {
                cornerRadius = 24 * l.dp
                setColor(l.variant)
            }
            setPadding(l.px(18), l.px(12), l.px(18), l.px(12))
        }
        root.addView(
            search,
            l.lp(MATCH, WRAP).apply {
                setMargins(l.px(12), l.px(12), l.px(12), l.px(8))
            },
        )

        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply { addView(list, ViewGroup.LayoutParams(MATCH, WRAP)) }
        root.addView(scroll, l.lp(MATCH, 0, 1f))

        root.addView(
            View(a).apply { setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40)) },
            l.lp(MATCH, 1),
        )
        val foot = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(8), 0, l.px(8), 0)
        }
        val clearAll = l.text(a.getString(R.string.br_history_clear_all), 15f, 0xFFE57373.toInt()).apply {
            setPadding(l.px(12), l.px(16), l.px(12), l.px(16))
            l.pressable(this)
        }
        val editBtn = l.text(a.getString(R.string.br_browser_edit), 15f).apply {
            setPadding(l.px(12), l.px(16), l.px(12), l.px(16))
            l.pressable(this)
        }
        foot.addView(clearAll, l.lp(0, WRAP, 1f))
        foot.addView(editBtn, l.lp(WRAP, WRAP))
        root.addView(foot, l.lp(MATCH, WRAP))

        fun row(e: BrowserStore.Entry, rerender: () -> Unit): View {
            val host = hostOf(e.url)
            val title = e.title.ifEmpty { host.ifEmpty { e.url } }
            val r = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(l.px(16), l.px(8), l.px(8), l.px(8))
                l.pressable(this)
                setOnClickListener {
                    dlg.dismiss()
                    onOpen(e.url)
                }
            }
            val letter = (host.firstOrNull() ?: '?').uppercaseChar().toString()
            val badge = l.text(letter, 15f).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(l.variant)
                }
            }
            r.addView(badge, l.lp(l.px(40), l.px(40)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(
                l.text(title, 16f).apply {
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            col.addView(
                l.text(e.url.substringAfter("://").take(80), 13f).apply {
                    alpha = 0.6f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            r.addView(col, l.lp(0, WRAP, 1f).apply { leftMargin = l.px(14) })
            if (editing) {
                val x = l.icon(R.drawable.ic_close).apply {
                    contentDescription = a.getString(R.string.br_browser_delete)
                    setPadding(l.px(13), l.px(13), l.px(13), l.px(13))
                    l.pressable(this)
                    setOnClickListener {
                        if (onBm) BrowserStore.removeBookmark(a, e.url) else BrowserStore.remove(a, e.url)
                        rerender()
                    }
                }
                r.addView(x, l.lp(l.px(48), l.px(48)))
            }
            return r
        }

        fun render() {
            tabBm.alpha = if (onBm) 1f else 0.55f
            tabHis.alpha = if (onBm) 0.55f else 1f
            tabBm.typeface = if (onBm) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            tabHis.typeface = if (onBm) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            clearAll.visibility = if (onBm) View.INVISIBLE else View.VISIBLE
            editBtn.text = if (editing) a.getString(R.string.br_browser_done) else a.getString(R.string.br_browser_edit)

            val src = if (onBm) BrowserStore.bookmarks(a) else BrowserStore.history(a).sortedByDescending { it.time }
            val q = query.trim().lowercase()
            val shown = if (q.isEmpty()) src else src.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
            list.removeAllViews()
            if (shown.isEmpty()) {
                val msg = when {
                    q.isNotEmpty() -> a.getString(R.string.br_browser_no_results)
                    onBm -> a.getString(R.string.br_bookmarks_empty)
                    else -> a.getString(R.string.br_history_empty)
                }
                list.addView(
                    l.text(msg, 15f).apply {
                        alpha = 0.6f
                        gravity = Gravity.CENTER
                        setPadding(0, l.px(48), 0, 0)
                    },
                    l.lp(MATCH, WRAP),
                )
                return
            }
            var lastDay = ""
            for (e in shown) {
                if (!onBm) {
                    val day = dayLabel(a, e.time)
                    if (day != lastDay) {
                        lastDay = day
                        list.addView(
                            l.text(day, 13f).apply {
                                alpha = 0.7f
                                setPadding(l.px(16), l.px(16), l.px(16), l.px(4))
                            },
                            l.lp(MATCH, WRAP),
                        )
                    }
                }
                list.addView(row(e) { render() }, l.lp(MATCH, WRAP))
            }
        }

        tabBm.setOnClickListener {
            onBm = true
            render()
        }
        tabHis.setOnClickListener {
            onBm = false
            render()
        }
        editBtn.setOnClickListener {
            editing = !editing
            render()
        }
        clearAll.setOnClickListener {
            MaterialAlertDialogBuilder(a)
                .setMessage(a.getString(R.string.br_history_clear_confirm))
                .setPositiveButton(a.getString(R.string.br_browser_delete)) { _, _ ->
                    BrowserStore.clear(a)
                    render()
                }
                .setNegativeButton(a.getString(R.string.br_browser_cancel), null)
                .show()
        }
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty()
                render()
            }
        })

        render()
        dlg.setContentView(root)
        dlg.window?.let { w ->
            w.setLayout(MATCH, MATCH)
            w.setBackgroundDrawable(ColorDrawable(l.surface))
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
            w.statusBarColor = l.surface
            w.navigationBarColor = l.surface
            val light = MaterialColors.isColorLight(l.surface)
            val c = WindowInsetsControllerCompat(w, w.decorView)
            c.isAppearanceLightStatusBars = light
            c.isAppearanceLightNavigationBars = light
        }
        dlg.show()
    }
}
