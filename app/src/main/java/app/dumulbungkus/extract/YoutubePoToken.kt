package app.dumulbungkus.extract

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.grack.nanojson.JsonParser
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult

/**
 * Branch youtube-newpipe: PO Token WEB lewat BotGuard di WebView headless.
 *
 * Kenapa bukan sekadar mendaftar [PoTokenProvider] ke extractor: NewPipeExtractor
 * 0.26.5 jalur alirannya memakai klien VisionOS/iOS/Android dan hanya meminta token
 * Android/iOS ke provider (dibaca dari bytecode jar-nya); token WEB BotGuard tidak
 * pernah diminta di jalur itu, dan token WEB bukan token DroidGuard Android.
 * Jadi karakterisasi ini dua langkah yang bisa dibaca vonisnya di HP:
 * 1. [mint] menjalankan tantangan BotGuard (Create -> interpreter -> snapshot ->
 *    GenerateIT -> mint) di WebView tanpa jendela, profil WebView sendiri yang
 *    dibuang sesudahnya. Cookie login browser tidak dipinjam: kalau multi-profile
 *    tidak didukung WebView HP, minting ditolak terang-terangan daripada memakai
 *    profil utama yang berisi sesi login.
 * 2. [webPlayerProbe] memakai token hasil mint ke permintaan player klien WEB
 *    sendiri (tanpa cookie), lalu melaporkan status dan bentuk formatnya.
 *    Format WEB umumnya signatureCipher, jadi "player lolos anti-bot" dan
 *    "URL bisa langsung diunduh" adalah dua vonis berbeda; dialog menyebut keduanya.
 *
 * Provider tetap didaftarkan (lihat YoutubeNewPipe.ensureInit) supaya cache token
 * WEB siap kalau extractor kelak meminta klien WEB; Android/iOS dijawab null
 * karena attestasi mereka bukan BotGuard WEB.
 */
object YoutubePoToken : PoTokenProvider {
    const val TIMEOUT_MS = 45_000L
    private const val PROFILE = "youtube-potoken"
    private const val WEB_CLIENT_VERSION = "2.20260122.01.00"
    private const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/138.0.0.0 Safari/537.36"

    data class Minted(
        val visitorData: String,
        val playerToken: String,
        val streamingToken: String,
        val ttlSecs: Long,
        val elapsedMs: Long,
        val clientVersion: String = WEB_CLIENT_VERSION,
    )

    data class WebProbe(
        val status: String,
        val reason: String,
        val title: String,
        val totalFormats: Int,
        val directUrlCount: Int,
        val cipherCount: Int,
        val usableDirectCount: Int,
    )

    @Volatile
    private var cached: Pair<String, Minted>? = null

    fun cache(videoId: String, minted: Minted) {
        cached = videoId to minted
    }

    override fun getWebClientPoToken(videoId: String): PoTokenResult? {
        val hit = cached?.takeIf { it.first == videoId }?.second ?: return null
        return PoTokenResult(hit.visitorData, hit.playerToken, hit.streamingToken)
    }

    override fun getWebEmbedClientPoToken(videoId: String): PoTokenResult? = null

    // Token Android = DroidGuard, iOS = iosGuard; token WEB BotGuard bukan penggantinya.
    override fun getAndroidClientPoToken(videoId: String): PoTokenResult? = null

    override fun getIosClientPoToken(videoId: String): PoTokenResult? = null

