package app.dumulbungkus.browser.page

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

    private val NATIVE_POST = Regex("^native_post/([A-Za-z0-9+_=-]+)")
    private val POST_ID = Regex("^S:_I(\\d+):(\\d+)$")

    /**
     * v0.36.369: alamat web pengganti untuk `intent://` yang tidak akan dibuka app (FB melempar redirect server ke
     * `intent://native_post/...` lalu halaman tinggal kosong). Urutan: `S.browser_fallback_url` https dari intent itu sendiri;
     * kalau tidak ada, `native_post/<base64 "S:_I<uid>:<postid>">` jadi `m.facebook.com/story.php`. Tidak ada yang diluncurkan;
     * hanya alamat https yang dikembalikan. Murni, tanpa Android.
     */
    fun webFor(raw: String?): String? {
        if (raw.isNullOrEmpty() || raw.length > MAX || !raw.startsWith("intent://", ignoreCase = true)) return null
        val mark = raw.indexOf("#Intent;")
        val head = raw.substring("intent://".length, if (mark < 0) raw.length else mark)
        if (mark >= 0) {
            val fb = raw.substring(mark + "#Intent;".length).split(';')
                .firstOrNull { it.startsWith("S.browser_fallback_url=") }
                ?.substringAfter('=')
                ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
                ?.takeIf { it.startsWith("https://", ignoreCase = true) }
            if (fb != null) return fb
        }
        val b64 = NATIVE_POST.find(head)?.groupValues?.get(1) ?: return null
        val m = POST_ID.find(decode64(b64) ?: return null) ?: return null
        return "https://m.facebook.com/story.php?story_fbid=${m.groupValues[2]}&id=${m.groupValues[1]}"
    }

    /** Base64 baku/URL-safe, padding opsional (java.util.Base64 butuh API 26, minSdk 24). Null kalau bukan ASCII sah. */
    private fun decode64(t: String): String? {
        val abc = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val out = StringBuilder()
        var acc = 0
        var bits = 0
        for (c in t.trimEnd('=')) {
            val v = when (c) { '-' -> 62; '_' -> 63; else -> abc.indexOf(c) }
            if (v < 0) return null
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                val b = (acc shr bits) and 0xFF
                if (b > 0x7F) return null
                out.append(b.toChar())
            }
        }
        return out.toString()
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
