package app.dumulbungkus.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * v0.36.813: halaman "Virus scan warning" Drive untuk file besar. `confirm=t` tidak selalu cukup; tombol "Download anyway"
 * adalah form GET berisi field tersembunyi, dan di sini form itu dibaca jadi alamat konfirmasi. Murni (tanpa jaringan).
 * Ketat: tujuan hanya `https://drive.usercontent.google.com/download`, `id` harus sama dengan file yang diminta, dan hanya
 * field yang dikenal yang diteruskan. Token tidak pernah ditebak dan tidak disimpan: tiap percobaan membaca halaman baru.
 */
object DriveConfirm {
    private val FIELDS = setOf("id", "export", "confirm", "uuid", "at", "authuser", "resourcekey")
    private val FORM = Regex("<form\\b([^>]*)>(.*?)</form>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val INPUT = Regex("<input\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val ATTR = Regex("([A-Za-z_-]+)\\s*=\\s*\"([^\"]*)\"")

    private fun attrs(raw: String): Map<String, String> =
        ATTR.findAll(raw).associate { it.groupValues[1].lowercase() to it.groupValues[2].replace("&amp;", "&") }

    /** Alamat konfirmasi dari [page] untuk permintaan [requestUrl], atau null kalau bukan form yang dikenal. */
    fun confirmUrl(page: String, requestUrl: String): String? {
        val wanted = DriveLinks.idOf(requestUrl) ?: return null
        val form = FORM.findAll(page).firstOrNull { attrs(it.groupValues[1])["id"] == "download-form" } ?: return null
        val head = attrs(form.groupValues[1])
        if (!head["method"].orEmpty().ifEmpty { "get" }.equals("get", ignoreCase = true)) return null
        val action = head["action"]?.toHttpUrlOrNull() ?: return null
        if (!action.isHttps || action.host != "drive.usercontent.google.com" || action.port != 443) return null
        if (action.encodedPath != "/download" || action.encodedQuery != null) return null
        if (action.username.isNotEmpty() || action.password.isNotEmpty()) return null

        val fields = LinkedHashMap<String, String>()
        for (m in INPUT.findAll(form.groupValues[2])) {
            val a = attrs(m.groupValues[1])
            if (!a["type"].equals("hidden", ignoreCase = true)) continue
            val name = a["name"] ?: continue
            if (name in FIELDS) fields[name] = a["value"].orEmpty()
        }
        if (fields["id"] != wanted || fields["confirm"].isNullOrEmpty()) return null

        val out = action.newBuilder()
        for ((n, v) in fields) out.addQueryParameter(n, v)
        if ("resourcekey" !in fields) {
            requestUrl.toHttpUrlOrNull()?.queryParameter("resourcekey")?.let { out.addQueryParameter("resourcekey", it) }
        }
        return out.build().toString()
    }
}
