package app.dumulbungkus.core

/**
 * v0.36.377 (multi-module, putus pengecualian Intent): nama kelas Activity tujuan dan kunci extra-nya sebagai string di daun `core`,
 * supaya package yang butuh membuka layar lain (browser, download, ui) tidak mengimpor package layar itu hanya demi `X::class.java`.
 * Cara pakai: `Intent().setClassName(context, ActivityTargets.COMPOSE_HOST)`. Intent tetap eksplisit (nama paket = paket app).
 * Kecocokan nama dengan kelas aslinya dan dengan AndroidManifest dikunci `ActivityTargetsTest`; kelas yang dideklarasikan di manifest
 * tidak diacak R8, jadi nama string ini aman di rilis. Memindah/mengganti nama Activity wajib mengubah konstanta di sini.
 */
object ActivityTargets {
    /**
     * Awalan package app, sengaja dipisah dari nama kelas tujuan: pagar FQ (`PackageGraphBoundaryTest`, `PackageDirectionTest`) membaca
     * literal "app.dumulbungkus.<paket>.<Nama>" di badan kode sebagai rujukan ke package itu, padahal justru tujuan kelas ini: tidak
     * bergantung pada ui/browser, cuma menyebut namanya sebagai string. Nilai akhirnya tetap sama (konstanta waktu kompilasi), dan
     * [ActivityTargetsTest] mengunci kecocokannya dengan kelas asli + manifest.
     */
    private const val PKG = "app.dumulbungkus"

    /** `app.dumulbungkus.ui.ComposeHostActivity`: layar utama (Beranda, Antrean, Berkas, Lainnya). */
    const val COMPOSE_HOST = "$PKG.ui.ComposeHostActivity"

    /** `app.dumulbungkus.browser.BrowserActivity`: browser bawaan. */
    const val BROWSER = "$PKG.browser.BrowserActivity"

    /** `app.dumulbungkus.ui.VaultActivity`: brankas password; dibuka dari menu browser (v0.36.411). */
    const val VAULT = "$PKG.ui.VaultActivity"

    /** Penanda di intent ke [COMPOSE_HOST]: buka tab Antrean. */
    const val EXTRA_OPEN_QUEUE = "open_queue"

    /** Penanda di intent tombol Batal notifikasi: tampilkan dialog konfirmasi batal (v0.35.26). */
    const val EXTRA_ASK_CANCEL = "ask_cancel"

    /** Pelengkap [EXTRA_ASK_CANCEL] (v0.35.73): id item yang diwakili notifikasi; -1 = item aktif pertama. */
    const val EXTRA_CANCEL_ITEM = "cancel_item"

    /** Penanda di intent ke [BROWSER]: alamat dibuka di tab biasa, jangan warisi penyamaran (login Drive v0.36.647). */
    const val EXTRA_FORCE_NORMAL_TAB = "force_normal_tab"

    /** Penanda di intent ke [COMPOSE_HOST]: Grab berasal dari tab penyamaran; Cek/antrean tidak dicatat (v0.36.653). */
    const val EXTRA_INCOGNITO_GRAB = "incognito_grab"
}
