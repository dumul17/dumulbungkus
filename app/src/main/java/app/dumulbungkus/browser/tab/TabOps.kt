package app.dumulbungkus.browser.tab

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import app.dumulbungkus.R
import app.dumulbungkus.browser.StartRoute
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.browser.page.HeldWebs
import app.dumulbungkus.browser.shell.BrowserPanels
import app.dumulbungkus.browser.tools.PageHost
import app.dumulbungkus.browser.tools.PopupBorn
import app.dumulbungkus.browser.tools.TabRange

/**
 * v0.36.285: pengelolaan tab browser mini (buka, pindah, geser, tutup, urungkan, daftar tab) dipindah dari [BrowserActivity];
 * isinya tidak berubah. Daftar tab dan indeks aktif tetap di [BrowserStore]; WebView-nya (bekukan/buka/simpan) tetap milik
 * activity lewat [Host]. Keputusan angkanya ada di [TabPlan] (murni, dikunci test).
 */
internal class TabOps(private val a: AppCompatActivity, private val host: Host, private val heldWebs: HeldWebs) {
    interface Host {
        val web: android.webkit.WebView
        fun curTab(): BrowserStore.Tab
        fun freezeCurrent(keep: Boolean, hold: Boolean)
        fun openCurrent(url: String?)
        fun persistTabs()
        fun updateTabCount()
        fun syncTab()
        fun effectiveBack(t: BrowserStore.Tab): List<String>
        fun go(input: String)
        fun openIncognito()
        fun exitIncognito()

        /** v0.36.523: tab [gone] benar-benar ditutup; [goneWeb] WebView-nya saat ditutup (aktif atau ditahan), null kalau tidak ada. */
        fun tabClosed(gone: BrowserStore.Tab, goneWeb: android.webkit.WebView?)

        /** v0.36.567: tab penyamaran terakhir tertutup dan profilnya dihapus; sisa popup penyamaran ikut dilupakan. */
        fun incognitoWiped()
    }

    /**
     * [fromLink]: dibuka dari link di halaman (bukan tombol Tab baru), jadi Kembali di halaman pertamanya menutup tab ini.
     * v0.36.437: [popup] = lahir dari window.open / target=_blank ([PopupWindows]); penandanya dipasang di sini, sesudah cek penuh,
     * jadi tab penuh (alamat dimuat di tab yang sama) tidak pernah menempelkan penanda ke tab user.
     */
    fun newTab(url: String? = null, fromLink: Boolean = false, incognito: Boolean = host.curTab().incognito, popup: Boolean = false, forceNew: Boolean = false): Boolean {
        // v0.36.657 (M7): gerbang tengah semua pintu tab penyamaran (tombol, tahan-link, popup, popup ditahan,
        // link warisan mode, alamat luar warisan mode): tanpa profil terpisah ditolak, alamat tidak jatuh ke tab biasa
        if (incognito && !Incognito.supported()) {
            BrowserToast.makeText(a, a.getString(R.string.br_browser_incognito_unavailable), Toast.LENGTH_LONG).show()
            return false
        }
        // v0.36.647 r3: [forceNew] (login Drive) melewati batas tab: halaman user tidak ditimpa dan
        // login tidak mendarat di profil penyamaran hanya karena tab penuh
        if (!forceNew && BrowserStore.tabs.size >= BrowserStore.MAX_TABS) {
            // penuh: link tetap terbuka, di tab yang sama — kecuali modenya beda (v0.36.566):
            // popup penyamaran tidak boleh mendarat (dan masuk riwayat) di tab biasa, begitu juga sebaliknya
            // v0.36.567: false = tidak ada yang dibuka (penuh beda mode); pemanggil popup ditahan tidak boleh membuang alamatnya
            if (url != null && incognito == host.curTab().incognito) { host.go(url); return true }
            BrowserToast.makeText(a, a.getString(R.string.br_tabs_max, BrowserStore.MAX_TABS), Toast.LENGTH_SHORT).show()
            return false
        }
        val asal = host.curTab() // v0.36.657 r2: tab pembuka, dibaca sebelum dibekukan/diganti tab baru
        host.freezeCurrent(keep = true, hold = fromLink) // v0.36.98: tab pembuka ditahan hidup supaya Kembali ke sana instan
        val baru = BrowserStore.Tab().also {
            it.fromLink = fromLink
            it.incognito = incognito // tab baru dari tab penyamaran (tombol +, link) ikut penyamaran
            if (popup) it.popupBornAt = SystemClock.elapsedRealtime() // v0.36.437
        }
        BrowserStore.tabs.add(baru)
        BrowserStore.cur = BrowserStore.tabs.lastIndex
        host.openCurrent(url)
        // v0.36.657 r2: profil penyamaran bisa ditolak saat WebView dibuat walau MULTI_PROFILE didukung;
        // tab baru itu ditutup openCurrent dan mendarat di tab terakhir, jadi balik ke pembukanya dan
        // laporkan gagal supaya alamat popup ditahan tidak dibuang pemanggil
        val jadi = baru in BrowserStore.tabs
        if (!jadi) switchTab(BrowserStore.tabs.indexOf(asal))
        host.persistTabs()
        return jadi
    }

