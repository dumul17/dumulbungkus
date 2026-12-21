package app.dumulbungkus.download

import android.content.Context
import app.dumulbungkus.R
import app.dumulbungkus.extract.FriendlyException
import app.dumulbungkus.extract.NoFilesException
import app.dumulbungkus.extract.VerifyException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Mengubah exception teknis jadi kalimat yang bisa dipahami user. */
object ErrorMessages {

    class Friendly(val message: String, val detail: String?)

    private val ERRNO = Regex("errno=(-?\\d+)")

    fun from(ctx: Context, e: Throwable): Friendly {
        val raw = e.message
        val chain = generateSequence(e) { it.cause }.toList()
        val detail = raw?.takeIf { it.isNotBlank() }
            ?.let { ctx.getString(R.string.detail_fmt, it) }

        // pesan dari sumber yang sudah ramah (mis. Drive: folder tidak publik), tampilkan apa adanya
        if (e is FriendlyException) {
            fun resolve(f: FriendlyException): String =
                if (f.resId != 0) ctx.getString(f.resId, *f.args.map { a ->
                    when {
                        a is FriendlyException -> resolve(a)
                        a is String && a.startsWith("\u0001") ->
                            ctx.getString(ctx.resources.getIdentifier(a.drop(1), "string", ctx.packageName))
                        else -> a
                    }
                }.toTypedArray())
                else f.message ?: ctx.getString(R.string.err_generic)
            return Friendly(resolve(e), null)
        }

        // pesan dari require(...) sudah ramah, tampilkan apa adanya
        if (e is IllegalArgumentException && !raw.isNullOrBlank()) {
            return Friendly(raw, null)
        }

        val message = when {
            e is VerifyException -> ctx.getString(R.string.err_verify)
            e is NoFilesException -> ctx.getString(R.string.err_no_files)
            chain.any {
                it is UnknownHostException || it is ConnectException ||
                    it is SocketTimeoutException || it is SSLException
            } -> ctx.getString(R.string.err_network)
            raw != null && raw.contains("errno=") -> {
                val code = ERRNO.find(raw)?.groupValues?.get(1) ?: "?"
                ctx.getString(R.string.err_api, code)
            }
            raw != null && raw.contains("token", ignoreCase = true) ->
                ctx.getString(R.string.err_token)
            raw != null && (raw.contains("HTTP 401") || raw.contains("HTTP 403")) ->
                ctx.getString(R.string.err_auth)
            else -> ctx.getString(R.string.err_generic)
        }
        return Friendly(message, detail)
    }
}
