package app.dumulbungkus.storage

import android.content.Context
import android.content.res.Configuration
import app.dumulbungkus.core.ActivePalette
import app.dumulbungkus.core.TemaMode
import app.dumulbungkus.core.ThemeJson
import app.dumulbungkus.core.ThemePalette
import app.dumulbungkus.core.paletBawaan

/**
 * v0.36.476 (tema ekspor-impor, patch 3): satu-satunya penulis [ActivePalette.current] dan pemilik tema tersimpan. Dulu (475) ini milik
 * `ui.TemaAktif`, tapi browser dan layar login (arah package: tidak boleh memanggil ui) juga harus membaca tema tersimpan kalau merekalah
 * layar pertama yang dibuka di proses baru. Storage boleh dipanggil dari semua (ui, browser, extract) dan sudah memegang [Prefs].
 *
 * - [muat]: baca penyimpanan sekali per proses, lalu SELARASKAN palet dengan mode+sistem sekarang tiap dipanggil dari pintu masuk.
 *   Pemisahan itu penting (v0.36.477): ganti mode malam/siang sistem membuat activity dibuat ulang tapi proses dan objek ini tetap hidup,
 *   jadi penyelarasan tidak boleh ikut terhalang baca-sekali. Tema tersimpan yang rusak dibuang dan app jatuh ke bawaan; app tidak
 *   pernah gagal start karena tema.
 * - Resolusi: tema kustom tersimpan > mode ([TemaMode], kunci `tema_mode` hanya di [Prefs]). Penyelarasan tidak menyentuh tema kustom.
 * - [terapkan] / [kembaliKeBawaan] / [setMode]: simpan ke [Prefs] lalu isi [ActivePalette]. `ui.TemaAktif` membungkusnya jadi state Compose.
 */
object TemaStore {
    private var dimuat = false
    private var kustom: ThemePalette? = null

    @Volatile
    var nama: String = ""
        private set

    @Volatile
    var mode: TemaMode = TemaMode.SISTEM
        private set

    /** Ada tema kustom yang menang atas mode (v0.36.477: "bawaan" = tidak ada kustom, bukan identitas palet gelap). */
    val adaKustom: Boolean get() = kustom != null

    @Synchronized
    fun muat(ctx: Context) {
        if (!dimuat) {
            dimuat = true
            mode = runCatching { TemaMode.valueOf(Prefs.temaMode(ctx) ?: "") }.getOrDefault(TemaMode.SISTEM)
            val json = Prefs.temaJson(ctx)
            if (json != null) {
                when (val h = ThemeJson.parse(json)) {
                    is ThemeJson.Hasil.Ok -> {
                        kustom = h.palet
                        nama = h.nama.ifEmpty { Prefs.temaNama(ctx) }
                    }
                    is ThemeJson.Hasil.Gagal -> Prefs.hapusTema(ctx)
                }
            }
        }
        selaraskan(ctx)
    }

    /** Pasang palet hasil resolusi kustom > mode; hanya menulis kalau identitasnya berubah. */
    @Synchronized
    private fun selaraskan(ctx: Context) {
        val sistemGelap = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val palet = kustom ?: paletBawaan(mode, sistemGelap)
        if (ActivePalette.current !== palet) ActivePalette.current = palet
        if (kustom == null) nama = ""
    }

    /**
     * v0.36.478: konteks activity View (browser/login) yang uiMode-nya mengikuti terang/gelap palet AKTIF, bukan sistem.
     * Sebab navbar pucat 477: latar bar dari palet aktif (terang paksa), tapi tinta ikon/teks dan panel/dialog Material membaca
     * tema XML `values-night` sistem (tinta nyaris putih di atas bar terang). Dengan uiMode diselaraskan, XML values/values-night
     * (netral terang/gelap) sepakat dengan palet; hue kustom tetap tidak masuk XML (batas jujur, panel netral sekelas terangnya).
     * [muat] dipanggil dengan konteks ASLI dulu supaya mode SISTEM membaca sistem yang sebenarnya sebelum uiMode dibalik.
     */
    fun konteksIkutPalet(base: Context): Context {
        muat(base)
        val cfg = Configuration(base.resources.configuration)
        val malam = if (ActivePalette.current.terang) Configuration.UI_MODE_NIGHT_NO else Configuration.UI_MODE_NIGHT_YES
        if ((cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK) == malam) return base
        cfg.uiMode = (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or malam
        return base.createConfigurationContext(cfg)
    }

    /**
     * v0.36.760: panel View (browser, login) membaca warna dari atribut tema XML, bukan dari [ActivePalette], jadi aksen stok bonus
     * tidak ikut. Atribut tidak bisa diisi nilai lepas saat jalan, jadi stok OG 447 memakai overlay XML di modul app;
     * activity memasangnya di onCreate sebelum View dibuat.
     */
    val stokOg447: Boolean get() = ActivePalette.current == ThemePalette.Og447

    /** Pakai [palet] bernama [nama] (dibersihkan) dan simpan; menang atas mode sampai kembali ke bawaan. */
    @Synchronized
    fun terapkan(ctx: Context, nama: String, palet: ThemePalette) {
        dimuat = true
        val bersih = ThemeJson.bersihkanNama(nama)
        Prefs.setTema(ctx, ThemeJson.serialize(bersih, palet), bersih)
        kustom = palet
        this.nama = bersih
        selaraskan(ctx)
    }

    /** Hapus tema kustom; kembali ke palet mode yang dipilih (bukan memaksa gelap). */
    @Synchronized
    fun kembaliKeBawaan(ctx: Context) {
        dimuat = true
        Prefs.hapusTema(ctx)
        kustom = null
        selaraskan(ctx)
    }

    /** Ganti mode bawaan; berlaku langsung bila tidak ada tema kustom, tersimpan untuk nanti bila ada. */
    @Synchronized
    fun setMode(ctx: Context, mode: TemaMode) {
        dimuat = true
        this.mode = mode
        Prefs.setTemaMode(ctx, mode.name)
        selaraskan(ctx)
    }
}