    /**
     * v0.36.437 (popup B): hop pertama tab popup yang baru lahir kena BLOK ([NavGuard]): tab kosongnya ditutup sendiri, balik ke tab pembuka.
     * Keputusannya di [PopupBorn.shouldClose]. Penanda dipakai sekali (dicabut di sini). Penutupan lewat Handler: callback WebView tab ini
     * masih di tumpukan dan [closeTab] mengganti WebView aktif; di dalam post semua pagar dinilai ulang. User sempat pindah tab: batal,
     * tab yang bukan aktif tidak dikejar. [onClosed] = diagnosa dan toast milik pemanggil, hanya jalan kalau tab benar tertutup.
     */
    fun closeBornPopup(view: android.webkit.WebView?, isRedirect: Boolean, hasGesture: Boolean, onClosed: () -> Unit) {
        val t = host.curTab()
        val born = t.popupBornAt
        val ok = PopupBorn.shouldClose(
            born != 0L, isRedirect, hasGesture, host.web.canGoBack(), t.base.isEmpty(),
            BrowserStore.tabs.size, view === host.web, SystemClock.elapsedRealtime() - born,
        )
        if (!ok) return
        t.popupBornAt = 0L
        Handler(Looper.getMainLooper()).post {
            if (a.isFinishing || a.isDestroyed) return@post
            val i = BrowserStore.cur
            val still = BrowserStore.tabs.getOrNull(i) === t
            if (!PopupBorn.shouldClose(true, isRedirect, hasGesture, still && host.web.canGoBack(), t.base.isEmpty(), BrowserStore.tabs.size, still, SystemClock.elapsedRealtime() - born)) return@post
            closeTab(i, undoable = false) // preseden: goBackOrLeave menutup tab fromLink
            onClosed()
        }
    }

    fun canSwipeTab(dir: Int): Boolean = TabRange.canMove(BrowserStore.cur, BrowserStore.tabs.size, dir)

    private var swipeToast: Toast? = null

    /** Pindah ke tab sebelah ([dir] 1 = berikutnya, -1 = sebelumnya). Di ujung tidak berputar. Dipanggil dari [SwipeBar]. */
    fun swipeTab(dir: Int) {
        val i = TabPlan.swipeTarget(BrowserStore.cur, dir, BrowserStore.tabs.size) ?: return
        switchTab(i)
        val t = host.curTab()
        swipeToast?.cancel() // geser beruntun: toast lama diganti, tidak antre
        swipeToast = BrowserToast.makeText(
            a,
            TabPlan.swipeLabel(i, BrowserStore.tabs.size, t.title, t.url, a.getString(R.string.br_browser_new_tab)),
            Toast.LENGTH_SHORT,
        ).also { it.show() }
    }

    fun switchTab(i: Int) {
        if (i == BrowserStore.cur || i !in BrowserStore.tabs.indices) return
        host.freezeCurrent(keep = true, hold = false)
        BrowserStore.cur = i
        host.openCurrent(null)
        host.persistTabs()
    }

