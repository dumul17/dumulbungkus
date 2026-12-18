package app.dumulbungkus.browser

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import java.net.URLDecoder

/**
 * v0.36.365: link aplikasi yang boleh dibuka dari browser mini. Hanya skema Telegram (`tg:` atau `intent:` ber-`scheme=tg`),
 * dipakai Telegram, Nekogram, dan klien lain. Pemanggil wajib memastikan ada ketukan user.
 * Dari `intent:` hanya alamat dan fallback https yang diambil: package, component, action, dan extra dari halaman dibuang.
 */
object AppLink {
    data class Target(val url: String, val fallback: String?)

    private const val MAX = 2048

    fun parse(raw: String?): Target? {
        if (raw.isNullOrEmpty() || raw.length > MAX) return null
        if (raw.startsWith("tg:", ignoreCase = true)) {
            return if (raw.substring(3).trimStart('/').isEmpty()) null else Target(raw, null)
        }
        if (!raw.startsWith("intent://", ignoreCase = true)) return null
        val mark = raw.indexOf("#Intent;")
        if (mark < 0 || !raw.endsWith(";end")) return null
        val path = raw.substring("intent://".length, mark)
        val parts = raw.substring(mark + "#Intent;".length).split(';')
        if (path.isEmpty() || parts.none { it == "scheme=tg" }) return null
        val fallback = parts.firstOrNull { it.startsWith("S.browser_fallback_url=") }
            ?.substringAfter('=')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
        return Target("tg://$path", fallback)
    }

    /** true = ada aplikasi yang menerima. */
    fun open(context: Context, target: Target): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(target.url))
                .addCategory(Intent.CATEGORY_BROWSABLE)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
