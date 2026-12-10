package app.dumulbungkus

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v0.35.97: putar video langsung dari link (tanpa unduh dulu) lewat pemutar luar (MiXplorer, MX Player, VLC, dll.).
 * Tidak ada library pemutar di app, jadi ukuran APK tidak bertambah. Alamat dihitung lewat
 * [Extractor.resolveDownload] saat tombol Putar ditekan (link CDN bertanda tangan tidak sempat kedaluwarsa).
 * v0.35.98: bisa lewat [PlayProxy] (alamat lokal; header dibuat app, bukan pemutar).
 */
/** Cara memutar: streaming HLS resmi (480p), file asli lewat proxy lokal, atau file asli langsung ke server. */
enum class PlayMode { HLS, PROXY, DIRECT }

/** v0.35.103: satu pemutar video terpasang yang bisa membuka alamat http. */
class PlayerApp(val pkg: String, val label: String)

object ExternalPlay {
    private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

    private val noRedirect: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private val probe = HeadProbe { url, headers ->
        try {
            val req = Request.Builder().url(url).head()
                .header("User-Agent", UA)
                .apply { for ((k, v) in headers) header(k, v) }
                .build()
            noRedirect.newCall(req).execute().use { r -> r.header("Location")?.takeIf { it.isNotEmpty() } }
        } catch (_: Exception) {
            null
        }
    }

    /** Semua alamat http(s) untuk [file], urut dari yang dicoba lebih dulu. Panggil dari thread IO. */
    fun resolveAll(extractor: Extractor, file: RemoteFile): List<DownloadSource> =
        extractor.resolveDownload(file, probe).filter { it.url.startsWith("http", ignoreCase = true) }

    /** Jenis media dari nama file; bawaan video/mp4. */
    fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "video/mp4"

    /** Alamat langsung ke server. Kalau perlu header (mis. Cookie), dikirim lewat extra `headers` yang dikenal MX Player. */
    fun launch(ctx: Context, src: DownloadSource, title: String) = launchUrl(ctx, src.url, title, src.headers)

    /** v0.35.103: pemutar video terpasang yang bisa membuka alamat http (selain app ini), urut nama. */
    fun players(ctx: Context): List<PlayerApp> {
        val pm = ctx.packageManager
        val probe = Intent(Intent.ACTION_VIEW).apply { setDataAndType(Uri.parse("http://127.0.0.1/video.mp4"), "video/*") }
        return try {
            pm.queryIntentActivities(probe, 0)
                .filter { it.activityInfo.packageName != ctx.packageName }
                .distinctBy { it.activityInfo.packageName }
                .map { PlayerApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                .sortedBy { it.label.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Buka [url] di pemutar. v0.35.103: kalau user sudah memilih pemutar ([Prefs.playerPkg]) langsung ke sana tanpa
     * chooser; kalau pemutar itu sudah dihapus atau gagal dibuka, jatuh ke dialog "Putar dengan" seperti biasa.
     */
    fun launchUrl(ctx: Context, url: String, title: String, headers: Map<String, String>) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            putExtra("title", title)
            if (headers.isNotEmpty()) {
                putExtra("headers", headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
            }
        }
        val pkg = Prefs.playerPkg(ctx)
        if (pkg != null) {
            try {
                ctx.startActivity(Intent(view).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // pemutar pilihan tidak ada lagi atau menolak: lanjut ke chooser
            }
        }
        ctx.startActivity(Intent.createChooser(view, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
