package app.dumulbungkus.vault

import app.dumulbungkus.vault.VaultMerge.Resolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** v0.36.398 (password manager, batch 4 inti): gabung impor ([VaultMerge]) murni dan deterministik: pencocokan, bentrok, tiga resolusi, urutan, hitungan. */
class VaultMergeTest {
    private fun id(n: Int) = "%032x".format(n)

    private fun e(n: Int, title: String = "T$n", origin: String? = "https://s$n.example", user: String = "u$n", pass: String = "p$n", notes: String = "", c: Long = 1L, u: Long = 1L) =
        VaultEntry(id(n), title, origin, user, pass, notes, c, u)

    private var seq = 0x1000

    private fun gen(): () -> String {
        var n = seq
        return { id(n++) }
    }

    private fun merge(cur: List<VaultEntry>, inc: List<VaultEntry>, choices: Map<String, Resolution> = emptyMap(), default: Resolution = Resolution.KeepMine) =
        VaultMerge.merge(cur, inc, choices, default, gen())

    @Test fun semuaBaruDitambahkanBerurutan() {
        val cur = listOf(e(1))
        val inc = listOf(e(2), e(3))
        val m = merge(cur, inc)
        assertEquals(listOf(e(1), e(2), e(3)), m.entries)
        assertEquals(2, m.added)
        assertEquals(0, m.replaced + m.keptBoth + m.keptMine + m.identical)
    }

    @Test fun isiSamaDilewatiMeskiIdDanCapWaktuBeda() {
        val cur = listOf(e(1, c = 10, u = 20))
        val inc = listOf(e(1, c = 99, u = 99), e(7, origin = "https://s1.example", user = "u1", title = "T1", pass = "p1", c = 5, u = 5))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(2, p.identical.size)
        assertEquals(0, p.conflicts.size + p.fresh.size)
        val m = merge(cur, inc, default = Resolution.UseImport)
        assertEquals(cur, m.entries)
        assertEquals(2, m.identical)
    }

    @Test fun bentrokLewatOriginDanUsernameSama() {
        val cur = listOf(e(1, pass = "lama"))
        val inc = listOf(e(2, origin = "https://s1.example", user = "u1", pass = "baru"))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(1, p.conflicts.size)
        assertEquals("lama", p.conflicts[0].existing.password)
        assertEquals("baru", p.conflicts[0].incoming.password)
        assertEquals(0, p.fresh.size)
    }

    @Test fun bentrokLewatIdSamaMeskiUsernameBerubah() {
        val cur = listOf(e(1, user = "baru-diganti"))
        val inc = listOf(e(1, user = "u1"))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(1, p.conflicts.size)
        assertEquals("baru-diganti", p.conflicts[0].existing.username)
    }

    @Test fun usernameBedaAtauOriginBedaBukanBentrok() {
        val cur = listOf(e(1))
        val inc = listOf(e(2, origin = "https://s1.example", user = "lain"), e(3, origin = "https://sub.s1.example", user = "u1"), e(4, origin = "https://s1.example:8443", user = "u1"))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(3, p.fresh.size)
        assertEquals(0, p.conflicts.size)
    }

    @Test fun usernameDibedakanHurufBesarKecil() {
        val p = VaultMerge.plan(listOf(e(1, user = "Budi")), listOf(e(2, origin = "https://s1.example", user = "budi")))
        assertEquals(1, p.fresh.size)
    }

    @Test fun entriTanpaOriginTidakPernahBentrokLewatOrigin() {
        val cur = listOf(e(1, origin = null, user = "siti"))
        val inc = listOf(e(2, origin = null, user = "siti", pass = "beda"))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(1, p.fresh.size)
        assertEquals(0, p.conflicts.size)
        // tapi id yang sama tetap dikenali
        val p2 = VaultMerge.plan(cur, listOf(e(1, origin = null, user = "siti", pass = "beda")))
        assertEquals(1, p2.conflicts.size)
    }

    @Test fun bawaanKeepMineTidakMengubahApaPun() {
        val cur = listOf(e(1, pass = "lama"))
        val inc = listOf(e(2, origin = "https://s1.example", user = "u1", pass = "baru"))
        val m = merge(cur, inc)
        assertEquals(cur, m.entries)
        assertEquals(1, m.keptMine)
        assertEquals(0, m.added + m.replaced + m.keptBoth)
    }

    @Test fun useImportMenimpaDiTempatDenganIdLamaIsiBaru() {
        val cur = listOf(e(1), e(2, pass = "lama"), e(3))
        val imp = e(9, origin = "https://s2.example", user = "u2", pass = "baru", title = "Judul impor", notes = "n", c = 7, u = 8)
        val m = merge(cur, listOf(imp), default = Resolution.UseImport)
        assertEquals(listOf(id(1), id(2), id(3)), m.entries.map { it.id })
        assertEquals(imp.copy(id = id(2)), m.entries[1])
        assertEquals(1, m.replaced)
    }

