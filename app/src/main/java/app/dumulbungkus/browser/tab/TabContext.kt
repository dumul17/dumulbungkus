package app.dumulbungkus.browser.tab

import app.dumulbungkus.browser.tools.KonteksBasi

/**
 * v0.36.668 (batch refactor 5): fondasi konteks tab untuk aksi keluar tab. Pintu yang sudah
 * menerimanya: Grab, lihat sumber, Hapus data, daftar Temuan, Tandai iklan — menggantikan
 * lambda `incognito: () -> Boolean` masing-masing dengan satu bentuk tangkapan mode + generasi
 * sesi penyamaran. Kapan konteksnya ditangkap tetap seperti sebelumnya per pintu (Grab saat
 * diketuk, daftar Temuan saat dibuka, Hapus data saat dialog dibuka (v0.36.682), panel tahan-link saat tahan lama (v0.36.682), Tandai iklan saat layar
 * diketuk); bookmark dan pintasan belum menyentuhnya. Perilaku tidak berubah.
 *
 * Keputusan gerbang per aksi (peringatan/persetujuan/biarkan untuk bookmark, pintasan, saran,
 * terjemah dari penyamaran) belum diambil Dumul; batch ini fondasinya saja.
 */
internal data class TabContext(val incognito: Boolean, val gen: Int) {

    /** Delegasi ke [KonteksBasi.sesiSegar], bukan salinan logikanya; belum ada pemakai produksi, disiapkan untuk gerbang batch berikutnya. */
    fun sesiSegar(genKini: Int): Boolean = KonteksBasi.sesiSegar(incognito, gen, genKini)

    companion object {
        fun capture(tab: BrowserStore.Tab, gen: Int): TabContext = TabContext(tab.incognito, gen)
    }
}
