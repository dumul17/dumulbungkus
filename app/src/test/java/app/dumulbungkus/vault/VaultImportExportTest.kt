package app.dumulbungkus.vault

import app.dumulbungkus.storage.Envelope
import app.dumulbungkus.vault.VaultMerge.Resolution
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

/** v0.36.398 (password manager, batch 4 inti): [Vault.export], [Vault.previewImport], [Vault.importEntries] di atas [VaultStore] sungguhan (folder sementara). */
class VaultImportExportTest {
    private lateinit var dirA: File
    private lateinit var dirB: File
    private var jam = 1_000L
    private var dinding = 1_700_000_000_000L
    private val masterA = "kata-sandi-utama-uji".toCharArray()
    private val masterB = "kata-sandi-lain-uji1".toCharArray()
    private val sandiEkspor = "sandi-ekspor-uji-1".toCharArray()

    @Before fun siap() {
        dirA = Files.createTempDirectory("vaultA").toFile()
        dirB = Files.createTempDirectory("vaultB").toFile()
    }

    @After fun bersih() {
        dirA.deleteRecursively()
        dirB.deleteRecursively()
    }

    private fun bikin(dir: File, store: VaultStore = VaultStore(dir), menit: Int = 5) =
        Vault(store, Envelope.KDF_SHA256, VaultFile.MIN_ITERATIONS, now = { dinding }, autoLock = AutoLock({ jam }, menit))

    private fun vaultA(): Vault = bikin(dirA).also { assertEquals(Vault.CreateResult.Created, it.create(masterA)) }

    private fun vaultB(): Vault = bikin(dirB).also { assertEquals(Vault.CreateResult.Created, it.create(masterB)) }

    private fun saved(r: Vault.EditResult) = (r as Vault.EditResult.Saved).entry

    private fun done(r: Vault.ImportResult) = r as Vault.ImportResult.Done

    private fun File.bytes() = File(this, "vault.dvlt").readBytes()

    private fun isiBank(v: Vault) {
        saved(v.add("Bank", "https://bank.example", "budi", "rahasia-1", "n1"))
        saved(v.add("Email", "https://mail.example", "budi@mail.example", "rahasia-2", ""))
        saved(v.add("Wifi", null, "rumah", "rahasia-3", "kamar"))
    }

    private fun bukaEkspor(f: ByteArray, p: CharArray = sandiEkspor) = (VaultExport.open(f, p) as VaultExport.OpenResult.Ok).entries

    @Test fun eksporTerkunciDitolak() {
        val v = vaultA()
        v.lock()
        assertTrue(v.export(sandiEkspor) is Vault.ExportResult.Locked)
    }

    @Test fun eksporKataSandiPendekDitolakTanpaMenyentuhApaPun() {
        val v = vaultA()
        isiBank(v)
        val sebelum = dirA.bytes()
        assertTrue(v.export("1234567".toCharArray()) is Vault.ExportResult.TooShort)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
        assertEquals(3, v.entries()!!.size)
    }

    @Test fun eksporMenghasilkanBerkasYangBisaDibukaDenganSandiEkspor() {
        val v = vaultA()
        isiBank(v)
        val f = (v.export(sandiEkspor) as Vault.ExportResult.Ok).file
        assertEquals(v.entries(), bukaEkspor(f))
        // kata sandi utama bukan kunci ekspor
        assertTrue(VaultExport.open(f, masterA) is VaultExport.OpenResult.WrongPasswordOrChanged)
    }

    @Test fun eksporTidakMengubahVaultDanTidakMenulisDisk() {
        val v = vaultA()
        isiBank(v)
        val sebelum = dirA.bytes()
        val entriSebelum = v.entries()
        v.export(sandiEkspor)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
        assertEquals(entriSebelum, v.entries())
    }

    @Test fun eksporTidakMemperpanjangSesi() {
        // v0.36.628: ekspor snapshot tanpa touch; batas auto-lock tetap dari aktivitas terakhir sebelum ekspor
        val v = bikin(dirA, menit = 1)
        assertEquals(Vault.CreateResult.Created, v.create(masterA))
        jam += 59_000L
        assertTrue(v.export(sandiEkspor) is Vault.ExportResult.Ok)
        jam += 1_000L
        assertFalse(v.isOpen())
    }

    @Test fun eksporKeVaultLainRoundTripPenuh() {
        val a = vaultA()
        isiBank(a)
        val f = (a.export(sandiEkspor) as Vault.ExportResult.Ok).file
        val b = vaultB()
        val r = done(b.importEntries(bukaEkspor(f)))
        assertEquals(3, r.added)
        assertEquals(0, r.replaced + r.keptBoth + r.keptMine + r.identical)
        assertEquals(a.entries(), b.entries())
        // bertahan lintas sesi
        b.lock()
        val b2 = bikin(dirB)
        assertEquals(Vault.UnlockResult.Unlocked, b2.unlock(masterB))
        assertEquals(a.entries(), b2.entries())
    }

