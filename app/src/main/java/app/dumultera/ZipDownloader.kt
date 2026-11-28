package app.dumultera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Progres unduhan: file ke-[index] dari [total], [fileBytes] dari [fileTotal] byte. */
data class ZipProgress(
    val index: Int,
    val total: Int,
    val name: String,
    val fileBytes: Long,
    val fileTotal: Long,
)

/**
 * Mengunduh semua file hasil [TeraBoxExtractor] satu per satu dan langsung
 * menuliskannya ke satu file .zip (streaming, tanpa file sementara).
 * Tanpa kompresi, karena musik/video/foto sudah terkompresi, jadi cepat dan hemat baterai.
 */
class ZipDownloader(
    private val cookieProvider: () -> String = { "" },
) {

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * @return daftar nama file yang gagal / tidak lengkap (kosong kalau semua sukses).
     * Coroutine yang dibatalkan akan melempar CancellationException.
     */
    suspend fun downloadToZip(
        info: ShareInfo,
        out: OutputStream,
        onProgress: (ZipProgress) -> Unit,
    ): List<String> = withContext(Dispatchers.IO) {
        val failed = mutableListOf<String>()
        val used = HashSet<String>()
        val prefix = info.title.trimEnd('/')
        val root = info.title.trim('/').substringAfterLast('/')
        val buf = ByteArray(64 * 1024)

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)

            info.files.forEachIndexed { i, f ->
                ensureActive()
                val name = uniqueName(entryName(f, prefix, root), used)
                val ok = copyOne(zip, f, name, i + 1, info.files.size, buf, onProgress) { ensureActive() }
                if (!ok) failed += name
            }

            if (failed.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    failed.joinToString("\n") + "\n"
                zip.putNextEntry(ZipEntry("_gagal.txt"))
                zip.write(report.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        failed
    }

    /** Coba directLink dulu, kalau gagal baru dlink (+cookie). */
    private fun copyOne(
        zip: ZipOutputStream,
        f: RemoteFile,
        name: String,
        index: Int,
        total: Int,
        buf: ByteArray,
        onProgress: (ZipProgress) -> Unit,
        check: () -> Unit,
    ): Boolean {
        val attempts = buildList {
            if (f.directLink.isNotEmpty()) {
                add(Request.Builder().url(f.directLink).header("User-Agent", UA).build())
            }
            if (f.dlink.isNotEmpty() && f.dlink != f.directLink) {
                val cookie = cookieProvider()
                add(
                    Request.Builder().url(f.dlink).header("User-Agent", UA)
                        .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
                        .build(),
                )
            }
        }

        for (req in attempts) {
            check()
            val resp = try {
                client.newCall(req).execute()
            } catch (e: IOException) {
                continue
            }
            resp.use { r ->
                val body = r.body
                if (!r.isSuccessful || body == null) return@use // coba link berikutnya

                val expected = if (f.size > 0) f.size else body.contentLength().coerceAtLeast(0L)
                var done = 0L
                var lastEmit = 0L
                var ok = true

                zip.putNextEntry(ZipEntry(name))
                try {
                    body.byteStream().use { input ->
                        while (true) {
                            check()
                            val n = input.read(buf)
                            if (n == -1) break
                            zip.write(buf, 0, n)
                            done += n
                            val now = System.currentTimeMillis()
                            if (now - lastEmit > 200) {
                                lastEmit = now
                                onProgress(ZipProgress(index, total, name, done, expected))
                            }
                        }
                    }
                } catch (e: IOException) {
                    ok = false // putus di tengah jalan
                }
                zip.closeEntry()
                onProgress(ZipProgress(index, total, name, done, expected))

                return ok && (expected == 0L || done == expected)
            }
        }
        return false
    }

    private companion object {
        const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36"

        /** Path di dalam zip: dimulai dari nama folder share, tanpa "/" depan dan tanpa "..". */
        fun entryName(f: RemoteFile, prefix: String, root: String): String {
            val raw = f.path.replace('\\', '/')
            val inRoot = prefix.isNotEmpty() && raw.startsWith("$prefix/")
            val rel = if (inRoot) raw.removePrefix("$prefix/") else raw
            val parts = rel.split('/').filter { it.isNotEmpty() && it != "." && it != ".." }
            val joined = parts.joinToString("/").ifEmpty { f.name.ifEmpty { "file" } }
            return if (inRoot && root.isNotEmpty()) "$root/$joined" else joined
        }

        fun uniqueName(name: String, used: MutableSet<String>): String {
            if (used.add(name)) return name
            val dot = name.lastIndexOf('.')
            val slash = name.lastIndexOf('/')
            val base = if (dot > slash) name.substring(0, dot) else name
            val ext = if (dot > slash) name.substring(dot) else ""
            var i = 2
            while (true) {
                val candidate = "$base ($i)$ext"
                if (used.add(candidate)) return candidate
                i++
            }
        }
    }
}
