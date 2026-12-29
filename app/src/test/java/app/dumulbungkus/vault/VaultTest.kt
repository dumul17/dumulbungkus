package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** v0.36.395 (password manager, batch 2): sesi [Vault] di atas [VaultStore] sungguhan (folder sementara) dengan jam palsu. */
class VaultTest {
    private lateinit var dir: File
    private var jam = 1_000L // jam monoton palsu (auto-lock)
    private var dinding = 1_700_000_000_000L // jam dinding palsu (cap waktu)
    private val master = "kata-sandi-utama-uji".toCharArray()

    @Before fun siap() {
        dir = Files.createTempDirectory("vault").toFile()
    }

    @After fun bersih() {
        dir.deleteRecursively()
    }

    private fun bikin(store: VaultStore = VaultStore(dir), menit: Int = 5) =
        Vault(store, Envelope.KDF_SHA256, VaultFile.MIN_ITERATIONS, now = { dinding }, autoLock = AutoLock({ jam }, menit))

    private fun tambah(v: Vault, judul: String = "Bank", origin: String? = "https://bank.example", user: String = "budi", pass: String = "rahasia-1") =
        v.add(judul, origin, user, pass, "")

    private fun saved(r: Vault.EditResult) = (r as Vault.EditResult.Saved).entry

