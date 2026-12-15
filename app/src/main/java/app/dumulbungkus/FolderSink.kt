package app.dumulbungkus

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Menulis file hasil unduhan langsung ke folder pilihan user (Storage Access Framework),
 * lengkap dengan subfolder. File yang sedang diunduh bernama `nama.part`; baru setelah utuh namanya
 * diganti jadi `nama`. Jadi file dengan nama asli selalu utuh, dan sisa unduhan yang terputus
 * (`.part`) bisa diteruskan dari byte terakhir di unduhan berikutnya.
 */
class FolderSink(
    private val ctx: Context,
    private val treeUri: Uri,
    /** v0.35.43: kunci link share ([Sources.keyOf]) unduhan ini; kosong = identitas `.part` tidak dicatat dan tidak dicek. */
    private val linkKey: String = "",
    /** v0.36.24: false = unduhan ini tidak mengubah HLS .ts ke MP4 (pilihan user di dialog, atau saklar Opsi mati). */
    private val convertTs: Boolean = true,
    /** v0.36.124: yang dilakukan kalau file hasil unduhan bernama sama dengan file lain yang isinya beda (setelan Opsi). */
    private val clash: NameClash = NameClash.AUTO,
    /** v0.36.159 (audit #3): false = tidak membaca dan tidak menulis [FolderLedger] (tab penyamaran tidak meninggalkan jejak). */
    private val ledger: Boolean = true,
) : FolderTarget {

    private val root: DocumentFile = DocumentFile.fromTreeUri(ctx, treeUri)
        ?: throw IOException(ctx.getString(R.string.err_cannot_write))
    private val dirs = HashMap<String, DocumentFile>()
    private var out: OutputStream? = null
    private var part: DocumentFile? = null // file .part yang sedang/terakhir ditulis
    private var partDir: DocumentFile? = null
    private var finalName = ""
    private var doneDir: DocumentFile? = null // folder dan nama file yang baru diresmikan [complete], untuk [afterComplete]
    private var doneName = ""
    private var curName = "" // path relatif file yang sedang ditulis (kunci identitas)
    private val tags = HashMap<String, PartIdentity.Id>() // identitas yang diumumkan downloader per nama file
    private val untracked = HashSet<String>() // v0.36.178: nama file yang tidak boleh dicatat di ledger ([FolderLedger.trackable])
    private val estimates = HashSet<String>() // v0.36.159: nama file yang ukuran sumbernya cuma perkiraan (HLS/DASH)
    private val variants = HashMap<String, String>() // v0.36.159: pembeda isi per nama file ([FolderLedger.variant])
    private val store: FolderLedger.Store? by lazy { if (ledger && linkKey.isNotEmpty()) FolderLedger.prefsStore(ctx) else null }
    private var doneKey: String? = null // kunci catatan file yang baru diresmikan, supaya [afterComplete] bisa memperbaruinya

    private fun failure() = IOException(ctx.getString(R.string.err_cannot_write))

    /** Folder tujuan untuk [parts] (dibuat kalau belum ada). */
    private fun dirFor(parts: List<String>): DocumentFile {
        var dir = root
        var key = ""
        for (seg in parts) {
            key = if (key.isEmpty()) seg else "$key/$seg"
            val parent = dir
            dir = dirs.getOrPut(key) {
                parent.findFile(seg)?.takeIf { it.isDirectory }
                    ?: parent.createDirectory(seg)
                    ?: throw failure()
            }
        }
        return dir
    }

    /** Folder yang sudah ada untuk [parts] (tidak membuat baru), atau null. */
    private fun existingDir(parts: List<String>): DocumentFile? {
        var dir = root
        for (seg in parts) {
            dir = dir.findFile(seg)?.takeIf { it.isDirectory } ?: return null
        }
        return dir
    }

    private fun split(name: String): List<String> = name.split('/').filter { it.isNotEmpty() }

    /** True kalau file [name] sudah ada di folder dengan ukuran persis [size] (tanpa membuat folder baru). */
    fun has(name: String, size: Long): Boolean {
        if (size <= 0L) return false
        val parts = split(name)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last()) ?: return false
        return f.isFile && f.length() == size
    }

    /**
     * v0.36.124: file [name] ini tidak perlu diunduh. Selalu benar kalau sudah utuh ([has]). Tambahan: Lewati = nama sudah dipakai
     * file berisi (berapa pun ukurannya).
     * v0.36.159 (audit #3): Ganti nama tidak lagi menebak dari "ada `nama (N).ext` berukuran sama"; buktinya [FolderLedger].
     * Versi tanpa [RemoteFile] ini tidak punya identitas sumber, jadi hanya [has] dan Lewati.
     */
    fun alreadyThere(name: String, size: Long): Boolean {
        if (has(name, size)) return true
        return clash == NameClash.SKIP && existsNonEmpty(name)
    }

    /**
     * v0.36.159: [alreadyThere] dengan identitas sumber. Selain [has] (hanya untuk ukuran pasti; ukuran perkiraan HLS/DASH tidak
     * boleh dibandingkan) dan Lewati, benar kalau [FolderLedger] mencatat file ini sudah diunduh ke folder ini dan berkasnya masih
     * ada dengan ukuran catatan (setelah ganti nama `(N)` atau ubah ke MP4). Berlaku di semua mode: unduh ulang HLS tidak lagi
     * menumpuk salinan.
     */
    override fun alreadyThere(name: String, f: RemoteFile): Boolean {
        val p = proofOf(name, f)
        return FolderLedger.skip(
            clash, p.state, p.targetOk,
            nameTaken = { existsNonEmpty(name) },
            exactSize = { !FolderLedger.estimated(f) && has(name, f.size) },
        )
    }

    private fun ledgerKey(name: String, f: RemoteFile): String =
        FolderLedger.key(treeUri.toString(), linkKey, f.path, f.size, FolderLedger.estimated(f), name, FolderLedger.variant(f))

    private class ProofInfo(val state: FolderLedger.Proof, val targetOk: Boolean = false)

    /** v0.36.161: keadaan catatan file ini: tidak ada (juga tanpa link/penyamaran), utuh, atau basi (berkasnya hilang/ukurannya beda). */
    private fun proofOf(name: String, f: RemoteFile): ProofInfo {
        if (!FolderLedger.trackable(f)) return ProofInfo(FolderLedger.Proof.NONE) // v0.36.178: ukuran tak diketahui = tanpa bukti, jangan lewati diam-diam
        val st = store ?: return ProofInfo(FolderLedger.Proof.NONE)
        val parts = split(name)
        if (parts.isEmpty()) return ProofInfo(FolderLedger.Proof.NONE)
        val e = FolderLedger.lookup(st, ledgerKey(name, f)) ?: return ProofInfo(FolderLedger.Proof.NONE)
        val len = existingDir(parts.dropLast(1))?.findFile(e.leaf)?.takeIf { it.isFile }?.length()
        return if (len == e.size) ProofInfo(FolderLedger.Proof.DONE, FolderLedger.sameTarget(parts.last(), e.leaf)) else ProofInfo(FolderLedger.Proof.STALE)
    }

    /** Catatan utuh yang melewatkan file ini menurut setelan nama bentrok (Timpa hanya untuk berkas di nama rencananya). Tanpa catatan = false. */
    fun ledgerDone(name: String, f: RemoteFile): Boolean {
        val p = proofOf(name, f)
        return p.state == FolderLedger.Proof.DONE && (clash != NameClash.OVERWRITE || p.targetOk)
    }

    /** Catatan ada tapi basi, dan setelan bukan Lewati: tebakan nama+ukuran tidak boleh melewatkan file ini. */
    fun ledgerStale(name: String, f: RemoteFile): Boolean =
        clash != NameClash.SKIP && proofOf(name, f).state == FolderLedger.Proof.STALE

    /** v0.36.126: ada file [name] di folder yang ukurannya jelas beda dari [size] ([NameClash.isConflict])? Tanpa membuat folder. */
    fun clashes(name: String, size: Long): Boolean {
        val parts = split(name)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last()) ?: return false
        return NameClash.isConflict(f.isFile, f.length(), size)
    }

    private fun existsNonEmpty(name: String): Boolean {
        val parts = split(name)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last()) ?: return false
        return f.isFile && f.length() > 0L
    }

    /** Nama `nama (2).ext`, `nama (3).ext`, ... yang belum dipakai (juga oleh `.part`). */
    private fun freeNumbered(dir: DocumentFile, fileName: String): String {
        var n = 2
        while (n < 1000) {
            val candidate = NameClash.numbered(fileName, n)
            if (dir.findFile(candidate) == null && dir.findFile(candidate + PART) == null) return candidate
            n++
        }
        throw failure()
    }

    private fun idKey(name: String) = "$treeUri|$name"

    override fun tag(name: String, path: String, size: Long, estimated: Boolean, variant: String, tracked: Boolean) {
        if (linkKey.isNotEmpty()) tags[name] = PartIdentity.Id(linkKey, path, size)
        if (estimated) estimates.add(name) else estimates.remove(name)
        variants[name] = variant
        if (tracked) untracked.remove(name) else untracked.add(name)
    }

    /**
     * Besar sisa unduhan ([name].part) yang bisa diteruskan; 0 kalau tidak ada atau tidak boleh diteruskan.
     * v0.35.43: tidak pernah menghapus `.part`. Yang kosong dibuang [begin] (tidak ada isinya); yang identitasnya beda
     * atau lebih besar dari file aslinya disisihkan [begin] (diganti nama), bukan dihapus.
     */
    override fun partialSize(name: String, size: Long): Long {
        if (size <= 0L) return 0L
        val parts = split(name)
        if (parts.isEmpty()) return 0L
        val dir = existingDir(parts.dropLast(1))
        val f = dir?.findFile(parts.last() + PART)?.takeIf { it.isFile }
        if (f == null) {
            PartIdentity.remove(ctx, idKey(name)) // tidak ada .part: catatannya basi
            return 0L
        }
        val len = f.length()
        if (len <= 0L) return 0L
        val now = tags[name]
        val verdict = if (now == null) PartIdentity.Verdict.UNKNOWN else PartIdentity.verdict(PartIdentity.get(ctx, idKey(name)), now)
        if (verdict == PartIdentity.Verdict.DIFFERENT) {
            Log.i(TAG, "identitas beda, .part tidak disambung: $name (${len}B)")
            return 0L
        }
        if (len > size) {
            Log.i(TAG, ".part lebih besar dari file asli, tidak disambung: $name (${len}B > ${size}B)")
            return 0L
        }
        return len
    }

    /** Nama `.part` cadangan yang masih bebas: `05.mp4` jadi `05 (lama).mp4.part`, lalu `05 (lama 2).mp4.part`, dst. */
    private fun asideName(dir: DocumentFile, fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        val base = if (dot > 0) fileName.substring(0, dot) else fileName
        val ext = if (dot > 0) fileName.substring(dot) else ""
        var n = 1
        while (n < 1000) {
            val tagText = if (n == 1) "lama" else "lama $n"
            val candidate = "$base ($tagText)$ext"
            if (dir.findFile(candidate) == null && dir.findFile(candidate + PART) == null) return candidate
            n++
        }
        throw failure()
    }

    /** `.part` lama yang tidak boleh disambung: kosong = dibuang, ada isinya = diganti nama (tidak pernah dihapus). */
    private fun setAside(dir: DocumentFile, existing: DocumentFile, fileName: String, fullName: String) {
        if (existing.length() <= 0L) {
            existing.delete()
            PartIdentity.remove(ctx, idKey(fullName))
            return
        }
        val newFile = asideName(dir, fileName)
        if (!existing.renameTo(newFile + PART)) throw failure() // gagal ganti nama: berhenti, jangan hapus
        val prefix = fullName.substringBeforeLast('/', "")
        val newFull = if (prefix.isEmpty()) newFile else "$prefix/$newFile"
        PartIdentity.move(ctx, idKey(fullName), idKey(newFull))
        Log.i(TAG, ".part lama disisihkan: $fullName -> $newFile$PART")
    }

    override fun validResume(name: String, at: Long): Boolean {
        if (at <= 0L) return true
        val parts = split(name)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last() + PART)?.takeIf { it.isFile } ?: return false
        return f.length() >= at
    }

    override fun begin(name: String, resumeAt: Long) {
        val parts = split(name)
        if (parts.isEmpty()) throw failure()
        val dir = dirFor(parts.dropLast(1))
        val partName = parts.last() + PART

        val existing = dir.findFile(partName)?.takeIf { it.isFile }
        // lanjutan hanya sah kalau .part ada dan panjangnya persis resumeAt: kalau hilang atau lebih pendek, position(resumeAt)
        // meninggalkan lubang nol di awal dan file tampak berukuran benar padahal korup. Gagal supaya jalur coba-ulang mulai dari awal.
        if (resumeAt > 0L && (existing == null || existing.length() < resumeAt)) {
            Log.w(TAG, "resume ditolak: $partName ada=${existing != null} panjang=${existing?.length()} minta=$resumeAt")
            throw ResumeLostException("$partName ${if (existing == null) "hilang" else "hanya ${existing.length()} byte"}, diminta lanjut dari $resumeAt")
        }
        val file: DocumentFile = if (existing != null && resumeAt > 0L) {
            existing // teruskan sisa yang ada
        } else {
            if (existing != null) setAside(dir, existing, parts.last(), name) // mulai dari awal: sisa lama disisihkan, bukan dihapus
            dir.createFile("application/octet-stream", partName) ?: throw failure()
        }
        tags[name]?.let { PartIdentity.put(ctx, idKey(name), it) } // catat identitas (juga untuk .part lama yang tadinya tanpa catatan)

        val pfd = ctx.contentResolver.openFileDescriptor(file.uri, "rw") ?: throw failure()
        val stream = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
        try {
            val ch = stream.channel
            // "rw" tidak memotong isi. .part yang lebih panjang dari titik lanjut (ada yang menambahinya) dipotong ke titik itu,
            // kalau tidak sisa byte lama tertinggal di ekor file hasil
            if (resumeAt > 0L && ch.size() > resumeAt) ch.truncate(resumeAt)
            ch.position(maxOf(resumeAt, 0L))
        } catch (ex: IOException) {
            stream.close()
            throw ex
        }
        part = file
        partDir = dir
        finalName = parts.last()
        curName = name
        out = BufferedOutputStream(stream, 64 * 1024)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        (out ?: throw failure()).write(b, off, len)
    }

    /** Tutup file; yang terpotong tetap tersimpan sebagai .part. */
    override fun end() {
        try {
            out?.close()
        } finally {
            out = null
        }
    }

    /**
     * File utuh: ganti nama dari .part ke nama aslinya.
     * v0.35.47: file lama bernama sama tidak ditimpa. Isinya persis sama (atau kosong) = dibuang supaya tidak dobel;
     * selain itu disisihkan jadi `nama (lama).ext`. Gagal ganti nama = `.part` tetap utuh, diresmikan lain kali.
     */
    override fun complete() {
        val f = part ?: return
        val dir = partDir ?: return
        part = null
        val old = dir.findFile(finalName)
        var aside: DocumentFile? = null
        var target = finalName
        if (old != null) {
            if (!old.isFile) throw failure() // folder bernama sama: jangan disentuh
            if (old.length() <= 0L || sameContent(old, f)) {
                if (!old.delete()) throw failure()
            } else if (clash.keepsExisting()) {
                // v0.36.124: yang lama tidak disentuh, yang baru memakai nama bebas. v0.36.151: juga untuk Lewati (bentrok yang muncul
                // selama unduhan jalan; datanya sudah terunduh, jadi disimpan dengan nama bebas, bukan membuang atau mengganti nama yang lama)
                target = freeNumbered(dir, finalName)
                Log.i(TAG, "nama sudah dipakai, file baru: $curName -> $target")
            } else {
                // AUTO dan Timpa: yang lama minggir dulu. Timpa membuangnya hanya setelah yang baru resmi, jadi gagal di tengah tidak menghilangkan apa pun
                val newName = asideName(dir, finalName)
                if (!old.renameTo(newName)) throw failure()
                aside = old
                Log.i(TAG, "file lama disisihkan: $curName -> $newName")
            }
        }
        if (!f.renameTo(target)) {
            aside?.renameTo(finalName) // kembalikan nama file lama
            throw failure()
        }
        if (clash == NameClash.OVERWRITE && aside != null && !aside.delete()) {
            Log.w(TAG, "file lama tidak bisa dihapus setelah ditimpa, dibiarkan sebagai ${aside.name}")
        }
        PartIdentity.remove(ctx, idKey(curName)) // utuh: identitas tidak diperlukan lagi
        doneDir = dir
        doneName = target
        recordLedger(curName, dir, target)
    }

    /** v0.36.159: catat file yang baru utuh (nama akhir dan ukurannya) kalau identitas sumbernya diketahui. Gagal mencatat tidak menggagalkan unduhan. */
    private fun recordLedger(planned: String, dir: DocumentFile, leaf: String) {
        doneKey = null
        val st = store ?: return
        val id = tags[planned] ?: return
        if (planned in untracked) return // v0.36.178
        runCatching {
            val size = dir.findFile(leaf)?.takeIf { it.isFile }?.length() ?: return
            val key = FolderLedger.key(treeUri.toString(), linkKey, id.path, id.size, planned in estimates, planned, variants[planned].orEmpty())
            FolderLedger.record(st, key, FolderLedger.Entry(leaf, size, System.currentTimeMillis()))
            doneKey = key
        }
    }

    /** v0.36.159: sesudah diubah (TS/DASH jadi MP4), catatan menunjuk berkas hasilnya; [leaf] null = hasilnya terpecah, catatan dibuang. */
    private fun retargetLedger(key: String?, leaf: String?, size: Long) {
        val st = store ?: return
        key ?: return
        runCatching {
            if (leaf == null || size <= 0L) FolderLedger.forget(st, key)
            else FolderLedger.record(st, key, FolderLedger.Entry(leaf, size, System.currentTimeMillis()))
        }
    }

    /**
     * v0.36.23: file HLS `.ts` yang baru utuh diubah ke `.mp4` di folder yang sama ([TsRemux], tanpa sandi ulang); `.ts` dihapus
     * hanya kalau MP4-nya jadi dan tidak kosong. Nama MP4 sudah dipakai = tidak menimpa, hasilnya `nama (2).mp4` (v0.36.64). Gagal atau dibatalkan =
     * MP4 setengah jadi dibuang, `.ts` tetap utuh (bisa diubah manual dari tab Berkas). Tidak pernah melempar.
     */
    override fun afterComplete(onPct: (Int) -> Unit, cancelled: () -> Boolean) {
        val dir = doneDir ?: return
        val name = doneName
        doneDir = null
        val key = doneKey
        doneKey = null
        if (name.endsWith(".${DashMark.EXT}", ignoreCase = true)) {
            afterDash(dir, name, key, onPct, cancelled) // v0.36.25: video + suara Facebook; tidak ikut saklar convertTs (file .dash tidak bisa diputar)
            return
        }
        if (!convertTs || !name.endsWith(".ts", ignoreCase = true)) return
        val src = dir.findFile(name)?.takeIf { it.isFile && it.length() > 0L } ?: return
        // v0.36.64: MP4 bernama sama (video lain yang nama .ts-nya kembar) tidak ditimpa dan tidak melewati pengubahan:
        // hasilnya diberi nama bebas `nama (2).mp4`, dst.
        val outName = freeName(dir, name.dropLast(3), "mp4")
        var made: DocumentFile? = null
        var good = false
        try {
            val d = dir.createFile("video/mp4", outName) ?: return
            made = d
            onPct(0)
            TsRemux.remux(ctx, src.uri, d.uri, src.length(), onPct, cancelled)
            good = mp4Good(d)
            if (good && !src.delete()) Log.w(TAG, ".ts tidak bisa dihapus sesudah jadi MP4: $name")
            if (good) retargetLedger(key, outName, d.length()) // v0.36.159
        } catch (e: Exception) {
            Log.w(TAG, "ubah ke MP4 gagal, .ts dibiarkan: $name (${e.message})")
        } finally {
            if (!good) runCatching { made?.delete() }
        }
    }

    /**
     * v0.36.111: gerbang terakhir sebelum sumber (`.ts`/`.dash`) dihapus: MP4 tidak kosong DAN kerangka kotaknya utuh
     * ([TsRemux.structureProblem]). Dulu cukup "> 0 byte", jadi MP4 terpotong yang lolos dari pemeriksa di [TsRemux] tetap
     * menghapus sumbernya.
     */
    private fun mp4Good(d: DocumentFile): Boolean {
        if (d.length() <= 0L) return false
        val problem = TsRemux.structureProblem(ctx, d.uri) ?: return true
        Log.w(TAG, "MP4 hasil ditolak, sumber dibiarkan: $problem")
        return false
    }

    /** Nama bebas di [dir]: `base.ext`, atau `base (2).ext` dan seterusnya kalau sudah dipakai. */
    private fun freeName(dir: DocumentFile, base: String, ext: String): String {
        var n = "$base.$ext"
        var i = 2
        while (dir.findFile(n) != null && i < 100) {
            n = "$base ($i).$ext"
            i++
        }
        return n
    }

    /**
     * v0.36.25: file `.dash` (MP4 video lalu MP4 suara dari Facebook, berurutan) digabung jadi `nama.mp4` ([TsRemux.muxDash]); `.dash`
     * dihapus hanya kalau MP4-nya jadi dan tidak kosong. Isinya cuma satu MP4 (video tanpa suara) = cukup diganti namanya. Gabung
     * gagal (mis. codec VP9 tidak diterima MP4 bawaan Android) = dipecah jadi `nama video.mp4` dan `nama suara.m4a` yang bisa
     * diputar sendiri-sendiri, supaya unduhan tidak sia-sia. Dibatalkan = `.dash` dibiarkan. Tidak pernah melempar.
     */
    private fun afterDash(dir: DocumentFile, name: String, key: String?, onPct: (Int) -> Unit, cancelled: () -> Boolean) {
        val src = dir.findFile(name)?.takeIf { it.isFile && it.length() > 0L } ?: return
        val base = name.dropLast(DashMark.EXT.length + 1)
        val size = src.length()
        var made: DocumentFile? = null
        var good = false
        var stop = false
        try {
            val parts = DashFile.parts(ctx, src.uri, size)
            if (parts.size < 2) {
                val mp4 = freeName(dir, base, "mp4")
                if (src.renameTo(mp4)) {
                    onPct(100)
                    retargetLedger(key, mp4, size) // v0.36.159
                }
                return
            }
            val mp4 = freeName(dir, base, "mp4")
            val d = dir.createFile("video/mp4", mp4) ?: return
            made = d
            onPct(0)
            TsRemux.muxDash(ctx, src.uri, parts, d.uri, size, onPct, cancelled)
            good = mp4Good(d)
            if (good && !src.delete()) Log.w(TAG, ".dash tidak bisa dihapus sesudah jadi MP4: $name")
            if (good) retargetLedger(key, mp4, d.length()) // v0.36.159
        } catch (e: TsRemux.Cancelled) {
            stop = true
        } catch (e: Exception) {
            Log.w(TAG, "gabung video dan suara gagal: $name (${e.message})")
        } finally {
            if (!good) runCatching { made?.delete() }
        }
        if (!good && !stop) {
            splitDash(dir, src, base, size, cancelled)
            if (!dir.findFile(name).let { it != null && it.isFile }) retargetLedger(key, null, 0L) // v0.36.159: .dash dipecah jadi dua berkas: tidak bisa dilacak satu nama
        }
    }

    /** Cadangan [afterDash]: tiap MP4 di dalam `.dash` disalin jadi file sendiri; `.dash` dihapus hanya kalau semuanya berhasil. */
    private fun splitDash(dir: DocumentFile, src: DocumentFile, base: String, size: Long, cancelled: () -> Boolean) {
        val parts = try {
            DashFile.parts(ctx, src.uri, size)
        } catch (_: Exception) {
            return
        }
        if (parts.size < 2) return
        val made = ArrayList<DocumentFile>()
        try {
            for ((i, p) in parts.withIndex()) {
                val created = if (i == 0) {
                    dir.createFile("video/mp4", freeName(dir, "$base video", "mp4"))
                } else {
                    dir.createFile("application/octet-stream", freeName(dir, "$base suara", "m4a"))
                }
                val d = created ?: throw failure()
                made.add(d)
                DashFile.copyRange(ctx, src.uri, p[0], p[1], d.uri, cancelled)
                // v0.36.109: .dash dihapus sesudah ini, jadi tiap potongan harus tiba di tujuan sepanjang aslinya
                RemuxCheck.outputProblem(d.length(), p[1])?.let { throw java.io.IOException(it) }
            }
            if (!src.delete()) Log.w(TAG, ".dash tidak bisa dihapus sesudah dipecah: $base")
            Log.i(TAG, "gabung gagal, dipecah jadi video dan suara: $base")
        } catch (e: Exception) {
            for (d in made) runCatching { d.delete() }
            Log.w(TAG, "memecah .dash gagal, .dash dibiarkan: $base (${e.message})")
        }
    }

    /** True hanya kalau kedua file terbukti sama byte demi byte; ragu atau gagal baca = false. */
    private fun sameContent(a: DocumentFile, b: DocumentFile): Boolean {
        if (a.length() != b.length()) return false
        return try {
            val x = ctx.contentResolver.openInputStream(a.uri) ?: return false
            x.use {
                val y = ctx.contentResolver.openInputStream(b.uri) ?: return false
                y.use {
                    val i = DataInputStream(x.buffered(64 * 1024))
                    val j = DataInputStream(y.buffered(64 * 1024))
                    val p = ByteArray(64 * 1024)
                    val q = ByteArray(64 * 1024)
                    var left = a.length()
                    var same = true
                    while (same && left > 0L) {
                        val n = minOf(left, p.size.toLong()).toInt()
                        i.readFully(p, 0, n)
                        j.readFully(q, 0, n)
                        for (k in 0 until n) if (p[k] != q[k]) { same = false; break }
                        left -= n
                    }
                    same
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    /** Hapus sisa unduhan (.part) untuk [names] (path relatif seperti di rencana unduhan); file utuh tidak disentuh. Hasil: jumlah yang terhapus. */
    fun deletePartials(names: List<String>): Int {
        var n = 0
        for (name in names) {
            val parts = split(name)
            if (parts.isEmpty()) continue
            val dir = existingDir(parts.dropLast(1)) ?: continue
            val f = dir.findFile(parts.last() + PART)?.takeIf { it.isFile } ?: continue
            try {
                if (f.delete()) {
                    n++
                    PartIdentity.remove(ctx, idKey(name))
                }
            } catch (_: Exception) {
                // sisa yang tidak bisa dihapus dibiarkan
            }
        }
        return n
    }

    /** Dibatalkan / error di tengah file: tutup aliran saja. Sisanya (.part) dibiarkan supaya bisa dilanjutkan. */
    override fun abort() {
        try {
            out?.close()
        } catch (_: Exception) {
        }
        out = null
    }

    companion object {
        private const val PART = ".part"
        private const val TAG = "PartId"

        /** v0.36.159: kunci link untuk [linkKey] dan [FolderLedger]; kosong kalau tidak ada link (tidak ada identitas, tidak ada catatan). */
        fun keyFor(link: String): String = Sources.keyOf(link).takeIf { link.isNotBlank() }.orEmpty()
    }
}
