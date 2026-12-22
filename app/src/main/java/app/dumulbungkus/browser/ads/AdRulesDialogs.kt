package app.dumulbungkus.browser.ads

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdRules
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.247: dialog "Aturan iklan saya" (daftar, tambah, impor, ekspor), dipindah dari [BrowserActivity] tanpa mengubah
 * perilaku. Tidak menyimpan keadaan dan tidak menyentuh WebView; data lewat [AdRules].
 * v0.36.499: [onRulesChanged] dipanggil sesudah aturan berubah (tambah/impor/hapus) supaya pemanggil memasang ulang skrip
 * awal-dokumen saat itu juga. Tanpa itu aturan baru hanya ikut terpasang di muatan KEDUA: pemasangan di onPageStarted
 * terlambat untuk dokumen yang sedang mulai, jadi muatan pertama sesudah menambah aturan masih memakai skrip lama
 * (scriptlet YouTube v0.36.498 tersimpan tapi Diagnosa tetap on=[] skip=adaptif).
 */
internal class AdRulesDialogs(private val activity: Activity, private val onRulesChanged: () -> Unit = {}) {
    /**
     * Daftar "Aturan iklan saya" (v0.36.77: satu daftar untuk semua aturan, termasuk yang diimpor). Ada kolom cari; ketuk satu
     * aturan untuk menghapusnya (daftar dibuka lagi sesudahnya, dengan pencarian yang sama, supaya bisa menghapus beruntun).
     * Tambah = ketik atau tempel aturan sendiri (ekspor ada di baris panel Adblock).
     */
    fun showMyRules(query: String = "") {
        val all = AdRules.userEntries()
        if (all.isEmpty()) {
            MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.br_my_rules))
                .setMessage(activity.getString(R.string.br_rules_empty))
                .setPositiveButton(activity.getString(R.string.br_rules_add)) { _, _ -> showAddRules() }
                .setNegativeButton(activity.getString(R.string.br_close), null)
                .show()
            return
        }
        val dp = activity.resources.displayMetrics.density
        val shown = ArrayList<AdRules.Entry>()
        val labels = ArrayList<String>()
        val ad = android.widget.ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels)
        val input = EditText(activity).apply {
            hint = activity.getString(R.string.br_rules_search_hint)
            setSingleLine(true)
            setText(query)
        }
        val list = ListView(activity).apply { adapter = ad }
        fun refill(q: String) {
            val k = q.trim().lowercase()
            shown.clear()
            shown.addAll(if (k.isEmpty()) all else all.filter { it.label { id, args -> activity.getString(id, *args) }.lowercase().contains(k) })
            labels.clear()
            labels.addAll(shown.map { it.label { id, args -> activity.getString(id, *args) } })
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
            .setTitle(activity.getString(R.string.br_rules_title_count, all.size))
            .setView(box)
            .setPositiveButton(activity.getString(R.string.br_rules_add)) { _, _ -> showAddRules() }
            .setNegativeButton(activity.getString(R.string.br_close), null)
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
                .setTitle(activity.getString(R.string.br_rules_delete_title))
                .setMessage(e.label { id, args -> activity.getString(id, *args) })
                .setPositiveButton(activity.getString(R.string.br_rules_delete)) { _, _ ->
                    AdRules.removeUser(activity, e)
                    onRulesChanged()
                    dlg.dismiss()
                    showMyRules(input.text.toString())
                }
                .setNegativeButton(activity.getString(R.string.br_cancel), null)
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
            .setTitle(activity.getString(R.string.br_rules_add_title))
            .setMessage(
                activity.getString(R.string.br_rules_add_help),
            )
            .setView(box)
            .setPositiveButton(activity.getString(R.string.br_rules_add)) { _, _ ->
                val r = AdRules.addText(activity, input.text.toString())
                if (r.error == null && r.added > 0) onRulesChanged()
                val msg = if (r.error != null) {
                    activity.getString(R.string.br_rules_fail, r.error) +
                        if (r.bad.isNotEmpty()) activity.getString(R.string.br_rules_unrecognized, r.bad.joinToString("\n")) else ""
                } else {
                    activity.getString(R.string.br_rules_added, r.added) +
                        (if (r.dup > 0) activity.getString(R.string.br_rules_added_dup, r.dup) else "") + "." +
                        (if (r.full) activity.getString(R.string.br_rules_full) else "") +
                        (if (r.bad.isNotEmpty()) activity.getString(R.string.br_rules_unrecognized, r.bad.joinToString("\n")) else "") +
                        activity.getString(R.string.br_rules_next_load)
                }
                rulesInfo(msg) { showMyRules() }
            }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
            .show()
    }

    /** Pesan lewat dialog (bukan toast); [then] dijalankan sesudah OK. */
    private fun rulesInfo(msg: String, then: (() -> Unit)? = null) {
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_my_rules))
            .setMessage(msg)
            .setPositiveButton(activity.getString(R.string.br_ok)) { _, _ -> then?.invoke() }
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
            rulesInfo(activity.getString(R.string.br_rules_clip_invalid))
            return
        }
        val now = AdRules.userCount
        fun run(replace: Boolean) {
            val r = AdRules.importText(activity, txt, replace)
            if (r.error == null) onRulesChanged()
            rulesInfo(
                if (r.error != null) {
                    activity.getString(R.string.br_rules_import_fail, r.error)
                } else {
                    (if (replace) activity.getString(R.string.br_rules_replaced, r.total)
                    else activity.getString(R.string.br_rules_imported, r.added, r.dup, r.total)) +
                        (if (r.full) activity.getString(R.string.br_rules_full) else "") +
                        (if (r.skipped > 0) activity.getString(R.string.br_rules_skipped_broad, r.skipped) else "") +
                        activity.getString(R.string.br_rules_next_load)
                },
            ) { onDone() }
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle(activity.getString(R.string.br_rules_import_title))
            .setMessage(activity.getString(R.string.br_rules_import_msg, n, if (skipped > 0) activity.getString(R.string.br_rules_import_skipped, skipped) else "", now))
            .setPositiveButton(activity.getString(R.string.br_rules_merge)) { _, _ -> run(false) }
            .setNeutralButton(activity.getString(R.string.br_rules_replace_all)) { _, _ -> run(true) }
            .setNegativeButton(activity.getString(R.string.br_cancel), null)
            .show()
    }

    /** v0.36.67: salin seluruh "Aturan iklan saya" ke clipboard dalam bentuk adrules.json (v0.36.77: cadangan, atau diurus lewat skrip Termux `aturan`). */
    fun exportUserRules() {
        val js = AdRules.exportJson()
        activity.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(activity.getString(R.string.br_rules_clip_label), js))
        rulesInfo(activity.getString(R.string.br_rules_exported, AdRules.userCount))
    }
}