    @Test fun vaultSha1PindahKeSha256SesudahDibuka() {
        val lama = Vault(VaultStore(dir), Envelope.KDF_SHA1, VaultFile.MIN_ITERATIONS, now = { dinding }, autoLock = AutoLock({ jam }, 5))
        lama.create(master)
        saved(tambah(lama, judul = "Satu"))
        lama.lock()
        assertEquals(2, File(dir, "vault.dvlt").readBytes()[5].toInt()) // KDF_ID_SHA1
        val baru = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, baru.unlock(master))
        assertEquals(listOf("Satu"), baru.entries()!!.map { it.title })
        assertEquals(1, File(dir, "vault.dvlt").readBytes()[5].toInt()) // KDF_ID_SHA256 di disk
    }

    @Test fun pindahKdfTidakMenimpaTmpTidakTerbaca() {
        val lama = Vault(VaultStore(dir), Envelope.KDF_SHA1, VaultFile.MIN_ITERATIONS, now = { dinding }, autoLock = AutoLock({ jam }, 5))
        lama.create(master)
        saved(tambah(lama, judul = "Satu"))
        val utamaSebelum = File(dir, "vault.dvlt").readBytes()
        val bakSebelum = File(dir, "vault.dvlt.bak").readBytes()
        saved(tambah(lama, judul = "Dua"))
        val sesudah = File(dir, "vault.dvlt").readBytes()
        lama.lock()
        pasangCrashTmp(utamaSebelum, bakSebelum, sesudah, sesudah)
        val store = object : VaultStore(dir) {
            override fun readTmpResult(): VaultStore.ReadResult = VaultStore.ReadResult.Unreadable
        }
        val baru = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, baru.unlock(master))
        assertTrue(sesudah.contentEquals(File(dir, "vault.dvlt.tmp").readBytes()))
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
        assertTrue(utamaSebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
    }

    @Test fun updateBasiDitolakTanpaMengubahEntri() {
        val v = bikin(); v.create(master)
        val a = saved(tambah(v))
        assertTrue(v.update(a.id, "Baru", a.origin, "u", "p", "", a.updatedAt - 1) is Vault.EditResult.Stale)
        assertEquals(a.title, v.entries()!!.single().title)
    }

    @Test fun fsyncFolderGagalAddDilaporkanBelumAwet() {
        val store = object : VaultStore(dir) {
            var gagalSync = false
            override fun syncDir(): Boolean = if (gagalSync) false else super.syncDir()
        }
        val v = bikin(store)
        v.create(master)
        store.gagalSync = true
        assertTrue(tambah(v, judul = "Satu") is Vault.EditResult.SavedNotDurable)
    }

    @Test fun salinanRusakTerbaruTidakIkutDibuang() {
        val store = VaultStore(dir)
        for (i in 1..5) store.preserveDamagedMain(ByteArray(40) { i.toByte() })
        val isi = dir.listFiles()!!.filter { it.name.startsWith("vault.dvlt.rusak") }.map { it.readBytes()[0].toInt() }
        assertEquals(3, isi.size)
        assertTrue(5 in isi)
    }

    @Test fun tumpukanSalinanRusakLamaIkutDipangkas() {
        // tumpukan dari sebelum batas tiga: isi yang sama dengan yang paling lama datang lagi,
        // yang cocok dilindungi, sisanya dua terbaru
        for (i in 1..5) {
            val f = File(dir, if (i == 1) "vault.dvlt.rusak" else "vault.dvlt.rusak-$i")
            f.writeBytes(ByteArray(40) { i.toByte() })
            f.setLastModified(1_000_000L + i * 10_000L)
        }
        VaultStore(dir).preserveDamagedMain(ByteArray(40) { 1 })
        val isi = dir.listFiles()!!.filter { it.name.startsWith("vault.dvlt.rusak") }.map { it.readBytes()[0].toInt() }.toSet()
        assertEquals(setOf(1, 4, 5), isi)
    }

    @Test fun belumAdaLaluDibuatDanTerbuka() {
        val v = bikin()
        assertFalse(v.exists())
        assertEquals(Vault.UnlockResult.Missing, v.unlock(master))
        assertEquals(Vault.CreateResult.Created, v.create(master))
        assertTrue(v.exists() && v.isUnlocked())
        assertEquals(emptyList<VaultEntry>(), v.entries())
    }

    @Test fun tidakBisaMembuatDuaKali() {
        val v = bikin()
        v.create(master)
        assertEquals(Vault.CreateResult.AlreadyExists, bikin().create("kata-sandi-lain-123".toCharArray()))
    }

    @Test fun kataSandiUtamaMinimalDelapanKarakter() {
        val v = bikin()
        assertEquals(Vault.CreateResult.TooShort, v.create("1234567".toCharArray()))
        assertFalse(v.exists())
        assertEquals(Vault.CreateResult.Created, v.create("12345678".toCharArray()))
    }

    @Test fun entriBertahanLintasSesiDanKunciMembuangIsi() {
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        v.lock()
        assertFalse(v.isUnlocked())
        assertNull(v.entries())
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Bank"), v2.entries()!!.map { it.title })
    }

    @Test fun tambahMelewatiBatasBerkasDitolakTanpaMengubahVault() {
        val v = bikin()
        v.create(master)
        // 1013 entri catatan maksimum masih muat; satu entri maksimum lagi menyeberangi 8 MiB
        val masuk = (0 until 1013).map { i ->
            VaultEntry("%032x".format(i), "Bank", null, "budi", "rahasia-1", "x".repeat(8192), dinding, dinding)
        }
        assertTrue(v.importEntries(masuk) is Vault.ImportResult.Done)
        assertEquals(Vault.EditResult.TooLarge, v.add("Bank", null, "budi", "rahasia-1", "x".repeat(8192)))
        assertEquals(1013, v.entries()!!.size)
        v.lock()
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(1013, v2.entries()!!.size)
    }

    @Test fun kataSandiSalahTidakMembukaDanMenguncikanSesiLama() {
        val v = bikin()
        v.create(master)
        assertEquals(Vault.UnlockResult.WrongPassword, v.unlock("salah-salah-salah".toCharArray()))
        assertFalse(v.isUnlocked())
        assertEquals(Vault.UnlockResult.WrongPassword, v.unlock(CharArray(0)))
    }

    @Test fun tambahUbahHapusDenganCapWaktu() {
        val v = bikin()
        v.create(master)
        val a = saved(tambah(v))
        assertEquals(dinding, a.createdAt)
        assertEquals(dinding, a.updatedAt)
        dinding += 5_000
        val b = saved(v.update(a.id, "Bank Baru", a.origin, "budi2", "rahasia-2", "cat", null))
        assertEquals(a.createdAt, b.createdAt)
        assertEquals(dinding, b.updatedAt)
        assertEquals(a.id, b.id)
        assertEquals(listOf(b), v.entries())
        saved(v.delete(a.id))
        assertEquals(emptyList<VaultEntry>(), v.entries())
        assertTrue(v.delete(a.id) is Vault.EditResult.NotFound)
        assertTrue(v.update(a.id, "x", null, "u", "p", "", null) is Vault.EditResult.NotFound)
    }

    @Test fun idUnikDanBerbentukHeks() {
        val v = bikin()
        v.create(master)
        val ids = (1..20).map { saved(tambah(v, judul = "T$it")).id }
        assertEquals(20, ids.toSet().size)
        assertTrue(ids.all { Regex("[0-9a-f]{32}").matches(it) })
    }

    @Test fun entriTidakSahDitolakDanTidakMenyentuhBerkas() {
        val v = bikin()
        v.create(master)
        val sebelum = File(dir, "vault.dvlt").readBytes()
        assertTrue(tambah(v, origin = "http://bank.example") is Vault.EditResult.Invalid)
        assertTrue(tambah(v, judul = "  ") is Vault.EditResult.Invalid)
        assertTrue(tambah(v, pass = "") is Vault.EditResult.Invalid)
        assertTrue(v.add("x", "https://Bank.Example/", "u", "p", "") is Vault.EditResult.Invalid)
        assertEquals(emptyList<VaultEntry>(), v.entries())
        assertTrue(sebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
        val a = saved(tambah(v))
        assertTrue(v.update(a.id, a.title, "http://x.example", "u", "p", "", null) is Vault.EditResult.Invalid)
        assertEquals(listOf(a), v.entries())
    }

    @Test fun berkasTidakMemuatNamaSitusUsernameAtauKataSandiPolos() {
        val v = bikin()
        v.create(master)
        saved(v.add("Judul Unik Zebra", "https://situs-unik-zebra.example", "pengguna.unik.zebra", "P@ss-unik-zebra-9876", "catatan unik zebra"))
        for (f in dir.listFiles().orEmpty()) {
            val isi = String(f.readBytes(), Charsets.ISO_8859_1)
            for (kata in listOf("zebra", "Zebra", "situs-unik", "P@ss", "pengguna")) assertFalse("${f.name} memuat $kata", isi.contains(kata))
        }
    }

    @Test fun simpanAtomikMenyisakanSatuCadanganTanpaSisaSementara() {
        val v = bikin()
        v.create(master)
        assertFalse(File(dir, "vault.dvlt.bak").exists())
        saved(tambah(v))
        assertTrue(File(dir, "vault.dvlt").isFile)
        assertTrue(File(dir, "vault.dvlt.bak").isFile)
        assertFalse(File(dir, "vault.dvlt.tmp").exists())
        saved(tambah(v, judul = "Kedua"))
        assertEquals(setOf("vault.dvlt", "vault.dvlt.bak"), dir.list()!!.toSet())
    }

    @Test fun berkasUtamaRusakJatuhKeSalinanSebelumnya() {
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 }) // utama rusak
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Satu"), v2.entries()!!.map { it.title }) // keadaan sebelum simpan terakhir
    }

    @Test fun utamaRusakDipulihkanDariCadanganTanpaPenanda() {
        // v0.36.636: unlock dari `.bak` sehat tanpa penanda memulihkan utama; simpan berikut
        // tidak menggeser utama rusak jadi `.bak` (cadangan sehat teracuni).
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(ByteArray(40) { 7 }.contentEquals(File(dir, "vault.dvlt.rusak").readBytes()))
        saved(tambah(v2, judul = "Tiga"))
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertFalse(File(dir, "vault.dvlt.rusak-2").exists()) // salinan rusak tidak beranak
        assertEquals(listOf("Satu", "Tiga"), bikin().apply { unlock(master) }.entries()!!.map { it.title })
    }

    @Test fun headerUtamaDiubahJatuhKeCadanganSehat() {
        // v0.36.695: satu byte header utama diubah terbaca WrongPassword; sandi benar membuka
        // `.bak` terpercaya, utama dipulihkan darinya, salinan yang diubah disisakan sebagai rusak.
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        val diubah = File(dir, "vault.dvlt").readBytes()
        diubah[38] = (diubah[38].toInt() xor 1).toByte() // byte kunci terbungkus di header
        File(dir, "vault.dvlt").writeBytes(diubah)
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Satu"), v2.entries()!!.map { it.title })
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(diubah.contentEquals(File(dir, "vault.dvlt.rusak").readBytes()))
    }

    @Test fun sandiSalahHeaderDiubahTetapDitolakUtamaUtuh() {
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val diubah = File(dir, "vault.dvlt").readBytes()
        diubah[38] = (diubah[38].toInt() xor 1).toByte()
        File(dir, "vault.dvlt").writeBytes(diubah)
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock("salah-salah-salah".toCharArray()))
        assertTrue(diubah.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertFalse(File(dir, "vault.dvlt.rusak").exists())
    }

    @Test fun sandiLamaTidakHidupDariBakBasiVersiLama() {
        // v0.36.695 r2: `.bak` basi sandi lama (ganti sandi sebelum cermin ada, belum simpan lagi)
        // tidak sekerabat dengan utama baru; fallback header rusak tidak menghidupkan sandi lama.
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val lama = File(dir, "vault.dvlt").readBytes()
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        val utamaBaru = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt.bak").writeBytes(lama)
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock(master))
        assertTrue(utamaBaru.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertEquals(Vault.UnlockResult.Unlocked, bikin().unlock(baru))
    }

    @Test fun pulihUtamaGagalSimpanDitolakCadanganUtuh() {
        val store = object : VaultStore(dir) {
            var gagalPulih = false
            override fun writeMainOnly(bytes: ByteArray) {
                if (gagalPulih) throw IOException("disk penuh")
                super.writeMainOnly(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        store.gagalPulih = true
        val v2 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertTrue(tambah(v2, judul = "Tiga") is Vault.EditResult.WriteFailed)
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertTrue(ByteArray(40) { 7 }.contentEquals(File(dir, "vault.dvlt.rusak").readBytes()))
        store.gagalPulih = false
        saved(tambah(v2, judul = "Tiga"))
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertFalse(File(dir, "vault.dvlt.rusak-2").exists())
    }

    @Test fun gagalBacaUtamaSesatTidakMenimpaKeadaanSehatTerbaru() {
        // v0.36.636 r2: utama ada tapi gagal dibaca sekali BUKAN bukti rusak. Unlock dari `.bak`
        // lama tidak boleh menimpa utama sehat terbaru, dan simpan sesi itu ditolak.
        val store = object : VaultStore(dir) {
            var gagalBaca = false
            override fun readMainResult(): VaultStore.ReadResult =
                if (gagalBaca) VaultStore.ReadResult.Unreadable else super.readMainResult()
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val utamaSehat = File(dir, "vault.dvlt").readBytes()
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        store.gagalBaca = true
        val v2 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Satu"), v2.entries()!!.map { it.title })
        assertTrue(utamaSehat.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(tambah(v2, judul = "Tiga") is Vault.EditResult.WriteFailed)
        assertEquals(Vault.ChangeMasterResult.WriteFailed, v2.changeMaster(master, "kata-sandi-baru-123".toCharArray()))
        assertTrue(utamaSehat.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        store.gagalBaca = false
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master)) // unlock ulang membaca utama
        assertEquals(listOf("Satu", "Dua"), v2.entries()!!.map { it.title })
        saved(tambah(v2, judul = "Tiga"))
    }

    @Test fun salinanRusakSebelumnyaTidakDitimpa() {
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val rusakLama = ByteArray(40) { 3 }
        File(dir, "vault.dvlt.rusak").writeBytes(rusakLama)
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        assertEquals(Vault.UnlockResult.Unlocked, bikin().unlock(master))
        assertTrue(rusakLama.contentEquals(File(dir, "vault.dvlt.rusak").readBytes()))
        assertTrue(ByteArray(40) { 7 }.contentEquals(File(dir, "vault.dvlt.rusak-2").readBytes()))
    }

    @Test fun gagalMenyisakanSalinanRusakMembatalkanPulihDanSimpan() {
        val store = object : VaultStore(dir) {
            var gagalSalin = false
            override fun preserveDamagedMain(bytes: ByteArray) {
                if (gagalSalin) throw IOException("disk penuh")
                super.preserveDamagedMain(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        store.gagalSalin = true
        val v2 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertTrue(ByteArray(40) { 7 }.contentEquals(File(dir, "vault.dvlt").readBytes())) // belum ditimpa
        assertTrue(tambah(v2, judul = "Tiga") is Vault.EditResult.WriteFailed)
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        store.gagalSalin = false
        saved(tambah(v2, judul = "Tiga"))
        assertTrue(ByteArray(40) { 7 }.contentEquals(File(dir, "vault.dvlt.rusak").readBytes()))
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
    }

    @Test fun hasilBacaMembedakanHilangDanTidakTerbaca() {
        val store = VaultStore(dir)
        assertTrue(store.readMainResult() is VaultStore.ReadResult.Missing)
        File(dir, "vault.dvlt").mkdirs()
        assertTrue(store.readMainResult() is VaultStore.ReadResult.Unreadable)
        File(dir, "vault.dvlt").delete()
        java.io.RandomAccessFile(File(dir, "vault.dvlt"), "rw").use { it.setLength(VaultFile.MAX_FILE_BYTES + 1L) }
        assertTrue(store.readMainResult() is VaultStore.ReadResult.Unreadable)
    }

    @Test fun berkasUtamaHilangJatuhKeSalinanSebelumnya() {
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        File(dir, "vault.dvlt").delete()
        val v2 = bikin()
        assertTrue(v2.exists())
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(emptyList<VaultEntry>(), v2.entries())
    }

    @Test fun keduaBerkasRusakCorruptDanKataSandiSalahTetapSalah() {
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        File(dir, "vault.dvlt").writeBytes(ByteArray(200) { 1 })
        File(dir, "vault.dvlt.bak").writeBytes(ByteArray(200) { 2 })
        assertEquals(Vault.UnlockResult.Corrupt, bikin().unlock(master))
    }

    @Test fun kataSandiSalahTidakFallbackKeCadangan() {
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock("salah-salah-salah".toCharArray()))
    }

    @Test fun kataSandiUtamaLamaTidakHidupDariCadanganSesudahGanti() {
        // v0.36.628: ganti kata sandi utama mencerminkan berkas baru ke `.bak`; utama rusak pun yang lama mati
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        assertFalse(bikin().unlock(master) == Vault.UnlockResult.Unlocked) // utama rusak + cadangan menolak sandi lama
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(baru))
        assertEquals(listOf("Bank"), v2.entries()!!.map { it.title })
    }

    @Test fun gantiKataSandiUtamaMenghapusSalinanRusakPembungkusLama() {
        // v0.36.636 r3: `.rusak` membawa pembungkus LAMA atas kunci vault yang sama; sesudah
        // ganti sandi ia tidak boleh tertinggal, atau sandi lama + salinan itu membuka isi baru.
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val lama = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt.rusak").writeBytes(lama)
        File(dir, "vault.dvlt.rusak-2").writeBytes(lama)
        File(dir, "vault.dvlt.rusak.tmp").writeBytes(lama) // scratch preserve yang terputus
        val baru = "kata-sandi-baru-123".toCharArray()
        // Jalur gagal sebelum utama berganti tidak menghapus salinan apa pun.
        assertEquals(Vault.ChangeMasterResult.WrongPassword, v.changeMaster("salah-salah-salah".toCharArray(), baru))
        assertEquals(Vault.ChangeMasterResult.TooShort, v.changeMaster(master, "pendek".toCharArray()))
        assertTrue(File(dir, "vault.dvlt.rusak").exists())
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        assertFalse(File(dir, "vault.dvlt.rusak").exists())
        assertFalse(File(dir, "vault.dvlt.rusak-2").exists())
        assertFalse(File(dir, "vault.dvlt.rusak.tmp").exists())
        saved(tambah(v, judul = "Rahasia baru"))
        v.lock()
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock(master))
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(baru))
        assertEquals(listOf("Bank", "Rahasia baru"), v2.entries()!!.map { it.title })
    }

    @Test fun gantiKataSandiGagalTulisTidakMenghapusRusakDanGagalCerminTetapMenghapus() {
        val store = object : VaultStore(dir) {
            var gagalTulis = false
            var gagalCermin = false
            override fun write(bytes: ByteArray): Boolean {
                if (gagalTulis) throw IOException("disk penuh")
                return super.write(bytes)
            }
            override fun writeBackup(bytes: ByteArray) {
                if (gagalCermin) throw IOException("disk penuh")
                super.writeBackup(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v))
        File(dir, "vault.dvlt.rusak").writeBytes(File(dir, "vault.dvlt").readBytes())
        val baru = "kata-sandi-baru-123".toCharArray()
        store.gagalTulis = true
        assertEquals(Vault.ChangeMasterResult.WriteFailed, v.changeMaster(master, baru))
        assertTrue(File(dir, "vault.dvlt.rusak").exists()) // utama belum berganti: jangan hapus
        store.gagalTulis = false
        store.gagalCermin = true
        // Utama sudah berganti walau cermin gagal: salinan pembungkus lama tetap dihapus.
        assertEquals(Vault.ChangeMasterResult.ChangedMirrorFailed, v.changeMaster(master, baru))
        assertFalse(File(dir, "vault.dvlt.rusak").exists())
    }

    @Test fun gantiKataSandiGagalMenghapusRusakDilaporkanTerang() {
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val penghalang = File(dir, "vault.dvlt.rusak-2")
        penghalang.mkdirs()
        File(penghalang, "isi").writeBytes(byteArrayOf(1)) // folder tak kosong: delete() gagal
        val baru = "kata-sandi-baru-123".toCharArray()
        // v0.36.636 r4: gagal bersih-bersih dilaporkan sebagai dirinya, bukan gagal cermin.
        assertEquals(Vault.ChangeMasterResult.ChangedCleanupFailed, v.changeMaster(master, baru))
        assertTrue(penghalang.exists())
        assertTrue(File(dir, "vault.dvlt").readBytes().contentEquals(File(dir, "vault.dvlt.bak").readBytes())) // cermin sukses
        v.lock()
        assertEquals(Vault.UnlockResult.Unlocked, bikin().unlock(baru)) // ganti di utama tetap berlaku
    }

    @Test fun tmpBerpenandaTidakTerbacaSendirianBukanMissing() {
        // v0.36.636 r4: exists() true untuk `.tmp` berpenanda tak terbaca sendirian, jadi
        // unlock tidak boleh menjawab Missing (user mengira vault hilang / membuat baru).
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val tersegel = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt").delete()
        File(dir, "vault.dvlt.bak").delete()
        File(dir, "vault.dvlt.tmp").writeBytes(tersegel)
        VaultStore(dir).markMirrorPending(tersegel)
        val store = object : VaultStore(dir) {
            var gagalBaca = true
            override fun readTmpResult(): VaultStore.ReadResult =
                if (gagalBaca) VaultStore.ReadResult.Unreadable else super.readTmpResult()
        }
        val v2 = bikin(store)
        assertTrue(v2.exists())
        assertEquals(Vault.CreateResult.AlreadyExists, v2.create(master))
        assertEquals(Vault.UnlockResult.Corrupt, v2.unlock(master))
        store.gagalBaca = false
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master)) // terbaca lagi: dipromosikan
        assertEquals(listOf("Bank"), v2.entries()!!.map { it.title })
    }

    @Test fun unlockUtamaSehatMenghapusRusakPembungkusLainDanScratch() {
        // v0.36.636 r4: proses mati sesudah utama ganti sandi tertulis tapi sebelum
        // pembersihan (atau pembersihan gagal) menyisakan `.rusak` garam lama; unlock
        // utama sehat berikutnya menghapusnya. Sepembungkus dipertahankan.
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val lama = File(dir, "vault.dvlt").readBytes()
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        val kini = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt.rusak").writeBytes(lama) // pembungkus lama tertinggal
        File(dir, "vault.dvlt.rusak-2").writeBytes(kini) // sepembungkus: bahan pemulihan
        File(dir, "vault.dvlt.pulih.tmp").writeBytes(lama)
        File(dir, "vault.dvlt.cermin.tmp").writeBytes(lama)
        v.lock()
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock(master))
        assertTrue(File(dir, "vault.dvlt.rusak").exists()) // sandi salah tidak membersihkan
        assertEquals(Vault.UnlockResult.Unlocked, bikin().unlock(baru))
        assertFalse(File(dir, "vault.dvlt.rusak").exists())
        assertTrue(File(dir, "vault.dvlt.rusak-2").exists())
        assertFalse(File(dir, "vault.dvlt.pulih.tmp").exists())
        assertFalse(File(dir, "vault.dvlt.cermin.tmp").exists())
    }

    @Test fun gantiKataSandiMenghapusScratchPulihDanCermin() {
        // v0.36.636 r4: scratch pulih/cermin salinan tersegel pembungkus lama juga dihapus
        // sesudah utama berganti; jalur gagal sebelum itu tidak menghapus apa pun.
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val lama = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt.pulih.tmp").writeBytes(lama)
        File(dir, "vault.dvlt.cermin.tmp").writeBytes(lama)
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.WrongPassword, v.changeMaster("salah-salah-salah".toCharArray(), baru))
        assertTrue(File(dir, "vault.dvlt.pulih.tmp").exists())
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        assertFalse(File(dir, "vault.dvlt.pulih.tmp").exists())
        assertFalse(File(dir, "vault.dvlt.cermin.tmp").exists())
    }

    @Test fun gantiKataSandiGagalCerminDanBersihDilaporkanKeduanya() {
        val store = object : VaultStore(dir) {
            var gagalCermin = false
            override fun writeBackup(bytes: ByteArray) {
                if (gagalCermin) throw IOException("disk penuh")
                super.writeBackup(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v))
        val penghalang = File(dir, "vault.dvlt.rusak-2")
        penghalang.mkdirs()
        File(penghalang, "isi").writeBytes(byteArrayOf(1))
        store.gagalCermin = true
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.ChangedMirrorAndCleanupFailed, v.changeMaster(master, baru))
        assertTrue(penghalang.exists())
        v.lock()
        assertEquals(Vault.UnlockResult.Unlocked, bikin(store).unlock(baru))
    }

    @Test fun entriTerhapusTidakHidupDariCadangan() {
        // v0.36.628: hapus mencerminkan keadaan baru ke `.bak`
        val v = bikin()
        v.create(master)
        val a = saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        saved(v.delete(a.id))
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Dua"), v2.entries()!!.map { it.title })
    }

    @Test fun gagalCerminTerangPenandaRetryDanCadanganLamaTidakDipercaya() {
        // v0.36.632: cermin .bak gagal sesudah hapus -> hasil terang, penanda tertinggal,
        // utama rusak tidak menghidupkan entri terhapus dari .bak lama; unlock berikut mencoba lagi
        val store = object : VaultStore(dir) {
            var gagalCermin = false
            override fun writeBackup(bytes: ByteArray) {
                if (gagalCermin) throw IOException("disk penuh")
                super.writeBackup(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        val a = saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        store.gagalCermin = true
        assertTrue(v.delete(a.id) is Vault.EditResult.SavedMirrorFailed)
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title }) // utama + memori sudah benar
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
        val utamaSehat = File(dir, "vault.dvlt").readBytes()
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        assertEquals(Vault.UnlockResult.Corrupt, bikin(store).unlock(master)) // .bak lama tidak dipercaya
        File(dir, "vault.dvlt").writeBytes(utamaSehat)
        store.gagalCermin = false
        val v2 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master)) // retry cermin di unlock
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        val v3 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v3.unlock(master))
        assertEquals(listOf("Dua"), v3.entries()!!.map { it.title })
    }

    @Test fun editDicerminkanKeCadangan() {
        val v = bikin(); v.create(master)
        val a = saved(tambah(v, pass = "lama-bocor"))
        saved(v.update(a.id, a.title, a.origin, a.username, "baru-aman", "", null))
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals("baru-aman", v2.entries()!!.single().password)
    }

    @Test fun editGagalCerminDilaporkan() {
        val store = object : VaultStore(dir) {
            var gagalCermin = false
            override fun writeBackup(bytes: ByteArray) {
                if (gagalCermin) throw IOException("disk penuh")
                super.writeBackup(bytes)
            }
        }
        val v = bikin(store); v.create(master)
        val a = saved(tambah(v))
        store.gagalCermin = true
        assertTrue(v.update(a.id, a.title, a.origin, a.username, "baru", "", null) is Vault.EditResult.SavedMirrorFailed)
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        assertEquals(Vault.UnlockResult.Corrupt, bikin().unlock(master))
    }

    @Test fun simpanUlangTanpaUbahMembuktikanAwet() {
        val store = object : VaultStore(dir) {
            var gagalSync = false
            override fun syncDir(): Boolean = if (gagalSync) false else super.syncDir()
        }
        val v = bikin(store); v.create(master)
        store.gagalSync = true
        val a = (tambah(v) as Vault.EditResult.SavedNotDurable).entry
        val utama = File(dir, "vault.dvlt")
        val sebelum = utama.readBytes()
        assertTrue(v.update(a.id, a.title, a.origin, a.username, a.password, a.notes, a.updatedAt) is Vault.EditResult.WriteFailed)
        assertTrue(sebelum.contentEquals(utama.readBytes()))
        store.gagalSync = false
        saved(v.update(a.id, a.title, a.origin, a.username, a.password, a.notes, a.updatedAt))
        assertFalse(sebelum.contentEquals(utama.readBytes()))
        assertTrue(utama.readBytes().contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
    }

    @Test fun penandaGagalDitulisMembatalkanHapus() {
        // v0.36.633: tanpa penanda tidak boleh ada keadaan "utama baru, .bak lama dipercaya"
        val store = object : VaultStore(dir) {
            var penuh = false
            override fun markMirrorPending(bytes: ByteArray) {
                if (penuh) throw IOException("disk penuh")
                super.markMirrorPending(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        val a = saved(tambah(v, judul = "Satu"))
        val utama = File(dir, "vault.dvlt").readBytes()
        store.penuh = true
        assertTrue(v.delete(a.id) === Vault.EditResult.WriteFailed)
        assertEquals(listOf("Satu"), v.entries()!!.map { it.title })
        assertTrue(utama.contentEquals(File(dir, "vault.dvlt").readBytes()))
    }

    @Test fun matiSebelumCerminTidakMenghidupkanEntriTerhapus() {
        val store = object : VaultStore(dir) {
            var mati = false
            override fun writeBackup(bytes: ByteArray) {
                if (mati) throw IllegalStateException("proses mati")
                super.writeBackup(bytes)
            }
        }
        val v = bikin(store)
        v.create(master)
        val a = saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        store.mati = true
        assertTrue(runCatching { v.delete(a.id) }.isFailure)
        File(dir, "vault.dvlt").writeBytes(ByteArray(40) { 7 })
        assertEquals(Vault.UnlockResult.Corrupt, bikin().unlock(master))
    }

    /** Keadaan crash hapus: (utama sebelum hapus, .bak sebelum hapus, berkas tersegel sesudah hapus). */
    private fun keadaanHapusCrash(): Triple<ByteArray, ByteArray, ByteArray> {
        val v = bikin()
        v.create(master)
        val a = saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSebelum = File(dir, "vault.dvlt.bak").readBytes()
        val utamaSebelum = File(dir, "vault.dvlt").readBytes()
        saved(v.delete(a.id))
        val sesudahHapus = File(dir, "vault.dvlt").readBytes()
        v.lock()
        return Triple(utamaSebelum, bakSebelum, sesudahHapus)
    }

    private fun pasangCrashTmp(utama: ByteArray?, bak: ByteArray, tmp: ByteArray, penandaUntuk: ByteArray) {
        if (utama == null) File(dir, "vault.dvlt").delete() else File(dir, "vault.dvlt").writeBytes(utama)
        File(dir, "vault.dvlt.bak").writeBytes(bak)
        File(dir, "vault.dvlt.tmp").writeBytes(tmp)
        VaultStore(dir).markMirrorPending(penandaUntuk)
    }

    @Test fun tmpCocokPenandaDipulihkanJadiUtamaSebelumCadangan() {
        // v0.36.633 r2: mati sesudah .tmp hapus utuh, sebelum rename: utama masih berisi entri terhapus
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(utamaSebelum, bakSebelum, sesudahHapus, sesudahHapus)
        val v = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title })
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertFalse(File(dir, "vault.dvlt.tmp").exists())
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
    }

    @Test fun tmpCocokPenandaSaatUtamaHilangTidakJatuhKeCadanganLama() {
        // mati sesudah utama tergeser jadi .bak, sebelum .tmp jadi utama: dulu Corrupt
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(null, utamaSebelum, sesudahHapus, sesudahHapus)
        val v = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title })
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
        assertTrue(bakSebelum.isNotEmpty())
    }

    @Test fun tmpCocokPenandaSendirianDianggapVaultAda() {
        val (_, _, sesudahHapus) = keadaanHapusCrash()
        File(dir, "vault.dvlt").delete()
        File(dir, "vault.dvlt.bak").delete()
        File(dir, "vault.dvlt.tmp").writeBytes(sesudahHapus)
        VaultStore(dir).markMirrorPending(sesudahHapus)
        val v = bikin()
        assertTrue(v.exists())
        assertEquals(Vault.CreateResult.AlreadyExists, v.create(master))
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title })
    }

    @Test fun tmpGantiSandiCocokPenandaSandiLamaDitolak() {
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val bakLama = File(dir, "vault.dvlt.bak").readBytes()
        val utamaLama = File(dir, "vault.dvlt").readBytes()
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        val sesudahGanti = File(dir, "vault.dvlt").readBytes()
        v.lock()
        pasangCrashTmp(utamaLama, bakLama, sesudahGanti, sesudahGanti)
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock(master))
        assertTrue(utamaLama.contentEquals(File(dir, "vault.dvlt").readBytes())) // belum dipromosikan
        assertTrue(File(dir, "vault.dvlt.tmp").isFile)
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(baru))
        assertEquals(listOf("Bank"), v2.entries()!!.map { it.title })
        assertTrue(sesudahGanti.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
    }

    @Test fun tmpTidakCocokPenandaTidakDipromosikan() {
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(utamaSebelum, bakSebelum, ByteArray(40) { 7 }, sesudahHapus)
        val v = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master)) // simpan belum commit: utama lama sah
        assertEquals(listOf("Satu", "Dua"), v.entries()!!.map { it.title })
        assertTrue(utamaSebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(bakSebelum.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
    }

    @Test fun promosiTmpGagalPenandaDanTmpTertinggal() {
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(utamaSebelum, bakSebelum, sesudahHapus, sesudahHapus)
        val gagalPromosi = object : VaultStore(dir) {
            override fun promoteTmpToMain(): Boolean = false
        }
        val v = bikin(gagalPromosi)
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title })
        assertTrue(utamaSebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(bakSebelum.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertTrue(File(dir, "vault.dvlt.tmp").isFile)
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master)) // unlock berikut mempromosikan
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
    }

    @Test fun simpanDitolakSelamaPromosiTmpGagal() {
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(utamaSebelum, bakSebelum, sesudahHapus, sesudahHapus)
        val store = object : VaultStore(dir) {
            override fun promoteTmpToMain(): Boolean = false
        }
        val v = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertTrue(tambah(v, judul = "Tiga") === Vault.EditResult.WriteFailed)
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt.tmp").readBytes()))
        assertTrue(utamaSebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(bakSebelum.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
    }

    @Test fun tmpBerpenandaTidakTerbacaSimpanDitolakSampaiUnlockUlang() {
        val (utamaSebelum, bakSebelum, sesudahHapus) = keadaanHapusCrash()
        pasangCrashTmp(utamaSebelum, bakSebelum, sesudahHapus, sesudahHapus)
        val store = object : VaultStore(dir) {
            var gagalBaca = true
            override fun readTmpResult(): VaultStore.ReadResult =
                if (gagalBaca) VaultStore.ReadResult.Unreadable else super.readTmpResult()
        }
        val v = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Satu", "Dua"), v.entries()!!.map { it.title })
        assertTrue(tambah(v, judul = "Tiga") === Vault.EditResult.WriteFailed)
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt.tmp").readBytes()))
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
        store.gagalBaca = false
        assertEquals(Vault.UnlockResult.Unlocked, v.unlock(master))
        assertEquals(listOf("Dua"), v.entries()!!.map { it.title })
        assertTrue(sesudahHapus.contentEquals(File(dir, "vault.dvlt").readBytes()))
    }

    @Test fun pulihDariCadanganTidakMenimpaTmpTidakTerbaca() {
        val v = bikin()
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        saved(tambah(v, judul = "Dua"))
        val bakSehat = File(dir, "vault.dvlt.bak").readBytes()
        val tmpBaru = ByteArray(40) { 9 }
        File(dir, "vault.dvlt").delete()
        File(dir, "vault.dvlt.tmp").writeBytes(tmpBaru)
        VaultStore(dir).markMirrorPending(bakSehat)
        val store = object : VaultStore(dir) {
            var gagalBaca = true
            override fun readTmpResult(): VaultStore.ReadResult =
                if (gagalBaca) VaultStore.ReadResult.Unreadable else super.readTmpResult()
        }
        val v2 = bikin(store)
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(listOf("Satu"), v2.entries()!!.map { it.title })
        assertTrue(bakSehat.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertTrue(tmpBaru.contentEquals(File(dir, "vault.dvlt.tmp").readBytes()))
        assertTrue(File(dir, "vault.dvlt.bak-pending").isFile)
        assertTrue(tambah(v2, judul = "Tiga") === Vault.EditResult.WriteFailed)
        store.gagalBaca = false
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertFalse(File(dir, "vault.dvlt.bak-pending").exists())
    }

    @Test fun renameTmpGagalRollbackMengembalikanUtamaLama() {
        val store = object : VaultStore(dir) {
            var gagalRename = false
            override fun renameTmpToMain(): Boolean = if (gagalRename) false else super.renameTmpToMain()
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        val utamaSatu = File(dir, "vault.dvlt").readBytes()
        store.gagalRename = true
        assertTrue(tambah(v, judul = "Dua") is Vault.EditResult.WriteFailed)
        assertEquals(listOf("Satu"), v.entries()!!.map { it.title })
        assertTrue(utamaSatu.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertFalse(File(dir, "vault.dvlt.tmp").exists())
        store.gagalRename = false
        saved(tambah(v, judul = "Dua"))
        assertTrue(utamaSatu.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
    }

    @Test fun rollbackIkutGagalTmpKeadaanBaruDipertahankan() {
        val store = object : VaultStore(dir) {
            var gagalRename = false
            override fun renameTmpToMain(): Boolean = if (gagalRename) false else super.renameTmpToMain()
            override fun renameBakToMain(): Boolean = if (gagalRename) false else super.renameBakToMain()
        }
        val v = bikin(store)
        v.create(master)
        saved(tambah(v, judul = "Satu"))
        val utamaSatu = File(dir, "vault.dvlt").readBytes()
        store.gagalRename = true
        assertTrue(tambah(v, judul = "Dua") is Vault.EditResult.WriteFailed)
        assertEquals(listOf("Satu"), v.entries()!!.map { it.title }) // simpan dilaporkan gagal
        assertFalse(File(dir, "vault.dvlt").exists())
        assertTrue(utamaSatu.contentEquals(File(dir, "vault.dvlt.bak").readBytes()))
        assertTrue(File(dir, "vault.dvlt.tmp").isFile) // salinan keadaan baru tidak dihapus
        assertFalse(utamaSatu.contentEquals(File(dir, "vault.dvlt.tmp").readBytes()))
    }

    @Test fun gagalTulisTidakMengubahMemoriDanBerkas() {
        val gagal = object : VaultStore(dir) {
            var rusak = false
            override fun write(bytes: ByteArray): Boolean {
                if (rusak) throw IOException("disk penuh")
                return super.write(bytes)
            }
        }
        val v = bikin(gagal)
        v.create(master)
        val a = saved(tambah(v))
        val sebelum = File(dir, "vault.dvlt").readBytes()
        gagal.rusak = true
        assertTrue(tambah(v, judul = "Baru") is Vault.EditResult.WriteFailed)
        assertTrue(v.update(a.id, "Ubah", a.origin, "u", "p", "", null) is Vault.EditResult.WriteFailed)
        assertTrue(v.delete(a.id) is Vault.EditResult.WriteFailed)
        assertEquals(listOf(a), v.entries())
        assertTrue(sebelum.contentEquals(File(dir, "vault.dvlt").readBytes()))
        assertEquals(Vault.ChangeMasterResult.WriteFailed, v.changeMaster(master, "kata-sandi-baru-123".toCharArray()))
    }

    @Test fun gagalBuatVaultTidakMeninggalkanSesiTerbuka() {
        val gagal = object : VaultStore(dir) {
            override fun write(bytes: ByteArray): Boolean {
                throw IOException("disk penuh")
            }
        }
        val v = bikin(gagal)
        assertEquals(Vault.CreateResult.WriteFailed, v.create(master))
        assertFalse(v.isUnlocked())
    }

    @Test fun gantiKataSandiUtamaMembungkusUlangKunciDanMenjagaIsi() {
        val v = bikin()
        v.create(master)
        val a = saved(tambah(v))
        val baru = "kata-sandi-baru-123".toCharArray()
        assertEquals(Vault.ChangeMasterResult.WrongPassword, v.changeMaster("salah-salah-salah".toCharArray(), baru))
        assertEquals(Vault.ChangeMasterResult.TooShort, v.changeMaster(master, "pendek".toCharArray()))
        assertEquals(Vault.ChangeMasterResult.Changed, v.changeMaster(master, baru))
        v.lock()
        assertEquals(Vault.UnlockResult.WrongPassword, bikin().unlock(master))
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(baru))
        assertEquals(listOf(a), v2.entries())
        // simpan setelah ganti kata sandi tetap jalan dan tetap bisa dibuka dengan yang baru
        saved(tambah(v2, judul = "Sesudah"))
        v2.lock()
        assertEquals(2, bikin().also { it.unlock(baru) }.entries()!!.size)
    }

    @Test fun gantiKataSandiUtamaSaatTerkunciDitolak() {
        val v = bikin()
        v.create(master)
        v.lock()
        assertEquals(Vault.ChangeMasterResult.Locked, v.changeMaster(master, "kata-sandi-baru-123".toCharArray()))
    }

    @Test fun operasiSaatTerkunciDitolak() {
        val v = bikin()
        v.create(master)
        val a = saved(tambah(v))
        v.lock()
        assertTrue(tambah(v) is Vault.EditResult.Locked)
        assertTrue(v.update(a.id, "x", null, "u", "p", "", null) is Vault.EditResult.Locked)
        assertTrue(v.delete(a.id) is Vault.EditResult.Locked)
        assertNull(v.entries())
    }

    @Test fun kunciOtomatisSetelahDiamLewatBatas() {
        val v = bikin(menit = 5)
        v.create(master)
        saved(tambah(v))
        jam += 4 * 60_000L + 59_000L
        assertNotNull(v.entries()) // masih dalam batas, dan dihitung aktivitas
        jam += 4 * 60_000L + 59_000L
        assertNotNull(v.entries()) // aktivitas tadi menggeser batas
        jam += 5 * 60_000L
        assertNull(v.entries())
        assertFalse(v.isUnlocked())
        assertTrue(tambah(v) is Vault.EditResult.Locked)
    }

    @Test fun isOpenTanpaTouchDanMengunciSesudahBatas() {
        // v0.36.560 H3: cek picker tidak boleh memperpanjang sesi; lewat batas langsung terkunci
        val v = bikin(menit = 1)
        assertFalse(v.isOpen())
        v.create(master)
        assertTrue(v.isOpen())
        jam += 59_999L
        assertTrue(v.isOpen()) // cek ini tidak touch...
        jam += 1L
        assertFalse(v.isOpen()) // ...jadi batas dari create tetap jatuh di sini
        assertFalse(v.isUnlocked())
    }

    @Test fun lockIfExpiredMenguncikanTanpaOperasi() {
        val v = bikin(menit = 1)
        v.create(master)
        assertFalse(v.lockIfExpired())
        jam += 60_000L
        assertTrue(v.lockIfExpired())
        assertFalse(v.isUnlocked())
    }

    @Test fun kdfMenurutVersiAndroid() {
        assertEquals(Envelope.KDF_SHA1, Vault.kdfFor(0))
        assertEquals(Envelope.KDF_SHA1, Vault.kdfFor(25))
        assertEquals(Envelope.KDF_SHA256, Vault.kdfFor(26))
        assertEquals(Envelope.KDF_SHA256, Vault.kdfFor(35))
    }

    @Test fun vaultSha1TetapBisaDibukaDanPerangkatBaruMembukaBerkasSha1() {
        val v = Vault(VaultStore(dir), Envelope.KDF_SHA1, VaultFile.MIN_ITERATIONS, autoLock = AutoLock({ jam }))
        v.create(master)
        saved(tambah(v))
        // perangkat yang memilih SHA-256 tetap membuka berkas SHA-1 (kdf tersimpan di header)
        val v2 = bikin()
        assertEquals(Vault.UnlockResult.Unlocked, v2.unlock(master))
        assertEquals(1, v2.entries()!!.size)
    }

    @Test fun epochSesiKunciBatalTidakMenyentuhSesiBaru() {
        // v0.36.569 NB-M4: unlock batal yang hasilnya tiba belakangan hanya mengunci sesinya sendiri
        val v = bikin()
        v.create(master)
        v.lock()
        val (r1, epoch1) = v.unlockEpoch(master)
        assertEquals(Vault.UnlockResult.Unlocked, r1)
        v.lock()
        val (r2, epoch2) = v.unlockEpoch(master)
        assertEquals(Vault.UnlockResult.Unlocked, r2)
        assertTrue(epoch2 > epoch1)
        assertFalse(v.lockIfEpoch(epoch1)) // sesi baru tidak ikut terkunci callback batal lama
        assertTrue(v.isUnlocked())
        assertTrue(v.lockIfEpoch(epoch2))
        assertFalse(v.isUnlocked())
        assertFalse(v.lockIfEpoch(epoch2)) // sudah terkunci: tidak mengunci apa-apa lagi
    }

    @Test fun fsyncFolderGagalDilaporkanBukanDitelan() {
        // v0.36.696: rename/hapus kritis yang fsync foldernya gagal tidak boleh dilaporkan sukses
        val v = bikin()
        v.create(master)
        saved(tambah(v))
        val gagal = object : VaultStore(dir) {
            override fun syncDir(): Boolean = false
        }
        // sesudah rename, fsync gagal dilaporkan sebagai belum awet, bukan gagal simpan
        assertFalse(gagal.write(File(dir, "vault.dvlt").readBytes()))
        File(dir, "vault.dvlt.rusak").writeBytes(ByteArray(40) { 7 })
        assertFalse(gagal.deleteDamagedCopies())
        assertFalse(File(dir, "vault.dvlt.rusak").exists()) // terhapus, tapi keawetannya belum terbukti
    }

    @Test fun fsyncGagalDiPenandaTidakMeninggalkanPenanda() {
        var rusak = false
        val store = object : VaultStore(dir) {
            override fun syncDir(): Boolean = if (rusak) false else super.syncDir()
        }
        val v = bikin(store)
        v.create(master)
        rusak = true
        v.changeMaster(master, "Sandi-Baru-Panjang-456".toCharArray())
        assertNull(store.mirrorPendingHash())
    }
}
