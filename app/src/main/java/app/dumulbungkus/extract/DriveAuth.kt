package app.dumulbungkus.extract

import android.content.Context
import android.content.Intent
import android.net.Uri
import app.dumulbungkus.storage.AppPrefs
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.openid.appauth.AuthorizationException
import net.openid.appauth.AuthorizationRequest
import net.openid.appauth.AuthorizationResponse
import net.openid.appauth.AuthorizationService
import net.openid.appauth.AuthorizationServiceConfiguration
import net.openid.appauth.ResponseTypeValues
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Login Google untuk Drive privat (Fase E-L): OAuth 2.0 + PKCE lewat browser, tanpa Google Play services (HP target
 * memakai custom ROM tanpa GApps). AppAuth hanya dipakai untuk membuka halaman login di browser dan membaca balasannya;
 * penukaran kode dan penyegaran token lewat OkHttp. Tanpa client secret (klien OAuth jenis Android memakai PKCE).
 *
 * Yang disimpan di SharedPreferences privat: refresh token. Access token (umur sekitar 1 jam) hanya di memori.
 * Catatan: selama proyek Google Cloud berstatus Testing, refresh token kedaluwarsa tiap 7 hari dan login harus diulang.
 */
object DriveAuth {
    // Client ID bukan rahasia (klien Android: package app.dumulbungkus + SHA-1 keystore). Tidak ada secret di app.
    private const val CLIENT_ID = "186423447666-373g14i60f6t9488tk8pn7strrodp9jl.apps.googleusercontent.com"
    private const val REDIRECT = "app.dumulbungkus:/oauth2redirect"
    private const val SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val KEY_REFRESH = "google_refresh"
    private const val KEY_OLD_ACCOUNT = "google_account" // sisa versi Play services (v0.29.0 awal); dibuang saat keluar
    private const val EARLY_MS = 120_000L // token dianggap basi 2 menit sebelum habis

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }
    private val lock = Any()

    @Volatile private var cachedToken: String? = null
    @Volatile private var cachedUntil = 0L

    /** Galat dari endpoint token Google; [code] = isi field `error` (mis. `invalid_grant`). */
    private class TokenError(val code: String, message: String) : IOException(message)

    private fun prefs(ctx: Context) = AppPrefs.sp(ctx)

    /** Sudah login Google di app ini? (Refresh token-nya sendiri bisa saja sudah dicabut; itu baru ketahuan saat dipakai.) */
    fun signedIn(ctx: Context): Boolean = !prefs(ctx).getString(KEY_REFRESH, null).isNullOrEmpty()

    /** Email akun tidak diminta (scope email tidak dipakai), jadi kosong; layar menampilkan "Google". */
    @Suppress("UNUSED_PARAMETER")
    fun email(ctx: Context): String = ""

    /** Untuk cadangan: refresh token Google (kosong kalau belum login). */
    fun exportRefresh(ctx: Context): String = prefs(ctx).getString(KEY_REFRESH, null).orEmpty()

    /** Untuk cadangan: pasang refresh token dari berkas, menimpa login Google yang tersimpan. */
    fun importRefresh(ctx: Context, token: String) {
        prefs(ctx).edit().putString(KEY_REFRESH, token).remove(KEY_OLD_ACCOUNT).apply()
        cachedToken = null
        cachedUntil = 0L
    }

    /** Keluar: token app dibuang. (Izin di akun Google tidak dicabut; itu bisa dicabut dari pengaturan akun Google.) */
    fun signOut(ctx: Context) {
        prefs(ctx).edit().remove(KEY_REFRESH).remove(KEY_OLD_ACCOUNT).apply()
        cachedToken = null
        cachedUntil = 0L
    }

    /** Intent yang membuka halaman login Google di browser. Hasilnya diserahkan ke [finish]. */
    fun authIntent(service: AuthorizationService): Intent {
        val config = AuthorizationServiceConfiguration(Uri.parse(AUTH_URL), Uri.parse(TOKEN_URL))
        // PKCE (code verifier + challenge S256) dibuat otomatis oleh AppAuth; offline + consent supaya dapat refresh token.
        // "prompt" tidak boleh lewat additionalParameters (AppAuth menolaknya), harus lewat setPrompt
        val req = AuthorizationRequest.Builder(config, CLIENT_ID, ResponseTypeValues.CODE, Uri.parse(REDIRECT))
            .setScope(SCOPE)
            .setPrompt(AuthorizationRequest.Prompt.CONSENT)
            .setAdditionalParameters(mapOf("access_type" to "offline"))
            .build()
        return service.getAuthorizationRequestIntent(req)
    }

    /** Hasil halaman login: tukar kode jadi token dan simpan. Mengembalikan null kalau berhasil, selain itu alasan gagalnya. */
    suspend fun finish(ctx: Context, data: Intent?): String? = withContext(Dispatchers.IO) {
        if (data == null) return@withContext "izin tidak diberikan"
        val resp = AuthorizationResponse.fromIntent(data)
        val ex = AuthorizationException.fromIntent(data)
        val code = resp?.authorizationCode
        if (resp == null || code == null) {
            return@withContext ex?.let { it.errorDescription ?: it.error ?: "kode ${it.code}" } ?: "izin tidak diberikan"
        }
        val form = FormBody.Builder()
            .add("client_id", CLIENT_ID)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", REDIRECT)
        resp.request.codeVerifier?.let { form.add("code_verifier", it) }
        try {
            val j = postToken(form.build())
            val refresh = j.optString("refresh_token")
            if (refresh.isEmpty()) return@withContext "Google tidak memberi refresh token"
            prefs(ctx).edit().putString(KEY_REFRESH, refresh).remove(KEY_OLD_ACCOUNT).apply()
            cache(j)
            null
        } catch (e: IOException) {
            e.message?.takeIf { it.isNotBlank() } ?: "koneksi gagal"
        }
    }

    /**
     * Access token untuk Drive API, atau null kalau belum login, login sudah dicabut/kedaluwarsa (kasus itu sekaligus
     * keluar otomatis), atau koneksi gagal. BLOKIR (jaringan): panggil dari thread IO, bukan thread utama.
     * Disimpan di memori sampai mendekati habis supaya ribuan file dalam satu unduhan tidak minta token satu per satu.
     */
    fun accessToken(ctx: Context): String? {
        cachedToken?.let { if (System.currentTimeMillis() < cachedUntil) return it }
        synchronized(lock) {
            cachedToken?.let { if (System.currentTimeMillis() < cachedUntil) return it }
            val refresh = prefs(ctx).getString(KEY_REFRESH, null).orEmpty()
            if (refresh.isEmpty()) return null
            return try {
                val j = postToken(
                    FormBody.Builder()
                        .add("client_id", CLIENT_ID)
                        .add("grant_type", "refresh_token")
                        .add("refresh_token", refresh)
                        .build(),
                )
                cache(j)
            } catch (e: TokenError) {
                if (e.code == "invalid_grant") signOut(ctx) // dicabut atau lewat 7 hari (mode Testing): perlu login ulang
                null
            } catch (e: IOException) {
                null
            }
        }
    }

    private fun cache(j: JSONObject): String? {
        val t = j.optString("access_token")
        if (t.isEmpty()) return null
        cachedToken = t
        cachedUntil = System.currentTimeMillis() + j.optLong("expires_in", 3600L) * 1000L - EARLY_MS
        return t
    }

    private fun postToken(body: FormBody): JSONObject {
        val req = Request.Builder().url(TOKEN_URL).post(body).build()
        http.newCall(req).execute().use { r ->
            val text = r.body?.textCapped(BODY_PARSE_MAX).orEmpty()
            val j = try { JSONObject(text) } catch (e: Exception) { JSONObject() }
            if (!r.isSuccessful) {
                val err = j.optString("error")
                throw TokenError(err, j.optString("error_description").ifEmpty { err.ifEmpty { "HTTP ${r.code}" } })
            }
            return j
        }
    }
}
