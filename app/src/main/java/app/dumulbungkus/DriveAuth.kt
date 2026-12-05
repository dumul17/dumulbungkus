package app.dumulbungkus

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/**
 * Login Google untuk Drive privat (Fase 6a): izin `drive.readonly` lewat Authorization API milik Google Play services.
 * App tidak memegang password, client secret, atau refresh token: Play services yang menyimpan izinnya dan memberi
 * access token (berlaku sekitar 1 jam) tiap diminta. App dikenali Google dari package name + SHA-1 tanda tangan
 * (klien OAuth Android di Google Cloud), jadi tidak ada Client ID di kode.
 *
 * Catatan: selama proyek Google Cloud berstatus Testing, izin kedaluwarsa tiap 7 hari dan login harus diulang.
 */
object DriveAuth {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    private const val FILE = "dumulbungkus_prefs"
    private const val KEY_ACCOUNT = "google_account"
    private const val TOKEN_TTL_MS = 20 * 60 * 1000L // lebih pendek dari umur token: unduhan panjang tidak membawa token basi
    private const val WAIT_SECONDS = 30L

    /** Hasil [begin]. */
    sealed class Begin {
        /** Izin sudah ada (tidak perlu layar persetujuan). */
        object Ready : Begin()

        /** Perlu layar persetujuan Google: luncurkan [intent] dan serahkan hasilnya ke [onConsentResult]. */
        class Consent(val intent: PendingIntent) : Begin()

        class Failed(val reason: String) : Begin()
    }

    @Volatile private var cachedToken: String? = null
    @Volatile private var cachedUntil = 0L

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** Sudah pernah login Google di app ini? (Izinnya sendiri bisa saja sudah kedaluwarsa; itu baru ketahuan saat dipakai.) */
    fun signedIn(ctx: Context): Boolean = !prefs(ctx).getString(KEY_ACCOUNT, null).isNullOrEmpty()

    /** Email akun yang dipakai, atau kosong kalau tidak diketahui. */
    fun email(ctx: Context): String = prefs(ctx).getString(KEY_ACCOUNT, null).orEmpty().takeIf { '@' in it }.orEmpty()

    /** Keluar: app berhenti memakai akun ini. (Izin di akun Google tidak dicabut; itu bisa dicabut dari pengaturan akun Google.) */
    fun signOut(ctx: Context) {
        prefs(ctx).edit().remove(KEY_ACCOUNT).apply()
        cachedToken = null
        cachedUntil = 0L
    }

    private fun request(ctx: Context): AuthorizationRequest {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
        email(ctx).takeIf { it.isNotEmpty() }?.let { b.setAccount(Account(it, "com.google")) }
        return b.build()
    }

    private fun remember(ctx: Context, r: AuthorizationResult) {
        // email tidak selalu terbaca; penanda "google" tetap menandai bahwa login sudah dilakukan
        val mail = r.toGoogleSignInAccount()?.email
        prefs(ctx).edit().putString(KEY_ACCOUNT, if (mail.isNullOrEmpty()) "google" else mail).apply()
    }

    /** Minta izin Drive. Dipanggil dari tombol login; berjalan di thread IO. */
    suspend fun begin(ctx: Context): Begin = withContext(Dispatchers.IO) {
        try {
            val r = Tasks.await(Identity.getAuthorizationClient(ctx).authorize(request(ctx)), WAIT_SECONDS, TimeUnit.SECONDS)
            val pending = r.pendingIntent
            if (r.hasResolution() && pending != null) {
                Begin.Consent(pending)
            } else {
                remember(ctx, r)
                Begin.Ready
            }
        } catch (e: Exception) {
            Begin.Failed(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
        }
    }

    /** Hasil layar persetujuan Google. True kalau izin diberikan (dan akunnya dicatat). */
    fun onConsentResult(ctx: Context, data: Intent?): Boolean {
        if (data == null) return false
        return try {
            remember(ctx, Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(data))
            true
        } catch (e: Exception) {
            false
        }
    }

    /**
     * Access token untuk memanggil Drive API, atau null kalau belum login atau izinnya perlu diperbarui lewat layar
     * persetujuan (mis. kedaluwarsa). BLOKIR sampai Play services menjawab: panggil dari thread IO, bukan thread utama.
     * Disimpan sebentar di memori supaya ribuan file dalam satu unduhan tidak minta token satu per satu.
     */
    fun accessToken(ctx: Context): String? {
        if (!signedIn(ctx)) return null
        val now = System.currentTimeMillis()
        cachedToken?.let { if (now < cachedUntil) return it }
        return try {
            val r = Tasks.await(Identity.getAuthorizationClient(ctx).authorize(request(ctx)), WAIT_SECONDS, TimeUnit.SECONDS)
            if (r.hasResolution()) return null
            val token = r.accessToken ?: return null
            cachedToken = token
            cachedUntil = now + TOKEN_TTL_MS
            token
        } catch (e: Exception) {
            null
        }
    }
}
