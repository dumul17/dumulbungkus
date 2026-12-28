package app.dumulbungkus.browser.tools

/**
 * v0.36.670 (batch refactor 7): satu pengurutan vonis navigasi halaman utama untuk lima salinan lama —
 * GET tab aktif + fallback intent ([app.dumulbungkus.browser.page.NavGuard]), POST tab aktif
 * ([app.dumulbungkus.browser.page.PageEvents]), dan GET/POST tab latar ditahan (BrowserActivity
 * heldNav/heldStarted). Urutan BLOK-vs-bajak memang beda per jalur dan jadi parameter eksplisit
 * ([Urutan]), bukan disamakan: GET aktif BLOK dulu, POST/latar bajak dulu supaya penutupan tab asal
 * tetap jalan walau tujuan host iklan terdaftar, fallback tanpa BLOK (sudah dinilai pemanggil).
 *
 * Fungsi ini hanya mengurutkan: tiap cek adalah lambda malas yang dipanggil tepat sekali dalam
 * urutan [Urutan], berhenti di vonis pertama yang kena — cek berstate (bajak/rantai/susulan bisa
 * membuang catatan atau memperbarui hop) tidak pernah dievaluasi spekulatif atau diulang. Efek
 * samping (catatan Diagnosa, spanduk Buka, stopLoading/goBack, noteTahan, markAssessed) tetap
 * milik pemanggil yang menerjemahkan [Hasil]. Satu pengecualian urutan: [sebelumBajak] dipanggil
 * tepat sebelum cek bajak bila langkah itu tercapai (GET aktif/fallback: gestur bukan lompatan
 * server yang tidak ditahan TAHAN/pola = user mengambil alih tab, pengawasan bajak mati sebelum
 * dinilai); jalur lain membiarkannya kosong.
 */
internal object NavVerdict {
    enum class Hasil(val label: String) {
        BLOK("BLOK"),
        TAHAN("TAHAN"),
        POLA(AdShape.NAV_LABEL),
        BAJAK(TabHijack.LABEL),
        RANTAI(TabHijack.CHAIN_LABEL),
        SUSULAN(TahanSusulan.LABEL),
        LOLOS("ok"),
    }

    /** Urutan langkah per jalur; langkah yang tidak disebut tidak dinilai sama sekali. */
    enum class Urutan(val langkah: List<Hasil>) {
        /** GET tab aktif: BLOK, TAHAN, pola, bajak, rantai, susulan. */
        GET_AKTIF(listOf(Hasil.BLOK, Hasil.TAHAN, Hasil.POLA, Hasil.BAJAK, Hasil.RANTAI, Hasil.SUSULAN)),

        /** Fallback intent://: BLOK sudah dinilai pemanggil, sisanya urutan GET aktif. */
        FALLBACK(listOf(Hasil.TAHAN, Hasil.POLA, Hasil.BAJAK, Hasil.RANTAI, Hasil.SUSULAN)),

        /** POST tab aktif + GET/POST tab latar: bajak, rantai, susulan, BLOK, pola. Tanpa TAHAN. */
        BAJAK_DULU(listOf(Hasil.BAJAK, Hasil.RANTAI, Hasil.SUSULAN, Hasil.BLOK, Hasil.POLA)),
    }

    fun decide(
        urutan: Urutan,
        blok: () -> Boolean = { false },
        tahan: () -> Boolean = { false },
        pola: () -> Boolean = { false },
        bajak: () -> Boolean = { false },
        rantai: () -> Boolean = { false },
        susulan: () -> Boolean = { false },
        sebelumBajak: () -> Unit = {},
    ): Hasil {
        for (langkah in urutan.langkah) {
            if (langkah == Hasil.BAJAK) sebelumBajak()
            val kena = when (langkah) {
                Hasil.BLOK -> blok()
                Hasil.TAHAN -> tahan()
                Hasil.POLA -> pola()
                Hasil.BAJAK -> bajak()
                Hasil.RANTAI -> rantai()
                Hasil.SUSULAN -> susulan()
                Hasil.LOLOS -> false
            }
            if (kena) return langkah
        }
        return Hasil.LOLOS
    }
}
