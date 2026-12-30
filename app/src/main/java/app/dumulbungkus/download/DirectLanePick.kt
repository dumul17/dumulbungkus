package app.dumulbungkus.download

import android.content.Context
import app.dumulbungkus.core.DirectSource
import app.dumulbungkus.core.leastBusyLane
import app.dumulbungkus.extract.DirectLanes

/**
 * v0.36.361 (arah dependency, batch 5): pemilih jalur link langsung yang membaca antrean ([DownloadHub]). Dulu `DirectLanes.pick` di
 * extract, yang membuat extract mengimpor download; extract cukup tahu jalurnya ([DirectLanes.active]), antrean milik download.
 *
 * Jalur dengan paling sedikit item (aktif + menunggu); seri dimenangkan jalur yang lebih depan.
 * Unduhan baru nurut slider jumlah file sekaligus ([DirectLanes.active]). v0.36.750: Lanjutkan/coba ulang
 * boleh memakai semua jalur terdaftar ([DirectLanes.ids]) supaya tidak ikut antre selagi masih ada jalur bebas;
 * antre hanya kalau keenamnya sibuk. TeraBox/Drive tetap satu jalur per sumber.
 */
object DirectLanePick {
    /** Jalur yang boleh dipilih: unduhan baru ikut slider, lanjutan semua jalur terdaftar. */
    internal fun lanesFor(active: List<String>, lanjutan: Boolean): List<String> =
        if (lanjutan) DirectLanes.ids else active

    fun pick(ctx: Context, lanjutan: Boolean = false): String =
        leastBusyLane(lanesFor(DirectLanes.active(ctx), lanjutan), DownloadHub.activeItems.value.keys, DownloadHub.queue.value.map { it.sourceId })
            ?: DirectSource.id
}
