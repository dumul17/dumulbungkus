package app.dumulbungkus.ui

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.core.LinkFinder
import app.dumulbungkus.ui.ComposeHostActivity

/**
 * v0.35.111: layar transparan yang dibuka ketukan gelembung ([BubbleService]). Sejak Android 10 clipboard hanya boleh dibaca
 * app yang sedang punya fokus, jadi service tidak bisa membacanya sendiri: layar ini menunggu jendelanya mendapat fokus,
 * membaca clipboard, mengirim link-nya ke [ComposeHostActivity] seperti menu Bagikan (langsung Cek), lalu menutup diri.
 * Android 12+ menampilkan toast sistem "menempel dari clipboard": itu normal.
 */
class ClipPasteActivity : Activity() {
    private var handled = false

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!hasFocus || handled) return
        handled = true
        val cm = getSystemService(ClipboardManager::class.java)
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        val link = LinkFinder.findAny(text)
        if (link == null) {
            GlassToast.makeText(this, R.string.bubble_no_link, Toast.LENGTH_SHORT).show()
        } else {
            startActivity(
                Intent(this, ComposeHostActivity::class.java)
                    .setAction(Intent.ACTION_SEND)
                    .setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, link)
                    .addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION),
            )
        }
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