    @Test fun imporMemakaiKataSandiUtamaVaultTujuanBukanKataSandiEkspor() {
        val a = vaultA()
        isiBank(a)
        val f = (a.export(sandiEkspor) as Vault.ExportResult.Ok).file
        val b = vaultB()
        b.importEntries(bukaEkspor(f))
        b.lock()
        assertEquals(Vault.UnlockResult.WrongPassword, bikin(dirB).unlock(sandiEkspor))
        assertEquals(Vault.UnlockResult.Unlocked, bikin(dirB).unlock(masterB))
    }

    @Test fun imporTerkunciDitolak() {
        val a = vaultA()
        isiBank(a)
        val masuk = a.entries()!!
        a.lock()
        assertTrue(a.importEntries(masuk) is Vault.ImportResult.Locked)
        assertNull(a.previewImport(masuk))
    }

    @Test fun imporKadaluarsaKunciOtomatisDitolak() {
        val a = bikin(dirA)
        a.create(masterA)
        isiBank(a)
        val masuk = a.entries()!!
        jam += 5 * 60_000L
        assertTrue(a.importEntries(masuk) is Vault.ImportResult.Locked)
        assertFalse(a.isUnlocked())
    }

    @Test fun pratinjauMenghitungBaruBentrokDanSamaTanpaMengubahVault() {
        val a = vaultA()
        isiBank(a)
        val lama = a.entries()!!
        val masuk = listOf(
            lama[0], // sama persis
            lama[1].copy(id = "a".repeat(32), password = "beda"), // bentrok (origin+username)
            VaultEntry("b".repeat(32), "Baru", "https://baru.example", "x", "y", "", 1L, 1L),
        )
        val sebelum = dirA.bytes()
        val p = a.previewImport(masuk)!!
        assertEquals(1, p.identical.size)
        assertEquals(1, p.conflicts.size)
        assertEquals(1, p.fresh.size)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
        assertEquals(lama, a.entries())
    }

    @Test fun bawaanKeepMineTidakMenulisDiskKalauTidakAdaYangBerubah() {
        val a = vaultA()
        isiBank(a)
        val lama = a.entries()!!
        val sebelum = dirA.bytes()
        val r = done(a.importEntries(listOf(lama[0], lama[1].copy(id = "a".repeat(32), password = "beda"))))
        assertEquals(0, r.added + r.replaced + r.keptBoth)
        assertEquals(1, r.identical)
        assertEquals(1, r.keptMine)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
        assertEquals(lama, a.entries())
    }

    @Test fun useImportMenimpaDanTersimpanLintasSesi() {
        val a = vaultA()
        isiBank(a)
        val lama = a.entries()!!
        val masuk = lama[0].copy(id = "a".repeat(32), password = "sandi-dari-impor", updatedAt = 9_999L)
        val r = done(a.importEntries(listOf(masuk), mapOf(masuk.id to Resolution.UseImport)))
        assertEquals(1, r.replaced)
        assertEquals(lama[0].id, a.entries()!![0].id)
        assertEquals("sandi-dari-impor", a.entries()!![0].password)
        a.lock()
        val a2 = bikin(dirA)
        a2.unlock(masterA)
        assertEquals("sandi-dari-impor", a2.entries()!![0].password)
        assertEquals(3, a2.entries()!!.size)
    }

    @Test fun keepBothMenyimpanDuaDenganIdUnik() {
        val a = vaultA()
        isiBank(a)
        val lama = a.entries()!!
        val masuk = lama[0].copy(password = "versi-impor")
        val r = done(a.importEntries(listOf(masuk), default = Resolution.KeepBoth))
        assertEquals(1, r.keptBoth)
        val now = a.entries()!!
        assertEquals(4, now.size)
        assertEquals(4, now.map { it.id }.toSet().size)
        assertTrue(now.all { it.problem() == null })
        assertEquals(listOf("rahasia-1", "versi-impor"), now.filter { it.title == "Bank" }.map { it.password })
    }

    @Test fun imporUlangBerkasYangSamaTidakMenggandakan() {
        val a = vaultA()
        isiBank(a)
        val f = (a.export(sandiEkspor) as Vault.ExportResult.Ok).file
        val sebelum = dirA.bytes()
        val r = done(a.importEntries(bukaEkspor(f), default = Resolution.KeepBoth))
        assertEquals(3, r.identical)
        assertEquals(0, r.added + r.keptBoth)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
    }

