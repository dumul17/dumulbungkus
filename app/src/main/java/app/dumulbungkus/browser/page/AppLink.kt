package app.dumulbungkus.browser.page

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import app.dumulbungkus.browser.tools.TapTarget
import java.net.URLDecoder

/**
 * v0.36.365: link aplikasi yang boleh dibuka dari browser mini: Telegram (`tg:`/`intent:` ber-`scheme=tg`) dan
 * v0.36.602 torrent (`magnet:`/`intent:` ber-`scheme=magnet`, hanya pelempar ke app torrent terpasang, bukan mesin).
 * Pemanggil wajib memastikan ketukan user sungguhan dan bukti anchor yang sama ([sameAnchor]) untuk Telegram
 * maupun torrent: gestur saja (spam klik video) lalu skrip melempar tg:// bukan pilihan user.
 * Dari `intent:` hanya alamat dan fallback https yang diambil: package, component, action, dan extra dari halaman dibuang.
 */
object AppLink {
    data class Target(val url: String, val fallback: String?, val torrent: Boolean = false)

    private const val MAX = 2048
    private const val MAX_MAGNET = 8192 // magnet ber-tracker banyak bisa melewati batas link aplikasi biasa

    fun parse(raw: String?): Target? {
        if (raw.isNullOrEmpty()) return null
        if (raw.startsWith("magnet:", ignoreCase = true)) {
            return magnet(raw)?.let { Target(it, null, torrent = true) }
        }
        if (raw.length > MAX_MAGNET) return null
        if (raw.startsWith("tg:", ignoreCase = true)) {
            return if (raw.length > MAX || raw.substring(3).trimStart('/').isEmpty()) null else Target(raw, null)
        }
        val body = when {
            raw.startsWith("intent://", ignoreCase = true) -> raw.substring("intent://".length)
            raw.startsWith("intent:", ignoreCase = true) -> raw.substring("intent:".length)
            else -> return null
        }
        val mark = body.indexOf("#Intent;")
        if (mark < 0 || !body.endsWith(";end")) return null
        val path = body.substring(0, mark)
        val parts = body.substring(mark + "#Intent;".length).split(';')
        val fallback = parts.firstOrNull { it.startsWith("S.browser_fallback_url=") }
            ?.substringAfter('=')
            ?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            ?.takeIf { it.startsWith("https://", ignoreCase = true) }
        return when {
            parts.any { it == "scheme=tg" } ->
                if (raw.length > MAX || path.isEmpty()) null else Target("tg://$path", fallback)
            parts.any { it == "scheme=magnet" } -> {
                val candidate = "magnet:" + if (path.startsWith("?")) path else "?$path"
                magnet(candidate)?.let { Target(it, fallback, torrent = true) }
            }
            else -> null
        }
    }

    /**
     * v0.36.614: bukti ketukan memang di anchor aplikasi yang sama dengan [target] yang mau dilempar.
     * Anchor magnet/telegram A tidak memberi izin skrip melempar B sesudah ketukan yang sama, dan ketukan
     * bukan-tautan (video, tombol) tidak memberi izin apa pun. Bentuk intent: anchor dibandingkan sesudah
     * di-parse, jadi anchor `intent://...scheme=tg` cocok dengan target `tg://...`-nya.
     */
    fun sameAnchor(type: Int, anchorHref: String?, target: Target): Boolean =
        TapTarget.onAppLink(type, anchorHref) && parse(anchorHref)?.url == target.url

    /**
     * Magnet sah untuk dilempar: `magnet:?xt=urn:btih:...` (v1) atau `urn:btmh:` (v2), tanpa spasi/kontrol.
     * `dn=` saja bukan torrent yang bisa dibuka app; alamat diteruskan apa adanya (tracker ikut).
     */
    private fun magnet(raw: String): String? {
        // r2: spasi mentah di dn=/tr= lazim dan bisa sampai apa adanya dari WebView atau tempelan; di-encode, bukan ditolak
        if (raw.length > MAX_MAGNET || raw.any { it < ' ' || it == '\u007f' }) return null
        if (!raw.startsWith("magnet:?", ignoreCase = true)) return null
        val query = raw.substring("magnet:?".length).takeIf { it.isNotEmpty() } ?: return null
        val xt = query.split('&').firstOrNull { it.startsWith("xt=", ignoreCase = true) }
            ?.substringAfter('=')?.lowercase()?.replace("%3a", ":") ?: return null
        if (' ' in xt || "%20" in xt) return null
        return raw.replace(" ", "%20").takeIf { xt.startsWith("urn:btih:") && xt.length > "urn:btih:".length ||
            xt.startsWith("urn:btmh:") && xt.length > "urn:btmh:".length }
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

    /**
     * v0.36.602 r2: alamat TAUTAN yang diketuk. Untuk gambar bertautan, `HitTestResult.extra` berisi alamat gambarnya,
     * bukan href (tombol magnet berupa `<img>` jadi ditolak); href-nya diambil lewat [WebView.requestFocusNodeHref],
     * yang di WebView Chromium mengisi data pesan sebelum mengirimnya. v0.36.618 r2: kosong = tanpa bukti
     * (null), BUKAN extra gambar: alamat CDN thumbnail bukan href dan bisa se-situs tujuan secara kebetulan.
     */
    fun anchorHref(view: WebView, hit: WebView.HitTestResult?): String? {
        if (hit == null) return null
        if (hit.type != WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE) return hit.extra
        val msg = Handler(Looper.getMainLooper()).obtainMessage()
        view.requestFocusNodeHref(msg)
        return msg.peekData()?.getString("url")?.takeIf { it.isNotEmpty() }
    }

    /** true = ada aplikasi yang menerima. */
    fun open(context: Context, target: Target): Boolean = open(context, target.url, null, browsable = !target.torrent)

    /**
     * v0.36.602: lempar alamat file `.torrent` http(s) ke app torrent terpasang (tipe MIME yang menandai, bukan
     * mesin torrent di sini). true = ada app yang menerima; false = pemanggil menawarkan unduh filenya saja.
     */
    fun openTorrentFile(context: Context, url: String): Boolean = open(context, url, "application/x-bittorrent", browsable = false)

    // torrent tanpa CATEGORY_BROWSABLE: tidak semua app torrent menyatakannya, dan kategori itu bisa membuat
    // app yang sebenarnya terpasang tidak ketemu (toast "tidak ditemukan" padahal ada).
    private fun open(context: Context, url: String, mime: String?, browsable: Boolean): Boolean = try {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).apply {
                if (mime == null) data = Uri.parse(url) else setDataAndType(Uri.parse(url), mime)
            }.apply { if (browsable) addCategory(Intent.CATEGORY_BROWSABLE) }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
