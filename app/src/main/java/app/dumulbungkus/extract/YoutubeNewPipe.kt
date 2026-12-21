package app.dumulbungkus.extract

import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.RedirectGuard
import app.dumulbungkus.core.textCapped
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request as NpRequest
import org.schabi.newpipe.extractor.downloader.Response as NpResponse
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.ExtractionException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.services.youtube.extractors.YoutubeStreamExtractor
import org.schabi.newpipe.extractor.stream.VideoStream

/**
 * Branch youtube-newpipe: karakterisasi NewPipeExtractor, belum mengantre unduhan.
 *
 * Tujuannya membuktikan extractor pihak ketiga masih memberi format ber-URL langsung
 * yang bisa dipakai mesin remux di jaringan pengguna, sesudah jalur InnerTube sendiri
 * kena LOGIN_REQUIRED anti-bot. Tanpa cookie login WebView dan tanpa header titipan
 * browser: cookie akun adalah kunci akun, tidak dipinjam keluar WebView. Header yang
 * dibuat extractor sendiri diteruskan apa adanya.
 *
 * Versi extractor dipaku 0.26.5 di build.gradle: 0.27.2 dikompilasi metadata Kotlin
 * 2.5.0 dan ditolak compiler proyek ini (2.0.20). Naik ke 0.27.x berarti naik Kotlin
 * dulu, patch terpisah, bukan diam-diam di branch ini.
 */
object YoutubeNewPipe {
    const val EXTRACTOR_VERSION = "0.26.5"

    // UA cadangan ala aplikasi tuan rumah NewPipe; header extractor sendiri menang.
    private const val FALLBACK_UA =
        "Mozilla/5.0 (Windows NT 10.0; rv:128.0) Gecko/20100101 Firefox/128.0"

    enum class Kind { VIDEO, AUDIO, PROGRESSIVE }

    /** Satu aliran dari extractor. [url] kosong berarti isinya bukan URL langsung. */
    data class Format(
        val itag: Int,
        val kind: Kind,
        val formatName: String,
        val mimeType: String,
        val codec: String,
        val quality: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val contentLength: Long,
        val delivery: String,
        val url: String,
        val manifestUrl: String,
    ) {
        /**
         * Hanya yang bisa digabung mesin remux yang ada: video avc1 MP4, audio mp4a,
         * atau progresif avc1, semuanya URL https langsung. Aliran adaptif berlabel
         * DASH tetap dihitung bila isinya URL berkas langsung (itulah yang diunduh
         * nanti); HLS/manifest saja tidak. vp9/av01/opus/WebM sengaja tidak
         * ditawarkan (muxDash pasti menolaknya).
         */
        val usable: Boolean
            get() {
                if (!url.startsWith("https://")) return false
                if (delivery == DeliveryMethod.HLS.name) return false
                val c = codec.lowercase()
                return when (kind) {
                    Kind.VIDEO -> mimeType == "video/mp4" && c.startsWith("avc1")
                    Kind.AUDIO -> mimeType == "audio/mp4" && c.startsWith("mp4a")
                    Kind.PROGRESSIVE -> mimeType == "video/mp4" && c.startsWith("avc1")
                }
            }
    }

    data class Probe(
        val title: String,
        val uploader: String,
        val durationSeconds: Long,
        val streamType: String,
        val ageLimit: Int,
        val shortForm: Boolean,
        val formats: List<Format>,
        val progressiveCount: Int,
        val videoOnlyCount: Int,
        val audioCount: Int,
        val directUrlCount: Int,
        val deliveryCounts: Map<String, Int>,
        val dashManifest: Boolean,
        val hlsManifest: Boolean,
        val partialErrors: List<String>,
    ) {
        val usable: List<Format> get() = formats.filter { it.usable }
    }

    private val client: OkHttpClient = RedirectGuard.install(OkHttpClient.Builder())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    @Volatile
    private var initialized = false

    @Synchronized
    private fun ensureInit() {
        if (initialized) return
        NewPipe.init(OkHttpDownloader(client), Localization("id", "ID"), ContentCountry("ID"))
        // Provider PO Token WEB (cache hasil mint headless). Extractor 0.26.5 jalur
        // alirannya saat ini hanya meminta token Android/iOS, jadi pendaftaran ini
        // belum mengubah hasil probe; vonis token WEB dibaca dari YoutubePoToken
        // .webPlayerProbe. Android/iOS dijawab null (bukan BotGuard WEB).
        YoutubeStreamExtractor.setPoTokenProvider(YoutubePoToken)
        initialized = true
    }

    /**
     * Ambil info aliran untuk [videoId] lewat extractor. Blokir: panggil dari utas IO.
     * Galat extractor diterjemahkan jadi pesan yang menyebut sebabnya (anti-bot,
     * umur, privat, wilayah) supaya dialog di HP bisa jadi vonis, bukan tebakan.
     */
    fun probe(videoId: String): Probe {
        ensureInit()
        val info = try {
            StreamInfo.getInfo(ServiceList.YouTube, "https://www.youtube.com/watch?v=$videoId")
        } catch (e: Exception) {
            throw IOException(describe(e), e)
        }
        return fromInfo(info)
    }