    @Test fun keepBothMenambahSalinanDenganIdBaruDanMenjagaYangLama() {
        val cur = listOf(e(1, pass = "lama"))
        val inc = listOf(e(1, pass = "baru")) // id sama, isi beda
        val m = merge(cur, inc, default = Resolution.KeepBoth)
        assertEquals(2, m.entries.size)
        assertEquals(cur[0], m.entries[0])
        assertEquals("baru", m.entries[1].password)
        assertEquals(id(0x1000), m.entries[1].id)
        assertEquals(2, m.entries.map { it.id }.toSet().size)
        assertEquals(1, m.keptBoth)
    }

    @Test fun pilihanPerEntriMenggantikanBawaan() {
        val cur = listOf(e(1, pass = "a"), e(2, pass = "b"), e(3, pass = "c"))
        val inc = listOf(
            e(11, origin = "https://s1.example", user = "u1", pass = "A"),
            e(12, origin = "https://s2.example", user = "u2", pass = "B"),
            e(13, origin = "https://s3.example", user = "u3", pass = "C"),
        )
        val m = merge(cur, inc, mapOf(id(11) to Resolution.UseImport, id(13) to Resolution.KeepBoth), Resolution.KeepMine)
        assertEquals(listOf("A", "b", "c", "C"), m.entries.map { it.password })
        assertEquals(1, m.replaced)
        assertEquals(1, m.keptMine)
        assertEquals(1, m.keptBoth)
    }

    @Test fun duaEntriImporKeEntriLamaYangSamaTidakSalingMenghapus() {
        val cur = listOf(e(1, pass = "lama"))
        val inc = listOf(
            e(21, origin = "https://s1.example", user = "u1", pass = "impor-1"),
            e(22, origin = "https://s1.example", user = "u1", pass = "impor-2"),
        )
        val m = merge(cur, inc, default = Resolution.UseImport)
        assertEquals(listOf("impor-1", "impor-2"), m.entries.map { it.password })
        assertEquals(id(1), m.entries[0].id)
        assertEquals(1, m.replaced)
        assertEquals(1, m.keptBoth)
        assertEquals(2, m.entries.map { it.id }.toSet().size)
    }

    @Test fun urutanHasilEntriLamaLaluBaruDanSalinanMenurutBerkasImpor() {
        val cur = listOf(e(1), e(2, pass = "lama"))
        val inc = listOf(
            e(30), // baru
            e(2, pass = "baru"), // bentrok, KeepBoth
            e(31), // baru
        )
        val m = merge(cur, inc, default = Resolution.KeepBoth)
        assertEquals(listOf("T1", "T2", "T30", "T2", "T31"), m.entries.map { it.title })
        assertEquals(listOf("p1", "lama", "p30", "baru", "p31"), m.entries.map { it.password })
    }

    @Test fun hasilDeterministikUntukMasukanSama() {
        val cur = listOf(e(1, pass = "a"), e(2))
        val inc = listOf(e(1, pass = "b"), e(5), e(2))
        val a = VaultMerge.merge(cur, inc, emptyMap(), Resolution.KeepBoth, gen())
        val b = VaultMerge.merge(cur, inc, emptyMap(), Resolution.KeepBoth, gen())
        assertEquals(a.entries, b.entries)
        assertEquals(listOf(a.added, a.replaced, a.keptBoth, a.keptMine, a.identical), listOf(b.added, b.replaced, b.keptBoth, b.keptMine, b.identical))
    }

    @Test fun idBaruYangBentrokDilewatiSampaiUnik() {
        val cur = listOf(e(1, pass = "lama"))
        val inc = listOf(e(1, pass = "baru"))
        val urutan = ArrayDeque(listOf(id(1), id(1), id(0x77)))
        val m = VaultMerge.merge(cur, inc, emptyMap(), Resolution.KeepBoth) { urutan.removeFirst() }
        assertEquals(id(0x77), m.entries[1].id)
    }

    @Test fun pembuatIdMacetMelemparBukanMenggantung() {
        try {
            VaultMerge.merge(listOf(e(1, pass = "a")), listOf(e(1, pass = "b")), emptyMap(), Resolution.KeepBoth) { id(1) }
            fail("seharusnya melempar")
        } catch (ex: IllegalStateException) {
            // diharapkan
        }
    }

    @Test fun masukanTidakDiubahOlehMerge() {
        val cur = listOf(e(1, pass = "a"))
        val inc = listOf(e(1, pass = "b"), e(2))
        val curCopy = cur.toList()
        val incCopy = inc.toList()
        merge(cur, inc, default = Resolution.UseImport)
        assertEquals(curCopy, cur)
        assertEquals(incCopy, inc)
    }

    @Test fun rencanaMenghitungSetiapEntriImporTepatSekali() {
        val cur = listOf(e(1), e(2, pass = "lama"))
        val inc = listOf(e(1), e(2, pass = "baru"), e(3))
        val p = VaultMerge.plan(cur, inc)
        assertEquals(inc.size, p.fresh.size + p.identical.size + p.conflicts.size)
        assertTrue(p.fresh.single().id == id(3))
    }
}
