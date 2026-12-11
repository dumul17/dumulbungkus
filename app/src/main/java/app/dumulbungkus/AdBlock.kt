package app.dumulbungkus

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * v0.36.17: adblock ringan untuk browser mini ([BrowserActivity]), berdasarkan daftar host ([R.raw.adhosts]), bukan EasyList.
 *
 * - Yang diblokir: permintaan sumber daya (skrip, gambar, iframe, XHR) ke host iklan atau pelacak, dibalas kosong lewat
 *   `shouldInterceptRequest`; navigasi halaman utama yang dilempar situs ke host iklan (redirect, popunder); dan popup baru
 *   ke host iklan. Alamat yang diketik atau diketuk user sendiri ([BrowserActivity.go]) tidak pernah diblokir.
 * - Cocok juga dengan semua subdomain host di daftar. Host yang satu situs dengan halaman yang sedang dibuka tidak diblokir.
 * - Bisa dimatikan total ([setEnabled]) atau per situs ([setAllowed]) lewat menu browser, untuk situs yang rusak karenanya.
 * - Iklan yang diblokir tidak pernah masuk daftar Temuan, karena pemblokiran terjadi sebelum pengintai media.
 *
 * Pengaturan disimpan di SharedPreferences yang sama dengan riwayat browser. Hanya dibaca/diubah dari utas utama; [shouldBlock]
 * aman dipanggil dari utas WebView karena hanya membaca nilai yang `@Volatile`.
 */
object AdBlock {
    private const val PREF = "dumulbungkus_browser"
    private const val KEY_ON = "adblock"
    private const val KEY_ALLOW = "adblock_allow"

    @Volatile
    private var hosts: Set<String> = emptySet()

    @Volatile
    var enabled = true
        private set

    @Volatile
    private var allow: Set<String> = emptySet()

    /** Jumlah permintaan yang diblokir di halaman yang sedang dibuka (diset ulang tiap halaman mulai dimuat). */
    val blockedOnPage = AtomicInteger(0)

    fun load(ctx: Context) {
        val p = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        enabled = p.getBoolean(KEY_ON, true)
        allow = try {
            val a = JSONArray(p.getString(KEY_ALLOW, null) ?: "[]")
            (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() }.toSet()
        } catch (_: Exception) {
            emptySet()
        }
        if (hosts.isEmpty()) {
            hosts = try {
                ctx.resources.openRawResource(R.raw.adhosts).bufferedReader().useLines { lines ->
                    lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
                }
            } catch (_: Exception) {
                emptySet() // daftar tidak terbaca: adblock diam, browser tetap jalan
            }
        }
    }

    /** Host tanpa "www." dan huruf kecil; kosong kalau alamatnya tidak punya host. */
    fun hostOf(url: String): String = Uri.parse(url).host.orEmpty().lowercase().removePrefix("www.")

    /** [host] atau salah satu induk domainnya ada di daftar. Berhenti sebelum tingkat teratas (tanpa titik). */
    private fun isAdHost(host: String): Boolean {
        var h = host
        while (true) {
            if (h in hosts) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    private fun sameSite(a: String, b: String) = a == b || a.endsWith(".$b") || b.endsWith(".$a")

    /** true kalau permintaan ke [url] dari halaman berhost [pageHost] ([hostOf]) harus diblokir. */
    fun shouldBlock(url: String, pageHost: String): Boolean {
        if (!enabled || hosts.isEmpty()) return false
        val h = hostOf(url)
        if (h.isEmpty() || !isAdHost(h)) return false
        if (pageHost.isNotEmpty()) {
            if (sameSite(h, pageHost)) return false // situsnya sendiri
            if (isAllowed(pageHost)) return false
        }
        return true
    }

    /** Balasan kosong untuk permintaan yang diblokir (objek baru tiap kali: aliran datanya sekali pakai). */
    fun emptyResponse() = WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(ByteArray(0)))

    fun setEnabled(ctx: Context, on: Boolean) {
        enabled = on
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putBoolean(KEY_ON, on).apply()
    }

    /** Iklan diizinkan di situs [host] (atau induk domainnya yang ada di daftar izin). */
    fun isAllowed(host: String): Boolean {
        var h = host
        while (true) {
            if (h in allow) return true
            val i = h.indexOf('.')
            if (i < 0) return false
            h = h.substring(i + 1)
            if (!h.contains('.')) return false
        }
    }

    /** Izinkan ([on] = true) atau blokir lagi iklan di situs [host]. */
    fun setAllowed(ctx: Context, host: String, on: Boolean) {
        val next = allow.toMutableSet()
        if (on) next.add(host) else next.removeAll { host == it || host.endsWith(".$it") }
        allow = next
        val a = JSONArray()
        for (h in next.sorted()) a.put(h)
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY_ALLOW, a.toString()).apply()
    }
}
