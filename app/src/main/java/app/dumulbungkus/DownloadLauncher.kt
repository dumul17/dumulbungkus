package app.dumulbungkus

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * v0.36.185 (Fase 2b): satu-satunya pintu masuk antrean unduhan. Sebelumnya dua tempat (`ui.DownloadFlow.launch` dan
 * `BrowserActivity.queueOne`) masing-masing memanggil `DownloadHub.enqueue` lalu menyalakan [DownloadService] dengan
 * langkah yang mirip tapi tidak sama. Yang disatukan di sini: catat sesi (kalau ada), cek jalur sibuk, masuk antrean,
 * kosongkan hasil lama kalau jalur bebas, nyalakan service. Yang tetap milik pemanggil: cek duplikat, izin, dialog, dan
 * teks toast (pemanggil membaca [Result]). Kuncinya ada di `DownloadLauncherTest`: `enqueue` dan start service
 * hanya boleh dari berkas ini.
 */
object DownloadLauncher {
    sealed interface Outcome {
        /** Jalur sumbernya bebas: unduhan langsung diambil service. */
        object Started : Outcome

        /** Jalur sumbernya sedang dipakai: menunggu giliran, [waiting] = jumlah yang menunggu di jalur itu termasuk ini. */
        class Queued(val waiting: Int) : Outcome
    }

    /** [serviceDenied]: Android menolak service foreground dari app di latar; antrean tetap tersimpan sampai app dibuka. */
    class Result(val outcome: Outcome, val serviceDenied: Boolean)

    /** Murni, diuji: jalur sibuk = antre, jalur bebas = langsung jalan. */
    fun outcomeOf(laneBusy: Boolean, waiting: Int): Outcome = if (laneBusy) Outcome.Queued(waiting) else Outcome.Started

    /**
     * Masukkan [pending] ke antrean dan nyalakan service. Jalan di utas utama, tidak memakai Activity (browser boleh sudah
     * ditutup). [session]: catatan Sesi yang ditulis sebelum masuk antrean (null = tidak dicatat, mis. tab penyamaran).
     * [retryDone]: coba ulang yang baru diantrekan, kartu hasil asalnya dibuang (urutannya tetap: sesudah masuk antrean,
     * sebelum hasil lama dikosongkan).
     */
    fun submit(ctx: Context, pending: PendingDownload, session: DlSession? = null, retryDone: RetryPlan? = null): Result {
        if (session != null) runCatching { Sessions.add(ctx, session) }
        DownloadHub.touchSessions()
        // v0.35.74 (5c-5b): "antre" hanya kalau jalur sumbernya sendiri sedang dipakai; sumber lain yang bebas langsung jalan
        val sid = pending.sourceId
        val laneBusy = DownloadHub.activeItems.value.containsKey(sid) || DownloadHub.queue.value.any { it.sourceId == sid }
        DownloadHub.enqueue(pending)
        if (retryDone != null) DownloadHub.dismissRetry(retryDone)
        val outcome = if (laneBusy) {
            outcomeOf(true, DownloadHub.queue.value.count { it.sourceId == sid })
        } else {
            DownloadHub.clearIdle() // tidak ada unduhan lain di jalur ini: kosongkan state hasil lama
            outcomeOf(false, 0)
        }
        val denied = try {
            ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
            false
        } catch (e: Exception) {
            // Android 12+ menolak service foreground dari app yang sedang di latar: antrean tetap tersimpan sampai app dibuka
            true
        }
        return Result(outcome, denied)
    }
}
