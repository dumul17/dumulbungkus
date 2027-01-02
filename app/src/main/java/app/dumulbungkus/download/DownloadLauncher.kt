package app.dumulbungkus.download

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import app.dumulbungkus.core.ShareInfo
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions

/**
 * v0.36.185 (Fase 2b): satu-satunya pintu masuk antrean unduhan. Sebelumnya dua tempat (`DownloadFlow.launch` dan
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

        /** Unduhan yang sama (folder + link), atau nama tujuan yang sama di folder yang sama (v0.36.563, H6), sudah aktif atau menunggu: tidak diantrekan lagi. */
        object Duplicate : Outcome

        /** Jalur sumbernya sedang dipakai: menunggu giliran, [waiting] = jumlah yang menunggu di jalur itu termasuk ini. */
        class Queued(val waiting: Int) : Outcome
    }

    /** [serviceDenied]: Android menolak service foreground dari app di latar; antrean tetap tersimpan sampai app dibuka. */
    class Result(val outcome: Outcome, val serviceDenied: Boolean, val label: String = "")

    /**
     * v0.36.188 (Fase 2c): permintaan unduh dari browser, bukan [PendingDownload]. Browser hanya menyerahkan bahan (folder tujuan,
     * link, hasil Cek, setelan); jalur, catatan sesi, dan pesanan dirakit di [submitFolder]. [incognito]: tidak dicatat permanen.
     */
    class FolderRequest(
        val folder: Uri,
        val link: String,
        val info: ShareInfo,
        val keepFolders: Boolean,
        val wifiOnly: Boolean,
        val incognito: Boolean = false,
    )

    /** Murni, diuji: jalur sibuk = antre, jalur bebas = langsung jalan. */
    fun outcomeOf(laneBusy: Boolean, waiting: Int): Outcome = if (laneBusy) Outcome.Queued(waiting) else Outcome.Started

    /**
     * Unduhan satu link ke folder (browser). Jalan di utas utama. Dulu dirakit di `BrowserActivity.queueOne`; urutannya tetap:
     * cek duplikat, pilih jalur, susun catatan sesi, masuk antrean lewat [submit].
     */
    @Synchronized
    fun submitFolder(ctx: Context, r: FolderRequest): Result {
        val label = r.info.files.firstOrNull()?.name ?: r.info.title
        val dup = DownloadHub.inFlight().any { it.toFolder && folderKey(it.uri) == folderKey(r.folder) && it.link == r.link }
        if (dup) return Result(Outcome.Duplicate, false, label)
        // v0.36.5: tiap file ke jalur link langsung yang paling lengang, supaya beberapa file jalan bersamaan (bukan antre satu-satu)
        val lane = DirectLanePick.pick(ctx)
        val moved = r.info.copy(files = r.info.files.map { it.copy(source = lane) })
        // tab penyamaran: link dan judul tidak dicatat permanen di Sesi. Harganya: kalau app dimatikan di tengah unduhan,
        // "Lanjutkan" tidak ditawarkan untuk unduhan ini (file .part-nya tetap di folder).
        // catatan folder supaya Lanjutkan di Antrean mengenali unduhan ini (sama seperti DownloadFlow.folderSessionOf)
        val session = if (r.incognito) null else runCatching {
            DlSession(
                zipUri = r.folder.toString(),
                zipName = runCatching { DocumentFile.fromTreeUri(ctx, r.folder)?.name }.getOrNull().orEmpty(),
                link = r.link,
                title = r.info.title,
                paths = moved.files.map { it.path },
                keepFolders = r.keepFolders,
                time = System.currentTimeMillis(),
                folder = true,
            )
        }.getOrNull()
        val pending = PendingDownload(
            moved, r.folder, r.wifiOnly, r.keepFolders, toFolder = true, link = r.link, label = label, ledger = !r.incognito,
        )
        return submit(ctx, pending, session)
    }

    /**
     * Masukkan [pending] ke antrean dan nyalakan service. Jalan di utas utama, tidak memakai Activity (browser boleh sudah
     * ditutup). [session]: catatan Sesi yang ditulis sebelum masuk antrean (null = tidak dicatat, mis. tab penyamaran).
     * [retryDone]: coba ulang yang baru diantrekan, kartu hasil asalnya dibuang (urutannya tetap: sesudah masuk antrean,
     * sebelum hasil lama dikosongkan).
     */
    // v0.36.575 (NB-L7): cek bentrok lalu antre atomik. Dulu aman hanya karena pemanggil jalan di utas
    // utama; sekarang ditegakkan kunci, jadi pemanggil latar tidak bisa menyelip di antara cek dan antre.
    @Synchronized
    fun submit(ctx: Context, pending: PendingDownload, session: DlSession? = null, retryDone: RetryPlan? = null): Result {
        // v0.36.563 (H6): kunci target folder+nama di satu-satunya pintu antrean. Dua unduhan beda link ber-nama
        // akhir sama di folder sama tidak boleh jalan bersamaan: keduanya menulis `.part` yang sama. Ditolak
        // sebelum catatan sesi ditulis, jadi penolakan tidak meninggalkan catatan yatim.
        // Hanya lawan jalur LAIN: satu jalur jalan berurutan, jadi nama sama di jalur sendiri cukup menunggu giliran.
        val concurrent = DownloadHub.inFlight().filter { it.sourceId != pending.sourceId }
        val autoMp4 = Prefs.autoMp4(ctx) // gerbang remux yang sama dengan DownloadService (NB-L7)
        if (pending.toFolder && QueueDedup.targetClash(concurrent, { p ->
                QueueDedup.Flight(p.toFolder, folderKey(p.uri), p.merge?.source, p.link, p.keepFolders, { p.info.files.mapTo(HashSet()) { it.path } }) { p.targetNames(autoMp4) }
            }, folderKey(pending.uri), pending.targetNames(autoMp4))) {
            return Result(Outcome.Duplicate, false, pending.label)
        }
        // v0.36.818: mode zip juga dikunci per berkas, lintas jalur, termasuk zip lama yang digabung
        if (!pending.toFolder && QueueDedup.zipClash(DownloadHub.inFlight(), { p ->
                QueueDedup.Flight(p.toFolder, zipKey(p.uri), p.merge?.source?.let(::zipKey), p.link, p.keepFolders, { emptySet() })
            }, zipKey(pending.uri), pending.merge?.source?.let(::zipKey))) {
            return Result(Outcome.Duplicate, false, pending.label)
        }
        if (pending.ledger && pending.merge?.incognito != true && session != null) runCatching { Sessions.add(ctx, session) } // v0.36.634: penyamaran tidak dicatat
        DownloadHub.touchSessions()
        // v0.35.74 (5c-5b): "antre" hanya kalau jalur sumbernya sendiri sedang dipakai; sumber lain yang bebas langsung jalan
        val sid = pending.sourceId
        val laneBusy = DownloadHub.activeItems.value.containsKey(sid) || DownloadHub.queue.value.any { it.sourceId == sid }
        DownloadHub.enqueue(pending)
        if (retryDone != null) DownloadHub.dismissRetry(retryDone)
        DownloadHub.dismissFolderRetry(pending) // v0.36.343: coba ulang folder
        val outcome = if (laneBusy) {
            outcomeOf(true, DownloadHub.queue.value.count { it.sourceId == sid })
        } else {
            DownloadHub.clearIdle() // tidak ada unduhan lain di jalur ini: kosongkan state hasil lama
            outcomeOf(false, 0)
        }
        return Result(outcome, !startService(ctx), pending.label)
    }

    internal fun zipKey(uri: Uri): String =
        QueueDedup.docKey(uri.authority, uri.pathSegments, uri.toString())

    /** v0.36.575 (M13): kunci folder fisik; representasi tree URI berbeda untuk folder sama jadi satu kunci. */
    private fun folderKey(uri: Uri): String =
        QueueDedup.treeKey(uri.authority, uri.pathSegments, uri.toString())

    /** Nyalakan [DownloadService]; false = Android menolak service foreground dari app di latar (antrean tetap tersimpan). */
    private fun startService(ctx: Context): Boolean = try {
        ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java))
        true
    } catch (e: Exception) {
        // Android 12+ menolak service foreground dari app yang sedang di latar: antrean tetap tersimpan sampai app dibuka
        false
    }

    /**
     * v0.36.563 (M9): app kembali ke depan, antrean yang kemarin ditolak foreground service-nya dimulai lagi.
     * Dulu penolakan hanya dicatat di toast "buka app", tapi tidak ada jalur buka-app yang memeriksa antrean
     * tertinggal: item menggantung sampai submit lain berhasil. Antrean kosong = tidak melakukan apa-apa;
     * service yang sudah jalan menerima start lagi dengan aman (loop lane yang hidup tidak digandakan).
     * Mengembalikan true kalau service diminta jalan.
     */
    fun resumeQueued(ctx: Context): Boolean {
        if (DownloadHub.queue.value.isEmpty()) return false
        return startService(ctx)
    }
}
