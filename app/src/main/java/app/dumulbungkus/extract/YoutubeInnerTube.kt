package app.dumulbungkus.extract

import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.textCapped
import java.io.IOException
import java.util.concurrent.TimeUnit
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Batch 1 YouTube (branch): klien InnerTube tipis, konteks ANDROID_VR, nol dependensi baru.
 *
 * Ini tahap karakterisasi: hanya membuktikan balasan player di jaringan pengguna masih
 * memuat format adaptif dengan URL langsung, atau sudah SABR-only / kena anti-bot.
 * Belum mengantre unduhan. Tanpa cookie login (age-gated/member memang ditolak di v1),
 * tanpa header titipan WebView.
 *
 * Versi klien dipaku 1.65.10: versi lebih baru dilaporkan memaksa aliran SABR saja.
 * Kalau jendela klien ini tutup, kegagalannya harus tampil sebagai pesan jelas di dialog.
 */
object YoutubeInnerTube {
    const val CLIENT_VERSION = "1.65.10"
    private const val UA =
        "com.google.android.apps.youtube.vr.oculus/$CLIENT_VERSION " +
            "(Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
    private const val ENDPOINT = "https://www.youtube.com/youtubei/v1/player?prettyPrint=false"

    enum class Kind { VIDEO, AUDIO, PROGRESSIVE }

    /** Satu format dari balasan player. [url] kosong berarti format hanya tersedia lewat cipher/SABR. */
    data class Format(
        val itag: Int,
        val kind: Kind,
        val mimeType: String,
        val codecs: String,
        val qualityLabel: String,
        val width: Int,
        val height: Int,
        val fps: Int,
        val bitrate: Int,
        val contentLength: Long,
        val url: String,
        val adaptive: Boolean,
    ) {
        /**
         * Hanya yang bisa digabung mesin remux yang ada: video avc1, audio mp4a,
         * atau progresif avc1+mp4a, semuanya dengan URL https langsung.
         * vp9/av01/opus/WebM sengaja tidak ditawarkan (muxDash pasti menolaknya).
         */
        val usable: Boolean
            get() {
                if (!url.startsWith("https://")) return false
                val c = codecs.lowercase()
                return when (kind) {
                    Kind.VIDEO -> mimeType == "video/mp4" && c.startsWith("avc1")
                    Kind.AUDIO -> mimeType == "audio/mp4" && c.startsWith("mp4a")
                    Kind.PROGRESSIVE -> mimeType == "video/mp4" && "avc1" in c && "mp4a" in c
                }
            }
    }

