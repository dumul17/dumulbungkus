package app.dumulbungkus.adblock

import android.content.Context
import app.dumulbungkus.R

/** v0.36.304: daftar host bawaan ([R.raw.adhosts]), dipindah verbatim dari [AdBlock]. */
internal object BundledHosts {
    @Volatile
    var hosts: Set<String> = emptySet()
        private set

    fun load(ctx: Context) {
        if (hosts.isEmpty()) {
            hosts = try {
                ctx.resources.openRawResource(R.raw.adhosts).bufferedReader().useLines { parse(it) }
            } catch (_: Exception) {
                emptySet() // daftar tidak terbaca: adblock diam, browser tetap jalan
            }
        }
    }

    /** Satu host per baris; `#` = komentar. */
    fun parse(lines: Sequence<String>): Set<String> =
        lines.map { it.trim().lowercase() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toSet()
}
