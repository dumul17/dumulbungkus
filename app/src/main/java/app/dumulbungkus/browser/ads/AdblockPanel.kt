package app.dumulbungkus.browser.ads

import android.app.Dialog
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.ColorUtils
import androidx.core.view.WindowInsetsControllerCompat
import app.dumulbungkus.R
import app.dumulbungkus.browser.shell.BrowserPanels
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch

/**
 * v0.36.68: panel Adblock layar penuh, gaya sama dengan Bookmark/Riwayat ([BrowserPanels.showLibrary]) dan Log jaringan.
 * Tiap fitur satu baris: ikon bulat, judul, penjelasan singkat, lalu saklar (fitur nyala/mati) atau panah (membuka layar lain).
 * Hanya tampilan: isi baris dan aksinya dibangun AdblockSheet.show; panel ini membangun ulang daftar setiap kali
 * [Ctl.refresh] dipanggil atau jendelanya kembali fokus (mis. setelah dialog Aturan iklan saya ditutup).
 */
object AdblockPanel {

    /** Pegangan yang diberikan ke aksi baris: segarkan daftar, atau tutup panel. */
    class Ctl(val refresh: () -> Unit, val close: () -> Unit)

    /**
     * Satu baris fitur. [checked] != null = baris saklar; [value] = teks kecil di kanan baris aksi (mis. jumlah aturan);
     * [enabled] = false membuat baris redup dan tidak bisa diketuk (fitur yang butuh adblock menyala).
     */
    class Row(
        val icon: Int,
        val title: String,
        val desc: String,
        val checked: Boolean? = null,
        val value: String? = null,
        val enabled: Boolean = true,
        /** v0.36.464: bawaan saklar (null = tidak ditandai, mis. izin per situs). */
        val defaultChecked: Boolean? = null,
        /** v0.36.464: bawaan untuk baris pemilih yang menampilkan [value]. */
        val defaultValue: String? = null,
        val onClick: (Ctl) -> Unit,
    )

    class Section(val title: String, val rows: List<Row>, val note: String? = null)

    /** Kartu status di atas daftar: [on] = perlindungan aktif di halaman ini. */
    class Status(val on: Boolean, val headline: String, val sub: String)

    /** v0.36.464: label baris yang menyimpang dari bawaan; null kalau sama atau tidak ditandai. */
    fun changedLabel(text: (Int, Array<out Any>) -> String, checked: Boolean?, defaultChecked: Boolean?, value: String? = null, defaultValue: String? = null): String? {
        val bawaan = when {
            checked != null && defaultChecked != null && checked != defaultChecked -> text(if (defaultChecked) R.string.br_panel_on else R.string.br_panel_off, emptyArray())
            value != null && defaultValue != null && value != defaultValue -> defaultValue.lowercase()
            else -> return null
        }
        return text(R.string.br_panel_changed_from_default, arrayOf(bawaan))
    }

    fun changedSummary(text: (Int, Array<out Any>) -> String, count: Int): String? =
        if (count > 0) text(R.string.br_panel_changed_summary, arrayOf(count)) else null

    private fun Row.changed(ctx: Context) = changedLabel({ id, args -> ctx.getString(id, *args) }, checked, defaultChecked, value, defaultValue)

    /** v0.36.465: satu setelan untuk reset: nilai sekarang, bawaan (keduanya teks tampilan), dan cara mengembalikannya. */
    class Setting(val title: String, val current: String, val default: String, val apply: () -> Unit)

    fun onOff(ctx: Context, on: Boolean): String = ctx.getString(if (on) R.string.br_panel_on else R.string.br_panel_off)

    /** Hanya yang menyimpang dari bawaan. */
    fun resetPlan(all: List<Setting>): List<Setting> = all.filter { it.current != it.default }

    fun resetLines(plan: List<Setting>): String = plan.joinToString("\n") { "• ${it.title}: ${it.current} → ${it.default}" }

    /** Tombol di kaki panel; [enabled] = false berarti semua sudah sesuai bawaan. */
    class Footer(val title: String, val enabled: Boolean, val onClick: (Ctl) -> Unit)

    private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    fun show(
        a: AppCompatActivity,
        status: () -> Status,
        build: () -> List<Section>,
        onDismiss: () -> Unit,
        title: String? = null,
        icon: Int = R.drawable.ic_shield,
        footer: (() -> Footer)? = null,
    ) {
        val l = BrowserPanels.Look(a)
        val dlg = Dialog(a, android.R.style.Theme_DeviceDefault_NoActionBar)
        lateinit var ctl: Ctl

        val root = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(l.surface)
        }

