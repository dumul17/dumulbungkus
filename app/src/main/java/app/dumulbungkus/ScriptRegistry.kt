package app.dumulbungkus

import android.webkit.WebView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * v0.36.172 (Fase 1a rencana naik kelas): satu pintu untuk skrip awal dokumen di WebView browser mini.
 * Pegangan ([ScriptHandler]) selalu disimpan per WebView, jadi skrip yang terpasang bisa dilepas ([remove], [removeAll]).
 * Pembukuannya ada di [ScriptHandles] (murni, diuji unit); di sini hanya penyambung ke androidx.webkit.
 *
 * Tahap ini baru dipakai [PinchZoom]. Skrip lain (NightMode, Privacy, FrameRef, AdBlock, AutoUnmute) menyusul satu per satu.
 * Belum ada yang memanggil [removeAll] saat WebView dihancurkan: sengaja, supaya perilaku lama tidak berubah.
 */
object ScriptRegistry {
    private val handles = ScriptHandles<WebView, ScriptHandler>(
        add = { w, e -> WebViewCompat.addDocumentStartJavaScript(w, e.js, e.origins) },
        drop = { it.remove() },
    )

    /** Pasang [e] di [w]. Tidak berefek kalau WebView sistem tidak mendukung skrip awal dokumen. true = terpasang sekarang. */
    fun install(w: WebView, e: ScriptEntry): Boolean {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return false
        return handles.install(w, e)
    }

    fun isInstalled(w: WebView, name: String): Boolean = handles.isInstalled(w, name)

    fun installed(w: WebView): Set<String> = handles.names(w)

    fun remove(w: WebView, name: String): Boolean = handles.remove(w, name)

    fun removeAll(w: WebView): Int = handles.removeAll(w)
}
