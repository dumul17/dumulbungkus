package app.dumulbungkus.browser.ads

import android.webkit.WebView
import android.widget.Toast
import app.dumulbungkus.browser.shell.BrowserToast
import androidx.appcompat.app.AppCompatActivity
import app.dumulbungkus.R
import app.dumulbungkus.adblock.AdBlock
import app.dumulbungkus.adblock.Privacy
import app.dumulbungkus.browser.tab.Incognito
import app.dumulbungkus.storage.Prefs
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * v0.36.462: panel Privasi, menu browser sendiri (dulu bagian "Privasi" di [AdblockSheet]). Saklar dan efek sampingnya
 * dipindah apa adanya; kunci prefs tidak berubah. Halaman dimuat ulang sekali saat panel ditutup.
 */
internal class PrivacySheet(private val activity: AppCompatActivity, private val page: Page) {

    interface Page {
        val web: WebView
        val pageUrl: String
        val onStart: Boolean
        val incognito: Boolean
    }

    private val web get() = page.web

    fun show() {
        val host = AdBlock.hostOf(page.pageUrl)
        var needReload = false
        // v0.36.466: hanya lima saklar privasi; daftar "Unduhan file tanpa tanya" tidak disentuh
        fun resetPlan(): List<AdblockPanel.Setting> {
            fun toggle(title: String, now: Boolean, def: Boolean, set: (Boolean) -> Unit) =
                AdblockPanel.Setting(title, AdblockPanel.onOff(now), AdblockPanel.onOff(def)) { set(def) }
            return AdblockPanel.resetPlan(
                listOf(
                    // efek samping sama dengan saklar manual
                    toggle("Blokir cookie pihak ketiga", Privacy.block3p, Privacy.DEFAULT_BLOCK_3P) {
                        Privacy.setBlock3p(activity, it)
                        Incognito.cookies(page.incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
                    },
                    toggle("Sinyal opt-out (GPC)", Privacy.optOut, Privacy.DEFAULT_OPT_OUT) { Privacy.setOptOut(activity, it) },
                    toggle("Matikan WebRTC", Privacy.noRtc, Privacy.DEFAULT_NO_RTC) { Privacy.setNoRtc(activity, it) },
                    toggle("Buang parameter pelacak", Privacy.stripParams, Privacy.DEFAULT_STRIP_PARAMS) { Privacy.setStripParams(activity, it) },
                    toggle("Acak sidik jari kanvas dan audio", Privacy.farble, Privacy.DEFAULT_FARBLE) { Privacy.setFarble(activity, it) },
                ),
            )
        }
        AdblockPanel.show(
            activity,
            footer = {
                AdblockPanel.Footer("Kembalikan saklar Privasi ke bawaan", resetPlan().isNotEmpty()) { c ->
                    val plan = resetPlan()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle("Kembalikan ke bawaan?")
                        .setMessage(AdblockPanel.resetLines(plan) + "\n\nDaftar Unduhan file tanpa tanya tidak diubah.")
                        .setPositiveButton("Kembalikan") { _, _ ->
                            plan.forEach { it.apply() }
                            Privacy.install(web)
                            needReload = true
                            c.refresh()
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            },
            title = "Privasi",
            icon = R.drawable.ic_lock,
            status = {
                val states = listOf(Privacy.block3p, Privacy.optOut, Privacy.noRtc, Privacy.stripParams, Privacy.farble)
                AdblockPanel.Status(
                    on = Privacy.block3p && Privacy.optOut && Privacy.noRtc && Privacy.stripParams,
                    headline = "${states.count { it }} dari ${states.size} perlindungan privasi nyala",
                    sub = host.ifEmpty { "Belum ada halaman yang dibuka" },
                )
            },
            build = {
                // v0.36.82: privasi di luar adblock (cookie pihak ketiga, sinyal opt-out, parameter pelacak, derau sidik jari)
                val privacy = ArrayList<AdblockPanel.Row>()
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_public,
                        title = "Blokir cookie pihak ketiga",
                        desc = "Iklan dan pelacak tidak bisa menaruh cookie lewat situs lain. Situs yang iklannya diizinkan di Adblock ikut dibebaskan, begitu pula YouTube (pemutarnya butuh cookie lintas situs). Matikan kalau login atau pemutar sebuah situs rusak.",
                        checked = Privacy.block3p,
                        defaultChecked = Privacy.DEFAULT_BLOCK_3P,
                    ) { c ->
                        Privacy.setBlock3p(activity, !Privacy.block3p)
                        Incognito.cookies(page.incognito).setAcceptThirdPartyCookies(web, Privacy.accept3p(host))
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Sinyal opt-out (GPC) dan matikan API iklan",
                        desc = "Beri tahu situs lewat skrip bahwa kamu menolak dilacak, dan buang API iklan Privacy Sandbox. Header Sec-GPC tidak bisa dikirim dari WebView, jadi hanya situs yang membaca sinyal lewat skrip yang menurut.",
                        checked = Privacy.optOut,
                        defaultChecked = Privacy.DEFAULT_OPT_OUT,
                    ) { c ->
                        Privacy.setOptOut(activity, !Privacy.optOut)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_shield,
                        title = "Matikan WebRTC (cegah bocor IP)",
                        desc = "Halaman tidak bisa memakai WebRTC, jadi IP asli tidak bocor lewat STUN di balik VPN atau proxy (tab penyamaran ikut). Matikan kalau panggilan video/suara di web (Meet, Discord, dst.) mau dipakai. Worker dan mesin ekstraktor belum tercakup.",
                        checked = Privacy.noRtc,
                        defaultChecked = Privacy.DEFAULT_NO_RTC,
                    ) { c ->
                        Privacy.setNoRtc(activity, !Privacy.noRtc)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_link,
                        title = "Buang parameter pelacak di tautan",
                        desc = "utm_*, fbclid, gclid, dan sejenisnya dihapus dari tautan yang diketuk sebelum halaman dimuat. Alamat yang kamu ketik sendiri tidak diubah.",
                        checked = Privacy.stripParams,
                        defaultChecked = Privacy.DEFAULT_STRIP_PARAMS,
                    ) { c ->
                        Privacy.setStripParams(activity, !Privacy.stripParams)
                        c.refresh()
                    },
                )
                privacy.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_incognito,
                        title = "Acak sidik jari kanvas dan audio (eksperimental)",
                        desc = "Beri derau sangat kecil pada gambar kanvas dan audio supaya sidik jarinya berganti tiap halaman. Bisa mengganggu tantangan Cloudflare atau pembaca QR. Tidak menyentuh WebGL dan font.",
                        checked = Privacy.farble,
                        defaultChecked = Privacy.DEFAULT_FARBLE,
                    ) { c ->
                        Privacy.setFarble(activity, !Privacy.farble)
                        Privacy.install(web)
                        needReload = true
                        c.refresh()
                    },
                )
                val engine = ArrayList<AdblockPanel.Row>()
                engine.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_download,
                        title = "Unduhan file tanpa tanya",
                        desc = "Situs yang kamu beri \"Jangan tanya lagi\" di dialog unduhan file. Ketuk untuk mengosongkan daftar: file dari situs itu ditanya lagi. Video, audio, dan HLS tidak pernah ditanya.",
                        value = Prefs.dlTrustCount(activity).toString(),
                    ) { c ->
                        if (Prefs.dlTrustCount(activity) > 0) {
                            Prefs.clearDlTrust(activity)
                            BrowserToast.makeText(activity, "Daftar dikosongkan", Toast.LENGTH_SHORT).show()
                        }
                        c.refresh()
                    },
                )
                val wv = Privacy.webViewVersion(activity)
                val wvMajor = wv?.substringBefore('.')?.toIntOrNull()
                engine.add(
                    AdblockPanel.Row(
                        icon = R.drawable.ic_info,
                        title = "Mesin halaman (WebView sistem)",
                        desc = if (wvMajor != null && wvMajor < 120) {
                            "Versi $wv tergolong tua: tidak lagi menerima tambalan keamanan dan sebagian situs modern rusak. Perbarui Android System WebView dari pengaturan ROM atau toko app."
                        } else {
                            "Browser mini memakai WebView sistem, jadi tambalan keamanannya mengikuti versi WebView di HP."
                        },
                        value = wv?.substringBefore('.') ?: "?",
                    ) { c -> c.refresh() },
                )

                listOf(
                    AdblockPanel.Section("Privasi", privacy),
                    AdblockPanel.Section("Situs dan mesin", engine),
                )
            },
            onDismiss = {
                if (needReload && !page.onStart && web.url != null) web.reload()
            },
        )
    }
}
