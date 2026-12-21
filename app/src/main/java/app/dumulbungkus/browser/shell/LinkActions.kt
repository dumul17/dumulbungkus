package app.dumulbungkus.browser.shell

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import app.dumulbungkus.R

/** v0.36.255: salin dan bagikan tautan atau teks, dipindah apa adanya dari [BrowserActivity]. */
internal object LinkActions {
    fun copy(context: Context, text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("link", text))
        BrowserToast.makeText(context, context.getString(R.string.br_browser_copied), Toast.LENGTH_SHORT).show()
    }

    fun share(context: Context, text: String) {
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                context.getString(R.string.br_browser_share),
            ),
        )
    }
}