    internal fun describe(e: Throwable): String {
        val sebab = when (e) {
            is SignInConfirmNotBotException -> "anti-bot: YouTube minta login untuk membuktikan bukan bot"
            is ReCaptchaException -> "anti-bot: YouTube minta reCAPTCHA (HTTP 429)"
            is AgeRestrictedContentException -> "video dibatasi umur, butuh login"
            is PrivateContentException -> "video privat"
            is PaidContentException -> "video berbayar/member"
            is GeographicRestrictionException -> "video dibatasi wilayah"
            is ContentNotAvailableException -> "video tidak tersedia"
            is ExtractionException -> "extractor gagal menguraikan balasan YouTube"
            is IOException -> "jaringan gagal"
            else -> "galat tak dikenal"
        }
        val pesan = e.message?.takeIf { it.isNotBlank() }?.let { " — $it" }.orEmpty()
        return "NewPipeExtractor $EXTRACTOR_VERSION: $sebab (${e.javaClass.simpleName})$pesan"
    }

    private fun fromInfo(info: StreamInfo): Probe {
        val progressive = info.videoStreams.orEmpty().map { video(it, Kind.PROGRESSIVE) }
        val videoOnly = info.videoOnlyStreams.orEmpty().map { video(it, Kind.VIDEO) }
        val audio = info.audioStreams.orEmpty().map { audio(it) }
        val all = (progressive + videoOnly + audio).sortedWith(
            compareBy<Format> { it.kind.ordinal }
                .thenByDescending { it.height }
                .thenByDescending { it.fps }
                .thenByDescending { it.bitrate },
        )
        return Probe(
            title = info.name.orEmpty(),
            uploader = info.uploaderName.orEmpty(),
            durationSeconds = info.duration,
            streamType = info.streamType?.name.orEmpty(),
            ageLimit = info.ageLimit,
            shortForm = info.isShortFormContent,
            formats = all,
            progressiveCount = progressive.size,
            videoOnlyCount = videoOnly.size,
            audioCount = audio.size,
            directUrlCount = all.count { it.url.startsWith("https://") },
            deliveryCounts = all.groupingBy { it.delivery }.eachCount(),
            dashManifest = !info.dashMpdUrl.isNullOrEmpty(),
            hlsManifest = !info.hlsUrl.isNullOrEmpty(),
            partialErrors = info.errors.orEmpty().map {
                it.javaClass.simpleName + (it.message?.let { m -> ": $m" } ?: "")
            },
        )
    }

    private fun video(s: VideoStream, kind: Kind): Format = Format(
        itag = s.itag,
        kind = kind,
        formatName = s.format?.name.orEmpty(),
        mimeType = s.format?.mimeType.orEmpty(),
        codec = s.codec.orEmpty(),
        quality = s.quality.orEmpty().ifEmpty { s.getResolution().orEmpty() },
        width = s.width,
        height = s.height,
        fps = s.fps,
        bitrate = s.bitrate,
        contentLength = s.itagItem?.contentLength ?: -1L,
        delivery = s.deliveryMethod?.name.orEmpty(),
        url = if (s.isUrl) s.content.orEmpty() else "",
        manifestUrl = s.manifestUrl.orEmpty(),
    )

    private fun audio(s: AudioStream): Format = Format(
        itag = s.itag,
        kind = Kind.AUDIO,
        formatName = s.format?.name.orEmpty(),
        mimeType = s.format?.mimeType.orEmpty(),
        codec = s.codec.orEmpty(),
        quality = s.quality.orEmpty(),
        width = 0,
        height = 0,
        fps = 0,
        bitrate = s.bitrate.takeIf { it > 0 } ?: s.averageBitrate,
        contentLength = s.itagItem?.contentLength ?: -1L,
        delivery = s.deliveryMethod?.name.orEmpty(),
        url = if (s.isUrl) s.content.orEmpty() else "",
        manifestUrl = s.manifestUrl.orEmpty(),
    )

    /**
     * Downloader tuan rumah yang diwajibkan extractor: OkHttp polos, tanpa cookie
     * login. Badan balasan dibatasi [BODY_PARSE_MAX] seperti extractor lain di app;
     * HTTP 429 diterjemahkan reCAPTCHA sesuai kontrak extractor.
     */
    internal class OkHttpDownloader(private val client: OkHttpClient) : Downloader() {
        override fun execute(request: NpRequest): NpResponse {
            val headers = request.headers().orEmpty()
            val builder = okhttp3.Request.Builder().url(request.url())
            var hasUa = false
            for ((name, values) in headers) {
                if (name.equals("User-Agent", ignoreCase = true)) hasUa = true
                for (value in values.orEmpty()) builder.addHeader(name, value)
            }
            if (!hasUa) builder.header("User-Agent", FALLBACK_UA)
            val data = request.dataToSend()
            val method = request.httpMethod().uppercase()
            val body = when {
                data != null -> data.toRequestBody(contentType(headers))
                method == "POST" || method == "PUT" || method == "PATCH" ->
                    ByteArray(0).toRequestBody(contentType(headers))
                else -> null
            }
            builder.method(method, body)
            client.newCall(builder.build()).execute().use { r ->
                if (r.code == 429) {
                    throw ReCaptchaException("reCAPTCHA diminta YouTube (HTTP 429)", request.url())
                }
                return NpResponse(
                    r.code,
                    r.message,
                    r.headers.toMultimap(),
                    r.body?.textCapped(BODY_PARSE_MAX).orEmpty(),
                    r.request.url.toString(),
                )
            }
        }

        private fun contentType(headers: Map<String, List<String>>) =
            headers.entries.firstOrNull { it.key.equals("Content-Type", ignoreCase = true) }
                ?.value?.firstOrNull()?.toMediaTypeOrNull()
    }
}
