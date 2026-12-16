package app.dumulbungkus.browser

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * v0.36.172 (Fase 1a rencana naik kelas): satu pintu untuk skrip awal dokumen di WebView browser mini.
 * Pegangan ([ScriptHandler]) selalu disimpan per WebView, jadi skrip yang terpasang bisa dilepas ([remove], [removeAll]).
 * Pembukuannya ada di [ScriptHandles] (murni, diuji unit); di sini hanya penyambung ke androidx.webkit.
 *
 * Skrip dengan isi tetap dipasang lewat [install] (nama sudah ada = diabaikan); skrip yang isinya bergantung setelan lewat [sync].
 * Sejak Fase 1 selesai (v0.36.183) semua skrip awal dokumen (PinchZoom, NightMode, Privacy, FrameRef+AV1, enam entri AdBlock,
 * AutoUnmute) lewat sini; daftar nama dikunci `ScriptInventoryTest`. Yang belum: HOOK WebFetch/Headless (WebView sekali pakai).
 * Belum ada yang memanggil [removeAll] saat WebView dihancurkan: sengaja, supaya perilaku lama tidak berubah.
 */
object ScriptRegistry {
    private val handles = ScriptHandles<WebView, ScriptHandler>(
        add = { w, e -> WebViewCompat.addDocumentStartJavaScript(w, e.js, e.origins) },
        drop = { it.remove() },
    )

    private val bridges = BridgeHandles<WebView, WebViewCompat.WebMessageListener>(
        add = { w, e, l -> WebViewCompat.addWebMessageListener(w, e.name, e.origins, l) },
        drop = { w, name -> WebViewCompat.removeWebMessageListener(w, name) },
    )

    /** v0.36.183 (Fase 1e): apakah WebView sistem mendukung jembatan WebMessageListener. */
    fun bridgeSupported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

    /** Pasang jembatan [e] di [w] dengan [listener]. true = terpasang sekarang; false = sudah ada, tidak didukung, atau gagal. Lihat [BridgeHandles]. */
    fun installBridge(w: WebView, e: BridgeEntry, listener: WebViewCompat.WebMessageListener): Boolean {
        if (!bridgeSupported()) return false
        return bridges.install(w, e, listener)
    }

    fun hasBridge(w: WebView, name: String): Boolean = bridges.isInstalled(w, name)

    fun removeBridge(w: WebView, name: String): Boolean = bridges.remove(w, name)

    /** v0.36.175: apakah WebView sistem mendukung skrip awal dokumen. */
    fun supported(): Boolean = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    /** Pasang [e] di [w]. Tidak berefek kalau WebView sistem tidak mendukung skrip awal dokumen. true = terpasang sekarang. */
    fun install(w: WebView, e: ScriptEntry): Boolean {
        if (!supported()) return false
        return handles.install(w, e)
    }

    /**
     * v0.36.174: samakan skrip [name] di [w] dengan [e] (null = lepas). Untuk skrip yang isinya bergantung setelan
     * (Privacy, AdBlock, FrameRef): beda isi = diganti, sama isi = dibiarkan. Lihat [ScriptHandles.sync].
     * Entri non-null di WebView tanpa dukungan skrip awal dokumen mengembalikan [SyncResult.FAILED] (tidak ada yang berubah).
     */
    fun sync(w: WebView, name: String, e: ScriptEntry?): SyncResult {
        if (e != null && !supported()) return SyncResult.FAILED
        return handles.sync(w, name, e)
    }

    /** v0.36.180: lihat [ScriptHandles.matches]. */
    fun matches(w: WebView, name: String, e: ScriptEntry?): Boolean = handles.matches(w, name, e)

    /**
     * v0.36.182 (Fase 1d, kontrak teardown): jalankan [ScriptEntry.stopJs] entri [name] di dokumen yang sedang terbuka di [w]
     * (hanya frame teratas; `evaluateJavascript` tidak menjangkau iframe), supaya interval/pengamat yang sudah hidup berhenti.
     * Melepas pegangan ([remove]) hanya mencegah dokumen BERIKUTNYA; ini yang menghentikan dokumen yang sudah berjalan.
     * Utas utama. true = skrip henti dikirim; false = entri tidak terpasang atau tidak punya stopJs.
     */
    fun stop(w: WebView, name: String): Boolean {
        val js = handles.entryOf(w, name)?.stopJs ?: return false
        return try {
            w.evaluateJavascript(js, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun isInstalled(w: WebView, name: String): Boolean = handles.isInstalled(w, name)

    fun installed(w: WebView): Set<String> = handles.names(w)

    fun remove(w: WebView, name: String): Boolean = handles.remove(w, name)

    fun removeAll(w: WebView): Int = handles.removeAll(w)
}
