package app.dumulbungkus

import android.content.Context
import android.util.Log
import com.google.net.cronet.okhttptransport.CronetInterceptor
import okhttp3.OkHttpClient
import org.chromium.net.CronetEngine

/**
 * v0.36.49: klien OkHttp yang jalan di atas mesin jaringan Chrome (Cronet, versi tertanam di app).
 *
 * Ada CDN yang menolak (HTTP 403 polos) klien yang sidik jari TLS/HTTP2-nya bukan browser, walau token, IP, Referer, dan header
 * sama persis dengan yang dipakai player di WebView. Cronet memakai tumpukan jaringan Chrome, jadi sidik jarinya sama dengan WebView.
 * Dipakai dulu hanya untuk gambar mini HLS di daftar Temuan ([HitThumbs]); kalau 403-nya hilang di sana, dugaan TLS terbukti.
 *
 * Membuat mesin memuat pustaka native: jangan dipanggil dari utas utama. Kalau Cronet gagal dibuat, dikembalikan klien biasa.
 */
object CronetClient {
    private const val TAG = "CronetClient"

    @Volatile
    private var made: OkHttpClient? = null

    @Volatile
    private var failed = false

    @Synchronized
    fun get(ctx: Context, base: OkHttpClient): OkHttpClient {
        made?.let { return it }
        if (failed) return base
        return try {
            val engine = CronetEngine.Builder(ctx.applicationContext)
                .enableHttp2(true)
                .enableQuic(false)
                .enableBrotli(true)
                .build()
            Log.d(TAG, "Cronet ${engine.versionString}")
            base.newBuilder().addInterceptor(CronetInterceptor.newBuilder(engine).build()).build().also { made = it }
        } catch (e: Throwable) {
            failed = true
            Log.w(TAG, "Cronet gagal, pakai OkHttp biasa", e)
            base
        }
    }
}
