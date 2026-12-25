package app.dumulbungkus.browser.page

import app.dumulbungkus.browser.shell.FbSkeleton
import app.dumulbungkus.browser.shell.UrlSuggest

/**
 * v0.36.240/v0.36.243: watchdog skeleton beranda FB (v0.36.245: dipindah dari [BrowserActivity]). Balik ke beranda (SPA,
 * Kembali, resume, parkir, tab ditahan) bisa meninggalkan placeholder loading yang fetch feed-nya tidak pernah dilanjutkan
 * SPA-nya. Probe berkala (pertama +8 dtk, lalu tiap 6 dtk) sampai feed terlihat atau jatah [FbSkeleton.MAX_TICKS] habis.
 * Dua probe berturut nyangkut = muat segar. Anti-loop: maks [FbSkeleton.MAX_FIRES] muat segar per tab+alamat; jatah
 * kembali sesudah feed terlihat atau [FbSkeleton.RESET_MS] tanpa muat segar. Status tiap probe masuk laporan Diagnosa.
 * v0.36.615: probe "overlay"/"active" (dialog foto/komentar terlihat, user berinteraksi) menunda tanpa
 * menghabiskan jatah tick dan tanpa menghitung nyangkut, dibatasi [FbSkeleton.MAX_DEFERS] kali; sesudah
 * overlay ditutup, beranda yang sungguhan thin/skeleton tetap harus dua probe berturut sebelum muat segar.
 *
 * v0.36.368: generik [W] + jam/penunda lewat [Host] supaya bisa diuji di JVM. Perbaikan: rantai probe yang mati karena
 * ditutup Beranda/WebView bukan yang tampil/alamat pindah dulu meninggalkan [armedUrl] basi, jadi arm() berikutnya untuk
 * alamat yang sama langsung return dan watchdog mati sampai alamat berubah (Beranda lalu Kembali = skeleton tak dijaga).
 * Sekarang rantai yang mati melepas [armedUrl]-nya sendiri, dan Kembali dari Beranda memasang ulang.
 */
internal class FbHomeWatch<W : Any>(private val host: Host<W>) {
    interface Host<W> {
        /** Halaman awal/beranda app sedang menutupi web. */
        fun covered(): Boolean
        /** [w] masih WebView yang tampil dan Activity-nya hidup. */
        fun current(w: W): Boolean
        /** Identitas tab aktif (dibandingkan dengan ===). */
        fun tab(): Any
        fun url(w: W): String?
        fun probe(w: W, act: (String) -> Unit)
        fun loadFresh(w: W)
        /** Jalankan [block] sesudah [delayMs] di thread utama. */
        fun later(w: W, delayMs: Long, block: () -> Unit)
        fun now(): Long
    }

    private var seq = 0
    private var armedUrl: String? = null
    private var firedTab: Any? = null
    private var firedUrl: String? = null
    private var firedAt = 0L
    private var fires = 0

    fun cancel() {
        seq++
        armedUrl = null
    }

    fun arm(w: W) {
        val u = host.url(w).orEmpty()
        if (!UrlSuggest.isFbHome(u) || host.covered()) { cancel(); return }
        if (armedUrl == u) return // sudah terpasang untuk alamat ini; jangan undur terus oleh update riwayat SPA
        armedUrl = u
        val mine = ++seq
        var prev: String? = null
        var ticks = 0
        var defers = 0
        fun alive() = mine == seq && host.current(w) && !host.covered() && UrlSuggest.isFbHome(host.url(w))
        /** Rantai ini mati: lepas penanda alamat kalau masih milik kita, supaya arm() berikutnya tidak return sia-sia. */
        fun die() { if (mine == seq) armedUrl = null }
        fun tick(delay: Long) {
            host.later(w, delay) {
                if (!alive()) { die(); return@later }
                host.probe(w) { st ->
                    if (!alive()) { die(); return@probe }
                    if (st == "overlay" || st == "active") {
                        prev = null
                        if (defers < FbSkeleton.MAX_DEFERS) {
                            FbSkeleton.note("tunda ${++defers}: $st")
                            tick(6_000)
                        } else armedUrl = null
                        return@probe
                    }
                    FbSkeleton.note("probe ${++ticks}: $st")
                    if (st.startsWith("feed:")) {
                        firedTab = null; firedUrl = null; fires = 0; armedUrl = null
                        return@probe
                    }
                    if (FbSkeleton.stuck(prev, st)) {
                        val now = host.now()
                        if (firedTab !== host.tab() || firedUrl != host.url(w) || now - firedAt > FbSkeleton.RESET_MS) fires = 0
                        if (fires < FbSkeleton.MAX_FIRES) {
                            fires++
                            FbSkeleton.note("muat segar ke-$fires")
                            firedTab = host.tab(); firedUrl = host.url(w); firedAt = now
                            armedUrl = null
                            host.loadFresh(w)
                            arm(w) // jadwalkan lagi: hasil muat segar juga bisa nyangkut
                            return@probe
                        }
                    }
                    prev = st
                    if (ticks < FbSkeleton.MAX_TICKS) tick(6_000) else armedUrl = null
                }
            }
        }
        tick(8_000)
    }
}
