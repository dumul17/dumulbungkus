package app.dumulbungkus.browser.page

import android.annotation.SuppressLint
import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color
import android.view.MotionEvent
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.tab.BrowserStore
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.script.ScriptRegistry

/**
 * v0.36.284: pabrik WebView browser mini (dipindah dari [BrowserActivity]); isinya tidak berubah. Setelan, skrip awal dokumen,
 * UA Chrome seluler, dan mode malam dipasang di sini; pemasangan ke activity (klien, pembungkus, tab) tetap di [BrowserActivity].
 * [app] lambda, bukan Context: pabrik dibuat saat activity dibangun, sebelum applicationContext ada.
 */
internal class WebFactory(private val app: () -> Context, private val host: Host) {
    interface Host {
        /** Cubit dua jari mulai/selesai ([BrowserActivity] membaca ini untuk tarik-ke-bawah). */
        fun pinch(on: Boolean)
    }

    /** WebView baru dengan setelan browser. Konteksnya pembungkus yang bisa ditukar (lihat [attachWeb]). */
    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun create(incognito: Boolean = false, onNoProfile: (() -> Unit)? = null) = WebView(MutableContextWrapper(app())).apply {
        // sebelum apa pun, WebView belum boleh memuat. Ditolak = pemanggil menutup tabnya, alamat tidak dimuat (M7)
        if (incognito && !Incognito.attach(this)) onNoProfile?.invoke()
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        // v0.36.394 (password manager, batch 1): WebView tidak menyimpan data form sendiri (bawaannya menyala); kalau nanti ada vault,
        // satu-satunya penyimpan kredensial adalah vault. Dikunci [FormSaveTest].
        @Suppress("DEPRECATION")
        settings.saveFormData = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        settings.javaScriptCanOpenWindowsAutomatically = false // tanpa popup yang tidak diminta user (lihat onCreateWindow)
        // v0.36.158 (audit #2): autoplay tanpa ketukan hanya untuk host YouTube ([MediaPolicy]); bawaan WebView (butuh ketukan) di tempat lain.
        // Dipasang per halaman lewat [applyAutoplay] (onPageStarted, [go], [attachWeb]); sebelum host diketahui tetap yang paling ketat.
        // Tab di latar tetap dijeda lewat [MediaHold.pause] dan onPause.
        settings.mediaPlaybackRequiresUserGesture = true
        settings.setSupportMultipleWindows(true) // target=_blank dan window.open dari ketukan user -> tab baru
        // v0.36.129: zoom halaman dengan cubit (tombol +/- bawaan WebView tidak ditampilkan); meta viewport yang mengunci zoom dilonggarkan [PinchZoom]
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        PinchZoom.install(this)
        setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_POINTER_DOWN -> host.pinch(true)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> host.pinch(false)
            }
            false // WebView tetap memproses sentuhannya sendiri
        }
        // v0.36.19: UA dibuat sama persis dengan Chrome seluler ([chromeUa]); header X-Requested-With (berisi nama paket app, penanda
        // WebView yang dibaca Cloudflare dkk.) tidak dikirim ke situs mana pun
        settings.userAgentString = chromeUa()
        UaHints.apply(settings) // v0.36.372: UA-CH ikut Chrome, bukan "Android WebView"
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
        // v0.36.47: situs tidak mengikuti tema sistem (prefers-color-scheme dipaksa terang); gelap-terang halaman hanya ditentukan
        // saklar Mode malam/siang ([NightMode]). Tanpa ini situs yang punya tema gelap ikut gelap sendiri saat HP mode malam, lalu
        // bertabrakan dengan pembalikan warna (terang sesaat, lalu gelap).
        lockLightScheme(settings)
        applyNight(this, BrowserStore.nightMode(app()))
        AdBlock.installFrames(this) // v0.36.48: pemburu spanduk di semua frame (termasuk iframe lintas situs)
        Privacy.install(this) // v0.36.82: sinyal opt-out + derau sidik jari di awal dokumen semua frame
        FrameRef.install(this, incognito) // v0.36.682: mode WebView dibekukan ke laporan asal frame; v0.36.48: asal frame untuk Referer/Origin media di iframe lintas situs
        // v0.36.141: video halaman tontonan YouTube dibunyikan otomatis (tanpa ketuk "Ketuk untuk bunyikan").
        // v0.36.143 (audit #1): ketukan sintetis hanya lewat saat activity sedang tampil dan Beranda tidak menutupi WebView.
        // v0.36.144: izinnya dipasang activity yang tampil lewat [tapOk] (bukan ditangkap di sini), supaya WebView titipan tetap bekerja.
        AutoUnmute.install(this)
        // v0.36.400 (password manager, batch 5 capture): deteksi form login + jembatan satu arah. Dipasang juga di tab
        // penyamaran (tab ditutup pemanggil saat profil ditolak, M7); penolakan penyamaran yang menentukan
        // adalah cek saat pesan tiba di host activity, bukan saat install.
        CaptureScript.install(this)
    }

    @Suppress("DEPRECATION")
    private fun lockLightScheme(settings: WebSettings) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(settings, WebSettingsCompat.FORCE_DARK_OFF)
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
    }

    /**
     * v0.36.47: pasang ([on]) atau lepas mode malam di [w]. Skrip awal dokumen jalan sebelum halaman digambar (tanpa kedipan terang)
     * di setiap halaman baru; latar WebView ikut hitam supaya tidak ada kilatan putih di antara halaman.
     */
    fun applyNight(w: WebView, on: Boolean) {
        w.setBackgroundColor(if (on) Color.BLACK else Color.WHITE)
        // v0.36.173: pegangan skripnya dipegang [ScriptRegistry] (cadangan kalau WebView tanpa skrip awal dokumen: [Client.applyNight] per halaman).
        // v0.36.174: [ScriptRegistry.sync] (nyala = pasang kalau belum, mati = lepas); tidak lagi lepas-pasang manual tiap panggilan.
        ScriptRegistry.sync(w, NightMode.ENTRY.name, if (on) NightMode.ENTRY else null)
    }

    /** UA bawaan WebView dibersihkan jadi bentuk Chrome seluler ([UserAgents.chrome]). */
    fun chromeUa(): String = UserAgents.chrome(WebSettings.getDefaultUserAgent(app()))
}
