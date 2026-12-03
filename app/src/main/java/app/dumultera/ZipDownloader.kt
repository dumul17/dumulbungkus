package app.dumultera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Progres unduhan: file ke-[index] dari [total], [fileBytes] dari [fileTotal] byte,
 * dan progres keseluruhan [overallBytes] dari [overallTotal] byte.
 */
data class ZipProgress(
    val index: Int,
    val total: Int,
    val name: String,
    val fileBytes: Long,
    val fileTotal: Long,
    val overallBytes: Long,
    val overallTotal: Long,
) {
    val filePercent: Int
        get() = if (fileTotal > 0) (fileBytes * 100 / fileTotal).toInt().coerceIn(0, 100) else 0

    val overallPercent: Int
        get() = if (overallTotal > 0) (overallBytes * 100 / overallTotal).toInt().coerceIn(0, 100) else 0
}

/** File yang gagal / tidak lengkap, beserta nama entry-nya di dalam zip. */
class FailedFile(val name: String, val file: RemoteFile)

/**
 * Mengunduh semua file hasil [TeraBoxExtractor] satu per satu dan langsung
 * menuliskannya ke satu file .zip (streaming, tanpa file sementara).
 * Tanpa kompresi, karena musik/video/foto sudah terkompresi, jadi cepat dan hemat baterai.
 *
 * Ketahanan:
 * - Link CDN di-resolve saat file mau diunduh (bukan saat Cek), jadi tidak sempat kedaluwarsa.
 * - Tiap file dicoba sampai [MAX_ATTEMPTS] kali. Kalau putus di tengah jalan, dilanjutkan
 *   dengan header Range ke entry zip yang sama, bukan mengulang dari nol.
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

    private val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /** Status satu file yang sedang ditulis ke zip. */
    private class Entry(val name: String, size: Long) {
        var open = false
        var done = 0L
        var expected = size
        var complete = false
    }

    /** Konteks bersama selama satu file diunduh (supaya parameter fungsi tidak kepanjangan). */
    private class Ctx(
        val zip: ZipOutputStream,
        val buf: ByteArray,
        val index: Int,
        val total: Int,
        val completedBefore: Long,
        val overallTotal: Long,
        val onProgress: (ZipProgress) -> Unit,
        val allowed: () -> Boolean,
        val check: () -> Unit,
    )

    private enum class Pump { COMPLETE, BAD, INTERRUPTED }

    /**
     * @return file yang gagal / tidak lengkap (kosong kalau semua sukses), supaya bisa dicoba ulang.
     * Coroutine yang dibatalkan akan melempar CancellationException.
     */
    suspend fun downloadToZip(
        info: ShareInfo,
        out: OutputStream,
        allowed: () -> Boolean = { true },
        keepFolders: Boolean = true,
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val failed = mutableListOf<String>()
        val failedFiles = mutableListOf<FailedFile>()
        val used = HashSet<String>()
        val prefix = info.title.trimEnd('/')
        val root = info.title.trim('/').substringAfterLast('/')
        val buf = ByteArray(64 * 1024)
        val overallTotal = info.files.sumOf { it.size }
        var completed = 0L

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)

            info.files.forEachIndexed { i, f ->
                ensureActive()
                val name = uniqueName(if (keepFolders) entryName(f, prefix, root) else flatName(f), used)
                val entry = Entry(name, f.size)
                val ctx = Ctx(zip, buf, i + 1, info.files.size, completed, overallTotal, onProgress, allowed) {
                    ensureActive()
                }
                if (!copyOne(ctx, f, entry)) {
                    failed += name
                    failedFiles += FailedFile(name, f)
                }
                completed += maxOf(f.size, entry.done)
            }

            if (failed.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    failed.joinToString("\n") + "\n"
                zip.putNextEntry(ZipEntry(FAIL_REPORT))
                zip.write(report.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        failedFiles
    }

    /**
     * Coba ulang file gagal dengan menggabungkan: isi zip lama ([source]) disalin ke zip baru ([out]),
     * kecuali `_gagal.txt`. File yang tadinya terpotong tidak dibuang, tapi diteruskan dari byte
     * terakhir (header Range); file yang tidak ada sama sekali diunduh penuh di akhir.
     * Zip lama tidak diubah. @return file yang masih gagal (kosong kalau semua utuh sekarang).
     */
    suspend fun mergeToZip(
        failed: List<FailedFile>,
        source: InputStream,
        out: OutputStream,
        allowed: () -> Boolean = { true },
        onProgress: (ZipProgress) -> Unit,
    ): List<FailedFile> = withContext(Dispatchers.IO) {
        val byName = failed.associateBy { it.name }
        val handled = HashSet<String>()
        val still = mutableListOf<FailedFile>()
        val buf = ByteArray(64 * 1024)
        val total = failed.size
        val overallTotal = failed.sumOf { it.file.size }
        var completed = 0L
        var index = 0

        ZipOutputStream(BufferedOutputStream(out, 64 * 1024)).use { zip ->
            zip.setLevel(Deflater.NO_COMPRESSION)

            ZipInputStream(BufferedInputStream(source, 64 * 1024)).use { zin ->
                while (true) {
                    ensureActive()
                    val src = zin.nextEntry ?: break
                    val name = src.name
                    if (name == FAIL_REPORT) continue
                    val ff = byName[name]
                    if (ff == null) {
                        // file yang sudah utuh: salin apa adanya
                        onProgress(ZipProgress(0, total, "$COPY_LABEL $name", 0, 0, 0, overallTotal))
                        zip.putNextEntry(ZipEntry(name))
                        while (true) {
                            ensureActive()
                            val n = zin.read(buf)
                            if (n == -1) break
                            zip.write(buf, 0, n)
                        }
                        zip.closeEntry()
                        continue
                    }

                    // file yang terpotong: salin bagian yang ada, lalu lanjutkan dari byte terakhir
                    handled += name
                    index++
                    val entry = Entry(name, ff.file.size)
                    if (ff.file.size > 0) {
                        zip.putNextEntry(ZipEntry(name))
                        entry.open = true
                        while (true) {
                            ensureActive()
                            val n = zin.read(buf)
                            if (n == -1) break
                            zip.write(buf, 0, n)
                            entry.done += n
                        }
                    } // ukuran tidak diketahui: bagian lama dibuang, unduh ulang dari awal
                    val ctx = Ctx(zip, buf, index, total, completed, overallTotal, onProgress, allowed) { ensureActive() }
                    val ok = if (entry.open && entry.done >= ff.file.size) {
                        zip.closeEntry()
                        true
                    } else {
                        copyOne(ctx, ff.file, entry)
                    }
                    if (!ok) still += ff
                    completed += maxOf(ff.file.size, entry.done)
                }
            }

            // file gagal yang belum punya entry sama sekali di zip lama
            for (ff in failed) {
                if (ff.name in handled) continue
                ensureActive()
                index++
                val entry = Entry(ff.name, ff.file.size)
                val ctx = Ctx(zip, buf, index, total, completed, overallTotal, onProgress, allowed) { ensureActive() }
                if (!copyOne(ctx, ff.file, entry)) still += ff
                completed += maxOf(ff.file.size, entry.done)
            }

            if (still.isNotEmpty()) {
                val report = "File berikut gagal diunduh atau tidak lengkap:\n" +
                    still.joinToString("\n") { it.name } + "\n"
                zip.putNextEntry(ZipEntry(FAIL_REPORT))
                zip.write(report.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        still
    }

    /** Satu file: coba sampai [MAX_ATTEMPTS] kali, lanjut dari byte terakhir kalau putus. */
    private fun copyOne(c: Ctx, f: RemoteFile, e: Entry): Boolean {
        for (attempt in 1..MAX_ATTEMPTS) {
            c.check()
            if (attempt > 1) {
                Thread.sleep(1500L * (attempt - 1))
                c.check()
            }

            waitUntilAllowed(c, e)

            val cookie = cookieProvider()
            val direct = resolveDirectLink(f.dlink, cookie)
            val requests = buildList {
                if (direct != f.dlink) add(buildRequest(direct, null, e.done))
                add(buildRequest(f.dlink, cookie, e.done))
            }

            var result = Pump.BAD
            for (req in requests) {
                c.check()
                result = pump(c, req, e)
                if (result != Pump.BAD) break
            }
            if (result == Pump.COMPLETE) {
                e.complete = true
                break
            }
        }

        if (e.open) c.zip.closeEntry()
        emit(c, e)
        return e.complete
    }

    /** Alirkan isi respons ke zip. Mengembalikan hasilnya; error tulis ke zip dilempar ke atas. */
    private fun pump(c: Ctx, req: Request, e: Entry): Pump {
        val resp = try {
            client.newCall(req).execute()
        } catch (_: IOException) {
            return Pump.BAD
        }

        var result = Pump.BAD
        resp.use { r ->
            val body = r.body
            // lanjutan (done > 0) harus dijawab 206; kalau server mengabaikan Range, jangan ditempel
            val okCode = if (e.done == 0L) r.isSuccessful else r.code == 206
            if (!okCode || body == null) return@use

            if (e.done == 0L && e.expected == 0L) {
                e.expected = body.contentLength().coerceAtLeast(0L)
            }
            if (!e.open) {
                c.zip.putNextEntry(ZipEntry(e.name))
                e.open = true
            }

            val input = body.byteStream()
            var lastEmit = 0L
            while (true) {
                c.check()
                waitUntilAllowed(c, e)
                val n = try {
                    input.read(c.buf)
                } catch (_: IOException) {
                    result = Pump.INTERRUPTED // putus di tengah, akan dilanjutkan
                    return@use
                }
                if (n == -1) break
                c.zip.write(c.buf, 0, n)
                e.done += n
                val now = System.currentTimeMillis()
                if (now - lastEmit > 200) {
                    lastEmit = now
                    emit(c, e)
                }
            }
            result = if (e.expected == 0L || e.done >= e.expected) Pump.COMPLETE else Pump.INTERRUPTED
        }
        return result
    }

    /** Tahan unduhan selama [Ctx.allowed] false (mis. menunggu Wi-Fi). Tetap bisa dibatalkan. */
    private fun waitUntilAllowed(c: Ctx, e: Entry) {
        while (!c.allowed()) {
            c.check()
            c.onProgress(
                ZipProgress(
                    index = c.index,
                    total = c.total,
                    name = WAIT_LABEL,
                    fileBytes = e.done,
                    fileTotal = e.expected,
                    overallBytes = c.completedBefore + e.done,
                    overallTotal = c.overallTotal,
                ),
            )
            Thread.sleep(1000)
        }
    }

    private fun emit(c: Ctx, e: Entry) {
        c.onProgress(
            ZipProgress(
                index = c.index,
                total = c.total,
                name = e.name,
                fileBytes = e.done,
                fileTotal = e.expected,
                overallBytes = c.completedBefore + e.done,
                overallTotal = c.overallTotal,
            ),
        )
    }

    private fun buildRequest(url: String, cookie: String?, from: Long): Request =
        Request.Builder().url(url)
            .header("User-Agent", UA)
            .apply {
                if (!cookie.isNullOrEmpty()) header("Cookie", cookie)
                if (from > 0) header("Range", "bytes=$from-")
            }
            .build()

    /** HEAD tanpa auto-redirect -> ambil header Location (link CDN bertanda tangan). */
    private fun resolveDirectLink(dlink: String, cookie: String): String = try {
        val req = Request.Builder().url(dlink).head()
            .header("User-Agent", UA)
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
            .build()
        noRedirectClient.newCall(req).execute().use { r ->
            r.header("Location")?.takeIf { it.isNotEmpty() } ?: dlink
        }
    } catch (_: Exception) {
        dlink
    }

    private companion object {
        const val MAX_ATTEMPTS = 3
        const val WAIT_LABEL = "Menunggu Wi-Fi…"
        const val COPY_LABEL = "Menyalin isi zip lama:"
        const val FAIL_REPORT = "_gagal.txt"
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

        /** Tanpa struktur folder: hanya nama file-nya (nama kembar dibedakan oleh [uniqueName]). */
        fun flatName(f: RemoteFile): String {
            val last = f.path.replace('\\', '/').substringAfterLast('/')
            return if (last.isEmpty() || last == "." || last == "..") f.name.ifEmpty { "file" } else last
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
