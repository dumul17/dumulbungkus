package app.dumulbungkus.download

import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.ResumeRequest

/**
 * v0.35.50 (ResumeJob): bahan satu Lanjutkan yang dikerjakan lepas dari Cek dan centangan Beranda. [link] dan [title]
 * adalah milik catatan yang dilanjutkan (bukan isi kolom Beranda), [info] hanya berisi file catatan yang masih ada di
 * link (sama bentuknya dengan `MainViewModel.selectedInfo`). Disimpan sementara di `MainViewModel.resumeCtx` dari
 * titik keputusan user (Lanjutkan atau Pilih folder lain, Lanjutkan zip) sampai unduhan masuk antrean.
 */
class ResumeCtx(
    val link: String,
    val info: ShareInfo,
    val title: String,
    /** v0.36.655: identitas beku satu unduhan; true = asal Grab penyamaran, tidak dicatat permanen. */
    val incognito: Boolean = false,
    /** v0.36.750: true hanya dari titik Lanjutkan/coba ulang eksplisit; unduhan baru juga memakai ResumeCtx. */
    val lanjutan: Boolean = false,
)

/**
 * Keadaan panel proses Lanjutkan (`MainViewModel.resumeUi`). Null = tidak ada. Selama tidak null, panel modal tampil
 * di tab mana pun dan memblokir ketukan; hanya Batal (atau tombol di panel gagal) yang menutupnya.
 */
sealed interface ResumeUi {
    val req: ResumeRequest

    /** Cek link catatan berjalan. [sizing]: tahap mengukur ukuran file yang belum diketahui (folder Drive). */
    class Checking(override val req: ResumeRequest, val sizing: Boolean = false) : ResumeUi

    /** Hasil Cek sudah ada; layar induk meneruskannya ([DownloadFlow.onResumeChecked]). */
    class Checked(override val req: ResumeRequest, val info: ShareInfo) : ResumeUi

    /** Ringkasan folder sedang dihitung (2-3 detik di share besar); layar induk menghitungnya, aman diulang. */
    class CheckingFolder(override val req: ResumeRequest, val ctx: ResumeCtx) : ResumeUi

    /**
     * v0.35.65: sumber minta verifikasi dan WebView tanpa jendela ([HeadlessFetch]) gagal: layar web dibuka dari sini
     * (efek di ComposeHostActivity, sekali per instance). Hasilnya jadi [Checked]; ditutup tanpa hasil jadi [Failed].
     */
    class Web(override val req: ResumeRequest, val message: String, val detail: String?) : ResumeUi

    /** Cek gagal. [verify]: sumber minta verifikasi (butuh halaman web, yang untuk sementara hanya ada di Beranda). */
    class Failed(
        override val req: ResumeRequest,
        val message: String,
        val detail: String?,
        val verify: Boolean,
        /** v0.35.66: sesi login bermasalah (tanpa link unduhan): panel menawarkan Login ulang. */
        val relogin: Boolean = false,
    ) : ResumeUi
}

object ResumeJob {
    /** [ctx] null kalau tidak satu pun file catatan ada di hasil Cek ([hit] = 0). [wanted]: jumlah file di catatan. */
    class Selection(val ctx: ResumeCtx?, val hit: Int, val wanted: Int)

    /** Pilih file catatan [session] dari hasil Cek [info] (seluruh share). Murni: tidak menyentuh state Beranda. */
    fun select(info: ShareInfo, session: DlSession): Selection {
        val wanted = session.paths
        val known = info.files.mapTo(HashSet()) { it.path }
        val hit = wanted.count { it in known }
        if (hit == 0) return Selection(null, 0, wanted.size)
        val keep = wanted.toHashSet()
        val files = info.files.filter { it.path in keep }
        val sel = info.copy(files = files, all = info.all ?: info.files)
        return Selection(ResumeCtx(session.link, sel, info.title, lanjutan = true), hit, wanted.size)
    }
}
