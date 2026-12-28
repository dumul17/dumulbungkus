package app.dumulbungkus.browser.page

import app.dumulbungkus.browser.tools.TapTarget

/**
 * v0.36.671 (batch refactor 8): satu gerbang keputusan link aplikasi untuk empat pemanggil yang dulu
 * menilai sendiri-sendiri — navigasi halaman utama ([NavGuard]), popup target=_blank
 * ([app.dumulbungkus.browser.shell.PopupWindows]), magnet diketik/ditempel user (BrowserActivity
 * goUser), dan panel tahan-lama magnet ([app.dumulbungkus.browser.shell.LinkPanel]).
 *
 * Gerbang ini hanya memutuskan; efek samping (membuka app, fallback https, spanduk Buka, toast,
 * catatan Diagnosa, pengawasan susulan) tetap milik pemanggil. Perbedaan bukti per pintu memang
 * nyata dan jadi parameter eksplisit ([Pintu]), bukan disamakan:
 * - [Pintu.NAVIGASI]: parse hanya bila ada gestur; dibuka hanya bila anchor yang diketuk aplikasi
 *   yang sama persis ([AppLink.sameAnchor]). Selain itu [Hasil.Bukan] — termasuk target yang
 *   ter-parse tapi buktinya kurang, supaya penyelamatan webFor/fallback pemanggil tetap jalan
 *   persis seperti sebelumnya.
 * - [Pintu.POPUP]: ketukan sudah dipastikan pemanggil saat popup lahir; parse selalu. Anchor sama
 *   = [Hasil.Buka], target tanpa bukti anchor sama = [Hasil.TolakSkrip] (fallback-nya urusan
 *   pemanggil, tidak jadi tab langsung), bukan link aplikasi = [Hasil.Bukan] (jalur http biasa).
 * - [Pintu.KETIK]: alamat pilihan user sendiri di kolom alamat; hanya magnet/torrent yang dilempar,
 *   tg: ketikan tetap dicari/dimuat seperti alamat biasa.
 * - [Pintu.TAHAN_LAMA]: href anchor yang ditahan lama; hanya magnet di anchor sungguhan yang
 *   ditawarkan panel torrent.
 *
 * Waktu hit-test tidak disamakan: pemanggil menangkap hit/anchorHref di titik yang sama seperti
 * sebelumnya lalu menyerahkannya ke sini.
 */
internal object AppLinkGate {
    enum class Pintu { NAVIGASI, POPUP, KETIK, TAHAN_LAMA }

    sealed interface Hasil {
        /** Bukan link aplikasi untuk pintu ini; pemanggil lanjut jalur biasanya. */
        object Bukan : Hasil

        /** Bukti cukup: lempar [target] ke aplikasi penerima. */
        class Buka(val target: AppLink.Target) : Hasil

        /** Link aplikasi dari skrip tanpa bukti anchor yang sama; jangan dibuka. */
        class TolakSkrip(val target: AppLink.Target) : Hasil
    }

    fun decide(pintu: Pintu, raw: String?, gesture: Boolean, hitType: Int?, anchorHref: String?): Hasil =
        when (pintu) {
            Pintu.NAVIGASI -> {
                val target = if (gesture) AppLink.parse(raw) else null
                if (target != null && hitType != null && AppLink.sameAnchor(hitType, anchorHref, target)) {
                    Hasil.Buka(target)
                } else {
                    Hasil.Bukan
                }
            }
            Pintu.POPUP -> {
                val target = AppLink.parse(raw) ?: return Hasil.Bukan
                if (hitType != null && AppLink.sameAnchor(hitType, anchorHref, target)) {
                    Hasil.Buka(target)
                } else {
                    Hasil.TolakSkrip(target)
                }
            }
            Pintu.KETIK -> {
                val target = AppLink.parse(raw?.trim())?.takeIf { it.torrent }
                if (target != null) Hasil.Buka(target) else Hasil.Bukan
            }
            Pintu.TAHAN_LAMA -> {
                val target = raw?.takeIf { hitType != null && TapTarget.isAnchor(hitType) }
                    ?.let { AppLink.parse(it) }?.takeIf { it.torrent }
                if (target != null) Hasil.Buka(target) else Hasil.Bukan
            }
        }
}
