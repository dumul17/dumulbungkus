package app.dumulbungkus.browser

import app.dumulbungkus.core.CatatanDebug
import app.dumulbungkus.core.UrlHost

/** v0.36.701: kejadian browser masuk log debug; mode samaran tanpa domain, host hanya dari origin web sah. */
internal fun catatBrowser(jenis: String, url: String, incognito: Boolean) {
    val host = if (incognito) "" else
        UrlHost.webOrigin(url)?.substringAfter("://")?.takeIf { '.' in it }.orEmpty()
    CatatanDebug.catat(CatatanDebug.Kategori.BROWSER, jenis, host)
}
