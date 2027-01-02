package app.dumulbungkus.extract

import app.dumulbungkus.R

import app.dumulbungkus.core.HttpClients
import app.dumulbungkus.core.RequestSpec
import app.dumulbungkus.core.BodyVerdict
import app.dumulbungkus.core.FailureKind
import app.dumulbungkus.core.DashMark
import app.dumulbungkus.core.DownloadSource
import app.dumulbungkus.core.HlsMark
import app.dumulbungkus.core.MediaName
import app.dumulbungkus.core.MediaKind
import app.dumulbungkus.core.OwnedHeaders
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.media.HlsChoice
import app.dumulbungkus.media.HlsIo
import app.dumulbungkus.media.HlsMedia
import app.dumulbungkus.media.HlsParser
import app.dumulbungkus.media.HlsVariant
import app.dumulbungkus.media.PlaylistSession
import app.dumulbungkus.storage.Prefs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.URLDecoder
import java.net.UnknownServiceException
import java.util.Locale
import java.util.concurrent.TimeUnit
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.DirectLinks
import app.dumulbungkus.core.DirectSource
import app.dumulbungkus.core.DirectLaneSource
import app.dumulbungkus.core.DirectLaneSet
import app.dumulbungkus.core.ExtractScope
import app.dumulbungkus.core.HeadProbe
import app.dumulbungkus.core.ProbeReading

object DirectLanes {
    /** Jumlah jalur yang didaftarkan (batas atas pilihan user), termasuk jalur utama. */
    const val MAX = DirectLaneSet.MAX

    /** Jalur tambahan (tanpa yang utama). */
    val extra: List<DirectLaneSource> get() = DirectLaneSet.extra

    /** Semua id jalur, yang utama dulu. */
    val ids: List<String> get() = DirectLaneSet.ids

    /**
     * v0.36.223 (Fase 4, P4a): pilihan user berapa file dari browser mini yang diunduh bersamaan, 1 sampai [MAX] (bawaan 3).
     * Penjepit [MAX] milik jalur, `Prefs` cuma menyimpan angkanya.
     */
    fun chosen(ctx: android.content.Context): Int = Prefs.lanesStored(ctx).coerceIn(1, MAX)

    fun choose(ctx: android.content.Context, value: Int) = Prefs.setLanesStored(ctx, value.coerceIn(1, MAX))

    /** Jalur yang dipakai untuk file baru dari browser mini: [chosen] jalur pertama. */
    fun active(ctx: android.content.Context): List<String> = ids.take(chosen(ctx))

    /** Semua file [files] bersumber link langsung (jalur mana pun)? Daftar kosong = bukan. */
    fun allDirect(files: List<RemoteFile>): Boolean = files.isNotEmpty() && files.all { it.source in ids }
}

/**
 * Sumber "link langsung": satu file di alamat http(s) biasa. Cek link = satu permintaan `Range: bytes=0-0` yang memberi ukuran
 * (`Content-Range`), dukungan Range, nama (Content-Disposition atau ujung alamat) dan jenis isi. Unduhannya memakai mesin yang
 * sama dengan Drive: satu koneksi, atau beberapa potongan sekaligus kalau server mendukung Range dan user memintanya.
 *
 * v0.36.7: playlist HLS (.m3u8) juga masuk lewat sini ([fetchHls]); alamat berpenanda [HlsMark] diunduh oleh [HlsTransport.pumpHls].
 *
 * Link biasa tidak membawa login, cookie, atau Referer. Link temuan browser mini ([BrowserActivity]) membawanya lewat
 * `SniffHeaders`; link bertanda tangan yang sudah kedaluwarsa tetap gagal dengan pesan jelas.
 */