    @Test fun entriYangDihapusKembaliDariEksporSisanyaDilewati() {
        val a = vaultA()
        isiBank(a)
        val f = (a.export(sandiEkspor) as Vault.ExportResult.Ok).file
        val hapus = a.entries()!![1]
        a.delete(hapus.id)
        val r = done(a.importEntries(bukaEkspor(f)))
        assertEquals(1, r.added)
        assertEquals(2, r.identical)
        assertEquals(3, a.entries()!!.size)
        assertTrue(a.entries()!!.any { it.id == hapus.id })
    }

    @Test fun entriTidakSahDitolakDanVaultTidakBerubah() {
        val a = vaultA()
        isiBank(a)
        val lama = a.entries()
        val sebelum = dirA.bytes()
        val buruk = VaultEntry("c".repeat(32), "Buruk", "http://tidak-https.example", "u", "p", "", 1L, 1L)
        val baik = VaultEntry("d".repeat(32), "Baik", "https://baik.example", "u", "p", "", 1L, 1L)
        assertTrue(a.importEntries(listOf(baik, buruk)) is Vault.ImportResult.Invalid)
        assertEquals(lama, a.entries())
        assertTrue(sebelum.contentEquals(dirA.bytes()))
    }

    @Test fun idGandaDiMasukanDitolak() {
        val a = vaultA()
        val e = VaultEntry("c".repeat(32), "A", "https://a.example", "u", "p", "", 1L, 1L)
        val r = a.importEntries(listOf(e, e.copy(origin = "https://b.example")))
        assertEquals("id entri ganda", (r as Vault.ImportResult.Invalid).reason)
        assertEquals(emptyList<VaultEntry>(), a.entries())
    }

    @Test fun kebanyakanEntriDitolakTanpaMengubahVault() {
        val a = vaultA()
        val terlalu = (0..VaultCodec.MAX_ENTRIES).map { VaultEntry("%032x".format(it), "T$it", null, "u", "p", "", 1L, 1L) }
        assertTrue(a.importEntries(terlalu) is Vault.ImportResult.TooMany)
        assertEquals(emptyList<VaultEntry>(), a.entries())
    }

    @Test fun hasilGabunganMelebihiBatasDitolakUtuh() {
        val a = vaultA()
        val penuh = (0 until VaultCodec.MAX_ENTRIES).map { VaultEntry("%032x".format(it), "T$it", null, "u", "p", "", 1L, 1L) }
        assertEquals(VaultCodec.MAX_ENTRIES, done(a.importEntries(penuh)).added)
        val sebelum = dirA.bytes()
        val satuLagi = VaultEntry("%032x".format(99_999), "Lebih", null, "u", "p", "", 1L, 1L)
        assertTrue(a.importEntries(listOf(satuLagi)) is Vault.ImportResult.TooMany)
        assertEquals(VaultCodec.MAX_ENTRIES, a.entries()!!.size)
        assertTrue(sebelum.contentEquals(dirA.bytes()))
    }

    @Test fun gagalTulisTidakMengubahMemoriDanBerkas() {
        val gagal = object : VaultStore(dirA) {
            var rusak = false
            override fun write(bytes: ByteArray): Boolean {
                if (rusak) throw IOException("disk penuh")
                return super.write(bytes)
            }
        }
        val a = bikin(dirA, gagal)
        a.create(masterA)
        isiBank(a)
        val lama = a.entries()
        val sebelum = dirA.bytes()
        gagal.rusak = true
        val baru = VaultEntry("e".repeat(32), "Baru", "https://baru.example", "u", "p", "", 1L, 1L)
        assertTrue(a.importEntries(listOf(baru)) is Vault.ImportResult.WriteFailed)
        assertEquals(lama, a.entries())
        assertTrue(sebelum.contentEquals(dirA.bytes()))
    }

    @Test fun satuSimpanUntukSeluruhImporMassal() {
        var tulis = 0
        val hitung = object : VaultStore(dirA) {
            override fun write(bytes: ByteArray): Boolean {
                tulis++
                return super.write(bytes)
            }
        }
        val a = bikin(dirA, hitung)
        a.create(masterA) // 1 tulis
        val masuk = (0 until 50).map { VaultEntry("%032x".format(it), "T$it", "https://s$it.example", "u", "p", "", 1L, 1L) }
        assertEquals(50, done(a.importEntries(masuk)).added)
        assertEquals(2, tulis)
    }

    @Test fun berkasEksporLamaTetapTerbukaSesudahVaultBerubah() {
        // ekspor adalah potret: perubahan vault sesudahnya tidak mengubah isi berkas
        val a = vaultA()
        isiBank(a)
        val f = (a.export(sandiEkspor) as Vault.ExportResult.Ok).file
        saved(a.add("Tambahan", "https://tambah.example", "x", "y", ""))
        assertEquals(3, bukaEkspor(f).size)
        assertNotNull(a.entries()!!.firstOrNull { it.title == "Tambahan" })
    }
}
