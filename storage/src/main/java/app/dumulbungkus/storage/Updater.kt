package app.dumulbungkus.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.core.content.FileProvider
import app.dumulbungkus.core.BODY_PARSE_MAX
import app.dumulbungkus.core.textCapped
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** Satu rilis GitHub yang punya berkas APK. [beta] = ditandai pre-release. */
data class UpdateInfo(
    val version: String,
    val tag: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String?,
    val notes: String,
    val beta: Boolean,
)

/** Catatan satu rilis untuk menu lonceng. [date] = YYYY-MM-DD (kosong kalau tidak ada). */
data class ReleaseNote(
    val version: String,
    val date: String,
    val notes: String,
    val beta: Boolean,
)

sealed class UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck()
    object UpToDate : UpdateCheck()
    data class Failed(val reason: String) : UpdateCheck()
}

/**
 * Pembaruan dari dalam app lewat GitHub Releases (repo publik). Alur: [check] membaca daftar rilis, [download] mengunduh
 * APK ke cache dan memeriksanya, [install] menyerahkannya ke installer sistem (Android selalu minta konfirmasi, dan
 * hanya mau menimpa kalau tanda tangannya sama dengan app yang terpasang).
 *
 * Opt-in (v0.36.448): app ini tidak punya server dan tidak menghubungi GitHub sendiri. Jaringan hanya disentuh kalau pengguna
 * menyalakan cek otomatis ([Prefs.updateAuto], bawaan mati), mengetuk Cek pembaruan, atau membuka lonceng catatan rilis.
 *
 * Artifact Actions TIDAK bisa dipakai di sini (butuh login GitHub); yang dibaca hanya asset `.apk` di Release.
 * Rilis ber-tag `vX.Y.Z` yang ditandai pre-release dihitung sebagai beta dan baru ditawarkan kalau [Prefs.updateBeta] nyala.
 */
object Updater {
    private const val OWNER_REPO = "dumul17/dumulbungkus"
    // v0.36.728 (M6 sweep v720): daftar 100 = plafon GitHub, dipakai jalur beta
    // nyala dan lonceng; beta mati langsung ambil rilis stabil terbaru
    private const val API_DASAR = "https://api.github.com/repos/$OWNER_REPO/releases"
    private const val API = "$API_DASAR?per_page=100"
    private const val DOWNLOAD_PREFIX = "https://github.com/$OWNER_REPO/releases/download/"
    private const val APK_MIME = "application/vnd.android.package-archive"

    /** Plafon unduhan APK pembaruan; APK sekarang ~5 MB, 128 MiB ruang tumbuh yang longgar. */
    const val MAX_APK_BYTES = 128L * 1024 * 1024

    // Tag rilis sah persis vX.Y.Z (boleh suffix beta angka/huruf/titik/strip).
    // parseVersion lama hanya membaca awalan angka, jadi tag v1.0/../../x lolos
    // lalu version-nya jadi nama berkas cache: traversal. Bentuk lain ditolak.
    private val TAG_SAH = Regex("^v\\d+(?:\\.\\d+){1,3}(?:-[0-9A-Za-z]+(?:[.-][0-9A-Za-z]+)*)?$")

    /** Versi bersih dari tag sah, atau null. Satu-satunya jalan tag -> nama berkas. */
    fun versionFromTag(tag: String): String? =
        if (TAG_SAH.matches(tag)) tag.removePrefix("v") else null

    /** URL asset wajib persis di bawah prefix rilis repo ini, tanpa segmen .. / terenkode. */
    fun apkUrlSah(url: String): Boolean {
        if (!url.startsWith(DOWNLOAD_PREFIX)) return false
        val sisa = url.removePrefix(DOWNLOAD_PREFIX)
        if (sisa.isEmpty() || sisa.contains('?') || sisa.contains('#') || sisa.contains('\\')) return false
        return sisa.split('/').all { seg ->
            seg.isNotEmpty() && seg != "." && seg != ".." &&
                !seg.contains("%2e", ignoreCase = true) && !seg.contains("%2f", ignoreCase = true) &&
                !seg.contains("%5c", ignoreCase = true)
        }
    }

    /** Jeda minimal antara dua cek otomatis. */
    const val AUTO_EVERY_MS = 6L * 60 * 60 * 1000

