package app.dumulbungkus.download

import android.content.Context
import android.provider.OpenableColumns
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.R
import app.dumulbungkus.core.FreeName
import app.dumulbungkus.core.RemoteFile
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SubfolderLane
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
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
    /** v0.36.124: yang dilakukan kalau file hasil unduhan bernama sama dengan file lain yang isinya beda (setelan Opsi). */
    private val clash: NameClash = NameClash.AUTO,
    /** v0.36.159 (audit #3): false = tidak membaca dan tidak menulis [FolderLedger] (tab penyamaran tidak meninggalkan jejak). */
    private val ledger: Boolean = true,
) : FolderTarget {

    private val root: DocumentFile = DocumentFile.fromTreeUri(ctx, treeUri)
        ?: throw IOException(ctx.getString(R.string.err_cannot_write))
    private val dirs = HashMap<String, DocumentFile>()
    private val nama by lazy { NamaPenyimpanan(treeUri.authority) }
    private var out: OutputStream? = null
    private var part: DocumentFile? = null // file .part yang sedang/terakhir ditulis
    private var partDir: DocumentFile? = null
    private var finalName = ""
    private var curName = "" // path relatif file yang sedang ditulis (kunci identitas)
    private val tags = HashMap<String, PartIdentity.Id>() // identitas yang diumumkan downloader per nama file
    private val untracked = HashSet<String>() // v0.36.178: nama file yang tidak boleh dicatat di ledger ([FolderLedger.trackable])
    private val estimates = HashSet<String>() // v0.36.159: nama file yang ukuran sumbernya cuma perkiraan (HLS/DASH)
    private val variants = HashMap<String, String>() // v0.36.159: pembeda isi per nama file ([FolderLedger.variant])
    private val store: FolderLedger.Store? by lazy { if (ledger && linkKey.isNotEmpty()) FolderLedger.prefsStore(ctx) else null }
    // v0.36.654 r2 + v0.36.659: part penyamaran memakai akhiran sendiri lewat
    // PartNames (.ppart, tidak bisa alias dengan part normal mana pun). Nama
    // yang sama/alias dengan part normal tidak pernah disentuh/disisihkan, jadi
    // identitas persisten normal tidak bisa tertinggal menunjuk byte penyamaran
    // lalu menyambungnya sebagai milik link normal.
    private val suffix = PartNames.suffix(private = !ledger)

    /** v0.36.785: subfolder lane ([SubfolderLane]); null = root. Diisi pemanggil sebelum sink dipakai. */
    internal var lane: String? = null
    private val tempatPart = HashMap<String, String>() // nama rencana -> path tempat .part dan identitasnya

    /** Path yang dicari untuk bukti "sudah ada": subfolder lane dulu, lalu root (unduhan versi lama). */
    private fun calon(name: String): List<String> = listOf(SubfolderLane.jalur(lane, name), name).distinct()

    private fun partDi(path: String): DocumentFile? {
        val parts = split(path)
        if (parts.isEmpty()) return null
        return existingDir(parts.dropLast(1))?.findFile(parts.last() + suffix)?.takeIf { it.isFile }
    }

    /**
     * Tempat `.part` [name]: subfolder lane. v0.36.804 (M4): `.part` lama di root dipakai kalau sisa di lane tidak ada
     * atau tidak bisa diteruskan (kosong, identitas beda, kepanjangan), sedangkan yang di root bisa.
     */
    private fun tempat(name: String): String {
        val l = lane ?: return name
        tempatPart[name]?.let { return it }
        // identitas dibaca dari kunci sisi yang sedang dinilai, jadi tempatPart dipasang dulu
        val pilihan = pilihTempat(SubfolderLane.jalur(l, name), name) { sisi ->
            tempatPart[name] = sisi
            partCocok(name, sisi)
        }
        tempatPart[name] = pilihan
        return pilihan
    }

    private fun partCocok(name: String, sisi: String): Boolean {
        val len = partDi(sisi)?.length() ?: return false
        if (len <= 0L || legacyQuarantined(name)) return false
        val now = tags[name]
        val verdict = if (now == null) PartIdentity.Verdict.UNKNOWN else PartIdentity.verdict(identityGet(name), now)
        if (verdict == PartIdentity.Verdict.DIFFERENT) return false
        if (!ledger && verdict != PartIdentity.Verdict.SAME) return false
        val size = now?.size ?: 0L
        return size <= 0L || name in estimates || len <= size
    }

    private fun failure() = IOException(ctx.getString(R.string.err_cannot_write))

    /** v0.36.591: berkas bernama sama menghalangi subfolder; sebut segmennya saja, bukan path penuh. */
    private fun blockedFailure(name: String) =
        IOException(ctx.getString(R.string.err_folder_blocked_by_file, name))

    private fun blockingFile(parent: DocumentFile, seg: String): String? =
        ZipNames.blockingFile(parent.listFiles().associateBy { it.name.orEmpty() }, seg) { it.isFile }

    /** Folder tujuan untuk [parts] (dibuat kalau belum ada). */
    private fun dirFor(parts: List<String>): DocumentFile {
        var dir = root
        var key = ""
        for (seg in parts) {
            key = if (key.isEmpty()) seg else "$key/$seg"
            val parent = dir
            dir = dirs.getOrPut(key) {
                val found = childDir(parent, seg)
                if (found != null) {
                    found
                } else {
                    // v0.36.591: penghalang baru disebut sesudah penyedia gagal. Penyedia yang
                    // membedakan huruf (mis. Termux) sah membuat `pict/` di samping berkas `Pict`.
                    val created = parent.createDirectory(seg)
                        ?: throw (blockingFile(parent, seg)?.let { blockedFailure(it) } ?: failure())
                    val actual = created.name
                    if (!actual.isNullOrEmpty() && !actual.equals(seg, ignoreCase = true)) {
                        // Penyedia membuat alias (mis. "folder (1)" karena nama dipakai
                        // berkas): jangan tulis ke sana, hasil akan yatim dari resume/
                        // ledger yang mencari nama rencana. Buang folder kosong alias.
                        Log.w(TAG, "folder dibuat dengan nama alias: $seg -> $actual")
                        if (SafFinal.namaAnak(ctx, created.uri)?.isEmpty() == true && runCatching { created.delete() }.getOrDefault(false)) {
                            SafFinal.removed(ctx, created.uri, parent.uri, actual)
                        }
                        // v0.36.741: alias bukan bukti penyedia tak membedakan huruf (bisa
                        // karena berkas penghalang); jangan menebak folder beda huruf
                        throw (blockingFile(parent, seg)?.let { blockedFailure(it) } ?: failure())
                    } else {
                        // v0.36.666 (O1): folder baru diumumkan sesudah benar-benar dibuat
                        SafFinal.publish(ctx, created.uri, parent.uri, created.name ?: seg, null, null)
                        created
                    }
                }
            }
        }
        return dir
    }

    /** Lihat [NamaPenyimpanan.cariFolder]; daftar penuh hanya dibaca kalau nama persisnya tidak ketemu. */
    private fun childDir(parent: DocumentFile, seg: String): DocumentFile? =
        parent.findFile(seg)?.takeIf { it.isDirectory }
            ?: nama.cariFolder(parent.listFiles().associateBy { it.name.orEmpty() }, seg) { it.isDirectory }

    /** Berkas [name] di [dir] menurut [NamaPenyimpanan.cari]. */
    private fun child(dir: DocumentFile, name: String): DocumentFile? =
        nama.cari(dir.listFiles().asList(), name) { it.name }

    // v0.36.769: daftar gagal dibaca = berhenti, bukan "semua nama bebas" (nama (lama) bisa menimpa)
    private fun usedLower(dir: DocumentFile): Set<String> =
        SafFinal.namaAnak(ctx, dir.uri)?.mapTo(HashSet()) { it.lowercase() } ?: throw failure()

    /** Folder yang sudah ada untuk [parts] (tidak membuat baru), atau null. */
    private fun existingDir(parts: List<String>): DocumentFile? {
        var dir = root
        for (seg in parts) {
            dir = childDir(dir, seg) ?: return null
        }
        return dir
    }

    /**
     * v0.36.575 (M13): segmen nama rencana dilewatkan [ZipNames.safSegment] sebelum dicari/dibuat.
     * Penyedia SAF mengganti karakter terlarang jadi `_` diam-diam, jadi mencari nama rencana mentah
     * (`a:b.mp4`) tidak pernah ketemu berkas aktualnya (`a_b.mp4`): resume, bukti ledger, dan cek
     * bentrok semuanya buta. Yang diminta dan dicari sekarang bentuk yang benar-benar mendarat.
     */
    private fun split(name: String): List<String> =
        name.split('/').filter { it.isNotEmpty() }.map { ZipNames.safSegment(it) }

    /** True kalau file [name] sudah ada di folder dengan ukuran persis [size] (tanpa membuat folder baru). */
    fun has(name: String, size: Long): Boolean {
        if (size <= 0L) return false
        return calon(name).any { adaUtuh(it, size) }
    }

    private fun adaUtuh(path: String, size: Long): Boolean {
        val parts = split(path)
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = child(dir, parts.last()) ?: return false
        return f.isFile && f.length() == size
    }

    /**
     * v0.36.124: file [name] ini tidak perlu diunduh. Selalu benar kalau sudah utuh ([has]). Tambahan: Lewati = nama sudah dipakai
     * file berisi (berapa pun ukurannya).
     * v0.36.159 (audit #3): Ganti nama tidak lagi menebak dari "ada `nama (N).ext` berukuran sama"; buktinya [FolderLedger].
     * Versi tanpa [RemoteFile] ini tidak punya identitas sumber, jadi hanya [has] dan Lewati.
     */
    fun alreadyThere(name: String, size: Long): Boolean {
        if (!ledger) return false // v0.36.660: penyamaran tidak dinyatakan selesai oleh file lama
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
        if (!ledger) return false // v0.36.660: sama seperti di atas, semua bentuk file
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
        val utuh = calon(name).any { path ->
            existingDir(split(path).dropLast(1))?.findFile(e.leaf)?.takeIf { it.isFile }?.length() == e.size
        }
        return if (utuh) ProofInfo(FolderLedger.Proof.DONE, FolderLedger.sameTarget(parts.last(), e.leaf)) else ProofInfo(FolderLedger.Proof.STALE)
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
        val parts = split(SubfolderLane.jalur(lane, name))
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = child(dir, parts.last()) ?: return false
        return NameClash.isConflict(f.isFile, f.length(), size)
    }

    private fun existsNonEmpty(name: String): Boolean {
        val parts = split(SubfolderLane.jalur(lane, name))
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = child(dir, parts.last()) ?: return false
        return f.isFile && f.length() > 0L
    }

    /** Nama `nama (2).ext`, `nama (3).ext`, ... yang belum dipakai (juga oleh `.part`). */
    private fun freeNumbered(dir: DocumentFile, fileName: String): String {
        val used = usedLower(dir)
        return FreeName.bebas(FreeName.kandidat(fileName, termasukAsli = false), maksCek = 998) { PartNames.dipakai(it, used) } ?: throw failure()
    }

    private fun idKey(name: String) = "$treeUri|${tempat(name)}"

    // v0.36.654: ledger=false adalah unduhan penyamaran. Identitas .part-nya hanya di
    // memori proses; catatan persisten profil biasa tidak dibaca/ditulis/dihapus/dipindah.
    private fun identityGet(name: String): PartIdentity.Id? =
        if (ledger) PartIdentity.get(ctx, idKey(name)) else PartIdentity.getMemory(idKey(name))

    private fun identityPut(name: String, id: PartIdentity.Id) {
        if (ledger) PartIdentity.put(ctx, idKey(name), id) else PartIdentity.putMemory(idKey(name), id)
    }

    private fun identityRemove(name: String) {
        if (ledger) PartIdentity.remove(ctx, idKey(name)) else PartIdentity.removeMemory(idKey(name))
    }

    /**
     * v0.36.662: part normal bentuk warisan ambigu (`a.p.part`) hanya boleh
     * disambung/dipakai ulang/dihapus kalau catatan identitasnya terbukti
     * ditulis jalur normal sesudah karantina ada. Stok lama tanpa penanda
     * bisa sisa privat `a` dari 654-658: disisihkan utuh oleh begin, tidak
     * pernah disambung atau dihapus buta.
     */
    private fun legacyQuarantined(name: String): Boolean {
        if (!ledger) return false // sink privat tidak pernah mencari bentuk warisan
        val leaf = split(name).lastOrNull() ?: return false
        if (!PartNames.planLegacyAmbiguous(leaf)) return false
        return identityGet(name)?.trusted != true
    }

    private fun identityMove(from: String, to: String) {
        if (ledger) PartIdentity.move(ctx, idKey(from), idKey(to)) else PartIdentity.moveMemory(idKey(from), idKey(to))
    }

    override fun tag(name: String, path: String, size: Long, estimated: Boolean, variant: String, tracked: Boolean) {
        if (linkKey.isNotEmpty()) {
            val id = PartIdentity.Id(linkKey, path, size)
            val saved = identityGet(name)
            if (saved != null && PartIdentity.verdict(saved, id) == PartIdentity.Verdict.SAME) {
                id.validator = saved.validator
                id.validatorSource = saved.validatorSource
            }
            tags[name] = id
        }
        tempatPart.remove(name) // identitas sudah diumumkan: tempat dihitung ulang
        if (estimated) estimates.add(name) else estimates.remove(name)
        variants[name] = variant
        if (tracked) untracked.remove(name) else untracked.add(name)
    }

    override fun resumeIdentity(name: String): String = "$treeUri|$linkKey|$name"
    override fun resumePrivate(): Boolean = !ledger // v0.36.660: ledger=false = penyamaran

    /**
     * Besar sisa unduhan ([name].part) yang bisa diteruskan; 0 kalau tidak ada atau tidak boleh diteruskan.
     * v0.35.43: tidak pernah menghapus `.part`. Yang kosong dibuang [begin] (tidak ada isinya); yang identitasnya beda
     * atau lebih besar dari file aslinya disisihkan [begin] (diganti nama), bukan dihapus.
     */
    override fun partialSize(name: String, size: Long): Long {
        val estimated = name in estimates
        // v0.36.645 r2: plain ukuran-tak-diketahui boleh lanjut hanya kalau catatan .part
        // (sudah disaring identitas SAME di tag) membawa validator kuat/tanggal. Validator
        // itu dikirim sebagai If-Range oleh transport sekuensial; versi beda dijawab 200/
        // validator beda dan diulang dari awal sebelum byte disambung. Tanpa/lemah/rusak:
        // mulai dari nol, sisa lama disisihkan begin().
        val strongValidator = ResumeCheck.strongValidator(tags[name]?.validator)
        // v0.36.640: ukuran HLS/DASH hanya perkiraan (playlist media/audio/subtitle bahkan 0);
        // .part sehatnya dulu selalu ditolak di sini lalu disisihkan (lama) saat begin dari nol.
        if (size <= 0L && !estimated && !strongValidator) return 0L
        val parts = split(tempat(name))
        if (parts.isEmpty()) return 0L
        val dir = existingDir(parts.dropLast(1))
        val f = dir?.findFile(parts.last() + suffix)?.takeIf { it.isFile }
        if (f == null) {
            identityRemove(name) // tidak ada .part: catatannya basi
            return 0L
        }
        val len = f.length()
        if (len <= 0L) return 0L
        if (legacyQuarantined(name)) {
            Log.i(TAG, "sisa warisan ambigu dikarantina, tidak disambung: $name (${len}B)")
            return 0L
        }
        val now = tags[name]
        val verdict = if (now == null) PartIdentity.Verdict.UNKNOWN else PartIdentity.verdict(identityGet(name), now)
        // v0.36.654: penyamaran tidak membaca identitas persisten, jadi .part tanpa identitas
        // memori yang sama tidak disambung (bisa sisa profil biasa/link lain); begin menyisihkannya.
        if (!ledger && verdict != PartIdentity.Verdict.SAME) return 0L
        if (verdict == PartIdentity.Verdict.DIFFERENT) {
            Log.i(TAG, "identitas beda, .part tidak disambung: $name (${len}B)")
            return 0L
        }
        // size=0 pada plain-unknown bukan ukuran asli: len>0 tidak boleh ditolak sebagai
        // "lebih besar" kalau validator kuat di atas sudah mengizinkan penilaian lanjut.
        if (size > 0L && len > size && !estimated) {
            Log.i(TAG, ".part lebih besar dari file asli, tidak disambung: $name (${len}B > ${size}B)")
            return 0L
        }
        return partialAccepted(len, size, estimated, verdict == PartIdentity.Verdict.DIFFERENT, strongValidator)
    }

    /** Nama `.part` cadangan yang masih bebas: `05.mp4` jadi `05 (lama).mp4.part`, lalu `05 (lama 2).mp4.part`, dst. */
    private fun asideName(dir: DocumentFile, fileName: String): String {
        val used = usedLower(dir)
        return FreeName.bebas(
            FreeName.kandidat(fileName, mulai = 1, termasukAsli = false, label = FreeName::labelLama),
            maksCek = 999,
        ) { PartNames.dipakai(it, used) } ?: throw failure()
    }

    // v0.36.744: ukuran terbukti; gagal baca = null, bukan 0
    private fun ukuran(f: DocumentFile): Long? = SafFinal.ukuranPasti {
        ctx.contentResolver.query(f.uri, arrayOf(OpenableColumns.SIZE), null, null, null)
    }

    /** `.part` lama yang tidak boleh disambung: kosong = dibuang, ada isinya = diganti nama (tidak pernah dihapus). */
    private fun setAside(dir: DocumentFile, existing: DocumentFile, fileName: String, fullName: String) {
        val oldPartName = existing.name ?: (fileName + suffix)
        // v0.36.744: hanya terbukti kosong yang dibuang; ukuran tak terbaca = sisihkan
        if (ukuran(existing) == 0L) {
            if (existing.delete()) SafFinal.removed(ctx, existing.uri, dir.uri, oldPartName)
            identityRemove(fullName)
            return
        }
        val newFile = asideName(dir, fileName)
        if (!existing.renameTo(newFile + suffix)) throw failure() // gagal ganti nama: berhenti, jangan hapus
        // v0.36.575 (M13): nama aktual sesudah rename yang dicatat, bukan yang diminta
        val actual = existing.name?.removeSuffix(suffix)?.takeIf { it.isNotEmpty() } ?: newFile
        // v0.36.666 (O1): sisa yang disisihkan diumumkan nama barunya, nama lama dibersihkan
        SafFinal.publish(ctx, existing.uri, dir.uri, actual + suffix, null, oldPartName)
        val prefix = fullName.substringBeforeLast('/', "")
        val newFull = if (prefix.isEmpty()) actual else "$prefix/$actual"
        // identitas pindah di sisi yang sama (lane atau root) dengan .part-nya
        lane?.let { tempatPart[newFull] = if (tempat(fullName) == fullName) newFull else SubfolderLane.jalur(it, newFull) }
        identityMove(fullName, newFull)
        Log.i(TAG, ".part lama disisihkan: $fullName -> $actual$suffix")
    }

    // Hanya dari tags (sudah disaring verdict SAME di tag); jangan fallback ke prefs, catatan
    // .part link lain bernama sama tidak boleh ikut terbaca sebagai validator file ini.
    override fun partialValidator(name: String): Pair<String, String?>? =
        tags[name]?.validator?.let { it to tags[name]?.validatorSource }

    // Memori saja: begin() yang menulis catatan ke disk saat .part dibuka (setAside sudah
    // memindahkan catatan lama ke nama (lama) sebelum itu). Menulis di sini menimpa identitas
    // .part lama sebelum byte pertama mendarat, dan request gagal sebelum begin membuat sesi
    // berikutnya menyambung byte link lain.
    override fun saveValidator(name: String, validator: String?, source: String?) {
        val id = tags[name] ?: return
        id.validator = validator
        id.validatorSource = source
    }

    override fun validResume(name: String, at: Long): Boolean {
        if (at <= 0L) return true
        if (legacyQuarantined(name)) return false // v0.36.662: jangan sambung stok warisan ambigu
        val parts = split(tempat(name))
        if (parts.isEmpty()) return false
        val dir = existingDir(parts.dropLast(1)) ?: return false
        val f = dir.findFile(parts.last() + suffix)?.takeIf { it.isFile } ?: return false
        return f.length() >= at
    }

    override fun beginFresh(name: String, whole: ByteArray) {
        // v0.36.626: .part lama yang isinya prefix persis hasil gabungan sekarang (VTT yang
        // sesi matinya berulang) tidak disisihkan jadi (lama)/(lama 2)/... tiap Lanjutkan:
        // dipakai ulang, dipotong, ditulis ulang dari 0. Beda isi = jalur lama, disisihkan utuh.
        val parts = split(tempat(name))
        val dir = if (parts.isEmpty()) null else existingDir(parts.dropLast(1))
        val existing = dir?.findFile(parts.last() + suffix)?.takeIf { it.isFile }
        // r2: .part lebih panjang dari hasil gabungan tidak dipakai ulang (ekornya isi lama
        // yang akan terpotong hilang); disisihkan jadi (lama) lewat jalur biasa.
        val len = existing?.let { ukuran(it) }
        val reuse = existing != null && len != null && !legacyQuarantined(name) && reusePart(len, whole.size) &&
            (len == 0L || prefixMatches(existing, whole, len))
        beginInternal(name, 0L, reuse)
    }

    private fun prefixMatches(f: DocumentFile, whole: ByteArray, len: Long): Boolean =
        prefixSama({ ctx.contentResolver.openInputStream(f.uri) }, len, whole)

    override fun begin(name: String, resumeAt: Long) = beginInternal(name, resumeAt, reuse = false)

    private fun beginInternal(name: String, resumeAt: Long, reuse: Boolean) {
        val parts = split(tempat(name))
        if (parts.isEmpty()) throw failure()
        val dir = dirFor(parts.dropLast(1))
        val partName = parts.last() + suffix

        val existing = dir.findFile(partName)?.takeIf { it.isFile }
        // lanjutan hanya sah kalau .part ada dan panjangnya persis resumeAt: kalau hilang atau lebih pendek, position(resumeAt)
        // meninggalkan lubang nol di awal dan file tampak berukuran benar padahal korup. Gagal supaya jalur coba-ulang mulai dari awal.
        if (resumeAt > 0L && (existing == null || existing.length() < resumeAt || legacyQuarantined(name))) {
            Log.w(TAG, "resume ditolak: $partName ada=${existing != null} panjang=${existing?.length()} minta=$resumeAt")
            throw ResumeLostException("$partName ${if (existing == null) "hilang" else "hanya ${existing.length()} byte"}, diminta lanjut dari $resumeAt")
        }
        val file: DocumentFile = if (existing != null && (resumeAt > 0L || reuse)) {
            existing // teruskan sisa yang ada / pakai ulang .part se-prefix (beginFresh)
        } else {
            if (existing != null) {
                setAside(dir, existing, parts.last(), name) // mulai dari awal: sisa lama disisihkan, bukan dihapus
            } else {
                // v0.36.738: sisa bernama sama beda huruf disisihkan juga, identitasnya ikut pindah
                // hanya di penyimpanan bersama kembaran ini berkas yang sama; di penyedia peka-huruf milik orang lain
                val kembar = child(dir, partName)?.takeIf { it.isFile }
                val daun = kembar?.name?.dropLast(suffix.length)
                if (kembar != null && daun != null) {
                    setAside(dir, kembar, daun, name.substring(0, name.lastIndexOf('/') + 1) + daun)
                }
            }
            val baru = dir.createFile("application/octet-stream", partName) ?: throw failure()
            // v0.36.744: hanya terbukti 0 byte yang boleh ditulis; length() gagal jadi 0 (fail-open)
            if (ukuran(baru) != 0L) throw failure()
            baru
        }
        tags[name]?.let { identityPut(name, it) } // catat identitas (juga untuk .part lama yang tadinya tanpa catatan)

        val pfd = ctx.contentResolver.openFileDescriptor(file.uri, "rw") ?: throw failure()
        val stream = ParcelFileDescriptor.AutoCloseOutputStream(pfd)
        try {
            val ch = stream.channel
            // "rw" tidak memotong isi. .part yang lebih panjang dari titik lanjut (ada yang menambahinya) dipotong ke titik itu,
            // kalau tidak sisa byte lama tertinggal di ekor file hasil
            if (ch.size() > resumeAt) ch.truncate(resumeAt)
            ch.position(maxOf(resumeAt, 0L))
        } catch (ex: IOException) {
            stream.close()
            throw ex
        }
        part = file
        partDir = dir
        // v0.36.575 (M13): penyedia bisa mengubah nama saat createFile (sanitasi/ekstensi tambahan).
        // Nama final diturunkan dari nama .part aktual, supaya rename penutup dan catatan ledger
        // menunjuk berkas yang benar-benar ada, bukan nama rencana.
        val actualPart = file.name?.takeIf { it.isNotEmpty() }
        // finalLeaf mengenal part normal dan privat lewat PartNames; nama rencana
        // yang memuat suffix di tengah tidak ikut berubah.
        finalName = ZipNames.finalLeaf(parts.last(), actualPart)
        if (actualPart != null && actualPart != partName) {
            Log.i(TAG, "nama aktual .part beda dari rencana: $partName -> $actualPart")
        }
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

    /** v0.36.800: dilapori nama rencana dan daun aktual tiap file yang baru resmi. */
    var onJadi: (rencana: String, daun: String) -> Unit = { _, _ -> }

    /**
     * File utuh: ganti nama dari .part ke nama aslinya.
     * v0.35.47: file lama bernama sama tidak ditimpa. Isinya persis sama (atau kosong) = dibuang supaya tidak dobel;
     * selain itu disisihkan jadi `nama (lama).ext`. Gagal ganti nama = `.part` tetap utuh, diresmikan lain kali.
     */
    override fun complete() { completeFile() }

    /** v0.36.208: badan [complete] lama, sekarang melapor file finalnya sebagai nilai; state done* yang basi antar-file dihapus. */
    override fun completeFile(): CompletedFile? {
        val f = part ?: return null
        val dir = partDir ?: return null
        val partActual = f.name ?: (finalName + suffix) // v0.36.666 (O1): tangkap sebelum rename
        val old = child(dir, finalName)
        val oldName = old?.name ?: finalName
        var aside: DocumentFile? = null
        var target = finalName
        if (old == null && !SafFinal.finalBebasDi(ctx, dir.uri, finalName)) {
            target = freeNumbered(dir, finalName)
        }
        if (old != null) {
            if (!old.isFile) throw failure() // folder bernama sama: jangan disentuh
            // v0.36.798: cek dulu nama final benar-benar bebas sesudah file lama ini minggir.
            // Kembaran beda huruf/daftar gagal dibaca = file lama jangan digeser/dihapus;
            // hasil baru memakai nama bernomor, atau gagal jujur sebelum mutasi apa pun.
            val bolehSentuhOld = SafFinal.finalBebasSesudahMinggirDi(ctx, dir.uri, finalName, oldName)
            if (!ledger) {
                // v0.36.660: hasil penyamaran tidak menghapus/menyisihkan file lama bernama sama;
                // file lama utuh di tempatnya, hasil baru memakai nama bebas berikutnya
                target = freeNumbered(dir, finalName)
                Log.i(TAG, "penyamaran, nama sudah dipakai, file baru: $curName -> $target")
            } else if (!bolehSentuhOld) {
                target = freeNumbered(dir, finalName)
                Log.i(TAG, "nama final belum terbukti bebas sesudah file lama minggir, file baru: $curName -> $target")
            } else if (ukuran(old) == 0L || sameContent(old, f)) {
                if (!old.delete()) throw failure()
                SafFinal.removed(ctx, old.uri, dir.uri, oldName)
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
                SafFinal.publish(ctx, old.uri, dir.uri, old.name ?: newName, null, oldName)
                Log.i(TAG, "file lama disisihkan: $curName -> $newName")
            }
        }
        // v0.36.575 (M13): nama aktual sesudah rename yang dilaporkan dan dicatat. Penyedia yang
        // mengubah nama diam-diam dulu membuat ledger/remux mencari nama rencana yang tidak ada.
        val actual = SafFinal.renamePart(ctx, dir, f, target) ?: run {
            val asideNameBefore = aside?.name
            if (aside != null && SafFinal.finalBebasDi(ctx, dir.uri, oldName) && aside.renameTo(oldName)) {
                SafFinal.publish(ctx, aside.uri, dir.uri, oldName, null, asideNameBefore)
            }
            throw failure()
        }
        part = null // v0.36.798: baru lepas sesudah rename sukses; gagal sebelumnya .part masih bisa dicoba lagi
        if (actual != target) Log.i(TAG, "nama aktual beda dari rencana: $curName -> $actual")
        // [old] datang dari [child], jadi kembaran beda huruf di penyedia peka-huruf tidak pernah sampai ke sini
        if (clash == NameClash.OVERWRITE && aside != null) {
            val asideName = aside.name
            if (aside.delete()) SafFinal.removed(ctx, aside.uri, dir.uri, asideName)
            else Log.w(TAG, "file lama tidak bisa dihapus setelah ditimpa, dibiarkan sebagai ${aside.name}")
        }
        identityRemove(curName) // utuh: identitas tidak diperlukan lagi
        // v0.36.582: rename final selesai; umumkan supaya app lain tidak membaca ukuran basi 0 B
        SafFinal.publish(ctx, f.uri, dir.uri, actual, null, partActual)
        onJadi(curName, actual) // v0.36.800 (M8+M9)
        return CompletedFile(dir, actual, recordLedger(curName, dir, actual))
    }

    /** v0.36.159: catat file yang baru utuh (nama akhir dan ukurannya) kalau identitas sumbernya diketahui. Gagal mencatat tidak menggagalkan unduhan. */
    private fun recordLedger(planned: String, dir: DocumentFile, leaf: String): String? {
        val st = store ?: return null
        val id = tags[planned] ?: return null
        if (planned in untracked) return null // v0.36.178
        return runCatching {
            val size = dir.findFile(leaf)?.takeIf { it.isFile }?.length() ?: return null
            val key = FolderLedger.key(treeUri.toString(), linkKey, id.path, id.size, planned in estimates, planned, variants[planned].orEmpty())
            FolderLedger.record(st, key, FolderLedger.Entry(leaf, size, System.currentTimeMillis()))
            key
        }.getOrNull()
    }

    /**
     * v0.36.159: sesudah diubah (TS/DASH jadi MP4), catatan menunjuk berkas hasilnya; [leaf] null = hasilnya terpecah, catatan dibuang.
     * v0.36.210 (remux C langkah 4): `internal` supaya `DownloadService` bisa meneruskannya ke [FolderRemux] sebagai lambda; ledger
     * dan [store] tetap milik sink, remux hanya memberi tahu nama finalnya berubah.
     */
    internal fun retargetLedger(key: String?, leaf: String?, size: Long) {
        val st = store ?: return
        key ?: return
        runCatching {
            if (leaf == null || size <= 0L) FolderLedger.forget(st, key)
            else FolderLedger.record(st, key, FolderLedger.Entry(leaf, size, System.currentTimeMillis()))
        }
    }

    /** True hanya kalau kedua file terbukti sama byte demi byte; ragu atau gagal baca = false. */
    private fun sameContent(a: DocumentFile, b: DocumentFile): Boolean =
        isiSama(ukuran(a), ukuran(b), { ctx.contentResolver.openInputStream(a.uri) }, { ctx.contentResolver.openInputStream(b.uri) })

    /** Hapus sisa unduhan (.part) untuk [names] (path relatif seperti di rencana unduhan); file utuh tidak disentuh. Hasil: jumlah yang terhapus. */
    fun deletePartials(names: List<String>): Int {
        var n = 0
        for (name in names) for (sisi in calon(name)) { // v0.36.804 (M4): sisa di lane dan di root dua-duanya
            if (lane != null) tempatPart[name] = sisi // identitas dinilai per sisi
            val parts = split(sisi)
            if (parts.isEmpty()) continue
            val dir = existingDir(parts.dropLast(1)) ?: continue
            val f = dir.findFile(parts.last() + suffix)?.takeIf { it.isFile } ?: continue
            // v0.36.736 (M1): batal-hapus kedua mode hanya menghapus .part yang identitas
            // utuhnya terbukti file ini; penyamaran membaca identitas memori lewat identityGet
            if (!PartIdentity.milikFileIni(identityGet(name), tags[name])) continue
            // v0.36.662: batal-hapus normal tidak menghapus stok warisan ambigu
            // yang belum terbukti milik jalur normal (bisa sisa privat lama).
            if (legacyQuarantined(name)) continue
            try {
                val partName = f.name ?: (parts.last() + suffix)
                if (f.delete()) {
                    n++
                    identityRemove(name)
                    SafFinal.removed(ctx, f.uri, dir.uri, partName)
                }
            } catch (_: Exception) {
                // sisa yang tidak bisa dihapus dibiarkan
            }
        }
        tempatPart.clear()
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
        private const val TAG = "PartId"

        /** v0.36.804 (M4): [lama] (root) hanya menang kalau [baru] (lane) tidak bisa diteruskan dan [lama] bisa. */
        internal fun pilihTempat(baru: String, lama: String, cocok: (String) -> Boolean): String =
            if (!cocok(baru) && cocok(lama)) lama else baru

        /** v0.36.626 r2: .part hanya dipakai ulang beginFresh bila tidak lebih panjang dari hasil gabungan. */
        internal fun reusePart(existingLength: Long, wholeSize: Int): Boolean = existingLength <= wholeSize

        internal fun prefixSama(buka: () -> InputStream?, len: Long, whole: ByteArray): Boolean {
            if (len !in 0..whole.size.toLong()) return false
            return runCatching {
                buka()?.use { s ->
                    val input = DataInputStream(s)
                    val buf = ByteArray(64 * 1024)
                    var at = 0
                    while (at < len) {
                        val n = minOf(len - at, buf.size.toLong()).toInt()
                        input.readFully(buf, 0, n)
                        if ((0 until n).any { buf[it] != whole[at + it] }) return@use false
                        at += n
                    }
                    true
                } ?: false
            }.getOrDefault(false)
        }

        internal fun isiSama(n: Long?, m: Long?, bukaA: () -> InputStream?, bukaB: () -> InputStream?): Boolean {
            if (n == null || n != m) return false
            return runCatching {
                val x = bukaA() ?: return false
                x.use {
                    val y = bukaB() ?: return false
                    y.use {
                        val i = DataInputStream(x.buffered(64 * 1024))
                        val j = DataInputStream(y.buffered(64 * 1024))
                        val p = ByteArray(64 * 1024)
                        val q = ByteArray(64 * 1024)
                        var left = n
                        var same = true
                        while (same && left > 0L) {
                            val k = minOf(left, p.size.toLong()).toInt()
                            i.readFully(p, 0, k)
                            j.readFully(q, 0, k)
                            for (idx in 0 until k) if (p[idx] != q[idx]) { same = false; break }
                            left -= k
                        }
                        same
                    }
                }
            }.getOrDefault(false)
        }

        /**
         * v0.36.640: .part ukuran perkiraan diteruskan; ukuran pasti tetap jadi batas.
         * v0.36.645 r2: plain size=0 hanya diteruskan dengan validator kuat tersimpan.
         */
        internal fun partialAccepted(
            len: Long,
            size: Long,
            estimated: Boolean,
            different: Boolean,
            strongValidator: Boolean = false,
        ): Long = when {
            len <= 0L || different -> 0L
            estimated -> len
            size <= 0L -> if (strongValidator) len else 0L
            len > size -> 0L
            else -> len
        }

        /** v0.36.159: kunci link untuk [linkKey] dan [FolderLedger]; kosong kalau tidak ada link (tidak ada identitas, tidak ada catatan). */
        fun keyFor(link: String): String = Sources.keyOf(link).takeIf { link.isNotBlank() }.orEmpty()
    }
}