        // kepala: panah kembali + judul
        val head = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(l.px(4), l.px(4), l.px(8), l.px(4))
        }
        val back = l.icon(R.drawable.ic_arrow_back).apply {
            contentDescription = a.getString(R.string.br_panel_back)
            setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
            l.pressable(this)
            setOnClickListener { dlg.dismiss() }
        }
        head.addView(back, l.lp(l.px(48), l.px(48)))
        head.addView(
            l.text(title ?: a.getString(R.string.br_adblock), 17f).apply { typeface = Typeface.DEFAULT_BOLD },
            l.lp(0, WRAP, 1f).apply { leftMargin = l.px(8) },
        )
        root.addView(head, l.lp(MATCH, WRAP))
        root.addView(
            View(a).apply { setBackgroundColor(ColorUtils.setAlphaComponent(l.ink, 40)) },
            l.lp(MATCH, 1),
        )

        val list = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, l.px(24))
        }
        val scroll = ScrollView(a).apply { addView(list, ViewGroup.LayoutParams(MATCH, WRAP)) }
        root.addView(scroll, l.lp(MATCH, 0, 1f))

        fun statusCard(s: Status, summary: String?): View {
            val card = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(l.px(16), l.px(16), l.px(16), l.px(16))
                background = GradientDrawable().apply {
                    cornerRadius = 20 * l.dp
                    setColor(if (s.on) ColorUtils.setAlphaComponent(l.primary, 40) else l.variant)
                }
            }
            val badge = l.icon(icon, if (s.on) l.surface else l.ink).apply {
                setPadding(l.px(12), l.px(12), l.px(12), l.px(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (s.on) l.primary else ColorUtils.setAlphaComponent(l.ink, 30))
                }
            }
            card.addView(badge, l.lp(l.px(48), l.px(48)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            col.addView(l.text(s.headline, 17f).apply { typeface = Typeface.DEFAULT_BOLD })
            col.addView(
                l.text(s.sub, 13f).apply {
                    alpha = 0.7f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                },
            )
            summary?.let { col.addView(l.text(it, 13f, l.primary)) }
            card.addView(col, l.lp(0, WRAP, 1f).apply { leftMargin = l.px(14) })
            return card
        }

        fun rowView(r: Row): View {
            val on = r.checked == true
            val v = LinearLayout(a).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(l.px(16), l.px(10), l.px(16), l.px(10))
                alpha = if (r.enabled) 1f else 0.4f
                if (r.enabled) {
                    l.pressable(this)
                    setOnClickListener { r.onClick(ctl) }
                }
            }
            val badge = l.icon(r.icon, if (on) l.primary else l.ink).apply {
                setPadding(l.px(10), l.px(10), l.px(10), l.px(10))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(if (on) ColorUtils.setAlphaComponent(l.primary, 48) else l.variant)
                }
            }
            v.addView(badge, l.lp(l.px(40), l.px(40)))
            val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
            // v0.36.120: judul dan penjelasan tampil penuh (dulu dipotong "..." di 2 dan 4 baris, penjelasan panjang tidak terbaca)
            col.addView(l.text(r.title, 16f))
            r.changed(a)?.let { col.addView(l.text(it, 12f, l.primary).apply { typeface = Typeface.DEFAULT_BOLD }) }
            col.addView(
                l.text(r.desc, 13f).apply {
                    alpha = 0.75f
                },
                l.lp(MATCH, WRAP).apply { topMargin = l.px(2) },
            )
            v.addView(col, l.lp(0, WRAP, 1f).apply { leftMargin = l.px(14) })
            if (r.checked != null) {
                // saklar hanya penanda: ketukan ditangani seluruh baris
                val sw = MaterialSwitch(a).apply {
                    isChecked = on
                    isClickable = false
                    isFocusable = false
                }
                v.addView(sw, l.lp(WRAP, WRAP).apply { leftMargin = l.px(10) })
            } else {
                r.value?.let {
                    v.addView(
                        l.text(it, 14f).apply { alpha = 0.7f },
                        l.lp(WRAP, WRAP).apply { leftMargin = l.px(10) },
                    )
                }
                val chevron = l.icon(R.drawable.ic_arrow_forward).apply { alpha = 0.45f }
                v.addView(chevron, l.lp(l.px(20), l.px(20)).apply { leftMargin = l.px(8) })
            }
            return v
        }

        fun render() {
            val y = scroll.scrollY
            list.removeAllViews()
            val sections = build()
            list.addView(
                statusCard(status(), changedSummary({ id, args -> a.getString(id, *args) }, sections.sumOf { s -> s.rows.count { it.changed(a) != null } })),
                l.lp(MATCH, WRAP).apply { setMargins(l.px(16), l.px(16), l.px(16), l.px(4)) },
            )
            for (s in sections) {
                list.addView(
                    l.text(s.title, 13f, l.accent).apply {
                        typeface = Typeface.DEFAULT_BOLD
                        setPadding(l.px(16), l.px(20), l.px(16), l.px(4))
                    },
                    l.lp(MATCH, WRAP),
                )
                s.note?.let {
                    list.addView(
                        l.text(it, 12f).apply {
                            alpha = 0.55f
                            setPadding(l.px(16), 0, l.px(16), l.px(4))
                        },
                        l.lp(MATCH, WRAP),
                    )
                }
                for (r in s.rows) list.addView(rowView(r), l.lp(MATCH, WRAP))
            }
            footer?.invoke()?.let { f ->
                list.addView(
                    l.text(if (f.enabled) f.title else a.getString(R.string.br_panel_already_default), 15f, l.primary).apply {
                        typeface = Typeface.DEFAULT_BOLD
                        gravity = Gravity.CENTER
                        setPadding(l.px(16), l.px(14), l.px(16), l.px(14))
                        alpha = if (f.enabled) 1f else 0.4f
                        if (f.enabled) {
                            l.pressable(this)
                            setOnClickListener { f.onClick(ctl) }
                        }
                    },
                    l.lp(MATCH, WRAP).apply { topMargin = l.px(16) },
                )
            }
            list.addView(
                l.text(a.getString(R.string.br_panel_reload_note), 12f).apply {
                    alpha = 0.55f
                    setPadding(l.px(16), l.px(20), l.px(16), 0)
                },
                l.lp(MATCH, WRAP),
            )
            scroll.post { scroll.scrollTo(0, y) }
        }

        ctl = Ctl(refresh = { if (dlg.isShowing) render() }, close = { dlg.dismiss() })
        // dialog di atas panel (aturan saya, sapuan, dll.) bisa mengubah angka: segarkan begitu panel kembali fokus
        root.viewTreeObserver.addOnWindowFocusChangeListener { has -> if (has && dlg.isShowing) render() }
        dlg.setOnDismissListener { onDismiss() }

        render()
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
}