class DirectExtractor(
    /** v0.36.5: jalur yang dilayani instance ini ([DirectSource.id] = jalur utama, atau salah satu [DirectLanes.extra]). */
    private val laneId: String = DirectSource.id,
    /** v0.36.646: alamat turunan (varian/rendition) jadi alias header pemilik [from], tanpa salinan cookie. */
    private val rememberHeaders: (from: String, to: String) -> Unit = { _, _ -> },
    /**
     * Header titipan browser mini (`SniffHeaders`) + alamat pemiliknya sebagai SATU snapshot atomik; kosong = tidak
     * ada (link biasa), pemilik null = alamat itu sendiri. Jangan dipecah jadi baca header lalu baca pemilik:
     * Cek bersamaan bisa memindah alias di antaranya dan cookie pemilik lama lolos ke host pemilik baru.
     */
    private val snapshotFor: (String) -> OwnedHeaders = { OwnedHeaders.EMPTY },
) : Extractor {

    override val id: String get() = laneId
    override val label: String get() = Sources.byId(laneId)?.label ?: DirectSource.label
    override val needsLogin: Boolean get() = DirectSource.needsLogin
    override val maxConnections: Int get() = MAX_CONNECTIONS
    // hanya jalur utama yang menerima link; jalur tambahan dipilih lewat RemoteFile.source
    override fun canHandle(url: String): Boolean = laneId == DirectSource.id && DirectSource.canHandle(url)
    override fun keyOf(url: String): String = DirectSource.keyOf(url)

    private val client: OkHttpClient = HttpClients.of(HttpClients.Preset.PROBE)

    /** v0.36.646: header titipan [from] disaring per tujuan dari pemilik asalnya, tidak pernah ditimpa hasil saringan. */
    private fun headersTo(from: String, target: String): Map<String, String> {
        val snap = snapshotFor(from)
        return OwnedHeaders(snap.headers, snap.owner ?: from).forUrl(target)
    }

    private class Probe(
        val size: Long, // 0 = tidak diketahui
        val ranges: Boolean,
        val type: String,
        val disposition: String?,
        val finalUrl: HttpUrl,
    )

    override suspend fun fetch(url: String): ShareInfo = withContext(Dispatchers.IO) {
        // v0.36.119: scope operasi ini, diikat ke Job pemanggil: Cek dibatalkan = call dan jeda retry di bawah diputus
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) }
        val u = DirectLinks.parse(url) ?: throw FriendlyException(R.string.err_direct_invalid)
        if (u.scheme != "https") {
            throw FriendlyException(R.string.err_http_unsupported_hint)
        }
        // v0.36.25: video + suara DASH Facebook (penanda #dash=) jadi satu file sementara
        if (DashMark.isMarked(url)) return@withContext fetchDash(url, scope)
        // v0.36.7: playlist HLS yang jelas (penanda #hls atau ujung .m3u8) langsung dibaca, tanpa Cek ukuran
        if (HlsMark.isMarked(url) || isPlaylistPath(u)) return@withContext fetchHls(u, null, scope)

        val p = probe(u, headersTo(u.toString(), u.toString()), scope, browserDownload = true)

        val type = p.type.substringBefore(';').trim().lowercase(Locale.ROOT)
        // v0.36.725 (M2 sweep v720): jenis disposition harus persis attachment;
        // kata attachment di filename tidak membatalkan deteksi playlist/HTML
        val attachment = p.disposition?.substringBefore(';')?.trim().equals("attachment", ignoreCase = true)
        if (!attachment && BodyVerdict.classify(0, p.type, konteks = BodyVerdict.Konteks.CEK_PERSIS) == BodyVerdict.Halaman) {
            throw FriendlyException(R.string.err_html_direct)
        }
        // alamat playlist tanpa ekstensi dikenali dari Content-Type-nya
        if (!attachment && type.contains("mpegurl")) return@withContext fetchHls(u, null, scope)
        // jenis isi yang umum dipakai server untuk playlist yang salah label, dan kecil: intip isinya
        if (!attachment && mightBePlaylist(u, p, type)) {
            val got = try {
                getText(plainUrl(u), headersTo(u.toString(), plainUrl(u)), scope)
            } catch (_: IOException) {
                scope.check() // dibatalkan bukan "bukan playlist": jangan lanjut membangun hasil Cek
                null
            }
            if (got != null && HlsParser.isPlaylist(got.first)) return@withContext fetchHls(u, got, scope)
        }

        val name = MediaName.apply(url, pickName(u, p))
        val unknown = p.size <= 0L
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = if (unknown) 0L else p.size,
            dlink = u.toString(),
            source = laneId,
            sizeUnknown = unknown,
        )
        ShareInfo(
            title = "/$name",
            files = listOf(file),
            debug = "[langsung: ukuran=${if (unknown) "?" else p.size}, range=${p.ranges}, tipe=$type, host=${u.host}]",
        )
    }

    override fun resolveDownload(file: RemoteFile, probe: HeadProbe): List<DownloadSource> {
        // v0.36.25: DASH Facebook: trek video (dan suara) diunduh berurutan ke satu file `.dash`; header browser mini dipakai untuk keduanya
        if (file.kind == MediaKind.DASH) {
            val parts = DashMark.parse(file.dlink)
            if (parts != null) {
                val snap = snapshotFor(file.dlink)
                val hdr = snap.headers + mapOf("Accept-Encoding" to "identity")
                return listOf(DownloadSource("dash", parts.video, hdr, null, dash = true, dashAudio = parts.audio, headerOwner = snap.owner))
            }
        }
        // v0.36.7: playlist HLS: alamat dasar tanpa penanda, header browser mini tetap ikut (Referer dan cookie sering wajib)
        if (file.kind == MediaKind.HLS) {
            val snap = snapshotFor(file.dlink)
            val hdr = snap.headers + mapOf("Accept-Encoding" to "identity")
            return listOf(DownloadSource("hls", HlsMark.plain(file.dlink), hdr, null, hls = true, headerOwner = snap.owner))
        }
        // identity: OkHttp tidak menambah gzip sendiri, jadi ukuran dan Range selalu menyangkut byte file yang asli
        // header browser mini (UA, Referer, Cookie) lebih dulu; identity tetap menang supaya ukuran dan Range menyangkut byte asli
        // v0.36.646: file biasa satu tujuan: saring sekarang dari pemilik asal (alias varian CDN tidak membawa cookie master)
        val headers = headersTo(file.dlink, file.dlink) + mapOf("Accept-Encoding" to "identity")
        // file yang memang .html tidak ditolak sebagai "halaman web"
        val html = file.name.endsWith(".html", ignoreCase = true) || file.name.endsWith(".htm", ignoreCase = true)
        return listOf(DownloadSource("langsung", file.dlink, headers, if (html) null else DirectSource::explainHtml, browserDownload = true))
    }

    // ---------- DASH Facebook (v0.36.25) ----------

    /**
     * Cek trek video (dan suara) dari [full] (alamat berpenanda [DashMark]) dengan satu permintaan Range tiap trek. Hasilnya SATU
     * file `nama.dash` (video lalu suara, berurutan); [FolderRemux.afterComplete] menggabungkannya jadi `nama.mp4` sesudah utuh.
     */
    private fun fetchDash(full: String, scope: ExtractScope): ShareInfo {
        val parts = DashMark.parse(full) ?: throw FriendlyException(R.string.err_fb_video_invalid)
        val snap = snapshotFor(full)
        val headers = snap.headers
        val owner = snap.owner ?: full
        val vUrl = DirectLinks.parse(parts.video) ?: throw FriendlyException(R.string.err_fb_video_invalid)
        if (vUrl.scheme != "https") throw FriendlyException(R.string.err_http_unsupported)
        val pv = probe(vUrl, OwnedHeaders(headers, owner).forUrl(vUrl.toString()), scope)
        if (BodyVerdict.classify(0, pv.type, konteks = BodyVerdict.Konteks.CEK_PERSIS) == BodyVerdict.Halaman) throw FriendlyException(R.string.err_html_direct)
        var total = pv.size
        var unknown = pv.size <= 0L
        var audioSize = -1L
        val aRaw = parts.audio
        if (aRaw != null) {
            val aUrl = DirectLinks.parse(aRaw) ?: throw FriendlyException(R.string.err_fb_audio_invalid)
            if (aUrl.scheme != "https") throw FriendlyException(R.string.err_http_unsupported)
            val pa = probe(aUrl, OwnedHeaders(headers, owner).forUrl(aUrl.toString()), scope)
            if (BodyVerdict.classify(0, pa.type, konteks = BodyVerdict.Konteks.CEK_PERSIS) == BodyVerdict.Halaman) throw FriendlyException(R.string.err_html_direct)
            audioSize = pa.size
            if (pa.size <= 0L) unknown = true else total += pa.size
        }
        val base = DirectLinks.cleanName(parts.title).ifEmpty { "facebook-video" }
        val name = DirectLinks.cleanName("$base.${DashMark.EXT}")
        val file = RemoteFile(
            path = "/$name",
            name = name,
            size = if (unknown) 0L else total,
            dlink = full,
            source = laneId,
            sizeUnknown = unknown,
        )
        return ShareInfo(
            title = "/$name",
            files = listOf(file),
            debug = "[dash: video=${pv.size}, suara=${if (aRaw == null) "tidak ada" else audioSize.toString()}, host=${vUrl.host}]",
        )
    }

    // ---------- HLS (v0.36.7) ----------

    private fun plainUrl(u: HttpUrl): String = u.newBuilder().fragment(null).build().toString()

    private fun isPlaylistPath(u: HttpUrl): Boolean {
        val last = u.pathSegments.lastOrNull().orEmpty().lowercase(Locale.ROOT)
        return last.endsWith(".m3u8") || last.endsWith(".m3u")
    }

    /** Server sering melabeli playlist sebagai teks biasa atau biner. Hanya yang kecil dan bukan file berekstensi yang diintip. */
    private fun mightBePlaylist(u: HttpUrl, p: Probe, type: String): Boolean =
        p.size in 1L..SNIFF_MAX_BYTES &&
            (type == "text/plain" || type == "application/octet-stream" || type == "binary/octet-stream") &&
            !DirectLinks.looksLikeFile(u.toString())

    /** GET sebuah playlist sebagai teks. Galat HTTP dijelaskan dengan bahasa yang sama dengan [probeOnce]. */
    private fun getText(url: String, headers: Map<String, String>, scope: ExtractScope, callTimeoutMs: Long = 0L): Pair<String, String> {
        val httpUrl = url.toHttpUrlOrNull() ?: throw FriendlyException(R.string.err_playlist_invalid)
        val req = RequestSpec(httpUrl.toString(), UA, headers, identity = RequestSpec.Identity.AFTER_OWNED).build()
        val call = client.newCall(req)
        // v0.36.169 (audit #10): [callTimeoutMs] > 0 = batas keras seluruh permintaan (menghubungi + membaca isi), jadi isi yang menetes
        // pelan tidak bisa menahan Cek melewati anggarannya; habis waktu = IOException biasa ([renditionChoices] melewatinya)
        if (callTimeoutMs > 0L) call.timeout().timeout(callTimeoutMs, TimeUnit.MILLISECONDS)
        val got = try {
            scope.withCall(call) { r ->
                val code = r.code
                when (FailureKind.ofHttp(code, FailureKind.Konteks.CEK)) {
                    FailureKind.Jenis.DITOLAK ->
                        throw FriendlyException(R.string.err_playlist_refused, code)
                    FailureKind.Jenis.TIDAK_ADA ->
                        throw FriendlyException(R.string.err_playlist_not_found, code)
                    FailureKind.Jenis.TERLALU_SERING ->
                        throw FriendlyException(R.string.err_rate_limited)
                    else -> if (!r.isSuccessful) throw FriendlyException(R.string.err_server_http, code)
                }
                val body = r.body ?: throw FriendlyException(R.string.err_playlist_empty_reply)
                // v0.36.643: alamat final redirect ikut pulang, dasar relatif playlist ini
                HlsIo.readLimited(body.byteStream(), MAX_PLAYLIST_BYTES) to r.request.url.toString()
            }
        } catch (e: UnknownServiceException) {
            throw FriendlyException(R.string.err_http_redirect)
        }
        return String(got.first, Charsets.UTF_8) to got.second
    }

    /** Nama dasar file hasil: ujung path tanpa ekstensi, melewati nama umum (index, master, playlist...), lalu host. */
    private fun hlsBaseName(u: HttpUrl): String {
        val generic = setOf("index", "playlist", "master", "main", "manifest", "chunklist", "media", "stream", "hls", "video", "prog_index")
        val segs = u.pathSegments.filter { it.isNotEmpty() }
        for (i in segs.indices.reversed()) {
            val raw = try {
                URLDecoder.decode(segs[i].replace("+", "%2B"), "UTF-8")
            } catch (_: Exception) {
                segs[i]
            }
            val stem = raw.substringBeforeLast('.', raw).trim()
            if (stem.isNotEmpty() && stem.lowercase(Locale.ROOT) !in generic) {
                val clean = DirectLinks.cleanName(stem)
                if (clean.isNotEmpty()) return clean
            }
        }
        return DirectLinks.cleanName(u.host).ifEmpty { "video" }
    }

    private fun requirePlayable(media: HlsMedia) {
        // v0.36.675: vonis satu pintu HlsMedia.vonisUnduh, pemetaan galat persis lama
        when (val v = media.vonisUnduh()) {
            is HlsMedia.Vonis.Masalah -> throw FriendlyException(R.string.err_hls_unusable, v.problem)
            HlsMedia.Vonis.Live -> throw FriendlyException(R.string.err_hls_live)
            null -> {}
        }
    }

    /**
     * Baca playlist HLS di [u] ([preloaded] = isinya kalau sudah diambil). Playlist media jadi SATU file. Playlist master jadi
     * satu file per kualitas (terbaik di depan), supaya daftar file di Beranda sekaligus menjadi pilihan kualitas;
     * [HlsMark.preselect] mencentang yang terbaik saja. Dalam kedua kasus alamat file diberi penanda [HlsMark].
     */
    private fun fetchHls(u: HttpUrl, preloaded: Pair<String, String>?, scope: ExtractScope): ShareInfo {
        val url = plainUrl(u)
        val snap = snapshotFor(u.toString())
        val headers = snap.headers
        val owner = snap.owner ?: url
        val (text, finalUrl) = preloaded ?: getText(url, OwnedHeaders(headers, owner).forUrl(url), scope)
        if (!HlsParser.isPlaylist(text)) throw FriendlyException(R.string.err_not_hls)
        val base = MediaName.ofHls(u.toString()).ifEmpty { hlsBaseName(u) }

        // v0.36.678: dasar relatif = final redirect, pemilik header = asal; dipisah di tipe sesi
        val sesi = PlaylistSession.open(text, relativeBase = finalUrl, headerOwner = owner)
        if (sesi.variants == null) {
            val media = sesi.media()
            requirePlayable(media)
            val name = DirectLinks.cleanName("$base.${media.ext}")
            val file = RemoteFile(
                path = "/$name",
                name = name,
                size = 0L, // playlist media tidak menyebut laju bit: ukuran baru ketahuan setelah diunduh
                dlink = HlsMark.mark(url, MediaName.ofHls(u.toString())), // r2: alamat asal, supaya SniffHeaders per URL persis tetap ketemu dan token redirect tidak disimpan
                source = laneId,
                sizeUnknown = true,
            )
            return ShareInfo(
                title = "/$name",
                files = listOf(file),
                debug = "[hls: media, potongan=${media.units.size}, durasi=${media.durationSec.toInt()}s, tipe=${media.ext}]",
            )
        }

        // v0.36.646: varian/rendition disaring per tujuan dari pemilik asal, bukan dari final redirect
        val choices = loadChoices(sesi, headers, scope)
        val used = HashSet<String>()
        val files = choices.mapIndexed { i, ch ->
            val v = ch.variant
            rememberHeaders(u.toString(), v.url) // v0.36.646: alias ke pemilik master, bukan salinan cookie per varian
            val tag = when {
                v.height > 0 -> "${v.height}p"
                v.bandwidth > 0L -> "${v.bandwidth / 1000}k"
                else -> "${i + 1}"
            }
            val ext = ch.media?.ext ?: "ts"
            val name = DirectLinks.uniqueName(used, "$base ($tag)", ext)
            RemoteFile(
                path = "/$name",
                name = name,
                size = ch.sizeEstimate,
                dlink = HlsMark.mark(v.url),
                source = laneId,
                sizeUnknown = true, // perkiraan, bukan ukuran pasti
            )
        }
        // v0.36.132: trek suara terpisah (hanya audio) dan subtitle WebVTT ikut jadi baris file; tidak tercentang bawaannya
        val extras = renditionChoices(sesi, headers, scope)
        val extraFiles = extras.map { ch ->
            rememberHeaders(u.toString(), ch.variant.url)
            val ext = if (ch.kind == "sub") "vtt" else if (ch.media?.ext == "mp4") "m4a" else (ch.media?.ext ?: "m4a")
            val tag = if (ch.kind == "sub") "sub" else "audio"
            val label = ch.extraLabel.orEmpty().substringAfter("· ", "").substringBeforeLast(" (.").trim()
            val name = DirectLinks.uniqueName(used, if (label.isEmpty()) "$base ($tag)" else "$base ($tag $label)", ext)
            RemoteFile(
                path = "/$name",
                name = name,
                size = 0L,
                dlink = HlsMark.mark(ch.variant.url),
                source = laneId,
                sizeUnknown = true,
            )
        }
        return ShareInfo(title = "/$base", files = files + extraFiles, debug = "[hls: master, kualitas=${files.size}, tambahan=${extraFiles.size}]")
    }

    /**
     * v0.36.132: trek suara terpisah (AUDIO dengan URI) dan subtitle (SUBTITLES) di playlist master [sesi] sebagai pilihan
     * tambahan, paling banyak [MAX_AUDIO_TRACKS] suara dan [MAX_SUBTITLES] subtitle. Playlist tiap trek dimuat untuk
     * validasi (jenis isi, vonis, gerbang subtitle); yang DRM, live, atau gagal dimuat dilewati diam-diam, karena ini
     * hanya tambahan. Isi segmennya sendiri baru dibaca waktu diunduh. Tidak pernah melempar kecuali dibatalkan.
     */
    private fun renditionChoices(sesi: PlaylistSession, headers: Map<String, String>, scope: ExtractScope): List<HlsChoice> {
        val host = sesi.headerOwner // v0.36.646: pemilik header asal; dasar relatif sesi hanya untuk alamat
        val out = ArrayList<HlsChoice>()
        var audio = 0
        var subs = 0
        // v0.36.157 (audit #4): tambahan tidak boleh membuat Cek menggantung. Yang dihitung bukan hanya yang sukses: jumlah percobaan,
        // jumlah gagal, dan waktu totalnya dibatasi (dulu 100 rendition rusak dicoba semuanya, 30 dtk per biji).
        val deadline = System.nanoTime() + RENDITION_BUDGET_MS * 1_000_000L
        var tried = 0
        var failed = 0
        for ((i, r) in sesi.renditions().withIndex()) {
            val isSub = r.type == "SUBTITLES"
            if (if (isSub) subs >= MAX_SUBTITLES else audio >= MAX_AUDIO_TRACKS) continue
            if (tried >= MAX_RENDITION_TRIES || failed >= MAX_RENDITION_FAILS || System.nanoTime() > deadline) break
            tried++
            val title = r.title().ifEmpty { "${i + 1}" }
            val variant = HlsVariant(r.url, 0L, 0, 0, "", false)
            try {
                scope.check()
                // v0.36.169 (audit #10): sisa anggaran jadi batas keras permintaan ini
                val left = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)
                val (body, finalUrl) = getText(r.url, OwnedHeaders(headers, host).forUrl(r.url), scope, left)
                if (!HlsParser.isPlaylist(body)) { failed++; continue }
                val media = PlaylistSession.open(body, finalUrl, host).media()
                if (media.vonisUnduh() != null) { failed++; continue }
                if (isSub) {
                    // subtitle: hanya segmen WebVTT (atau tanpa ekstensi; diunduh lewat [HlsVtt] karena namanya .vtt). Segmen .ts/.mp4 dsb.
                    // akan tertulis mentah ke file .vtt, jadi ditolak sekarang
                    if (media.segExt.isNotEmpty() && media.ext != "vtt") { failed++; continue }
                    // v0.36.169 (audit #10): yang tidak bisa diunduh [HlsTransport.pumpVtt] (terenkripsi, BYTERANGE) ditolak sekarang,
                    // bukan lolos Cek lalu gagal FATAL saat diunduh
                    if (media.vttProblem() != null) { failed++; continue }
                    subs++
                    out.add(HlsChoice(variant, null, "Subtitle · $title (.vtt)", "sub"))
                } else {
                    if (media.ext == "vtt") { failed++; continue }
                    audio++
                    val ext = if (media.ext == "mp4") "m4a" else media.ext
                    out.add(HlsChoice(variant, media, "Hanya audio · $title (.$ext)", "audio")) // r2: alamat asal rendition, pengunduh mengikuti redirect sendiri
                }
            } catch (e: IOException) {
                scope.check() // dibatalkan: berhenti; selain itu trek ini saja yang dilewati
                failed++
            }
        }
        return out
    }

    /**
     * Muat playlist media tiap kualitas (paling banyak [MAX_VARIANTS]) untuk durasi dan jenis isinya. Yang tidak bisa diunduh
     * (DRM, live, gagal dimuat) dibuang; terurut dari yang terbaik. Tidak ada yang tersisa = [FriendlyException] dengan alasannya.
     */
    private fun loadChoices(sesi: PlaylistSession, headers: Map<String, String>, scope: ExtractScope): List<HlsChoice> {
        val host = sesi.headerOwner // v0.36.646: pemilik header asal; dasar relatif sesi hanya untuk alamat
        val sorted = sesi.choices(MAX_VARIANTS)
        val out = ArrayList<HlsChoice>()
        var firstProblem: String? = null
        for (v in sorted) {
            try {
                val (text, finalUrl) = getText(v.url, OwnedHeaders(headers, host).forUrl(v.url), scope)
                if (!HlsParser.isPlaylist(text)) throw IOException("bukan playlist HLS")
                val media = PlaylistSession.open(text, finalUrl, host).media()
                val why = when (val v = media.vonisUnduh()) {
                    is HlsMedia.Vonis.Masalah -> v.problem
                    HlsMedia.Vonis.Live -> "siaran langsung (live)"
                    null -> null
                }
                // r2: alamat unduhan = varian asal (bukan final redirect), supaya SniffHeaders
                // per URL persis tetap ketemu; pengunduh mengikuti redirect sendiri.
                if (why == null) out.add(HlsChoice(v, media)) else if (firstProblem == null) firstProblem = why
            } catch (e: IOException) {
                scope.check() // dibatalkan: jangan lanjut memuat kualitas berikutnya
                if (firstProblem == null) firstProblem = e.message ?: "gagal dimuat"
            }
        }
        if (out.isEmpty()) {
            throw if (firstProblem != null) FriendlyException(R.string.err_no_quality_why, firstProblem) else FriendlyException(R.string.err_no_quality)
        }
        return out
    }

    /**
     * Untuk layar pilih kualitas (browser mini): daftar kualitas kalau [url] playlist master, atau null kalau playlist media
     * (cuma satu kualitas, langsung [fetch]). Playlist yang bukan HLS atau tidak bisa diunduh = [FriendlyException].
     */
    suspend fun hlsChoices(url: String): List<HlsChoice>? = withContext(Dispatchers.IO) {
        val scope = ExtractScope().also { it.bind(coroutineContext[Job]) } // v0.36.119: sama dengan fetch
        val u = DirectLinks.parse(url) ?: throw FriendlyException(R.string.err_direct_invalid)
        if (u.scheme != "https") {
            throw FriendlyException(R.string.err_http_unsupported_hint)
        }
        val plain = plainUrl(u)
        val snap = snapshotFor(u.toString())
        val headers = snap.headers
        val owner = snap.owner ?: plain
        val (text, finalUrl) = getText(plain, OwnedHeaders(headers, owner).forUrl(plain), scope)
        if (!HlsParser.isPlaylist(text)) throw FriendlyException(R.string.err_not_hls)
        val sesi = PlaylistSession.open(text, relativeBase = finalUrl, headerOwner = owner)
        if (sesi.variants == null) return@withContext null
        // v0.36.646: jangan titipkan semua pilihan sebelum dialog; yang dipilih saja dialiaskan pemanggil
        // (chooseHls), dialog batal tidak meninggalkan titipan persisten.
        loadChoices(sesi, headers, scope) + renditionChoices(sesi, headers, scope)
    }

    /** Satu permintaan `Range: bytes=0-0`. Server yang menolak Range (416) diulang tanpa Range; isinya tidak pernah dibaca. */
    private fun probe(u: HttpUrl, extra: Map<String, String>, scope: ExtractScope, browserDownload: Boolean = false): Probe {
        var lastIo: IOException? = null
        for (attempt in 0 until 2) {
            try {
                return probeOnce(u, extra, withRange = true, scope, browserDownload) ?: probeOnce(u, extra, withRange = false, scope, browserDownload)
                    ?: throw FriendlyException(R.string.err_size_refused)
            } catch (e: FriendlyException) {
                throw e
            } catch (e: UnknownServiceException) {
                // OkHttp melarang http:// (cleartext) di Android 9+, termasuk lewat redirect dari https
                throw FriendlyException(R.string.err_http_redirect)
            } catch (e: IOException) {
                scope.check() // call diputus karena dibatalkan bukan kegagalan yang perlu diulang
                lastIo = e
                if (attempt == 0) scope.sleep(800)
            }
        }
        throw lastIo ?: IOException("Gagal menghubungi server")
    }

    /** Null = 416 saat memakai Range (ulangi tanpa Range). Galat HTTP lain dilempar sebagai [FriendlyException]. */
    private fun probeOnce(u: HttpUrl, extra: Map<String, String>, withRange: Boolean, scope: ExtractScope, browserDownload: Boolean = false): Probe? {
        val req = RequestSpec(u.toString(), UA, extra, identity = RequestSpec.Identity.AFTER_OWNED, range = if (withRange) "bytes=0-0" else null, browserDownload = browserDownload).build()
        scope.withCall(client.newCall(req)) { r ->
            val code = r.code
            if (code == 416 && withRange) return null
            when (FailureKind.ofHttp(code, FailureKind.Konteks.CEK)) {
                FailureKind.Jenis.DITOLAK ->
                    throw FriendlyException(R.string.err_file_refused, code)
                FailureKind.Jenis.TIDAK_ADA ->
                    throw FriendlyException(R.string.err_file_not_found, code)
                FailureKind.Jenis.TERLALU_SERING ->
                    throw FriendlyException(R.string.err_rate_limited)
                else -> if (code != 200 && code != 206) throw FriendlyException(R.string.err_server_http, code)
            }
            val ranges = code == 206
            val total = ProbeReading.probeSize(code, r.header("Content-Range"), r.body?.contentLength())
            return Probe(
                size = total,
                ranges = ranges,
                type = r.header("Content-Type").orEmpty(),
                disposition = r.header("Content-Disposition"),
                finalUrl = r.request.url,
            )
        }
    }

    /** Nama file: Content-Disposition, lalu ujung alamat yang berekstensi (asal, lalu setelah redirect), lalu apa adanya, lalu host. */
    private fun pickName(u: HttpUrl, p: Probe): String {
        fun seg(x: HttpUrl) = x.pathSegments.lastOrNull { it.isNotEmpty() }.orEmpty()
        fun hasExt(s: String) = s.substringAfterLast('.', "").let { it.isNotEmpty() && it.length <= 8 }
        val candidates = listOf(
            DirectLinks.filenameFrom(p.disposition).orEmpty(),
            seg(u).takeIf(::hasExt).orEmpty(),
            seg(p.finalUrl).takeIf(::hasExt).orEmpty(),
            seg(u),
            seg(p.finalUrl),
        )
        var name = candidates.map { DirectLinks.cleanName(it) }.firstOrNull { it.isNotEmpty() }.orEmpty()
        if (name.isEmpty()) name = DirectLinks.cleanName(u.host)
        if (!hasExt(name)) {
            val ext = DirectLinks.extFor(p.type)
            if (ext.isNotEmpty()) name += ".$ext"
        }
        return name
    }

    companion object {
        /** Satu sumber dengan jalur unduhan/play: [ProbeReading.UA_WINDOWS]. */
        private val UA = ProbeReading.UA_WINDOWS

        /** Batas atas koneksi per file; pilihan user di Lainnya tidak boleh melewatinya. Sama dengan Drive. */
        const val MAX_CONNECTIONS = 32

        /** v0.36.7: playlist yang lebih besar dari ini dianggap salah; kualitas yang dimuat paling banyak sekian (terbaik dulu). */
        private const val MAX_PLAYLIST_BYTES = 4L * 1024 * 1024
        private const val MAX_VARIANTS = 10
        private const val MAX_AUDIO_TRACKS = 3 // v0.36.132
        private const val MAX_SUBTITLES = 8 // v0.36.132
        private const val MAX_RENDITION_TRIES = 12 // v0.36.157: percobaan memuat trek tambahan, sukses atau gagal
        private const val MAX_RENDITION_FAILS = 3 // v0.36.157: berhenti setelah segini gagal/ditolak
        private const val RENDITION_BUDGET_MS = 20_000L // v0.36.157: total waktu memuat trek tambahan
        private const val SNIFF_MAX_BYTES = 2L * 1024 * 1024

        private const val MSG_HTML =
            "Link ini halaman web, bukan file langsung. Di browser, tahan tombol Unduh lalu pilih \"Salin alamat link\", dan tempel alamat itu di sini."
    }
}
