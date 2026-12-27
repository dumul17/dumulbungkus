package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Batch refactor 6: header + alamat pemiliknya sebagai satu nilai, tidak pernah dipecah jadi
 * map dan owner yang dibaca/diteruskan terpisah. [forUrl] menyaring rahasia per tujuan dari
 * pemilik asal; hasil saringan tidak menimpa nilai ini, jadi jalur A->B->A tetap membawa
 * cookie di A dan tidak membocorkannya di B.
 */
class OwnedHeaders(
    val headers: Map<String, String> = emptyMap(),
    val owner: String? = null,
) {
    fun isEmpty(): Boolean = headers.isEmpty()

    /** Header tambahan (mis. Accept-Encoding) tanpa mengganti pemilik. */
    operator fun plus(extra: Map<String, String>): OwnedHeaders = OwnedHeaders(headers + extra, owner)

    /**
     * Cookie/Authorization/Proxy-Authorization hanya ikut ke situs yang sama dengan pemilik
     * (eTLD+1 [RedirectGuard.sameSite]) dan tidak pernah turun HTTPS ke HTTP. Pemilik/tujuan
     * tidak dikenal = rahasia dibuang. User-Agent dan Referer tetap ikut lintas host.
     * Logika dipindah apa adanya dari HlsIo.headersFor (v0.36.643).
     */
    fun forUrl(url: String): Map<String, String> {
        val target = url.toHttpUrlOrNull()
        val baseUrl = owner?.toHttpUrlOrNull()
        val baseHost = baseUrl?.host ?: owner?.trim()?.takeIf { it.isNotEmpty() }
        val downgrade = baseUrl?.isHttps == true && target?.isHttps == false
        if (target != null && baseHost != null && !downgrade && RedirectGuard.sameSite(baseHost, target.host)) return headers
        return headers.filterKeys {
            !it.equals("Cookie", ignoreCase = true) && !it.equals("Authorization", ignoreCase = true) &&
                !it.equals("Proxy-Authorization", ignoreCase = true)
        }
    }

    companion object {
        val EMPTY = OwnedHeaders()
    }
}