    /** Mint token player (ikat videoId) + streaming (ikat visitorData). @throws IOException sebabnya terbaca. */
    suspend fun mint(ctx: Context, videoId: String): Minted {
        val app = ctx.applicationContext
        val out = withContext(Dispatchers.Main) {
            withTimeoutOrNull(TIMEOUT_MS) { mintInWebView(app, videoId) }
        } ?: throw IOException("PO Token: lewat batas waktu ${TIMEOUT_MS / 1000} dtk (BotGuard headless)")
        val minted = out.getOrElse { throw IOException("PO Token gagal: ${it.message}", it) }
        cache(videoId, minted)
        return minted
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun mintInWebView(ctx: Context, videoId: String): Result<Minted> =
        suspendCancellableCoroutine { cont ->
            val nonce = UUID.randomUUID().toString()
            val handler = Handler(Looper.getMainLooper())
            var web: WebView? = null
            var closed = false

            fun teardown() {
                if (closed) return
                closed = true
                handler.removeCallbacksAndMessages(null)
                web?.let {
                    runCatching { it.removeJavascriptInterface("AndroidPo") }
                    runCatching { it.stopLoading() }
                    runCatching { it.destroy() }
                }
                web = null
                // Profil sekali pakai: cookie visitor sesi minting tidak disimpan.
                // deleteProfile bisa ditolak kalau WebView-nya belum benar-benar lepas;
                // profilnya tetap terpisah dari profil login, jadi kegagalan ini tidak
                // membocorkan sesi akun, hanya menyisakan cookie visitor anonim.
                handler.postDelayed({
                    runCatching { ProfileStore.getInstance().deleteProfile(PROFILE) }
                }, 500)
            }

            fun done(r: Result<Minted>) {
                val alive = !closed
                teardown()
                if (alive && cont.isActive) cont.resume(r)
            }

            cont.invokeOnCancellation { handler.post { teardown() } }

            try {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
                    done(Result.failure(IOException(
                        "WebView HP tidak mendukung multi-profile; minting ditolak supaya cookie login tidak ikut",
                    )))
                    return@suspendCancellableCoroutine
                }
                val w = WebView(ctx)
                web = w
                ProfileStore.getInstance().getOrCreateProfile(PROFILE)
                WebViewCompat.setProfile(w, PROFILE)
                w.settings.javaScriptEnabled = true
                w.settings.domStorageEnabled = true
                @Suppress("DEPRECATION")
                w.settings.saveFormData = false
                w.settings.allowFileAccess = false
                w.settings.allowContentAccess = false
                w.settings.loadsImagesAutomatically = false
                w.settings.mediaPlaybackRequiresUserGesture = true
                w.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                w.settings.userAgentString = DESKTOP_UA
                val cookies = ProfileStore.getInstance().getProfile(PROFILE)?.cookieManager
                cookies?.setAcceptCookie(true)
                cookies?.setAcceptThirdPartyCookies(w, false)
                w.addJavascriptInterface(object {
                    @JavascriptInterface
                    fun onResult(token: String, json: String) {
                        if (token == nonce) handler.post {
                            done(runCatching { parseMintResult(json) })
                        }
                    }
                }, "AndroidPo")
                var started = false
                w.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = request?.isForMainFrame == true

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?,
                    ): Boolean {
                        handler.post {
                            done(Result.failure(IOException("proses render WebView berhenti")))
                        }
                        return true
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (started || closed) return
                        started = true
                        val script = MINT_JS
                            .replace("__NONCE__", JSONObject.quote(nonce))
                            .replace("__VIDEO_ID__", JSONObject.quote(videoId))
                        w.evaluateJavascript(script, null)
                    }
                }
                w.loadDataWithBaseURL(
                    "https://www.youtube.com/",
                    "<!doctype html><html><head><meta charset=\"utf-8\"></head><body></body></html>",
                    "text/html",
                    "UTF-8",
                    null,
                )
            } catch (e: Exception) {
                done(Result.failure(e))
            }
        }

    /** Urai balasan jembatan JS. Token tidak pernah ikut pesan galat/dialog. */
    internal fun parseMintResult(json: String): Minted {
        val o = JsonParser.`object`().from(json)
        if (!o.getBoolean("ok", false)) {
            throw IOException(o.getString("error", "balasan minting tidak terbaca"))
        }
        val minted = Minted(
            visitorData = o.getString("visitorData", ""),
            playerToken = o.getString("playerToken", ""),
            streamingToken = o.getString("streamingToken", ""),
            ttlSecs = o.getLong("ttlSecs", 0L),
            elapsedMs = o.getLong("elapsedMs", 0L),
            clientVersion = o.getString("clientVersion", "").ifEmpty { WEB_CLIENT_VERSION },
        )
        require(minted.visitorData.isNotEmpty()) { "visitorData kosong" }
        require(isPlausibleToken(minted.playerToken)) {
            "token player tidak masuk akal (panjang ${minted.playerToken.length})"
        }
        require(isPlausibleToken(minted.streamingToken)) {
            "token streaming tidak masuk akal (panjang ${minted.streamingToken.length}, " +
                "visitorData ${minted.visitorData.length})"
        }
        return minted
    }

    /**
     * Pagar bentuk saja, bukan bukti diterima server. Panjang token ikut panjang pengikatnya:
     * videoId hanya 11 karakter, visitorData bisa ratusan, jadi batas atasnya longgar.
     */
    internal fun isPlausibleToken(token: String): Boolean =
        token.length in 80..4096 && token.all { it.isLetterOrDigit() || it == '-' || it == '_' || it == '=' }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    /**
     * Permintaan player klien WEB dengan token hasil mint, tanpa cookie apa pun.
     * Blokir: panggil dari utas IO.
     */
    fun webPlayerProbe(videoId: String, minted: Minted): WebProbe {
        val body = JSONObject()
            .put("context", JSONObject().put("client", JSONObject()
                .put("clientName", "WEB")
                .put("clientVersion", minted.clientVersion)
                .put("hl", "id")
                .put("gl", "ID")
                .put("visitorData", minted.visitorData)))
            .put("videoId", videoId)
            .put("serviceIntegrityDimensions", JSONObject().put("poToken", minted.playerToken))
            .toString()
        val request = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .header("Content-Type", "application/json")
            .header("User-Agent", DESKTOP_UA)
            .header("X-YouTube-Client-Name", "1")
            .header("X-YouTube-Client-Version", minted.clientVersion)
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/watch?v=$videoId")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(request).execute().use { r ->
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw IOException("player WEB HTTP ${r.code}")
            return parseWebPlayer(text)
        }
    }

    /** Urai balasan player WEB: status, jumlah format, URL langsung lawan signatureCipher. */
    internal fun parseWebPlayer(json: String): WebProbe {
        val root = JsonParser.`object`().from(json)
        val playability = root.getObject("playabilityStatus")
        val streaming = root.getObject("streamingData")
        var total = 0
        var direct = 0
        var cipher = 0
        var usable = 0
        for (key in listOf("adaptiveFormats", "formats")) {
            val arr = streaming?.getArray(key) ?: continue
            for (i in 0 until arr.size) {
                val f = arr.getObject(i) ?: continue
                total++
                val url = f.getString("url", "")
                if (url.startsWith("https://")) {
                    direct++
                    if (isUsableDirect(f.getString("mimeType", ""))) usable++
                }
                if (f.getString("signatureCipher", "").isNotEmpty() ||
                    f.getString("cipher", "").isNotEmpty()
                ) {
                    cipher++
                }
            }
        }
        return WebProbe(
            status = playability?.getString("status", "") ?: "",
            reason = playability?.getString("reason", "") ?: "",
            title = root.getObject("videoDetails")?.getString("title", "") ?: "",
            totalFormats = total,
            directUrlCount = direct,
            cipherCount = cipher,
            usableDirectCount = usable,
        )
    }

    private fun isUsableDirect(mimeType: String): Boolean {
        val mime = mimeType.substringBefore(';').trim()
        val codec = mimeType.substringAfter("codecs=\"", "").substringBefore('"')
            .substringBefore(',').trim()
        return (mime == "video/mp4" && codec.startsWith("avc1")) ||
            (mime == "audio/mp4" && codec.startsWith("mp4a"))
    }

    // Skrip minting BotGuard. Kunci permintaan + kunci API WAA adalah konstanta publik
    // klien WEB (sama di semua browser), bukan rahasia akun. Alur: ambil visitorData
    // dari beranda sesi anonim profil ini, Create -> interpreter -> snapshot ->
    // GenerateIT -> mint dua token. Token hanya kembali lewat jembatan nonce.
    private val MINT_JS = """
        (async () => {
          const send = (o) => AndroidPo.onResult(__NONCE__, JSON.stringify(o));
          const REQUEST_KEY = 'O43z0dpjhgX20SCx4KAo';
          const GOOG_API_KEY = 'AIzaSyDyT5W0Jh49F30Pqqtyfdf7pDLFKLJoAnw';
          const headers = {
            'Content-Type': 'application/json+protobuf',
            'x-goog-api-key': GOOG_API_KEY,
            'x-user-agent': 'grpc-web-javascript/0.1'
          };
          const b64ToU8 = (s) => {
            const norm = s.replace(/-/g, '+').replace(/_/g, '/').replace(/\./g, '=');
            const bin = atob(norm);
            const out = new Uint8Array(bin.length);
            for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
            return out;
          };
          const u8ToWebsafe = (u8) => {
            let bin = '';
            for (let i = 0; i < u8.length; i++) bin += String.fromCharCode(u8[i]);
            return btoa(bin).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+${'$'}/, '');
          };
          const descramble = (s) => {
            const bytes = b64ToU8(s);
            for (let i = 0; i < bytes.length; i++) bytes[i] = (bytes[i] + 97) & 0xff;
            return new TextDecoder().decode(bytes);
          };
          const parseChallenge = (raw) => {
            let cd = null;
            if (Array.isArray(raw) && raw.length > 1 && typeof raw[1] === 'string') {
              cd = JSON.parse(descramble(raw[1]));
            } else if (Array.isArray(raw) && raw.length && typeof raw[0] === 'object') {
              cd = raw[0];
            }
            if (!Array.isArray(cd)) throw new Error('bentuk challenge BotGuard tidak dikenal');
            const findStr = (v) => Array.isArray(v) ? v.find((x) => typeof x === 'string') : null;
            return {
              interpreterJavascript: findStr(cd[1]),
              interpreterUrl: findStr(cd[2]),
              interpreterHash: cd[3],
              program: cd[4],
              globalName: cd[5]
            };
          };
          try {
            const t0 = Date.now();
            const home = await (await fetch('https://www.youtube.com/', { credentials: 'include' })).text();
            const vm = home.match(/"VISITOR_DATA":"([^"]+)"/);
            if (!vm) throw new Error('VISITOR_DATA tidak ditemukan di beranda');
            // Nilai di HTML adalah string JSON: escape seperti \u003d dibuka dulu.
            const visitorData = JSON.parse('"' + vm[1] + '"');
            const cv = home.match(/"INNERTUBE_CLIENT_VERSION":"([0-9.]+)"/);
            const createRes = await fetch('https://www.youtube.com/api/jnn/v1/Create', {
              method: 'POST', headers: headers, credentials: 'include',
              body: JSON.stringify([REQUEST_KEY])
            });
            if (!createRes.ok) throw new Error('Create HTTP ' + createRes.status);
            const ch = parseChallenge(await createRes.json());
            let interpreter = ch.interpreterJavascript;
            if (!interpreter && ch.interpreterUrl) {
              const u = ch.interpreterUrl.indexOf('http') === 0 ? ch.interpreterUrl : 'https:' + ch.interpreterUrl;
              interpreter = await (await fetch(u)).text();
            }
            if (!interpreter) throw new Error('interpreter BotGuard kosong');
            (0, eval)(interpreter);
            const vmObj = window[ch.globalName];
            if (!vmObj || typeof vmObj.a !== 'function') {
              throw new Error('VM BotGuard tidak terdaftar: ' + ch.globalName);
            }
            const fns = {};
            await vmObj.a(ch.program, (asyncSnapshot) => { fns.asyncSnapshot = asyncSnapshot; },
              true, undefined, () => {}, [[], []], undefined, false, undefined);
            if (!fns.asyncSnapshot) throw new Error('asyncSnapshotFunction kosong');
            const signalOutput = [];
            const botguardResponse = await new Promise((resolve, reject) => {
              try {
                fns.asyncSnapshot((r) => resolve(r), [undefined, undefined, signalOutput, undefined]);
              } catch (e) { reject(e); }
            });
            if (!botguardResponse) throw new Error('snapshot BotGuard kosong');
            const genRes = await fetch('https://www.youtube.com/api/jnn/v1/GenerateIT', {
              method: 'POST', headers: headers, credentials: 'include',
              body: JSON.stringify([REQUEST_KEY, botguardResponse])
            });
            if (!genRes.ok) throw new Error('GenerateIT HTTP ' + genRes.status);
            const gen = await genRes.json();
            const integrityToken = gen[0];
            if (!integrityToken) throw new Error('integrity token kosong');
            const getMinter = signalOutput[0];
            if (typeof getMinter !== 'function') throw new Error('webPoSignalOutput kosong');
            const mintCallback = await getMinter(b64ToU8(integrityToken));
            if (typeof mintCallback !== 'function') throw new Error('mintCallback bukan fungsi');
            const mint = async (identifier) => {
              const result = await mintCallback(new TextEncoder().encode(identifier));
              if (!result) throw new Error('mint kosong');
              return u8ToWebsafe(result);
            };
            const playerToken = await mint(__VIDEO_ID__);
            const streamingToken = await mint(visitorData);
            send({
              ok: true,
              visitorData: visitorData,
              clientVersion: cv ? cv[1] : '',
              playerToken: playerToken,
              streamingToken: streamingToken,
              ttlSecs: gen[1] || 0,
              elapsedMs: Date.now() - t0
            });
          } catch (e) {
            send({ ok: false, error: String((e && e.message) || e) });
          }
        })();
    """.trimIndent()
}
