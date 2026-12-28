package app.dumulbungkus.browser.shell

import android.content.Context
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.sniff.DownloadSettingsText
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.extract.DirectLanes
import app.dumulbungkus.storage.Prefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.255 (pecah BrowserActivity, cicilan aman): dialog yang hanya butuh Context, dipindah apa adanya dari [BrowserActivity].
 * Tidak menyentuh WebView maupun tab.
 */
internal object BrowserDialogs {
    /** Dialog pilih mesin pencari untuk pencarian dari kolom alamat dan halaman awal; berlaku untuk semua tab dan diingat. */
    fun searchEngine(context: Context) {
        val engines = BrowserStore.searchEngines
        val cur = engines.indexOfFirst { it.name == BrowserStore.searchEngine(context).name }
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.br_search_engine_title))
            .setSingleChoiceItems(engines.map { it.name }.toTypedArray(), cur) { d, which ->
                d.dismiss()
                BrowserStore.setSearchEngine(context, engines[which])
                BrowserToast.makeText(context, context.getString(R.string.br_search_engine_toast, engines[which].name), Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(context.getString(R.string.br_browser_cancel), null)
            .show()
    }

    /**
     * Dialog Hapus data: centang yang mau dihapus, Oke memanggil [onOk] (hanya kalau ada yang tercentang). Penyimpanan web dan Cookie
     * tidak tercentang bawaan: keduanya milik WebView yang dipakai bersama login TeraBox/Drive di app ini, jadi menghapusnya bisa
     * ikut mengeluarkan login itu. Urutan centang dipakai pemanggil, jangan diubah sendirian.
     */
    fun clearData(context: Context, incognito: Boolean = false, onOk: (BooleanArray) -> Unit) {
        // v0.36.682: dari penyamaran, riwayat/tab tertutup itu milik profil BIASA (penyamaran tidak
        // mencatatnya): labelnya menyebut profil biasa dan bawaannya mati, bukan ikut terhapus diam-diam.
        val labels = arrayOf(
            context.getString(R.string.br_clear_cache),
            context.getString(R.string.br_clear_form_data),
            context.getString(if (incognito) R.string.br_clear_history_normal else R.string.br_browser_history),
            context.getString(if (incognito) R.string.br_clear_recent_normal else R.string.br_clear_recent_tabs),
            context.getString(R.string.br_clear_web_storage),
            context.getString(R.string.br_clear_cookie),
        )
        val checked = booleanArrayOf(true, true, !incognito, !incognito, false, false)
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(if (incognito) R.string.br_clear_data_title_private else R.string.br_clear_data_title))
            .setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
            .setNegativeButton(context.getString(R.string.br_browser_cancel), null)
            .setPositiveButton(context.getString(R.string.br_clear_data_ok)) { _, _ ->
                if (checked.any { it }) onOk(checked)
            }
            .show()
    }

    /** Setelan unduhan browser: jumlah file link langsung yang diunduh bersamaan. */
    fun downloadSettings(context: Context) {
        val dp = context.resources.displayMetrics.density
        val pad = (24 * dp).toInt()
        val label = TextView(context).apply { textSize = 16f }
        val seek = SeekBar(context).apply {
            max = DirectLanes.MAX - 1
            progress = DirectLanes.chosen(context) - 1
        }
        val note = TextView(context).apply {
            textSize = 13f
            alpha = 0.7f
            setPadding(0, (12 * dp).toInt(), 0, 0)
        }
        fun renderLabel(n: Int) {
            label.text = DownloadSettingsText.label(context.getString(R.string.br_dlsettings_label), n)
            val per = if (Prefs.parallelOn(context)) Prefs.parallelCount(context) else 1
            note.text = DownloadSettingsText.note(
                context.getString(R.string.br_dlsettings_note),
                if (per > 1) context.getString(R.string.br_dlsettings_note_parallel, per) else context.getString(R.string.br_dlsettings_note_single),
                n, per,
            )
        }
        renderLabel(seek.progress + 1)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                renderLabel(p + 1)
                if (fromUser) DirectLanes.choose(context, p + 1)
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (16 * dp).toInt(), pad, 0)
            addView(label)
            addView(seek)
            addView(note)
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(context.getString(R.string.br_dlsettings_title))
            .setView(box)
            .setPositiveButton(context.getString(R.string.br_browser_done), null)
            .show()
    }
}
