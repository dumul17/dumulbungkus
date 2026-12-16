package app.dumulbungkus.browser

import android.os.SystemClock
import android.webkit.WebView

/**
 * v0.36.240/v0.36.243: watchdog skeleton beranda FB (v0.36.245: dipindah dari [BrowserActivity]). Balik ke beranda (SPA,
 * Kembali, resume, parkir, tab ditahan) bisa meninggalkan placeholder loading yang fetch feed-nya tidak pernah dilanjutkan
 * SPA-nya. Probe berkala (pertama +8 dtk, lalu tiap 6 dtk) sampai feed terlihat atau jatah [FbSkeleton.MAX_TICKS] habis.
 * Dua probe berturut nyangkut = muat segar. Anti-loop: maks [FbSkeleton.MAX_FIRES] muat segar per tab+alamat; jatah
 * kembali sesudah feed terlihat atau [FbSkeleton.RESET_MS] tanpa muat segar. Status tiap probe masuk laporan Diagnosa.
 */
internal class FbHomeWatch(private val host: Host) {
    interface Host {
        /** Halaman awal/beranda app sedang menutupi web. */
        fun covered(): Boolean
        /** [w] masih WebView yang tampil dan Activity-nya hidup. */
        fun current(w: WebView): Boolean
        fun tab(): BrowserStore.Tab
        fun probe(w: WebView, act: (String) -> Unit)
        fun loadFresh(w: WebView)
    }

    private var seq = 0
    private var armedUrl: String? = null
    private var firedTab: BrowserStore.Tab? = null
    private var firedUrl: String? = null
    private var firedAt = 0L
    private var fires = 0

    fun cancel() {
        seq++
        armedUrl = null
    }

    fun arm(w: WebView) {
        val u = w.url.orEmpty()
        if (!UrlSuggest.isFbHome(u) || host.covered()) { cancel(); return }
        if (armedUrl == u) return // sudah terpasang untuk alamat ini; jangan undur terus oleh update riwayat SPA
        armedUrl = u
        val mine = ++seq
        var prev: String? = null
        var ticks = 0
        fun alive() = mine == seq && host.current(w) && !host.covered() && UrlSuggest.isFbHome(w.url)
        fun tick(delay: Long) {
            w.postDelayed({
                if (!alive()) return@postDelayed
                host.probe(w) { st ->
                    if (!alive()) return@probe
                    FbSkeleton.note("probe ${++ticks}: $st")
                    if (st.startsWith("feed:")) {
                        firedTab = null; firedUrl = null; fires = 0; armedUrl = null
                        return@probe
                    }
                    if (FbSkeleton.stuck(prev, st)) {
                        val now = SystemClock.elapsedRealtime()
                        if (firedTab !== host.tab() || firedUrl != w.url || now - firedAt > FbSkeleton.RESET_MS) fires = 0
                        if (fires < FbSkeleton.MAX_FIRES) {
                            fires++
                            FbSkeleton.note("muat segar ke-$fires")
                            firedTab = host.tab(); firedUrl = w.url; firedAt = now
                            armedUrl = null
                            host.loadFresh(w)
                            arm(w) // jadwalkan lagi: hasil muat segar juga bisa nyangkut
                            return@probe
                        }
                    }
                    prev = st
                    if (ticks < FbSkeleton.MAX_TICKS) tick(6_000) else armedUrl = null
                }
            }, delay)
        }
        tick(8_000)
    }
}