    /** Gerbang cek otomatis: hanya kalau pengguna menyalakannya ([auto]) dan sudah lewat [AUTO_EVERY_MS] dari cek terakhir. */
    fun shouldAutoCheck(auto: Boolean, now: Long, lastCheck: Long): Boolean = auto && now - lastCheck >= AUTO_EVERY_MS

    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    /** Versi app yang terpasang (versionName), atau "0" kalau tidak terbaca. */
    fun installedVersion(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
    } catch (_: Exception) {
        null
    } ?: "0"

    /** "0.35.88" atau "v0.35.88-beta" jadi [0, 35, 88]; null kalau bukan angka bertitik. */
    internal fun parseVersion(v: String): List<Int>? {
        val m = Regex("^v?(\\d+(?:\\.\\d+)*)").find(v.trim()) ?: return null
        return m.groupValues[1].split('.').map { it.toIntOrNull() ?: return null }
    }

    /** Positif kalau [a] lebih baru dari [b]. Bagian yang kurang dianggap 0. */
    fun compareVersions(a: String, b: String): Int {
        val x = parseVersion(a) ?: return 0
        val y = parseVersion(b) ?: return 1
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    /** BLOKIR (jaringan): dipanggil lewat withContext(IO) di sini. */
    suspend fun check(ctx: Context, includeBeta: Boolean): UpdateCheck = withContext(Dispatchers.IO) {
        val installed = installedVersion(ctx)
        try {
            var best: UpdateInfo? = null
            if (!includeBeta) {
                // v0.36.728: beta mati langsung ambil rilis stabil terbaru dari GitHub,
                // berapa pun beta sesudahnya tidak menyembunyikannya; 404 = belum ada stabil
                best = fetchLatest()?.let { toInfo(it, includeBeta = false) }
            } else {
                val arr = fetchReleases()
                for (i in 0 until arr.length()) {
                    val info = toInfo(arr.getJSONObject(i), includeBeta) ?: continue
                    val cur = best
                    if (cur == null || compareVersions(info.version, cur.version) > 0) best = info
                }
            }
            val found = best
            if (found != null && compareVersions(found.version, installed) > 0) {
                UpdateCheck.Available(found)
            } else {
                UpdateCheck.UpToDate
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            UpdateCheck.Failed(e.message?.takeIf { it.isNotBlank() } ?: "koneksi gagal")
        } catch (e: Exception) {
            UpdateCheck.Failed("data rilis tidak terbaca")
        }
    }

    /**
     * Catatan rilis terbaru (versi terbaru di depan) untuk menu lonceng; tidak mensyaratkan ada APK. Null kalau gagal
     * dimuat. BLOKIR (jaringan): dipanggil lewat withContext(IO) di sini.
     */
    suspend fun releaseNotes(includeBeta: Boolean): List<ReleaseNote>? = withContext(Dispatchers.IO) {
        try {
            val arr = fetchReleases()
            val out = ArrayList<ReleaseNote>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val (version, beta) = kepalaRilis(o, includeBeta) ?: continue
                out += ReleaseNote(
                    version = version,
                    date = o.optString("published_at").take(10),
                    notes = catatanRilis(o),
                    beta = beta,
                )
            }
            out.sortedWith { a, b -> compareVersions(b.version, a.version) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    private fun mintaGithub(url: String): Request = Request.Builder()
        .url(url)
        .header("Accept", "application/vnd.github+json")
        .header("X-GitHub-Api-Version", "2022-11-28")
        .build()

    /** Satu ambil daftar rilis untuk cek pembaruan + lonceng. HTTP gagal = IOException("HTTP <kode>"). */
    private fun fetchReleases(): JSONArray {
        val req = mintaGithub(API)
        return http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            JSONArray(r.body?.textCapped(BODY_PARSE_MAX).orEmpty())
        }
    }

    /** Rilis stabil terbaru (non-draft, non-prerelease); null kalau belum ada (404). */
    private fun fetchLatest(): JSONObject? {
        val req = mintaGithub("$API_DASAR/latest")
        return http.newCall(req).execute().use { r ->
            if (r.code == 404) return@use null
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            JSONObject(r.body?.textCapped(BODY_PARSE_MAX).orEmpty())
        }
    }

    /** Kepala satu rilis yang boleh ditampilkan: (versi bersih, beta), atau null (draft/beta disembunyikan/tag tidak sah). */
    private fun kepalaRilis(o: JSONObject, includeBeta: Boolean): Pair<String, Boolean>? {
        if (o.optBoolean("draft")) return null
        val beta = o.optBoolean("prerelease")
        if (beta && !includeBeta) return null
        val version = versionFromTag(o.optString("tag_name")) ?: return null
        return version to beta
    }

    private fun catatanRilis(o: JSONObject): String =
        if (o.isNull("body")) "" else o.optString("body").trim()

    private fun toInfo(o: JSONObject, includeBeta: Boolean): UpdateInfo? {
        val (version, beta) = kepalaRilis(o, includeBeta) ?: return null
        val tag = o.optString("tag_name")
        val assets = o.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            val url = a.optString("browser_download_url")
            if (!a.optString("name").endsWith(".apk", ignoreCase = true)) continue
            // hanya APK yang diunggah ke Release repo ini; tolak URL lain walau JSON-nya berkata begitu
            if (!apkUrlSah(url)) continue
            if (a.optLong("size") !in 1..MAX_APK_BYTES) continue
            val digest = if (a.isNull("digest")) "" else a.optString("digest")
            return UpdateInfo(
                version = version,
                tag = tag,
                apkUrl = url,
                size = a.optLong("size"),
                sha256 = digest.removePrefix("sha256:").takeIf { digest.startsWith("sha256:") && it.length == 64 },
                notes = catatanRilis(o),
                beta = beta,
            )
        }
        return null
    }

    /**
     * Unduh APK ke cache/updates/. [onProgress] (terterunduh, total; total 0 = tidak diketahui) dipanggil dari thread IO.
     * Dibatalkan lewat pembatalan coroutine. Melempar IOException kalau gagal, checksum beda, atau APK-nya bukan app ini.
     */
    suspend fun download(ctx: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): File =
        withContext(Dispatchers.IO) {
            // info bisa datang dari jalur mana pun: nama berkas dan URL divalidasi ulang di sini.
            require(versionFromTag("v" + info.version) == info.version) { "versi pembaruan tidak sah" }
            require(apkUrlSah(info.apkUrl)) { "URL pembaruan tidak sah" }
            if (info.size !in 1..MAX_APK_BYTES) throw IOException("ukuran pembaruan tidak wajar")
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // sisa unduhan lama
            val part = File(dir, "Bungkus-${info.version}.apk.part")
            val out = File(dir, "Bungkus-${info.version}.apk")
            var ok = false
            // v0.36.729: batal coroutine ikut membatalkan call, read/execute yang
            // nge-block tidak menunggu timeout jaringan
            val call = http.newCall(Request.Builder().url(info.apkUrl).build())
            val penjaga = launch(start = CoroutineStart.UNDISPATCHED) {
                try { awaitCancellation() } finally { call.cancel() }
            }
            try {
                call.execute().use { r ->
                    if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                    val body = r.body ?: throw IOException("unduhan kosong")
                    val total = body.contentLength().takeIf { it > 0 } ?: info.size
                    val md = MessageDigest.getInstance("SHA-256")
                    body.byteStream().use { input ->
                        part.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            var lastTick = 0L
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                md.update(buf, 0, n)
                                done += n
                                if (done > MAX_APK_BYTES) throw IOException("unduhan pembaruan melewati batas ukuran")
                                val now = SystemClock.elapsedRealtime()
                                if (now - lastTick >= 150) {
                                    lastTick = now
                                    onProgress(done, total)
                                }
                            }
                            onProgress(done, total)
                        }
                    }
                    val want = info.sha256
                    if (want != null) {
                        val got = md.digest().joinToString("") { "%02x".format(it) }
                        if (!got.equals(want, ignoreCase = true)) throw IOException("checksum tidak cocok")
                    }
                }
                if (!part.renameTo(out)) throw IOException("gagal menyimpan APK")
                @Suppress("DEPRECATION")
                val pkg = ctx.packageManager.getPackageArchiveInfo(out.absolutePath, 0)?.packageName
                if (pkg != ctx.packageName) throw IOException("APK bukan untuk app ini")
                ok = true
                out
            } finally {
                penjaga.cancel()
                part.delete()
                if (!ok) out.delete()
            }
        }

    /** Android 8+: izin "pasang app dari sumber ini" harus diberikan sekali oleh pengguna. */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    /** Buka layar pengaturan izin pasang app untuk app ini. */
    fun openInstallPermission(ctx: Context) {
        ctx.startActivity(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    /** Serahkan APK ke installer sistem. Android yang menampilkan konfirmasi dan memeriksa tanda tangan. */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
