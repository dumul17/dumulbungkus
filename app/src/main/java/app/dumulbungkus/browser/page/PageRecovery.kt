package app.dumulbungkus.browser.page

/**
 * v0.36.293: pemulihan halaman (pengawas restoreState, muat segar, muat ulang, cek dokumen kosong sesudah parkir) dipindah dari
 * [BrowserActivity], urutan langkahnya sama. [W] = WebView; dibuat generik supaya perilakunya bisa dites tanpa Android.
 */
internal class PageRecovery<W : Any>(private val host: Host<W>) {
    interface Host<W> {
        /** [w] WebView yang sedang tampil. */
        fun shown(w: W): Boolean

        /** [w] masih tampil dan Activity-nya hidup. */
        fun current(w: W): Boolean

        fun later(w: W, delayMs: Long, block: () -> Unit)

        fun probeEmpty(w: W, act: (Boolean) -> Unit)

        fun reload(w: W)

        fun tabUrl(): String

        /** Muat [url] dari nol; [back] jadi daftar Kembali tab, riwayat WebView dibersihkan sesudah selesai. */
        fun loadFresh(w: W, url: String, back: List<String>)

        fun armFbHome(w: W)
    }

    /** v0.36.98: false selama pemulihan dari restoreState belum selesai dimuat (lihat [armRestore]). */
    var done = true

    /** Daftar Kembali yang dipakai muat segar berikutnya. */
    var back: List<String> = emptyList()

    private var seq = 0

    /** User memuat alamat lain atau pindah tab: pengawas yang masih menunggu tidak berlaku. */
    fun cancel() {
        seq++
        done = true
    }

    /**
     * v0.36.98: jaring pengaman untuk tab beku yang dipulihkan lewat restoreState: kalau dalam [RESTORE_WATCH_MS] halamannya belum
     * selesai dimuat (putih kosong, tidak mau muat ulang), halaman dimuat dari alamatnya lagi ([freshLoad]).
     */
    fun armRestore(w: W, snap: List<String>) {
        val mine = ++seq
        done = false
        back = snap
        host.later(w, RESTORE_WATCH_MS) { if (mine == seq && !done && host.current(w)) freshLoad(w) }
    }

    /** Muat alamat tab aktif dari nol (tanpa riwayat hasil pulihan yang rusak). */
    fun freshLoad(w: W) {
        val u = host.tabUrl()
        seq++
        done = true
        if (!u.startsWith("http")) {
            host.reload(w)
            return
        }
        host.loadFresh(w, u, back)
    }

    /** v0.36.238: sesudah WebView titipan dipasang lagi, cek sekali isi dokumennya; kosong = muat segar dari alamat tab. */
    fun watchParked(w: W) {
        val mine = ++seq
        host.later(w, PARKED_CHECK_MS) { // beri SPA kesempatan remount dulu sesudah onResume
            if (mine == seq && host.current(w)) {
                host.probeEmpty(w) { empty -> if (empty && mine == seq && host.current(w)) freshLoad(w) }
            }
        }
        host.armFbHome(w) // v0.36.240: skeleton lolos cek kosong di atas, watchdog yang menangkapnya
    }

    /** Muat ulang: kalau halaman hasil pulihan belum utuh atau dokumennya kosong polos, muat dari nol (reload() di WebView seperti itu tidak berefek). */
    fun reload(w: W) {
        if (!host.shown(w)) {
            host.reload(w)
            return
        }
        if (!done) {
            freshLoad(w)
            return
        }
        // cek dulu sebelum reload: reload yang sudah jalan membuat readyState sibuk dan cek kosongnya tidak akan kena
        host.probeEmpty(w) { empty -> if (host.shown(w)) { if (empty) freshLoad(w) else host.reload(w) } }
    }

    companion object {
        const val RESTORE_WATCH_MS = 10_000L
        const val PARKED_CHECK_MS = 600L
    }
}
