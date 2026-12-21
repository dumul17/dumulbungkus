package app.dumulbungkus.browser.tab

import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.page.HeldWebs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.282: mode penyamaran di daftar tab: buka tab penyamaran, konfirmasi dan keluar dari semua tab penyamaran. Dipindah apa
 * adanya dari [BrowserActivity] (pecah BrowserActivity); tab, penyimpanan, dan WebView yang ditahan ([HeldWebs]) tetap
 * milik Activity, dipanggil lewat [Host]. Profil penyamarannya sendiri tetap [Incognito].
 */
internal class IncognitoTabs(
    private val activity: AppCompatActivity,
    private val host: Host,
    private val heldWebs: HeldWebs,
) {
    interface Host {
        fun curTab(): BrowserStore.Tab
        fun newTab(url: String?, fromLink: Boolean, incognito: Boolean)
        fun freezeCurrent(keep: Boolean)
        fun openCurrent(url: String?)
        fun updateTabCount()
        fun persistTabs()
    }

    // ---------- mode penyamaran (v0.36.41) ----------

    /** Tombol Penyamaran di daftar tab: buka tab penyamaran baru (di HP tanpa profil WebView terpisah, tanya dulu). */
    fun open(url: String? = null) {
        // v0.36.79: dengan [url] (tahan link > Buka di tab Privat). Tab penuh: jangan jatuh ke tab biasa, karena itu membocorkan penyamaran
        if (url != null && BrowserStore.tabs.size >= BrowserStore.MAX_TABS) {
            BrowserToast.makeText(activity, "Maksimal ${BrowserStore.MAX_TABS} tab, tutup satu dulu", Toast.LENGTH_SHORT).show()
            return
        }
        if (Incognito.supported()) {
            host.newTab(url, fromLink = url != null, incognito = true)
            return
        }
        MaterialAlertDialogBuilder(activity)
            .setTitle("Mode penyamaran")
            .setMessage("WebView di HP ini belum bisa memisahkan cookie. Tab penyamaran tetap tanpa riwayat dan tidak disimpan, tapi cookie dan login-nya tercampur dengan tab biasa. Perbarui Android System WebView supaya terpisah sepenuhnya.")
            .setPositiveButton("Lanjut") { _, _ -> host.newTab(url, fromLink = url != null, incognito = true) }
            .setNegativeButton("Batal", null)
            .show()
    }

    fun confirmExit() {
        MaterialAlertDialogBuilder(activity)
            .setTitle("Tutup semua tab penyamaran?")
            .setMessage("Semua tab penyamaran ditutup dan cookie serta data situsnya dihapus.")
            .setPositiveButton("Tutup") { _, _ -> exit() }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Tutup semua tab penyamaran, hapus profilnya, lalu pindah ke tab biasa terdekat sebelum kelompok penyamaran. */
    private fun exit() {
        val tabs = BrowserStore.tabs
        if (tabs.none { it.incognito }) return
        val before = tabs.take(BrowserStore.cur + 1).count { !it.incognito }
        val wasIncognito = host.curTab().incognito
        if (wasIncognito) host.freezeCurrent(keep = false)
        tabs.removeAll { it.incognito }
        if (tabs.isEmpty()) tabs.add(BrowserStore.Tab())
        BrowserStore.cur = (before - 1).coerceIn(0, tabs.lastIndex)
        if (wasIncognito) host.openCurrent(null) else host.updateTabCount()
        // WebView penyamaran yang masih dititipkan menahan profilnya: tanpa dibuang dulu, deleteProfile gagal dan cookie hidup lagi
        for (h in heldWebs.incognito()) heldWebs.drop(h)
        Incognito.wipe()
        host.persistTabs()
    }
}
