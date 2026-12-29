package app.dumulbungkus.vault

import app.dumulbungkus.core.CatatanDebug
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
    enum class ChangeMasterResult { Changed, ChangedNotDurable, ChangedMirrorFailed, ChangedCleanupFailed, ChangedMirrorAndCleanupFailed, Locked, WrongPassword, TooShort, Unsupported, WriteFailed }

    sealed class EditResult {
        class Saved(val entry: VaultEntry) : EditResult()
        /** Tersimpan di berkas utama, cermin `.bak` gagal: penanda retry terpasang, `.bak` lama tidak dipercaya. */
        class SavedMirrorFailed(val entry: VaultEntry) : EditResult()
        /** Tersimpan, tapi fsync folder gagal: belum terbukti awet sesudah mati daya. */
        class SavedNotDurable(val entry: VaultEntry) : EditResult()
        class Invalid(val reason: String) : EditResult()
        object Locked : EditResult()
        /** Entri berubah sejak formulir dibuka; simpan ditolak supaya perubahan lain tidak tertimpa. */
        object Stale : EditResult()
        object NotFound : EditResult()
        object WriteFailed : EditResult()
        /** Isi sesudah perubahan melewati batas berkas vault; tidak ada yang ditulis. */
        object TooLarge : EditResult()
    }

    // v0.36.569 (NB-M4): epoch sesi, naik tiap sesi lahir dan tiap lock. Callback unlock yang dibatalkan
    // hanya boleh mengunci sesi yang dibuat unlock-nya sendiri, bukan sesi baru yang lahir sesudahnya.
    private var epoch = 0L

    private var key: ByteArray? = null
    private var header: VaultFile.Header? = null
    private var list: List<VaultEntry> = emptyList()

    @Synchronized fun exists(): Boolean = store.exists()

    /** v0.36.709: sama jujurnya dengan [isOpen], sesi lewat batas diam tidak lagi dilaporkan terbuka. */
    @Synchronized fun isUnlocked(): Boolean = isOpen()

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
        } catch (e: VaultFormatException) {
            newKey.fill(0)
            return CreateResult.WriteFailed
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
        promotePending = false
        restorePendingBak = null
        restorePendingDamagedMain = null
        mainUnreadable = false
        tmpUnreadable = false
        val pendingHash = store.mirrorPendingHash()
        val mainRead = store.readMainResult()
        val bakRead = store.readBackupResult()
        var main = (mainRead as? VaultStore.ReadResult.Ok)?.bytes
        val bak = (bakRead as? VaultStore.ReadResult.Ok)?.bytes
        // v0.36.633 r2: crash sesudah `.tmp` simpan bertanda selesai di-fsync tapi sebelum rename
        // menyisakan keadaan baru utuh di `.tmp`, sementara utama masih lama (atau sudah tergeser
        // jadi `.bak` lama). Hash `.tmp` cocok penanda = berkas tersegel persis yang dimaksud simpan
        // itu, jadi ia kandidat otoritatif unlock dan dipulihkan jadi utama SEBELUM `.bak` dinilai:
        // sandi lama tidak boleh membuka utama/`.bak` lama, dan utama hilang tidak jadi Corrupt.
        // Utama yang hash-nya sudah cocok penanda tidak perlu promosi (fase cermin).
        val tmpRead = if (pendingHash != null && (main == null || VaultStore.hashOf(main) != pendingHash)) store.readTmpResult() else null
        val tmp = (tmpRead as? VaultStore.ReadResult.Ok)?.bytes
        val tmpTrusted = tmp != null && pendingHash != null && VaultStore.hashOf(tmp) == pendingHash
        // `.tmp` berpenanda ada tapi tak terbaca bisa jadi keadaan baru yang sah: sesi lama boleh
        // dibuka untuk dibaca, tapi simpan apa pun ditolak sampai unlock ulang membacanya.
        tmpUnreadable = tmpRead is VaultStore.ReadResult.Unreadable
        // `.tmp` berpenanda tak terbaca sendirian tetap vault yang mungkin ada (exists() true),
        // bukan Missing: jatuh ke Corrupt di bawah, jangan undang user membuat vault baru.
        if (mainRead is VaultStore.ReadResult.Missing && bakRead is VaultStore.ReadResult.Missing && !tmpTrusted && !tmpUnreadable) {
            CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "tidak_ada")
            return UnlockResult.Missing
        }
        if (master.isEmpty()) {
            CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "sandi_salah")
            return UnlockResult.WrongPassword
        }
        var r: VaultFile.OpenResult? = if (tmpTrusted) VaultFile.open(tmp!!, master) else main?.let { VaultFile.open(it, master) }
        // v0.36.632: penanda cermin belum tuntas = `.bak` hanya dipercaya kalau hash-nya cocok
        // dengan berkas tersegel yang seharusnya dicerminkan; selain itu `.bak` keadaan lama
        // (entri terhapus/sandi utama lama) dan tidak boleh hidup lagi.
        val bakTrusted = bak != null && (pendingHash == null || VaultStore.hashOf(bak) == pendingHash)
        var fromBak = false
        // berkas utama hilang/rusak: coba salinan sebelumnya yang terpercaya. v0.36.695: header utama
        // yang diubah satu byte terbaca sebagai WrongPassword (GCM tidak bisa membedakannya dari sandi
        // salah), jadi WrongPassword dari utama ikut mencoba `.bak`; hanya `.bak` yang terbuka dengan
        // sandi yang sama yang dipakai, sandi yang memang salah tetap gagal di dua-duanya dan utama
        // tidak disentuh. `.tmp` cocok penanda tidak pernah jatuh ke `.bak`: vonisnya tetap di `.tmp`.
        if (!tmpTrusted && (r == null || r is VaultFile.OpenResult.Malformed || r === VaultFile.OpenResult.Corrupt || (r === VaultFile.OpenResult.WrongPassword && main != null && sekerabat(main, bak))) && bak != null && bakTrusted) {
            val rb = VaultFile.open(bak, master)
            if (rb is VaultFile.OpenResult.Ok) { r = rb; fromBak = true } else if (r == null) r = rb
        }
        return when (r) {
            is VaultFile.OpenResult.Ok -> {
                val entries = try {
                    VaultCodec.decode(r.plain)
                } catch (e: VaultFormatException) {
                    r.vaultKey.fill(0)
                    CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "rusak")
                    return UnlockResult.Corrupt
                } finally {
                    r.plain.fill(0)
                }
                startSession(r.vaultKey, r.header, entries)
                // v0.36.636 r4: unlock dari utama sehat (atau `.tmp` terpercaya) membersihkan
                // salinan rusak pembungkus lain dan scratch pulih/cermin. Ini menutup proses
                // mati sesudah utama ganti sandi tertulis tapi sebelum pembersihan, dan gagal
                // hapus sebelumnya dicoba lagi di sini. Dari `.bak` tidak: salinan rusak yang
                // baru disisakan bisa jadi bahan pemulihan dan belum tentu pembungkus lama.
                if (!fromBak) {
                    store.deleteStaleDamagedCopies(VaultFile.wrapperBytes(r.header))
                    store.deleteScratchCopies()
                }
                // v0.36.636: unlock dari `.bak` terpercaya memulihkan utama dari `.bak` juga
                // TANPA penanda, tapi hanya bila utama HILANG atau terbaca dan terbukti rusak
                // (salinannya disisakan dulu). Utama ada tapi tak terbaca bukan bukti rusak:
                // bisa keadaan sehat terbaru yang gagal dibaca sesaat, jadi tidak ditimpa dan
                // simpan apa pun ditolak sampai unlock ulang. Tanpa pulih ini simpan biasa
                // berikutnya menggeser utama rusak jadi `.bak` dan cadangan sehat teracuni.
                if (fromBak && bak != null && pendingHash == null) restoreMainFromBak(bak, mainRead)
                // v0.36.632: coba lagi cermin yang tertunda. Utama sehat: cerminkan utama ke `.bak`.
                // Dari `.bak` terpercaya: pulihkan utama dari `.bak` tanpa menyentuh `.bak`.
                if (pendingHash != null) {
                    try {
                        if (tmpTrusted) {
                            // Promosi dulu, baru cermin + hapus penanda. Rename gagal = penanda dan
                            // `.tmp` tertinggal utuh untuk unlock berikut; sesi tetap terbuka dari
                            // `.tmp`, tapi `.bak` lama tidak dicerminkan/dipercaya di atas utama lama.
                            if (!store.promoteTmpToMain()) {
                                promotePending = true
                                throw IOException("gagal memulihkan vault sementara")
                            }
                            main = tmp
                            store.writeBackup(tmp!!)
                        }
                        else if (fromBak && bak != null) {
                            if (!restoreMainFromBak(bak, mainRead)) throw IOException("utama belum bisa dipulihkan dari cadangan")
                            // `.tmp` berpenanda belum terbaca: penanda jangan dibersihkan dulu.
                            if (tmpUnreadable) throw IOException("vault sementara belum terbaca")
                        }
                        else if (main != null && VaultStore.hashOf(main) == pendingHash) store.writeBackup(main)
                        else if (bak != null && VaultStore.hashOf(bak) == pendingHash) Unit
                        else throw IOException("cermin tertunda tidak cocok")
                        store.clearMirrorPending()
                    } catch (_: IOException) {
                        // penanda tetap: `.bak` lama tetap tidak dipercaya, dicoba lagi unlock berikut
                    }
                }
                // v0.36.710: vault lama pindah KDF sesudah dibuka di perangkat ini (SHA1 ke SHA256,
                // atau iterasi sealgoritma yang kurang). Gagal = sesi tetap terbuka, berkas lama sah,
                // dicoba lagi buka kunci berikut. Hanya dari utama sehat, bukan pemulihan cadangan.
                val h = r.header
                val pindahAlgo = h.kdf == Envelope.KDF_SHA1 && kdf == Envelope.KDF_SHA256
                val iterKurang = h.kdf == kdf && h.iterations < iterations
                if (!fromBak && !tmpTrusted && (pindahAlgo || iterKurang)) {
                    val plain = VaultCodec.encode(entries)
                    try {
                        val sealed = VaultFile.wrap(r.vaultKey, master, kdf, iterations, plain, random)
                        finishPromotion() // .tmp berpenanda tak terbaca: tulis apa pun ditolak, jangan timpa state terbaru
                        val awet = writeMainMarked(sealed.file)
                        header = sealed.header
                        mirrorToBackup(sealed.file, awet)
                        CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "kdf_naik", ukuran = iterations.toLong())
                    } catch (_: Exception) {
                        // berkas lama tetap sah; jangan gagalkan buka kunci karenanya
                    } finally {
                        plain.fill(0)
                    }
                }
                CatatanDebug.catat(CatatanDebug.Kategori.VAULT, if (fromBak) "pulih_cadangan" else "terbuka", ukuran = entries.size.toLong())
                UnlockResult.Unlocked
            }
            VaultFile.OpenResult.WrongPassword -> {
                CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "sandi_salah")
                UnlockResult.WrongPassword
            }
            VaultFile.OpenResult.Unsupported -> {
                CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "tidak_didukung")
                UnlockResult.Unsupported
            }
            else -> {
                CatatanDebug.catat(CatatanDebug.Kategori.VAULT, "rusak")
                UnlockResult.Corrupt
            }
        }
    }

    /**
     * v0.36.695 r2: utama dan `.bak` masih satu pembungkus yang sama (garam, IV bungkus, atau kunci
     * terbungkus salah satunya utuh sama). Ganti sandi mengacak ketiganya sekaligus, jadi `.bak` basi
     * dari sebelum cermin ada (versi lama) tidak sekerabat dan sandi lama tidak hidup lagi lewat
     * fallback header rusak; rusak sebagian menyisakan minimal satu yang utuh.
     */
    private fun sekerabat(a: ByteArray, b: ByteArray?): Boolean =
        b != null && a.size >= 86 && b.size >= 86 &&
            listOf(10 to 26, 26 to 38, 38 to 86).any { (i, j) ->
                a.copyOfRange(i, j).contentEquals(b.copyOfRange(i, j))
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
        restorePendingBak?.fill(0)
        restorePendingBak = null
        restorePendingDamagedMain?.fill(0)
        restorePendingDamagedMain = null
        mainUnreadable = false
        tmpUnreadable = false
        promotePending = false // v0.36.709: penanda promosi sesi lama tidak bocor ke sesi berikut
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
        return when (persist(list + e)) {
            PersistResult.Saved -> EditResult.Saved(e)
            PersistResult.SavedMirrorFailed -> EditResult.SavedMirrorFailed(e)
            PersistResult.SavedNotDurable -> EditResult.SavedNotDurable(e)
            PersistResult.TooLarge -> EditResult.TooLarge
            PersistResult.Failed -> EditResult.WriteFailed
        }
    }

    @Synchronized
    fun update(id: String, title: String, origin: String?, username: String, password: String, notes: String, expectedUpdatedAt: Long?): EditResult {
        if (!ensureOpen()) return EditResult.Locked
        val old = list.firstOrNull { it.id == id } ?: return EditResult.NotFound
        if (expectedUpdatedAt != null && old.updatedAt != expectedUpdatedAt) return EditResult.Stale
        val e = old.copy(title = title, origin = origin, username = username, password = password, notes = notes, updatedAt = now())
        e.problem()?.let { return EditResult.Invalid(it) }
        return when (persist(list.map { if (it.id == id) e else it }, mirror = true)) { // v0.36.746: edit = diganti, .bak ikut baru
            PersistResult.Saved -> EditResult.Saved(e)
            PersistResult.SavedMirrorFailed -> EditResult.SavedMirrorFailed(e)
            PersistResult.SavedNotDurable -> EditResult.SavedNotDurable(e)
            PersistResult.TooLarge -> EditResult.TooLarge
            PersistResult.Failed -> EditResult.WriteFailed
        }
    }

    @Synchronized
    fun delete(id: String): EditResult {
        if (!ensureOpen()) return EditResult.Locked
        val old = list.firstOrNull { it.id == id } ?: return EditResult.NotFound
        return when (persist(list.filter { it.id != id }, mirror = true)) {
            PersistResult.Saved -> EditResult.Saved(old)
            PersistResult.SavedMirrorFailed -> EditResult.SavedMirrorFailed(old)
            PersistResult.SavedNotDurable -> EditResult.SavedNotDurable(old)
            PersistResult.TooLarge -> EditResult.TooLarge
            PersistResult.Failed -> EditResult.WriteFailed
        }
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
            finishPromotion()
            val mainDurable = writeMainMarked(sealed.file)
            header = sealed.header
            // v0.36.636 r3: utama sudah berganti pembungkus, jadi salinan `.rusak` (pembungkus
            // LAMA atas kunci vault yang sama) dihapus sekarang juga, sebelum cermin: gagal
            // cermin pun sandi lama tidak boleh hidup dari salinan itu. Jalur gagal sebelum
            // titik ini (sandi salah/terlalu pendek/gagal tulis utama) tidak menghapus apa pun.
            val damagedCleaned = store.deleteDamagedCopies()
            // Scratch pulih/cermin sama-sama salinan tersegel yang tidak pernah dibaca lagi;
            // yang tertinggal dari proses mati bisa membawa pembungkus lama juga.
            val scratchCleaned = store.deleteScratchCopies()
            val cleaned = damagedCleaned && scratchCleaned
            // v0.36.628/632: cerminkan ke `.bak` juga — tanpa ini salinan sebelumnya masih membuka
            // dengan kata sandi utama LAMA kalau berkas utama rusak/hilang. Gagal cermin dilaporkan
            // terang + penanda retry; gagal bersih-bersih dilaporkan sebagai dirinya sendiri,
            // bukan menyamar jadi gagal cermin. Ganti di utama tetap berlaku.
            val mirrored = mirrorToBackup(sealed.file, mainDurable)
            autoLock.touch()
            return when {
                mirrored && cleaned && mainDurable -> ChangeMasterResult.Changed
                mirrored && cleaned -> ChangeMasterResult.ChangedNotDurable
                !mirrored && !cleaned -> ChangeMasterResult.ChangedMirrorAndCleanupFailed
                !mirrored -> ChangeMasterResult.ChangedMirrorFailed
                else -> ChangeMasterResult.ChangedCleanupFailed
            }
        } catch (e: VaultFormatException) {
            return ChangeMasterResult.WriteFailed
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

    /** v0.36.633 r3: sesi dibuka dari `.tmp` yang belum jadi utama. */
    private var promotePending = false

    /** v0.36.636: sesi dibuka dari `.bak`, utama rusak belum berhasil dipulihkan dari salinan ini. */
    private var restorePendingBak: ByteArray? = null

    /** Salinan utama terbukti rusak yang wajib disisakan sebelum pulih tertunda menimpanya. */
    private var restorePendingDamagedMain: ByteArray? = null

    /** Utama ada tapi tak terbaca saat unlock dari `.bak`: jangan ditimpa/digeser sesi ini. */
    private var mainUnreadable = false

    /** `.tmp` berpenanda ada tapi tak terbaca: jangan ditimpa simpan sesi ini. */
    private var tmpUnreadable = false

    /**
     * Pulihkan utama dari `.bak` terpercaya. Utama tak terbaca = tidak menulis apa pun, sesi
     * ditandai [mainUnreadable]. Utama terbaca rusak = salinannya disisakan dulu; gagal salin
     * atau gagal pulih = keadaan tertunda disimpan untuk dicoba lagi sebelum simpan berikut.
     * True hanya bila utama benar-benar sudah pulih.
     */
    private fun restoreMainFromBak(bak: ByteArray, mainRead: VaultStore.ReadResult): Boolean {
        if (mainRead is VaultStore.ReadResult.Unreadable) {
            mainUnreadable = true
            return false
        }
        val damaged = (mainRead as? VaultStore.ReadResult.Ok)?.bytes
        return try {
            if (damaged != null) store.preserveDamagedMain(damaged)
            store.writeMainOnly(bak)
            true
        } catch (_: IOException) {
            restorePendingBak = bak.copyOf()
            restorePendingDamagedMain = damaged?.copyOf()
            false
        }
    }

    /**
     * Simpan apa pun menimpa `.tmp` dan menggeser utama ke `.bak`, jadi promosi yang tertunda harus tuntas
     * dulu. Tanpa ini utama LAMA (entri terhapus / sandi lama) menjadi `.bak` yang dipercaya.
     */
    @Throws(IOException::class)
    private fun finishPromotion() {
        // Berkas yang ada tapi tak terbaca belum terbukti rusak/ lama: simpan sesi ini akan
        // menimpa atau menggesernya, jadi tolak sampai unlock ulang membacanya dengan benar.
        if (mainUnreadable || tmpUnreadable) throw IOException("berkas vault belum terbaca, unlock ulang")
        if (promotePending) {
            if (!store.promoteTmpToMain()) throw IOException("gagal memulihkan vault sementara")
            promotePending = false
        }
        // Utama rusak tidak boleh digeser jadi `.bak` oleh simpan ini: sisakan salinannya,
        // pulihkan dulu dari `.bak` sehat yang membuka sesi; gagal lagi = simpan ditolak.
        restorePendingBak?.let { bakSehat ->
            restorePendingDamagedMain?.let { store.preserveDamagedMain(it) }
            store.writeMainOnly(bakSehat)
            bakSehat.fill(0)
            restorePendingBak = null
            restorePendingDamagedMain?.fill(0)
            restorePendingDamagedMain = null
        }
    }

    private enum class PersistResult { Saved, SavedMirrorFailed, SavedNotDurable, Failed, TooLarge }

    /**
     * v0.36.633: penanda dipasang SEBELUM berkas utama diganti, supaya proses mati atau penyimpanan penuh di
     * antaranya tidak meninggalkan `.bak` lama yang dipercaya. Penanda gagal ditulis = simpan dibatalkan.
     */
    @Throws(IOException::class)
    private fun writeMainMarked(sealedFile: ByteArray): Boolean {
        val previous = store.mirrorPendingHash()
        try {
            // di dalam try: penanda bisa terpasang lalu fsync-nya melempar, dan penanda baru
            // itu wajib dikembalikan, bukan tertinggal membuat `.bak` sehat tidak dipercaya
            store.markMirrorPending(sealedFile)
            return store.write(sealedFile)
        } catch (e: IOException) {
            store.restoreMirrorPending(previous)
            throw e
        }
    }

    /** Cerminkan berkas tersegel ke `.bak`; penandanya sudah dipasang [writeMainMarked]. False = penanda tertinggal. */
    private fun mirrorToBackup(sealedFile: ByteArray, mainDurable: Boolean): Boolean = try {
        store.writeBackup(sealedFile)
        if (mainDurable) store.clearMirrorPending()
        true
    } catch (_: IOException) {
        false
    }

    private fun persist(newList: List<VaultEntry>, mirror: Boolean = false): PersistResult {
        val k = key ?: return PersistResult.Failed
        val h = header ?: return PersistResult.Failed
        val plain = VaultCodec.encode(newList)
        return try {
            val sealed = VaultFile.reseal(h, k, plain, random)
            finishPromotion()
            val awet = if (mirror) writeMainMarked(sealed.file) else store.write(sealed.file)
            header = sealed.header
            list = newList
            // v0.36.628/632: [mirror] untuk hapus/ganti-isi-impor — `.bak` ikut keadaan baru supaya
            // entri yang dihapus/diganti tidak hidup lagi dari salinan sebelumnya saat berkas utama
            // rusak. Gagal cermin dilaporkan terang + penanda retry, simpan utama tetap berlaku.
            // Simpan biasa yang sukses juga menyembuhkan penanda lama: `.bak` kini keadaan sebelum
            // simpan ini, yang sudah melewati hapus/ganti sandi yang cerminnya dulu gagal.
            if (mirror) {
                // v0.36.713 r2: cermin sukses tidak membuktikan utama awet
                if (!mirrorToBackup(sealed.file, awet)) PersistResult.SavedMirrorFailed
                else if (awet) PersistResult.Saved else PersistResult.SavedNotDurable
            } else {
                // fsync folder gagal = utama belum terbukti awet; penanda lama jangan dicabut,
                // `.bak` tetap tidak dipercaya sampai simpan berikut membuktikannya
                if (awet) store.clearMirrorPending()
                if (awet) PersistResult.Saved else PersistResult.SavedNotDurable
            }
        } catch (e: VaultFormatException) {
            PersistResult.TooLarge
        } catch (e: IOException) {
            PersistResult.Failed
        } catch (e: GeneralSecurityException) {
            PersistResult.Failed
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
        class Done(val added: Int, val replaced: Int, val keptBoth: Int, val keptMine: Int, val identical: Int, val mirrorFailed: Boolean = false, val notDurable: Boolean = false) : ImportResult()
        class Invalid(val reason: String) : ImportResult()
        object TooMany : ImportResult()
        object Locked : ImportResult()
        object WriteFailed : ImportResult()
        /** Isi sesudah impor melewati batas berkas vault; tidak ada yang ditulis. */
        object TooLarge : ImportResult()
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
        if (m.added + m.replaced + m.keptBoth == 0) {
            return ImportResult.Done(m.added, m.replaced, m.keptBoth, m.keptMine, m.identical)
        }
        return when (persist(m.entries, mirror = m.replaced > 0)) {
            PersistResult.Saved -> ImportResult.Done(m.added, m.replaced, m.keptBoth, m.keptMine, m.identical)
            PersistResult.SavedMirrorFailed ->
                ImportResult.Done(m.added, m.replaced, m.keptBoth, m.keptMine, m.identical, mirrorFailed = true)
            PersistResult.SavedNotDurable ->
                ImportResult.Done(m.added, m.replaced, m.keptBoth, m.keptMine, m.identical, notDurable = true)
            PersistResult.TooLarge -> ImportResult.TooLarge
            PersistResult.Failed -> ImportResult.WriteFailed
        }
    }

    companion object {
        /** PBKDF2-SHA256 baru ada sejak Android 8 (API 26); di bawahnya SHA-1 dengan iterasi lebih banyak. */
        fun kdfFor(sdkInt: Int): String = if (sdkInt >= 26) Envelope.KDF_SHA256 else Envelope.KDF_SHA1
    }
}
