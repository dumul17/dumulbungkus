package app.dumulbungkus.media

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.DriveLinks
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.ProbeReading
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * v0.35.97: putar video langsung dari link (tanpa unduh dulu) lewat pemutar luar (MiXplorer, MX Player, VLC, dll.).
 * Tidak ada library pemutar di app, jadi ukuran APK tidak bertambah. Alamat dihitung lewat
 * `Extractor.resolveDownload` saat tombol Putar ditekan (link CDN bertanda tangan tidak sempat kedaluwarsa).
 * v0.35.98: bisa lewat [PlayProxy] (alamat lokal; header dibuat app, bukan pemutar).
 */
/** Cara memutar: streaming HLS resmi (480p), file asli lewat proxy lokal, atau file asli langsung ke server. */
enum class PlayMode { HLS, PROXY, DIRECT }

object ExternalPlay {
    private val UA = ProbeReading.UA_WINDOWS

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
            noRedirect.newCall(req).execute().use { r -> ProbeReading.resolveLocation(r.request.url, r.header("Location")) }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Semua alamat http(s) yang dihitung [resolve] (pemanggil meneruskan `Extractor.resolveDownload` dengan probe yang diberikan),
     * urut dari yang dicoba lebih dulu. Panggil dari thread IO. v0.36.363: tidak lagi menerima `Extractor` (media tidak mengimpor extract).
     */
    fun resolveAll(resolve: (HeadProbe) -> List<DownloadSource>): List<DownloadSource> =
        resolve(probe)
            .filter { it.url.startsWith("http", ignoreCase = true) }
            // v0.36.646: sumber HLS membawa header pemilik asal utuh (alias varian tidak menyalin
            // cookie); saring ke alamat tujuan di sini supaya mode Proxy/Langsung tidak mengirim
            // cookie situs master ke varian CDN lain atau menyerahkannya ke pemutar luar.
            .map { s ->
                DownloadSource(
                    s.tag, s.url,
                    HlsIo.headersFor(s.headers, s.headerOwner ?: s.url, s.url),
                    s.explainHtml, s.hls, s.dash, s.dashAudio,
                )
            }

    /** Jenis media dari nama file; bawaan video/mp4. */
    fun mimeOf(name: String): String =
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "video/mp4"

    /**
     * v0.36.647: Cookie/Authorization untuk host Google tidak pernah ikut intent: cookie Google browser mini adalah sesi akun
     * penuh, bukan tiket satu file (file privat diputar lewat Proxy). Sumber lain (TeraBox, link hasil endus) tetap utuh,
     * pemutar butuh cookie-nya di mode Langsung.
     */
    fun externalHeaders(url: String, headers: Map<String, String>): Map<String, String> =
        if (!DriveLinks.googleHost(url)) headers
        else headers.filterKeys {
            !it.equals("Cookie", true) && !it.equals("Authorization", true) && !it.equals("Proxy-Authorization", true)
        }

    /** Alamat langsung ke server; header (yang boleh) dikirim lewat extra `headers` yang dikenal MX Player. */
    fun launch(ctx: Context, src: DownloadSource, title: String) = launchUrl(ctx, src.url, title, src.headers)

    /**
     * Buka [url] di pemutar. v0.35.104: intent ACTION_VIEW dikirim langsung (tanpa Intent.createChooser), jadi dialog
     * bawaan Android muncul dengan tombol "Sekali ini saja" dan "Selalu"; pilihan "Selalu" diingat sistem (ganti lewat
     * Pengaturan Android > Aplikasi > Buka secara default). Tidak ada pemutar = ActivityNotFoundException, ditangani pemanggil.
     */
    fun launchUrl(ctx: Context, url: String, title: String, headers: Map<String, String>) {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(url), "video/*")
            putExtra("title", title)
            val safeHeaders = externalHeaders(url, headers)
            if (safeHeaders.isNotEmpty()) {
                putExtra("headers", safeHeaders.flatMap { listOf(it.key, it.value) }.toTypedArray())
            }
        }
        ctx.startActivity(view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
