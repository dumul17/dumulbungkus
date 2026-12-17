package app.dumulbungkus.download

import android.content.Context
import app.dumulbungkus.core.DirectSource
import app.dumulbungkus.core.leastBusyLane
import app.dumulbungkus.extract.DirectLanes

/**
 * v0.36.361 (arah dependency, batch 5): pemilih jalur link langsung yang membaca antrean ([DownloadHub]). Dulu `DirectLanes.pick` di
 * extract, yang membuat extract mengimpor download; extract cukup tahu jalurnya ([DirectLanes.active]), antrean milik download.
 *
 * Jalur dengan paling sedikit item (aktif + menunggu) di antara [DirectLanes.active]; seri dimenangkan jalur yang lebih depan.
 * Item lama di jalur yang kini tidak terpilih tetap jalan sampai habis. v0.36.120: dipakai bersama [SubmitFlow] dan [DownloadLauncher]
 * (Lanjutkan, coba ulang, Cek link), supaya jalur ditentukan saat masuk antrean, bukan diwarisi dari catatan sesi.
 */
object DirectLanePick {
    fun pick(ctx: Context): String =
        leastBusyLane(DirectLanes.active(ctx), DownloadHub.activeItems.value.keys, DownloadHub.queue.value.map { it.sourceId })
            ?: DirectSource.id
}
