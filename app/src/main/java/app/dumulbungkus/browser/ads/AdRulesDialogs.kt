package app.dumulbungkus.browser.ads

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import app.dumulbungkus.adblock.AdRules
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.247: dialog "Aturan iklan saya" (daftar, tambah, impor, ekspor), dipindah dari [BrowserActivity] tanpa mengubah
 * perilaku. Tidak menyimpan keadaan dan tidak menyentuh WebView; data lewat [AdRules].
 */
internal class AdRulesDialogs(private val activity: Activity) {
    /**
     * Daftar "Aturan iklan saya" (v0.36.77: satu daftar untuk semua aturan, termasuk yang diimpor). Ada kolom cari; ketuk satu
     * aturan untuk menghapusnya (daftar dibuka lagi sesudahnya, dengan pencarian yang sama, supaya bisa menghapus beruntun).
     * Tambah = ketik atau tempel aturan sendiri (ekspor ada di baris panel Adblock).
     */
    fun showMyRules(query: String = "") {
        val all = AdRules.userEntries()
        if (all.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle("Aturan iklan saya")
                .setMessage("Belum ada. Tambah sendiri, impor dari clipboard (Menu > Adblock > Impor aturan), atau Menu > Adblock > Tandai iklan lalu ketuk iklan di halaman.")
                .setPositiveButton("Tambah") { _, _ -> showAddRules() }
                .setNegativeButton("Tutup", null)
                .show()
            return
        }
        val dp = activity.resources.displayMetrics.density
        val shown = ArrayList<AdRules.Entry>()
        val labels = ArrayList<String>()
        val ad = android.widget.ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels)
        val input = EditText(activity).apply {
            hint = "Cari aturan"
            setSingleLine(true)
            setText(query)
        }
        val list = ListView(activity).apply { adapter = ad }
        fun refill(q: String) {
            val k = q.trim().lowercase()
            shown.clear()
            shown.addAll(if (k.isEmpty()) all else all.filter { it.label.lowercase().contains(k) })
            labels.clear()
            labels.addAll(shown.map { it.label })
            ad.notifyDataSetChanged()
        }
        refill(query)
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (8 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (320 * dp).toInt()))
        }
        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle("Aturan iklan saya (${all.size})")
            .setView(box)
            .setPositiveButton("Tambah") { _, _ -> showAddRules() }
            .setNegativeButton("Tutup", null)
            .create()
        input.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                refill(s?.toString() ?: "")
            }
        })
        list.setOnItemClickListener { _, _, i, _ ->
            val e = shown.getOrNull(i) ?: return@setOnItemClickListener
            MaterialAlertDialogBuilder(activity)
                .setTitle("Hapus aturan ini?")
                .setMessage(e.label)
                .setPositiveButton("Hapus") { _, _ ->
                    AdRules.removeUser(activity, e)
                    dlg.dismiss()
                    showMyRules(input.text.toString())
                }
                .setNegativeButton("Batal", null)
                .show()
        }
        dlg.show()
    }

    /** v0.36.77: ketik atau tempel aturan sendiri (satu per baris), atau tempel adrules.json utuh. */
    private fun showAddRules() {
        val dp = activity.resources.displayMetrics.density
        val input = EditText(activity).apply {
            hint = "iklan.com"
            minLines = 4
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or android.text.InputType.TYPE_TEXT_VARIATION_URI
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((20 * dp).toInt(), (4 * dp).toInt(), (20 * dp).toInt(), 0)
            addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Tambah aturan iklan")
            .setMessage(
                "Satu aturan per baris:\n" +
                    "iklan.com  (blokir sumber; boleh banyak sekaligus, pisah koma/spasi/baris)\n" +
                    "/bn/alternative/  (blokir alamat berisi ini)\n" +
                    "situs.com##.selektor  (sembunyikan elemen; tanpa situs = semua situs)\n" +
                    "situs.com|/api/ads  (jawab kosong)\n" +
                    "situs.com##+js(aopr, a.b.c)  (scriptlet: aopr, set, wod; wajib sebut situs; #@# = pengecualian)\n" +
                    "situs.com##+js(timer, 10)  (percepat hitung mundur berbasis timer, faktor 2-20)\n" +
                    "Boleh juga tempel adrules.json utuh.",
            )
            .setView(box)
            .setPositiveButton("Tambah") { _, _ ->
                val r = AdRules.addText(activity, input.text.toString())
                val msg = if (r.error != null) {
                    "Gagal: ${r.error}" + if (r.bad.isNotEmpty()) "\nTidak dikenali:\n" + r.bad.joinToString("\n") else ""
                } else {
                    "Ditambah ${r.added} aturan" + (if (r.dup > 0) ", ${r.dup} sudah ada" else "") + "." +
                        (if (r.full) "\nDaftar penuh, sebagian tidak masuk." else "") +
                        (if (r.bad.isNotEmpty()) "\nTidak dikenali:\n" + r.bad.joinToString("\n") else "") +
                        "\nBerlaku di muatan berikutnya."
                }
                rulesInfo(msg) { showMyRules() }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Pesan lewat dialog (bukan toast); [then] dijalankan sesudah OK. */
    private fun rulesInfo(msg: String, then: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Aturan iklan saya")
            .setMessage(msg)
            .setPositiveButton("OK") { _, _ -> then?.invoke() }
            .setOnCancelListener { then?.invoke() }
            .show()
    }

    /** v0.36.77: impor dari clipboard: Gabungkan (tidak menggandakan) atau Ganti semua (daftar sekarang diganti isi clipboard). */
    fun importRulesFromClipboard(onDone: () -> Unit) {
        val clip = activity.getSystemService(ClipboardManager::class.java)?.primaryClip
        val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(activity).toString() else ""
        val pv = AdRules.previewDetail(txt)
        val n = pv?.first
        val skipped = pv?.second ?: 0
        if (n == null) {
            rulesInfo("Clipboard bukan adrules.json yang sah, atau tidak berisi aturan sah. Salin dulu JSON-nya (mis. dari Ekspor atau skrip Termux aturan).")
            return
        }
        val now = AdRules.userCount
        fun run(replace: Boolean) {
            val r = AdRules.importText(activity, txt, replace)
            rulesInfo(
                if (r.error != null) {
                    "Gagal mengimpor: ${r.error}"
                } else {
                    (if (replace) "Daftar diganti: ${r.total} aturan." else "Ditambah ${r.added} aturan, ${r.dup} sudah ada (total ${r.total}).") +
                        (if (r.full) "\nDaftar penuh, sebagian tidak masuk." else "") +
                        (if (r.skipped > 0) "\n${r.skipped} host terlalu lebar (mis. co.id, github.io) dilewati." else "") + "\nBerlaku di muatan berikutnya."
                },
            ) { onDone() }
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Impor aturan iklan")
            .setMessage("Clipboard berisi $n aturan sah" + (if (skipped > 0) " ($skipped host terlalu lebar dilewati)" else "") + "; daftar saya sekarang $now.\n\nGabungkan: tambahkan yang belum ada.\nGanti semua: buang daftar sekarang, pakai isi clipboard saja.")
            .setPositiveButton("Gabungkan") { _, _ -> run(false) }
            .setNeutralButton("Ganti semua") { _, _ -> run(true) }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** v0.36.67: salin seluruh "Aturan iklan saya" ke clipboard dalam bentuk adrules.json (v0.36.77: cadangan, atau diurus lewat skrip Termux `aturan`). */
    fun exportUserRules() {
        val js = AdRules.exportJson()
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("aturan iklan", js))
        rulesInfo("${AdRules.userCount} aturan disalin ke clipboard (format adrules.json). Tempel ke berkas untuk cadangan, atau di Termux jalankan: aturan")
    }
}
