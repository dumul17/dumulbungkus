package app.dumulbungkus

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
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v0.36.18: panel browser mini yang disederhanakan ala browser Via, menggantikan PopupMenu dan dialog daftar lama:
 * - [showMenu]: lembar bawah berisi kisi ikon 5 kolom (ikon di atas, nama di bawah), tombol Tutup browser dan Lipat di dasarnya.
 * - [showTabs]: lembar bawah berisi daftar tab satu baris (ikon globe, judul, X), tab aktif berwarna; tombol + di bawahnya.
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
        footBtn(R.drawable.ic_power, "Tutup browser", onPower)
        footBtn(R.drawable.ic_expand_more, "Lipat menu") {}

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(l.px(8), l.px(16), l.px(8), l.px(8))
        }
        val rows = if (items.size > cols) 2 else 1
        root.addView(pager, l.lp(MATCH, rowH * rows))
        root.addView(foot, l.lp(MATCH, WRAP).apply { topMargin = l.px(4) })
        openSheet(dlg, root)
    }

    // ---------- tab ----------

    /**
     * Daftar tab dibaca langsung dari [BrowserStore] (activity memanggil syncTab dulu). Ketuk baris = [onPick] lalu lembar menutup;
     * X = [onClose] lalu daftar dibangun ulang di tempat (lembar tetap terbuka); + = [onNew] lalu lembar menutup.
     */
    fun showTabs(a: AppCompatActivity, onPick: (Int) -> Unit, onClose: (Int) -> Unit, onNew: () -> Unit) {
        val l = Look(a)
        val dlg = BottomSheetDialog(a)
        val list = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(a).apply { addView(list, ViewGroup.LayoutParams(MATCH, WRAP)) }
        fun render() {
            list.removeAllViews()
            BrowserStore.tabs.forEachIndexed { i, t ->
                val isCur = i == BrowserStore.cur
                val color = if (isCur) l.primary else l.ink
                val title = t.title.ifEmpty { hostOf(t.url).ifEmpty { "Tab baru" } }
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
                row.addView(l.icon(R.drawable.ic_public, color), l.lp(l.px(24), l.px(24)))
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
                    contentDescription = "Tutup tab"
                    setPadding(l.px(13), l.px(13), l.px(13), l.px(13))
                    l.pressable(this)
                    setOnClickListener {
                        onClose(i)
                        render()
                    }
                }
                row.addView(x, l.lp(l.px(48), l.px(48)))
                list.addView(row, l.lp(MATCH, WRAP))
            }
        }
        render()
        val plus = l.icon(R.drawable.ic_add).apply {
            contentDescription = "Tab baru"
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener {
                dlg.dismiss()
                onNew()
            }
        }
        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, l.px(12), 0, l.px(8))
        }
        root.addView(scroll, l.lp(MATCH, WRAP))
        root.addView(plus, l.lp(l.px(48), l.px(48)).apply { topMargin = l.px(4) })
        openSheet(dlg, root)
    }

    // ---------- bookmark dan riwayat ----------

    private fun dayLabel(t: Long): String = when {
        DateUtils.isToday(t) -> "Hari ini"
        DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS) -> "Kemarin"
        else -> SimpleDateFormat("d MMM yyyy", Locale("id", "ID")).format(Date(t))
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
            contentDescription = "Kembali"
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(back, l.lp(l.px(48), l.px(48)))
        val tabBm = l.text("Bookmark", 17f).apply { setPadding(l.px(14), l.px(12), l.px(14), l.px(12)) }
        val tabHis = l.text("Riwayat", 17f).apply { setPadding(l.px(14), l.px(12), l.px(14), l.px(12)) }
        head.addView(tabBm, l.lp(WRAP, WRAP).apply { leftMargin = l.px(8) })
        head.addView(tabHis, l.lp(WRAP, WRAP))
        root.addView(head, l.lp(MATCH, WRAP))
        root.addView(
            View(a).apply { setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40)) },
            l.lp(MATCH, 1),
        )

        val search = EditText(a).apply {
            hint = "Cari"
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
        val clearAll = l.text("Hapus semua", 15f, 0xFFE57373.toInt()).apply {
            setPadding(l.px(12), l.px(16), l.px(12), l.px(16))
            l.pressable(this)
        }
        val editBtn = l.text("Edit", 15f).apply {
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
                    contentDescription = "Hapus"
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
            editBtn.text = if (editing) "Selesai" else "Edit"

            val src = if (onBm) BrowserStore.bookmarks(a) else BrowserStore.history(a).sortedByDescending { it.time }
            val q = query.trim().lowercase()
            val shown = if (q.isEmpty()) src else src.filter { it.title.lowercase().contains(q) || it.url.lowercase().contains(q) }
            list.removeAllViews()
            if (shown.isEmpty()) {
                val msg = when {
                    q.isNotEmpty() -> "Tidak ada hasil"
                    onBm -> "Bookmark masih kosong"
                    else -> "Riwayat masih kosong"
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
                    val day = dayLabel(e.time)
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
                .setMessage("Hapus semua riwayat browser?")
                .setPositiveButton("Hapus") { _, _ ->
                    BrowserStore.clear(a)
                    render()
                }
                .setNegativeButton("Batal", null)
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
