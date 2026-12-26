package app.dumulbungkus.browser.page

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.Toast
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import app.dumulbungkus.R
import app.dumulbungkus.browser.tools.TapTarget
import com.google.android.material.dialog.MaterialAlertDialogBuilder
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
        // v0.36.626: tepi diperketat — kontrol ditolak, # di-encode (r2), dan salah satu xt (hybrid v1+v2 boleh
        // xt ganda) harus infohash sungguhan: btih 40 hex / 32 base32, btmh multihash hex genap.
        // Hash pendek asal-asalan dulu lolos lalu app torrent menolaknya diam-diam (klik terasa hilang).
        if (raw.length > MAX_MAGNET || raw.any { it < ' ' || it == '\u007f' }) return null
        if (!raw.startsWith("magnet:?", ignoreCase = true)) return null
        val query = raw.substring("magnet:?".length).takeIf { it.isNotEmpty() } ?: return null
        val sah = query.split('&').filter { it.startsWith("xt=", ignoreCase = true) }.any { param ->
            val xt = param.substringAfter('=').lowercase().replace("%3a", ":")
            when {
                xt.startsWith("urn:btih:") -> {
                    val h = xt.removePrefix("urn:btih:")
                    (h.length == 40 && h.all { it in '0'..'9' || it in 'a'..'f' }) ||
                        (h.length == 32 && h.all { it in 'a'..'z' || it in '2'..'7' })
                }
                xt.startsWith("urn:btmh:") -> {
                    val h = xt.removePrefix("urn:btmh:")
                    h.length >= 8 && h.length % 2 == 0 && h.all { it in '0'..'9' || it in 'a'..'f' }
                }
                else -> false
            }
        }
        // r2: # mentah di dn= (mis. "Episode #5") di-encode seperti spasi, bukan ditolak
        return if (sah) raw.replace(" ", "%20").replace("#", "%23") else null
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
    // v0.36.626: banyak app penerima = chooser sendiri, bukan chooser sistem yang batalnya tanpa
    // callback (klik terasa hilang). Batal di sini diakui toast; satu app langsung dibuka.
    private fun open(context: Context, url: String, mime: String?, browsable: Boolean): Boolean {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            if (mime == null) data = Uri.parse(url) else setDataAndType(Uri.parse(url), mime)
            if (browsable) addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val handlers = runCatching {
            context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .filter { it.activityInfo.packageName != context.packageName }
        }.getOrDefault(emptyList())
        fun launch(target: Intent): Boolean = try {
            context.startActivity(target); true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        // r2: pilihan "Selalu" user dihormati: resolveActivity yang menunjuk salah satu handler
        // (bukan dialog pemilih sistem "android") langsung dibuka, tanpa chooser sendiri.
        val resolved = runCatching {
            context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo
        }.getOrNull()
        if (resolved != null && resolved.packageName != "android" &&
            handlers.any { it.activityInfo.packageName == resolved.packageName && it.activityInfo.name == resolved.name }
        ) {
            intent.component = ComponentName(resolved.packageName, resolved.name)
            return launch(intent)
        }
        if (handlers.size <= 1) {
            handlers.firstOrNull()?.activityInfo?.let {
                intent.component = ComponentName(it.packageName, it.name)
            }
            return launch(intent)
        }
        val activity = context as? Activity
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            return launch(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        var chosen = false
        val labels: Array<CharSequence> = handlers.map { it.loadLabel(context.packageManager) }.toTypedArray()
        MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.br_app_chooser_title)
            .setItems(labels) { _, i ->
                chosen = true
                val info = handlers[i].activityInfo
                if (!launch(Intent(intent).setComponent(ComponentName(info.packageName, info.name)))) {
                    Toast.makeText(activity, R.string.br_app_chooser_failed, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.br_browser_cancel, null)
            .setOnDismissListener {
                if (!chosen) Toast.makeText(activity, R.string.br_app_chooser_cancelled, Toast.LENGTH_SHORT).show()
            }
            .show()
        return true
    }
}