    /**
     * Tutup tab [i]. Tab terakhir yang ditutup diganti satu tab baru (halaman awal). [undoable]: tab biasa yang punya halaman
     * dicatat di [BrowserStore.closed] supaya bisa diurungkan ([undoCloseTab]); tab penyamaran tidak pernah dicatat.
     */
    fun closeTab(i: Int, undoable: Boolean = true) {
        val tabs = BrowserStore.tabs
        if (i !in tabs.indices) return
        val gone = tabs[i]
        // v0.36.523: WebView tab yang ditutup ditangkap sebelum dibuang, buat membuang catatan pengawasan bajak tab asal
        val goneWeb = heldWebs.of(gone)?.web ?: if (i == BrowserStore.cur) host.web else null
        heldWebs.of(gone)?.let { heldWebs.drop(it) } // v0.36.98
        if (TabPlan.recordsUndo(undoable, gone.incognito, gone.url.isNotEmpty(), gone.state != null)) {
            if (i == BrowserStore.cur) {
                // WebView-nya sebentar lagi dibuang: simpan halaman dan riwayat Kembali/Maju-nya di tab dulu
                host.syncTab()
                gone.snap = host.effectiveBack(gone)
                val b = Bundle()
                host.web.saveState(b)
                gone.state = b
            }
            BrowserStore.closed.add(BrowserStore.Closed(i, gone, i == BrowserStore.cur))
            while (BrowserStore.closed.size > BrowserStore.MAX_CLOSED) BrowserStore.closed.removeAt(0)
        }
        if (i == BrowserStore.cur) {
            val wasLink = host.curTab().fromLink
            host.freezeCurrent(keep = false, hold = false)
            tabs.removeAt(i)
            if (tabs.isEmpty()) tabs.add(BrowserStore.Tab())
            // tab dari link: kembali ke tab di depannya (pembukanya); selain itu tab yang menggantikan posisinya
            BrowserStore.cur = TabPlan.curAfterCloseActive(i, wasLink, tabs.lastIndex)
            host.openCurrent(null)
        } else {
            tabs.removeAt(i)
            BrowserStore.cur = TabPlan.curAfterCloseOther(i, BrowserStore.cur)
            host.updateTabCount()
        }
        if (tabs.none { it.incognito }) { Incognito.wipe(a); host.incognitoWiped() } // tab penyamaran terakhir tertutup: cookie dan data situsnya ikut hilang
        host.tabClosed(gone, goneWeb) // v0.36.523: pengawasan bajak tab asal untuk tab ini selesai
        host.persistTabs()
    }

    /** Urungkan penutupan tab terakhir dari daftar tab: kembali di posisi semula; kalau dulu tab aktif, jadi tab aktif lagi. */
    fun undoCloseTab() {
        val tabs = BrowserStore.tabs
        val c = BrowserStore.lastClosed() ?: return
        if (tabs.size >= BrowserStore.MAX_TABS) {
            BrowserToast.makeText(a, a.getString(R.string.br_tabs_max, BrowserStore.MAX_TABS), Toast.LENGTH_SHORT).show()
            return
        }
        BrowserStore.closed.removeAt(BrowserStore.closed.lastIndex)
        val at = TabPlan.undoAt(c.index, tabs.size)
        if (c.wasCur) {
            host.freezeCurrent(keep = true, hold = false)
            tabs.add(at, c.tab)
            BrowserStore.cur = at
            host.openCurrent(null)
        } else {
            tabs.add(at, c.tab)
            BrowserStore.cur = TabPlan.curAfterUndoOther(at, BrowserStore.cur)
            host.updateTabCount()
        }
        host.persistTabs()
    }

    fun showTabs() {
        host.syncTab()
        BrowserPanels.showTabs(
            a,
            onPick = { switchTab(it) },
            onClose = { closeTab(it) },
            onNew = { newTab(incognito = false) },
            onNewIncognito = { host.openIncognito() },
            onCloseIncognito = { host.exitIncognito() },
            undoLabel = {
                BrowserStore.lastClosed()?.tab?.let { t -> TabPlan.undoLabel(t.title, t.url, a.getString(R.string.br_browser_tab)) }
            },
            onUndo = { undoCloseTab() },
        )
    }
}

