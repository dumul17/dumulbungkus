package app.dumulbungkus

import android.content.Context
import android.content.Intent
import android.net.Uri
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v0.35.97: putar video langsung dari link (tanpa unduh dulu) lewat pemutar luar (MiXplorer, MX Player, VLC, dll.).
 * Tidak ada library pemutar di app, jadi ukuran APK tidak bertambah. Alamat dihitung lewat
 * [Extractor.resolveDownload] saat tombol Putar ditekan (link CDN bertanda tangan tidak sempat kedaluwarsa).
 */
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

    /** Alamat pertama yang diberi [extractor] untuk [file]; null kalau tidak ada. Panggil dari thread IO. */
    fun resolve(extractor: Extractor, file: RemoteFile): DownloadSource? =
        extractor.resolveDownload(file, probe).firstOrNull { it.url.startsWith("http", ignoreCase = true) }

    /**
     * Buka dialog "Putar dengan". Kalau alamat butuh header (mis. Cookie), dikirim lewat extra `headers` yang dikenal
     * MX Player; pemutar lain mengabaikannya.
     */
    fun launch(ctx: Context, src: DownloadSource, title: String) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(src.url), "video/*")
            putExtra("title", title)
            if (src.headers.isNotEmpty()) {
                putExtra("headers", src.headers.flatMap { listOf(it.key, it.value) }.toTypedArray())
            }
        }
        val chooser = Intent.createChooser(view, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(chooser)
    }
}
