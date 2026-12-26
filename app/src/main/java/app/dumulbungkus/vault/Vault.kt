package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * v0.36.395 (password manager, batch 2): sesi vault (inti, tanpa UI). Memegang kunci vault dan daftar entri di memori hanya saat
 * terbuka; [lock] menimpa nol kunci dan membuang daftar. Tiap perubahan langsung disimpan atomik ([VaultStore]); simpan gagal =
 * memori tidak berubah. Semua operasi aman antar-thread (satu kunci). Operasi dengan PBKDF2 ([create], [unlock], [changeMaster])
 * memblokir ratusan milidetik: panggil dari thread IO. Kunci otomatis ([AutoLock]) dicek di tiap operasi dan lewat [lockIfExpired].
 *
 * [kdf] dipilih pemanggil menurut perangkat ([kdfFor]); [iterations] bawaan 600 ribu (SHA-256) atau 1,3 juta (SHA-1, Android < 8).
 * [now] = jam dinding untuk cap waktu entri.
 */
class Vault(
    private val store: VaultStore,
    private val kdf: String,
    private val iterations: Int = VaultFile.defaultIterations(kdf),
    private val random: SecureRandom = SecureRandom(),
    private val now: () -> Long = { System.currentTimeMillis() },
    val autoLock: AutoLock = AutoLock(),
) {
    enum class CreateResult { Created, AlreadyExists, TooShort, Unsupported, WriteFailed }
    enum class UnlockResult { Unlocked, WrongPassword, Corrupt, Missing, Unsupported }
    enum class ChangeMasterResult { Changed, Locked, WrongPassword, TooShort, Unsupported, WriteFailed }

    sealed class EditResult {
        class Saved(val entry: VaultEntry) : EditResult()
        class Invalid(val reason: String) : EditResult()
        object Locked : EditResult()
        object NotFound : EditResult()
        object WriteFailed : EditResult()
    }

    // v0.36.569 (NB-M4): epoch sesi, naik tiap sesi lahir dan tiap lock. Callback unlock yang dibatalkan
    // hanya boleh mengunci sesi yang dibuat unlock-nya sendiri, bukan sesi baru yang lahir sesudahnya.
    private var epoch = 0L

    private var key: ByteArray? = null
    private var header: VaultFile.Header? = null
    private var list: List<VaultEntry> = emptyList()

    @Synchronized fun exists(): Boolean = store.exists()

    @Synchronized fun isUnlocked(): Boolean = key != null

    @Synchronized
    fun create(master: CharArray): CreateResult {
        if (store.exists()) return CreateResult.AlreadyExists
        if (MasterPolicy.problem(master) != null) return CreateResult.TooShort
        val newKey = VaultFile.newVaultKey(random)
        val plain = VaultCodec.encode(emptyList())
        try {
            val sealed = VaultFile.wrap(newKey, master, kdf, iterations, plain, random)
            store.write(sealed.file)
            startSession(newKey, sealed.header, emptyList())
            return CreateResult.Created
        } catch (e: GeneralSecurityException) {
            newKey.fill(0)
            return CreateResult.Unsupported
        } catch (e: IOException) {
            newKey.fill(0)
            return CreateResult.WriteFailed
        } finally {
            plain.fill(0)
        }
    }

    @Synchronized
    fun unlock(master: CharArray): UnlockResult {
        lock()
        val main = store.readMain()
        val bak = store.readBackup()
        if (main == null && bak == null) return UnlockResult.Missing
        if (master.isEmpty()) return UnlockResult.WrongPassword
        var r: VaultFile.OpenResult? = main?.let { VaultFile.open(it, master) }
        // berkas utama hilang/rusak (bukan kata sandi salah): coba salinan sebelumnya
        if ((r == null || r is VaultFile.OpenResult.Malformed || r === VaultFile.OpenResult.Corrupt) && bak != null) {
            val rb = VaultFile.open(bak, master)
            if (rb is VaultFile.OpenResult.Ok) r = rb else if (r == null) r = rb
        }
        return when (r) {
            is VaultFile.OpenResult.Ok -> {
                val entries = try {
                    VaultCodec.decode(r.plain)
                } catch (e: VaultFormatException) {
                    r.vaultKey.fill(0)
                    return UnlockResult.Corrupt
                } finally {
                    r.plain.fill(0)
                }
                startSession(r.vaultKey, r.header, entries)
                UnlockResult.Unlocked
            }
            VaultFile.OpenResult.WrongPassword -> UnlockResult.WrongPassword
            VaultFile.OpenResult.Unsupported -> UnlockResult.Unsupported
            else -> UnlockResult.Corrupt
        }
    }

    /** Epoch sesi sekarang; bandingkan dengan epoch hasil [unlockEpoch] sebelum mengunci dari callback basi. */
    @Synchronized fun sessionEpoch(): Long = epoch

    /**
     * v0.36.569 (NB-M4): unlock + epoch sesi hasilnya dalam satu pegangan monitor, jadi tidak ada unlock
     * lain yang menyela antara hasil dan pembacaan epoch-nya. Epoch hanya bermakna bila hasilnya Unlocked.
     */
    @Synchronized
    fun unlockEpoch(master: CharArray): Pair<UnlockResult, Long> {
        val r = unlock(master)
        return r to epoch
    }

    /** Kunci hanya bila sesi yang terbuka masih sesi [epoch] itu; true kalau benar-benar mengunci. */
    @Synchronized
    fun lockIfEpoch(epoch: Long): Boolean {
        if (key == null || epoch != this.epoch) return false
        lock()
        return true
    }

    @Synchronized
    fun lock() {
        epoch++
        key?.fill(0)
        key = null
        header = null
        list = emptyList()
    }

    /** Kunci kalau batas diam terlewati; true kalau vault terkunci sesudahnya. */
    @Synchronized
    fun lockIfExpired(): Boolean {
        if (key != null && autoLock.expired()) lock()
        return key == null
    }

    /**
     * v0.36.560: terbuka dan belum lewat batas diam, TANPA menghitungnya aktivitas (beda [entries] yang touch).
     * Buat cek picker autofill sebelum isi: snapshot entri tidak boleh hidup melewati auto-lock, dan ceknya
     * sendiri tidak boleh memperpanjang sesi. Lewat batas = kunci sekarang juga.
     */
    @Synchronized
    fun isOpen(): Boolean {
        if (key == null) return false
        if (autoLock.expired()) {
            lock()
            return false
        }
        return true
    }

    /** Salinan daftar entri, atau null kalau terkunci (termasuk baru saja kena kunci otomatis). */
    @Synchronized
    fun entries(): List<VaultEntry>? = if (ensureOpen()) list.toList() else null

    /**
     * v0.36.561 (M1): salinan daftar entri TANPA menghitung aktivitas, buat klasifikasi capture yang dipicu
     * halaman web. Halaman jahat bisa mengirim kandidat palsu berkala; lewat [entries] tiap kiriman touch
     * sesi dan auto-lock tidak pernah jatuh selama halaman terbuka. Lewat batas = kunci sekarang, null.
     */
    @Synchronized
    fun entriesSnapshot(): List<VaultEntry>? = if (isOpen()) list.toList() else null

    @Synchronized
    fun add(title: String, origin: String?, username: String, password: String, notes: String): EditResult {
        if (!ensureOpen()) return EditResult.Locked
        if (list.size >= VaultCodec.MAX_ENTRIES) return EditResult.Invalid("terlalu banyak entri")
        val t = now()
        val e = VaultEntry(newId(), title, origin, username, password, notes, t, t)
        e.problem()?.let { return EditResult.Invalid(it) }
        return if (persist(list + e)) EditResult.Saved(e) else EditResult.WriteFailed
    }

    @Synchronized
    fun update(id: String, title: String, origin: String?, username: String, password: String, notes: String): EditResult {
        if (!ensureOpen()) return EditResult.Locked
        val old = list.firstOrNull { it.id == id } ?: return EditResult.NotFound
        val e = old.copy(title = title, origin = origin, username = username, password = password, notes = notes, updatedAt = now())
        e.problem()?.let { return EditResult.Invalid(it) }
        return if (persist(list.map { if (it.id == id) e else it })) EditResult.Saved(e) else EditResult.WriteFailed
    }

    @Synchronized
    fun delete(id: String): EditResult {
        if (!ensureOpen()) return EditResult.Locked
        val old = list.firstOrNull { it.id == id } ?: return EditResult.NotFound
        return if (persist(list.filter { it.id != id }, mirror = true)) EditResult.Saved(old) else EditResult.WriteFailed
    }

    /**
     * Ganti kata sandi utama: verifikasi yang lama, lalu bungkus ulang kunci vault yang sama dengan garam/IV baru (parameter KDF ikut
     * disegarkan ke bawaan perangkat). Isi disegel ulang dengan IV baru karena header (AAD) berubah, tanpa menurunkan kunci isi lagi.
     */
    @Synchronized
    fun changeMaster(old: CharArray, new: CharArray): ChangeMasterResult {
        if (!ensureOpen()) return ChangeMasterResult.Locked
        if (MasterPolicy.problem(new) != null) return ChangeMasterResult.TooShort
        val k = key ?: return ChangeMasterResult.Locked
        val h = header ?: return ChangeMasterResult.Locked
        when (VaultFile.checkMaster(h, old)) {
            null -> return ChangeMasterResult.Unsupported
            false -> return ChangeMasterResult.WrongPassword
            true -> Unit
        }
        val plain = VaultCodec.encode(list)
        try {
            val sealed = VaultFile.wrap(k, new, kdf, iterations, plain, random)
            store.write(sealed.file)
            header = sealed.header
            // v0.36.628: cerminkan ke `.bak` juga — tanpa ini salinan sebelumnya masih membuka dengan kata
            // sandi utama LAMA kalau berkas utama rusak/hilang. Gagal cermin tidak membatalkan ganti yang
            // sudah tersimpan di berkas utama.
            try { store.write(sealed.file) } catch (_: IOException) { }
            autoLock.touch()
            return ChangeMasterResult.Changed
        } catch (e: GeneralSecurityException) {
            return ChangeMasterResult.Unsupported
        } catch (e: IOException) {
            return ChangeMasterResult.WriteFailed
        } finally {
            plain.fill(0)
        }
    }

    private fun startSession(k: ByteArray, h: VaultFile.Header, entries: List<VaultEntry>) {
        epoch++
        key = k
        header = h
        list = entries
        autoLock.sessionStarted() // v0.36.561 H1: buang catatan latar basi, jangan loop terkunci sesudah unlock
    }

    /** True kalau terbuka dan belum lewat batas diam (sekaligus menghitungnya sebagai aktivitas). */
    private fun ensureOpen(): Boolean {
        if (key == null) return false
        if (autoLock.expired()) {
            lock()
            return false
        }
        autoLock.touch()
        return true
    }

    private fun persist(newList: List<VaultEntry>, mirror: Boolean = false): Boolean {
        val k = key ?: return false
        val h = header ?: return false
        val plain = VaultCodec.encode(newList)
        return try {
            val sealed = VaultFile.reseal(h, k, plain, random)
            store.write(sealed.file)
            header = sealed.header
            // v0.36.628: [mirror] untuk hapus/ganti-isi-impor — `.bak` ikut keadaan baru supaya entri yang
            // dihapus/diganti tidak hidup lagi dari salinan sebelumnya saat berkas utama rusak. Gagal cermin
            // tidak membatalkan simpan utama yang sudah jadi.
            if (mirror) try { store.write(sealed.file) } catch (_: IOException) { }
            list = newList
            true
        } catch (e: IOException) {
            false
        } catch (e: GeneralSecurityException) {
            false
        } finally {
            plain.fill(0)
        }
    }

    private fun newId(): String {
        val b = ByteArray(16).also { random.nextBytes(it) }
        return b.joinToString("") { "%02x".format(it) }
    }

    sealed class ExportResult {
        class Ok(val file: ByteArray) : ExportResult()
        object Locked : ExportResult()
        object TooShort : ExportResult()
        object TooBig : ExportResult()
        object Unsupported : ExportResult()
    }

    sealed class ImportResult {
        class Done(val added: Int, val replaced: Int, val keptBoth: Int, val keptMine: Int, val identical: Int) : ImportResult()
        class Invalid(val reason: String) : ImportResult()
        object TooMany : ImportResult()
        object Locked : ImportResult()
        object WriteFailed : ImportResult()
    }

    /**
     * v0.36.398 (batch 4 inti): ekspor seluruh isi jadi berkas terenkripsi ([VaultExport]) dengan kata sandi ekspor [password]
     * (minimal [VaultExport.MIN_PASSWORD]), memakai KDF dan iterasi vault ini. BLOKIR (PBKDF2): thread IO. Hanya saat terbuka; tidak
     * menyentuh disk dan tidak mengubah vault. Pemanggil menimpa nol [password] sesudah dipakai.
     */
    fun export(password: CharArray): ExportResult {
        // v0.36.628: snapshot TANPA touch (ekspor tidak memperpanjang sesi) + epoch sesi; PBKDF2 jalan di
        // luar monitor, jadi kunci otomatis/manual bisa jatuh di tengah — hasil segel dari sesi yang sudah
        // mati dibuang, bukan diserahkan seolah sesi masih hidup.
        val (snapshot, epochAt) = synchronized(this) { entriesSnapshot() to epoch }
        if (snapshot == null) return ExportResult.Locked
        if (VaultExport.passwordProblem(password) != null) return ExportResult.TooShort
        val file = try {
            VaultExport.seal(snapshot, password, kdf, iterations, random)
        } catch (e: VaultFormatException) {
            return ExportResult.TooBig
        } catch (e: GeneralSecurityException) {
            return ExportResult.Unsupported
        }
        val stillOpen = synchronized(this) { epoch == epochAt && isOpen() }
        if (!stillOpen) {
            file.fill(0)
            return ExportResult.Locked
        }
        return ExportResult.Ok(file)
    }

    /**
     * v0.36.399 (batch 4b): apakah [candidate] sama dengan kata sandi utama. Hanya untuk memperingatkan kata sandi ekspor yang sama
     * dengan sandi utama; tidak mengubah apa pun. null = terkunci atau algoritma tidak didukung perangkat (pemanggil lanjut saja,
     * operasi berikutnya melapor galatnya sendiri). BLOKIR (PBKDF2): thread IO. Pemanggil menimpa nol [candidate].
     */
    @Synchronized
    fun masterMatches(candidate: CharArray): Boolean? {
        if (!ensureOpen()) return null
        val h = header ?: return null
        if (candidate.isEmpty()) return false
        return VaultFile.checkMaster(h, candidate)
    }

    /** Pratinjau impor terhadap isi sekarang ("N baru, M bentrok, K sama"), atau null kalau terkunci. Tidak mengubah apa pun. */
    @Synchronized
    fun previewImport(incoming: List<VaultEntry>): VaultMerge.Plan? = if (ensureOpen()) VaultMerge.plan(list, incoming) else null

    /**
     * Impor massal: gabung [incoming] (biasanya hasil [VaultExport.open]) ke vault dalam SATU simpan atomik. Pencocokan dihitung ulang
     * terhadap isi saat ini (bukan rencana basi dari pratinjau). [choices] berkunci id entri impor; yang tidak dipilih memakai
     * [default] (bawaan [VaultMerge.Resolution.KeepMine]: tidak pernah menimpa tanpa pilihan eksplisit). Entri impor divalidasi ulang
     * (tidak percaya pemanggil). Gagal apa pun (terkunci, tidak sah, kebanyakan, gagal simpan) = vault tidak berubah. Tidak ada yang
     * berubah = tidak ada tulis disk.
     */
    @Synchronized
    fun importEntries(
        incoming: List<VaultEntry>,
        choices: Map<String, VaultMerge.Resolution> = emptyMap(),
        default: VaultMerge.Resolution = VaultMerge.Resolution.KeepMine,
    ): ImportResult {
        if (!ensureOpen()) return ImportResult.Locked
        if (incoming.size > VaultCodec.MAX_ENTRIES) return ImportResult.TooMany
        val ids = HashSet<String>()
        for (e in incoming) {
            e.problem()?.let { return ImportResult.Invalid(it) }
            if (!ids.add(e.id)) return ImportResult.Invalid("id entri ganda")
        }
        val m = VaultMerge.merge(list, incoming, choices, default, ::newId)
        if (m.entries.size > VaultCodec.MAX_ENTRIES) return ImportResult.TooMany
        val done = ImportResult.Done(m.added, m.replaced, m.keptBoth, m.keptMine, m.identical)
        if (m.added + m.replaced + m.keptBoth == 0) return done
        return if (persist(m.entries, mirror = m.replaced > 0)) done else ImportResult.WriteFailed
    }

    companion object {
        /** PBKDF2-SHA256 baru ada sejak Android 8 (API 26); di bawahnya SHA-1 dengan iterasi lebih banyak. */
        fun kdfFor(sdkInt: Int): String = if (sdkInt >= 26) Envelope.KDF_SHA256 else Envelope.KDF_SHA1
    }
}