    data class Probe(
        val title: String,
        val author: String,
        val lengthSeconds: Long,
        val isLive: Boolean,
        val status: String,
        val reason: String,
        val formats: List<Format>,
        val totalFormats: Int,
        val adaptiveFormats: Int,
        val progressiveFormats: Int,
        val urlFormats: Int,
        val cipherFormats: Int,
        val serverAbr: Boolean,
        val hlsManifest: Boolean,
        val expiresInSeconds: Long,
    ) {
        val usable: List<Format> get() = formats.filter { it.usable }
        /** SABR-only dalam arti praktis buat kita: ada penanda SABR dan tidak ada format yang bisa diambil. */
        val sabrOnly: Boolean get() = serverAbr && usable.isEmpty()
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** Panggil player untuk [videoId]. Blokir: panggil dari utas IO. Galat dilempar dengan pesan yang bisa dibaca. */
    fun probe(videoId: String, scope: ExtractScope = ExtractScope()): Probe {
        val body = JSONObject()
            .put(
                "context",
                JSONObject().put(
                    "client",
                    JSONObject()
                        .put("hl", "id")
                        .put("gl", "ID")
                        .put("deviceMake", "Oculus")
                        .put("deviceModel", "Quest 3")
                        .put("userAgent", UA)
                        .put("osName", "Android")
                        .put("osVersion", "12L")
                        .put("androidSdkVersion", 32)
                        .put("clientName", "ANDROID_VR")
                        .put("clientVersion", CLIENT_VERSION),
                ),
            )
            .put("videoId", videoId)
            .put("racyCheckOk", true)
            .put("contentCheckOk", true)
            .put(
                "playbackContext",
                JSONObject().put(
                    "contentPlaybackContext",
                    JSONObject().put("html5Preference", "HTML5_PREF_WANTS"),
                ),
            )
            .toString()
        val req = Request.Builder()
            .url(ENDPOINT)
            .header("User-Agent", UA)
            .header("X-YouTube-Client-Name", "28")
            .header("X-YouTube-Client-Version", CLIENT_VERSION)
            .header("Accept", "application/json")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val text = scope.withCall(client.newCall(req)) { r ->
            val b = r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
            if (!r.isSuccessful) {
                throw IOException(
                    when (r.code) {
                        400 -> "YouTube menolak permintaan klien ANDROID_VR (HTTP 400)"
                        401, 403 -> "YouTube menolak tanpa login / anti-bot (HTTP ${r.code})"
                        429 -> "YouTube membatasi permintaan dari jaringan ini (HTTP 429)"
                        else -> "YouTube membalas HTTP ${r.code}"
                    },
                )
            }
            b
        }
        val root = try {
            JSONObject(text)
        } catch (_: org.json.JSONException) {
            throw IOException("Balasan YouTube tidak terbaca sebagai JSON")
        }
        return parse(root)
    }

    internal fun parse(root: JSONObject): Probe {
        val play = root.optJSONObject("playabilityStatus")
        val details = root.optJSONObject("videoDetails")
        val streaming = root.optJSONObject("streamingData")
        val adaptive = formats(streaming?.optJSONArray("adaptiveFormats"), adaptive = true)
        val progressive = formats(streaming?.optJSONArray("formats"), adaptive = false)
        val all = (adaptive + progressive).sortedWith(
            compareBy<Format> { it.kind.ordinal }
                .thenByDescending { it.height }
                .thenByDescending { it.fps }
                .thenByDescending { it.bitrate },
        )
        return Probe(
            title = details?.optString("title").orEmpty(),
            author = details?.optString("author").orEmpty(),
            lengthSeconds = details?.optString("lengthSeconds")?.toLongOrNull() ?: 0L,
            isLive = details?.optBoolean("isLiveContent", false) == true,
            status = play?.optString("status").orEmpty(),
            reason = play?.optString("reason").orEmpty(),
            formats = all,
            totalFormats = all.size,
            adaptiveFormats = adaptive.size,
            progressiveFormats = progressive.size,
            urlFormats = all.count { it.url.isNotEmpty() },
            cipherFormats = all.count { it.url.isEmpty() },
            serverAbr = !streaming?.optString("serverAbrStreamingUrl").isNullOrEmpty(),
            hlsManifest = !streaming?.optString("hlsManifestUrl").isNullOrEmpty(),
            expiresInSeconds = streaming?.optString("expiresInSeconds")?.toLongOrNull() ?: 0L,
        )
    }

    private fun formats(arr: JSONArray?, adaptive: Boolean): List<Format> {
        if (arr == null) return emptyList()
        val out = ArrayList<Format>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val mimeFull = o.optString("mimeType")
            val mime = mimeFull.substringBefore(';').trim()
            val codecs = Regex("""codecs="([^"]+)"""").find(mimeFull)?.groupValues?.get(1).orEmpty()
            val kind = when {
                !adaptive -> Kind.PROGRESSIVE
                mime.startsWith("audio/") -> Kind.AUDIO
                else -> Kind.VIDEO
            }
            out += Format(
                itag = o.optInt("itag", -1),
                kind = kind,
                mimeType = mime,
                codecs = codecs,
                qualityLabel = o.optString("qualityLabel").ifEmpty { o.optString("audioQuality") },
                width = o.optInt("width", 0),
                height = o.optInt("height", 0),
                fps = o.optInt("fps", 0),
                bitrate = o.optInt("bitrate", 0),
                contentLength = o.optString("contentLength").toLongOrNull() ?: 0L,
                url = o.optString("url"),
                adaptive = adaptive,
            )
        }
        return out
    }
}