/** v0.36.285: angka dan label keputusan tab (dipindah dari [TabOps]/[BrowserActivity]); murni, dikunci TabPlanTest. */
internal object TabPlan {
    /** Tab yang ditutup dicatat untuk Urungkan: hanya tab biasa ([undoable]) yang punya halaman atau status tersimpan. */
    fun recordsUndo(undoable: Boolean, incognito: Boolean, hasUrl: Boolean, hasState: Boolean): Boolean =
        undoable && StartRoute.canSave(StartRoute.Wadah.UNDO, incognito) && (hasUrl || hasState)

    /** Tab aktif [i] ditutup: tab dari link kembali ke pembukanya (di depannya), selain itu tab yang menggantikan posisinya. */
    fun curAfterCloseActive(i: Int, wasLink: Boolean, lastIndex: Int): Int = (if (wasLink) i - 1 else i).coerceIn(0, lastIndex)

    /** Tab bukan-aktif [i] ditutup: indeks aktif turun satu kalau tab itu ada di depannya. */
    fun curAfterCloseOther(i: Int, cur: Int): Int = if (i < cur) cur - 1 else cur

    /** Posisi tab yang diurungkan, dipagari ke [size] tab yang ada sekarang. */
    fun undoAt(index: Int, size: Int): Int = index.coerceIn(0, size)

    /** Tab bukan-aktif dikembalikan di [at]: indeks aktif naik satu kalau sisipannya di depan atau di tempatnya. */
    fun curAfterUndoOther(at: Int, cur: Int): Int = if (at <= cur) cur + 1 else cur

    /** Indeks tab tujuan geser ([dir] 1 / -1), atau null di ujung (tidak berputar). */
    fun swipeTarget(cur: Int, dir: Int, size: Int): Int? = (cur + dir).takeIf { it in 0 until size }

    /** Toast sesudah geser: "posisi/jumlah · judul" (judul kosong: host alamat, lalu "Tab baru"). */
    fun swipeLabel(i: Int, size: Int, title: String, url: String, newTabLabel: String): String =
        "${i + 1}/$size · " + title.ifEmpty { PageHost.of(url).ifEmpty { newTabLabel } }

    /**
     * v0.36.647 r3: tab biasa yang boleh dipakai login Drive ([forceNormal]), atau -1 kalau harus
     * ditambah tab baru. Tab aktif kosong biasa dipakai di tempat; lalu tab Drive biasa yang sudah ada
     * dipakai ulang (r5: tap "Buka browser" berulang tidak menumpuk tab lewat batas); selain itu tab
     * biasa kosong pertama. Tab berisi lain tidak pernah ditimpa dan tab penyamaran tidak pernah
     * dipakai, walau tab sudah penuh.
     */
    fun normalTabForLogin(incognito: List<Boolean>, urls: List<String>, cur: Int): Int {
        if (cur in incognito.indices && !incognito[cur] && urls.getOrElse(cur) { "" }.isEmpty()) return cur
        incognito.indices.firstOrNull {
            // URI.host null untuk host bertitik akhir, jadi cadangannya potong skema manual
            val u = urls.getOrElse(it) { "" }
            val host = PageHost.of(u).ifEmpty { u.substringAfter("://", "").substringBefore('/').substringBefore(':') }
            !incognito[it] && host.trimEnd('.').equals("drive.google.com", ignoreCase = true)
        }?.let { return it }
        return incognito.indices.firstOrNull { !incognito[it] && urls.getOrElse(it) { "" }.isEmpty() } ?: -1
    }

    /** Label tombol Urungkan: judul, lalu host alamat, lalu "Tab". */
    fun undoLabel(title: String, url: String, tabLabel: String): String = title.ifEmpty { PageHost.of(url) }.ifEmpty { tabLabel }
}
