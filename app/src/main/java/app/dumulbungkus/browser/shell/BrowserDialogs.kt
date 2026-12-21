package app.dumulbungkus.browser.shell

import android.content.Context
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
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
            .setTitle("Mesin pencari")
            .setSingleChoiceItems(engines.map { it.name }.toTypedArray(), cur) { d, which ->
                d.dismiss()
                BrowserStore.setSearchEngine(context, engines[which])
                BrowserToast.makeText(context, "Mesin pencari: ${engines[which].name}", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /**
     * Dialog Hapus data: centang yang mau dihapus, Oke memanggil [onOk] (hanya kalau ada yang tercentang). Penyimpanan web dan Cookie
     * tidak tercentang bawaan: keduanya milik WebView yang dipakai bersama login TeraBox/Drive di app ini, jadi menghapusnya bisa
     * ikut mengeluarkan login itu. Urutan centang dipakai pemanggil, jangan diubah sendirian.
     */
    fun clearData(context: Context, onOk: (BooleanArray) -> Unit) {
        val labels = arrayOf("Cache", "Data formulir", "Riwayat", "Tab yang baru saja ditutup", "Penyimpanan web", "Cookie (Status masuk)")
        val checked = booleanArrayOf(true, true, true, true, false, false)
        MaterialAlertDialogBuilder(context)
            .setTitle("Hapus data")
            .setMultiChoiceItems(labels, checked) { _, i, on -> checked[i] = on }
            .setNegativeButton("Batal", null)
            .setPositiveButton("Oke") { _, _ ->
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
            label.text = DownloadSettingsText.label(n)
            val per = if (Prefs.parallelOn(context)) Prefs.parallelCount(context) else 1
            note.text = DownloadSettingsText.note(n, per)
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
            .setTitle("Setelan unduhan browser")
            .setView(box)
            .setPositiveButton("Selesai", null)
            .show()
    }
}
