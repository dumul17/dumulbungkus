package app.dumulbungkus.browser

import android.graphics.Rect
import android.view.Window
import android.widget.EditText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * v0.36.338: pantauan keyboard [BrowserActivity] (dipindah apa adanya dari onCreate). v0.36.36: keyboard ditutup lewat tombol
 * Kembali sistem tidak melepas fokus kolom alamat, jadi kursornya tertinggal dan geser tab mati (SwipeBar nonaktif selama kolom
 * alamat berfokus). Begitu keyboard hilang, fokusnya dilepas. [Host] hanya memberi kolom alamat dan alamat halaman yang berlaku
 * saat itu (dibaca tiap kejadian, bukan disalin).
 */
internal class ImeWatch(private val window: Window, private val host: Host) {
    interface Host {
        val urlBox: EditText
        val pageUrl: String
    }

    /** v0.36.36: keyboard sedang tampil atau tidak (pantauan terakhir), untuk melepas fokus kolom alamat saat keyboard ditutup. */
    private var imeShown = false

    fun visible(): Boolean {
        val d = window.decorView
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            return ViewCompat.getRootWindowInsets(d)?.isVisible(WindowInsetsCompat.Type.ime()) == true
        }
        val r = Rect()
        d.getWindowVisibleDisplayFrame(r)
        return d.rootView.height - r.bottom > d.rootView.height * 0.15f
    }

    fun install() {
        window.decorView.viewTreeObserver.addOnGlobalLayoutListener {
            val ime = visible()
            if (imeShown && !ime && host.urlBox.hasFocus()) {
                // v0.36.37: kolom alamat dikembalikan ke alamat halaman (kosong di halaman tab baru): hapus teks lalu tutup keyboard
                // tanpa menekan Go tidak lagi meninggalkan kolomnya kosong atau berisi ketikan setengah jadi
                host.urlBox.clearFocus()
                host.urlBox.setText(host.pageUrl)
            }
            imeShown = ime
        }
    }
}
