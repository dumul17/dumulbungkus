package app.dumulbungkus

import app.dumulbungkus.browser.page.FbHomeWatch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.368: rantai probe watchdog skeleton beranda FB dikunci di JVM (penunda/jam/probe palsu). Regresi utama: rantai yang
 * mati karena Beranda menutupi tidak boleh meninggalkan penanda alamat basi yang membuat arm() berikutnya return sia-sia.
 */
class FbHomeWatchChainTest {
    private class Fake : FbHomeWatch.Host<String> {
        var covered = false
        var web = "w"
        var url: String? = "https://m.facebook.com/"
        val tab = Any()
        var now = 0L
        val timers = ArrayList<Pair<Long, () -> Unit>>()
        val answers = ArrayDeque<String>()
        var fresh = 0
        override fun covered() = covered
        override fun current(w: String) = w == web
        override fun tab(): Any = tab
        override fun url(w: String) = url
        override fun probe(w: String, act: (String) -> Unit) = act(answers.removeFirstOrNull() ?: "ok")
        override fun loadFresh(w: String) { fresh++ }
        override fun later(w: String, delayMs: Long, block: () -> Unit) { timers.add(delayMs to block) }
        override fun now() = now

        /** Jalankan penunda terdepan; false kalau tidak ada. */
        fun fire(): Boolean {
            val t = timers.removeFirstOrNull() ?: return false
            now += t.first
            t.second()
            return true
        }
    }

    private val host = Fake()
    private val watch = FbHomeWatch(host)

    @Test fun skeletonNyangkutMuatSegarLaluDijadwalLagi() {
        host.answers.addAll(listOf("skeleton:100", "skeleton:100"))
        watch.arm("w")
        assertEquals(8_000L, host.timers.single().first)
        host.fire() // probe 1: belum nyangkut (belum ada pembanding)
        assertEquals(0, host.fresh)
        assertEquals(6_000L, host.timers.single().first)
        host.fire() // probe 2: sama persis = nyangkut
        assertEquals(1, host.fresh)
        assertEquals(8_000L, host.timers.single().first) // arm ulang sesudah muat segar
    }

    @Test fun feedTerlihatMenghentikanRantai() {
        host.answers.add("feed:900")
        watch.arm("w")
        host.fire()
        assertTrue(host.timers.isEmpty())
        assertEquals(0, host.fresh)
    }

    @Test fun berandaMenutupiMelepasPenandaSupayaArmBerikutnyaJalan() {
        watch.arm("w")
        host.covered = true // user ketuk Beranda sebelum probe pertama
        host.fire()
        assertTrue(host.timers.isEmpty()) // rantai mati
        host.covered = false // Kembali dari Beranda: alamat sama
        watch.arm("w")
        assertEquals(1, host.timers.size) // dulu return sia-sia karena penanda basi
    }

    @Test fun alamatPindahKeRuteLainMelepasPenanda() {
        watch.arm("w")
        host.url = "https://m.facebook.com/watch/" // pindah tanpa lewat arm()
        host.fire()
        assertTrue(host.timers.isEmpty())
        host.url = "https://m.facebook.com/"
        watch.arm("w")
        assertEquals(1, host.timers.size)
    }

    @Test fun armDuaKaliUntukAlamatSamaTidakMenggandakanRantai() {
        watch.arm("w")
        watch.arm("w")
        assertEquals(1, host.timers.size)
    }

    @Test fun cancelMembatalkanRantaiLama() {
        host.answers.addAll(listOf("skeleton:100", "skeleton:100"))
        watch.arm("w")
        watch.cancel()
        host.fire()
        assertEquals(0, host.fresh)
        assertTrue(host.timers.isEmpty())
    }

    /** v0.36.615: overlay foto/komentar di atas beranda thin tidak boleh dimuat segar; sesudah ditutup, thin sungguhan tetap dua probe. */
    @Test fun overlayMenundaTanpaMenghitungNyangkut() {
        host.answers.addAll(listOf("thin:154", "overlay", "thin:154", "thin:154"))
        watch.arm("w")
        host.fire() // thin pertama
        host.fire() // overlay: tunda, pembanding dibuang
        assertEquals(0, host.fresh)
        host.fire() // thin lagi sesudah overlay tutup: baru pembanding
        assertEquals(0, host.fresh)
        host.fire() // thin kedua berturut: nyangkut sungguhan
        assertEquals(1, host.fresh)
    }

    /** v0.36.615: user aktif (fokus/seleksi/gulir jauh) sama-sama menunda, bukan nyangkut. */
    @Test fun aktifMenundaTanpaMenghitungNyangkut() {
        host.answers.addAll(listOf("skeleton:100", "active", "skeleton:100"))
        watch.arm("w")
        host.fire(); host.fire(); host.fire()
        assertEquals(0, host.fresh)
        assertEquals(1, host.timers.size) // rantai masih hidup menunggu probe berikutnya
    }

    /** v0.36.615: overlay lama tidak menghabiskan jatah tick; sesudah ditutup ke beranda nyangkut, watchdog masih hidup. */
    @Test fun overlayLamaTidakMenghabiskanJatahTick() {
        repeat(15) { host.answers.add("overlay") }
        host.answers.addAll(listOf("thin:154", "thin:154"))
        watch.arm("w")
        var guard = 0
        while (host.fire() && guard++ < 100) Unit
        assertEquals(1, host.fresh)
    }

    /** v0.36.615: tunda overlay dibatasi; rantai tidak hidup selamanya, dan tidak pernah muat segar karenanya. */
    @Test fun tundaOverlayDibatasi() {
        repeat(80) { host.answers.add("overlay") }
        watch.arm("w")
        var guard = 0
        while (host.fire() && guard++ < 100) Unit
        assertEquals(0, host.fresh)
        assertTrue(host.timers.isEmpty())
        assertTrue(guard <= 52)
    }

    /** v0.36.615 r2: bukti overlay/media di probe JS tidak boleh melonggar diam-diam (banner strip, gambar gagal, induk opacity:0). */
    @Test fun probeMenolakBuktiOverlayDanMediaPalsu() {
        val s = AkarSumber.berkas("browser/page/PageGuards.kt").readText()
        assertTrue("strip dialog <160px jadi overlay lagi", "getBoundingClientRect().height>=160" in s)
        assertTrue("gambar gagal muat jadi bukti sehat lagi", "e.complete&&e.naturalWidth>0&&e.naturalHeight>0" in s)
        assertTrue("video belum termuat jadi bukti sehat lagi", "e.readyState>=2&&e.videoWidth>0&&e.videoHeight>0" in s)
        assertTrue("opacity leluhur tidak dicek lagi", "for(var n=e;n;n=n.parentElement)" in s && "+cs.opacity>0.01" in s)
    }

    @Test fun jatahMuatSegarDuaKaliLaluBerhenti() {
        repeat(30) { host.answers.add("skeleton:100") }
        watch.arm("w")
        var guard = 0
        while (host.fire() && guard++ < 100) Unit
        assertEquals(2, host.fresh)
    }
}
