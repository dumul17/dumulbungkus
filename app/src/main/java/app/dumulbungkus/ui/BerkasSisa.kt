package app.dumulbungkus.ui

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.LruCache
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.dumulbungkus.R
import app.dumulbungkus.download.PartIdentity
import app.dumulbungkus.download.PartNames
import app.dumulbungkus.core.Sources
import app.dumulbungkus.core.SubfolderLane
import app.dumulbungkus.storage.DlSession
import app.dumulbungkus.storage.Prefs
import app.dumulbungkus.storage.Sessions
import java.io.DataInputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/*
 * v0.36.328 (bedah BerkasScreen batch 7): pencocokan catatan unduhan dan deteksi sisa zip/`.part` dipindah verbatim dari
 * BerkasScreen.kt ([recFor], [recStrict], [findSisa], [findSisaPart], [forgetPartIdentity], [SisaBar], [partRecById],
 * [partCandidates], dst). Beda yang dijaga: [recFor] longgar (boleh menebak lewat nama zip, untuk label), [recStrict] ketat
 * (hanya alamat/id dokumen, karena keputusan Sisa berujung menghapus file). Satu-satunya ubahan kode: `private` jadi
 * `internal` untuk yang dipakai layar; [recStrict], [treeIdOf], [isPrefixOf], [folderRecFor], [ASIDE_NAME], [SisaItem]
 * tetap private. Di BerkasScreen.kt, [Mark], [ZipMark], [ZipMarks], [zipKey] ikut `internal` (dipakai [findSisa]).
 */

/** Catatan unduhan zip untuk [e]: lewat alamat, lalu id dokumen yang sama, lalu nama zip (yang terbaru). Catatan folder tidak ikut. */
internal fun recFor(tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    val zips = sessions.filter { !it.folder }
    if (zips.isEmpty()) return null
    val uri = docUri(tree, e).toString()
    return zips.firstOrNull { it.zipUri == uri }
        ?: zips.firstOrNull { s ->
            try {
                val u = Uri.parse(s.zipUri)
                u.authority == tree.authority && DocumentsContract.getDocumentId(u) == e.docId
            } catch (_: Exception) {
                false
            }
        }
        ?: zips.firstOrNull { it.zipName.isNotEmpty() && it.zipName == e.name }
}

/** Warna label dan chip Sisa (kuning, sama dengan kategori Dokumen supaya beda dari Utuh dan Belum lengkap). */
internal val SISA_COLOR = Cyber.Warn

/**
 * v0.35.46: catatan untuk [e] hanya lewat alamat atau id dokumen yang sama. Tidak ikut tebakan lewat nama zip seperti
 * [recFor], karena keputusan Sisa berujung menghapus file.
 */
private fun recStrict(tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    val zips = sessions.filter { !it.folder }
    val uri = docUri(tree, e).toString()
    return zips.firstOrNull { it.zipUri == uri }
        ?: zips.firstOrNull { s ->
            try {
                val u = Uri.parse(s.zipUri)
                u.authority == tree.authority && DocumentsContract.getDocumentId(u) == e.docId
            } catch (_: Exception) {
                false
            }
        }
}

/** Zip [e] (catatan [rec]) yang sisa: sudah ada zip utuh [holder] untuk link dan file yang sama. */
internal class SisaHit(val e: Entry, val rec: DlSession, val holder: Entry)

private class SisaItem(val e: Entry, val rec: DlSession, val ok: Boolean)

/**
 * v0.35.46 (4.15): zip di [list] yang sisa. Zip Z sisa kalau ada zip W lain di folder yang sama, berlabel Utuh, dengan
 * link yang sama, pilihan struktur folder yang sama, dan daftar file yang mencakup semua file Z, dan W "menang" atas Z:
 * daftar W lebih besar, atau sama tetapi Z tidak Utuh, atau sama dan W lebih baru. Urutan itu tegas, jadi paling sedikit
 * satu zip utuh selalu tersisa. Yang tidak dinilai (sedang dipakai unduhan, catatan tidak pasti, zip belum bisa dicek)
 * tidak pernah ikut: bukan calon sisa dan bukan pemegang. Ukuran file bukan dasarnya.
 */
internal suspend fun findSisa(
    ctx: Context,
    tree: Uri,
    list: List<Entry>,
    sessions: List<DlSession>,
    busyZips: Set<String>,
): List<SisaHit> {
    val pairs = list.filter { it.isZip }.mapNotNull { e -> recStrict(tree, e, sessions)?.let { e to it } }
    // dua zip yang memetakan ke catatan yang sama = ambigu, tidak dinilai
    val dupe = pairs.groupingBy { it.second.zipUri }.eachCount().filterValues { it > 1 }.keys
    val items = ArrayList<SisaItem>()
    for ((e, rec) in pairs) {
        if (rec.zipUri in dupe || rec.zipUri in busyZips || rec.paths.isEmpty()) continue
        val m = withContext(Dispatchers.IO) {
            ZipMarks.gate.withPermit { ZipMarks.load(ctx, tree, e, rec, zipKey(tree, e, rec), false) }
        } ?: continue
        items.add(SisaItem(e, rec, m.kind == Mark.OK && m.total > 0 && m.total == rec.paths.size))
    }
    val hits = ArrayList<SisaHit>()
    for (z in items) {
        val zp = z.rec.paths.toSet()
        var best: SisaItem? = null
        for (w in items) {
            if (w === z || !w.ok) continue
            if (!Sessions.sameLink(w.rec.link, z.rec.link) || w.rec.keepFolders != z.rec.keepFolders) continue
            val wp = w.rec.paths.toSet()
            if (!wp.containsAll(zp)) continue
            val menang = wp.size > zp.size || !z.ok || w.rec.time > z.rec.time ||
                (w.rec.time == z.rec.time && w.rec.zipUri > z.rec.zipUri)
            if (!menang) continue
            if (best == null || w.rec.time > best.rec.time) best = w
        }
        if (best != null) hits.add(SisaHit(z.e, z.rec, best.e))
    }
    return hits
}

/** v0.35.51: `.part` [e] yang sisa: isinya sama persis dengan awal file jadi di folder yang sama. */
internal class PartSisa(val e: Entry)

/** Hasil banding `.part` dengan file jadinya; kunci memuat ukuran dan tanggal ubah keduanya. Dikosongkan tarik-ke-bawah. */
internal val partPrefixCache = LruCache<String, Boolean>(128)

/** Nama file jadi yang mungkin untuk `.part` [e]: nama tanpa `.part`, dan untuk yang disisihkan juga tanpa `(lama)`. */
internal fun finalNamesFor(e: Entry): List<String> =
    PartNames.baseCandidates(e.name).flatMap { base ->
        listOf(base, ASIDE_NAME.replace(base) { it.groupValues[2] })
    }.distinct()

/** True hanya kalau [part] tidak kosong dan tiap byte-nya sama dengan awal [full]; ragu atau gagal baca = false. */
private suspend fun isPrefixOf(ctx: Context, tree: Uri, part: Entry, full: Entry): Boolean {
    return try {
        val x = ctx.contentResolver.openInputStream(docUri(tree, part)) ?: return false
        x.use {
            val y = ctx.contentResolver.openInputStream(docUri(tree, full)) ?: return false
            y.use {
                val other = DataInputStream(y)
                val p = ByteArray(64 * 1024)
                val q = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = x.read(p)
                    if (n < 0) break
                    other.readFully(q, 0, n) // file jadi lebih pendek = galat = bukan sisa
                    for (k in 0 until n) if (p[k] != q[k]) return false
                    total += n
                }
                total > 0L
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        false
    }
}

/**
 * v0.36.589: nama file jadi saudara untuk `.part` hasil penyisihan (`x (lama).ext.part`, `x (lama 2).ext.part`):
 * nama aslinya, nama tanpa `(lama)`, dan hasil remux se-batang (`.ts`/`.dash` jadi `.mp4`). Varian bentrok
 * bernomor tidak diakui: penomoran unduhan/remux mulai dari `(2)`, sedangkan `(1)` lazim dibuat browser atau
 * salin manual, jadi file bernomor yang lebih baru bukan bukti `.part` ini sudah digantikan. Kosong kalau [e]
 * bukan `.part` penyisihan: `.part` biasa adalah bahan Lanjutkan, dan file
 * final bernama `(lama)` tanpa `.part` bisa jadi salinan penyelamatan satu-satunya, tidak pernah ikut chip Sisa.
 * Nomor `(lama 1)`/`(lama 0)` tidak pernah ditulis FolderSink (mulai tanpa nomor, lalu 2), jadi tidak diakui.
 */
internal fun asideSisaNames(e: Entry): List<String> {
    if (!e.isPart) return emptyList()
    val out = ArrayList<String>()
    fun add(name: String) {
        if (name !in out) out.add(name)
    }
    for (base in PartNames.baseCandidates(e.name)) {
        val m = ASIDE_NAME.find(base) ?: continue
        val num = m.groupValues[1].trim().toIntOrNull()
        if (num != null && num < 2) continue
        val stem = base.substring(0, m.range.first)
        val ext = m.groupValues[2]
        add(base)
        add(stem + ext)
        if (ext.lowercase() == ".ts" || ext.lowercase() == ".dash") {
            add("$stem.mp4")
        }
    }
    return out
}

/**
 * v0.36.589: true kalau [files] memuat file jadi saudara `.part` penyisihan [e] yang tidak kosong dan tidak lebih tua
 * darinya (ganti nama tidak mengubah tanggal). File lama yang sudah ada sebelum `.part` itu ditulis bukan bukti ada
 * unduhan yang lebih baru. Tanggal tidak diketahui (0) = bukan bukti.
 */
internal fun hasNewerSibling(e: Entry, files: Map<String, Entry>): Boolean =
    e.modified > 0L && asideSisaNames(e).any { name ->
        val f = files[name]
        f != null && f.size > 0L && f.modified >= e.modified
    }

/**
 * v0.35.51: `.part` di [list] yang sisa. Dasarnya isi file, bukan nama atau ukuran saja: `.part` tanpa file jadi, atau
 * yang isinya beda, adalah bahan Lanjutkan dan tidak pernah ikut. Selama ada unduhan mode folder yang jalan atau antre
 * ([folderBusy]) tidak ada `.part` yang dinilai, karena yang sedang ditulis bisa saja masih sama dengan file lama.
 * v0.36.589: pengecualian `.part` penyisihan `(lama)` ([asideSisaNames]): ia sudah digantikan percobaan unduhan
 * yang lebih baru, jadi kalau file jadi saudaranya yang lebih baru ([hasNewerSibling]) ada di folder yang sama ia tampil di chip Sisa walau isinya beda
 * dari file jadi itu (mis. segmen HLS berubah lalu diunduh ulang utuh). Tanpa file jadi saudara ia tidak tampil:
 * bisa jadi salinan penyelamatan satu-satunya. Penghapusan tetap lewat dialog Hapus sisa yang menghitung ulang.
 */
internal suspend fun findSisaPart(
    ctx: Context,
    tree: Uri,
    list: List<Entry>,
    folderBusy: Boolean,
    useCache: Boolean,
): List<PartSisa> {
    if (folderBusy) return emptyList()
    val files = list.filter { !it.isDir && !it.isPart }.associateBy { it.name }
    val hits = ArrayList<PartSisa>()
    for (e in list) {
        if (!e.isPart) continue
        // v0.36.662: sisa warisan ambigu tidak ikut chip Sisa; bisa salinan
        // satu-satunya sisa privat lama, hapusnya manual saja.
        if (PartNames.isLegacyAmbiguous(e.name)) continue
        // v0.36.589: .part penyisihan (lama) yang punya file jadi saudara lebih baru = sisa, tanpa banding isi
        if (hasNewerSibling(e, files)) {
            hits.add(PartSisa(e))
            continue
        }
        for (name in finalNamesFor(e)) {
            val full = files[name] ?: continue
            val key = "${docUri(tree, e)}|${e.size}|${e.modified}|${full.docId}|${full.size}|${full.modified}"
            val same = (if (useCache) partPrefixCache.get(key) else null)
                ?: withContext(Dispatchers.IO) { isPrefixOf(ctx, tree, e, full) }.also { partPrefixCache.put(key, it) }
            if (same) {
                hits.add(PartSisa(e))
                break
            }
        }
    }
    return hits
}

/** Buang identitas ([PartIdentity]) `.part` [e] yang baru dihapus. */
internal fun forgetPartIdentity(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>) {
    if (PartNames.isPrivatePart(e.name)) return // identitas privat hanya memori, jangan sentuh catatan normal
    for (s in sessions) {
        if (!s.folder) continue
        val id = treeIdOf(s, tree) ?: continue
        val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
        if (!e.docId.startsWith(prefix)) continue
        PartIdentity.remove(ctx, "${s.zipUri}|${e.docId.removePrefix(prefix).removeSuffix(PartNames.PART)}")
    }
}

/** Baris chip "Sisa (N)" di atas daftar; Hapus sisa muncul kalau filter menyala (yang akan dihapus terlihat dulu). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SisaBar(count: Int, on: Boolean, onToggle: () -> Unit, onDelete: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FilterChip(
            selected = on,
            onClick = onToggle,
            label = { Text(stringResource(R.string.berkas_sisa_chip, count)) },
            colors = FilterChipDefaults.filterChipColors(
                labelColor = SISA_COLOR,
                selectedContainerColor = SISA_COLOR.copy(alpha = 0.25f),
                selectedLabelColor = SISA_COLOR,
            ),
        )
        if (on) TextButton(onClick = onDelete) { Text(stringResource(R.string.berkas_sisa_delete)) }
    }
}

/** Id dokumen tree folder tujuan catatan [s] (hanya kalau penyedianya sama dengan [tree] Berkas). */
private fun treeIdOf(s: DlSession, tree: Uri): String? = try {
    val u = Uri.parse(s.zipUri)
    if (u.authority != tree.authority) null else DocumentsContract.getTreeDocumentId(u)
} catch (_: Exception) {
    null
}

/**
 * v0.35.44: catatan untuk `.part` [e] yang identitasnya tercatat ([PartIdentity], ditulis FolderSink). Identitas menyebut
 * link dan path file di share, jadi catatan yang dipilih pasti link dan filenya yang sama: tidak ada tebakan dan tidak
 * ada dialog. Kunci identitas = Uri folder tujuan catatan + nama file relatif ke folder itu. Tidak ada identitas, atau
 * tidak ada catatan yang link dan path-nya cocok = null (lanjut ke [partCandidates]).
 * v0.35.48: daftar catatan bisa tertimpa unduhan lain dari link yang sama. Kalau folder dan link-nya masih cocok,
 * catatan itu dipakai dengan daftar = path dari identitas saja (catatan tersimpan tidak diubah di sini). `.part` yang
 * sudah disisihkan `(lama)` tidak ikut: unduhan memakai nama normal, jadi akan mulai dari 0.
 */
internal fun partRecById(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>): DlSession? {
    if (PartNames.isPrivatePart(e.name)) return null // part privat tidak dilanjutkan lewat catatan normal
    for (s in sessions) {
        if (!s.folder) continue
        val id = treeIdOf(s, tree) ?: continue
        val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
        if (!e.docId.startsWith(prefix)) continue
        val rel = e.docId.removePrefix(prefix).removeSuffix(PartNames.PART)
        val rec = PartIdentity.get(ctx, "${s.zipUri}|$rel") ?: continue
        // v0.36.662: sisa warisan ambigu hanya dilanjutkan lewat catatan yang
        // terbukti ditulis jalur normal sesudah karantina ada.
        if (PartNames.isLegacyAmbiguous(e.name) && !rec.trusted) continue
        if (rec.link != Sources.keyOf(s.link)) continue
        if (s.paths.any { it == rec.path }) return s
        if (ASIDE_NAME.containsMatchIn(rel.substringAfterLast('/'))) continue
        // struktur folder mengikuti nama `.part`, bukan catatan yang tertimpa
        return s.copy(paths = listOf(rec.path), keepFolders = SubfolderLane.lepas(SubfolderLane.nama(Sources.idOf(s.link)), rel).contains('/'))
    }
    return null
}

/** Nama hasil penyisihan FolderSink: `x (lama).ext` atau `x (lama 2).ext`. */
private val ASIDE_NAME = Regex(""" \(lama( \d+)?\)(\.[^.]*)?$""")

/**
 * v0.35.44: kandidat catatan untuk `.part` tanpa identitas (dari versi lama atau data app terhapus): catatan mana pun
 * (zip atau folder) yang daftar filenya memuat nama berkas ini, satu per link (yang terbaru). User yang memilih sambil
 * melihat judul dan link; app tidak menebak (menggantikan pilihan otomatis v0.35.36 yang bisa salah share).
 */
internal fun partCandidates(ctx: Context, tree: Uri, e: Entry, sessions: List<DlSession>): List<DlSession> {
    if (PartNames.isPrivatePart(e.name)) return emptyList()
    // v0.36.662: tanpa identitas terbukti, sisa warisan ambigu tidak ditawari
    // Lanjutkan sebagai part normal a.p (bisa sisa privat lama a).
    if (PartNames.isLegacyAmbiguous(e.name)) return emptyList()
    val base = PartNames.baseName(e.name)
    val seen = HashSet<String>()
    val out = ArrayList<DlSession>()
    for (s in sessions) {
        if (s.replacedBy.isNotEmpty()) continue // zip yang sudah digantikan gabungan bukan bahan Lanjutkan (v0.35.45)
        if (s.paths.none { it.substringAfterLast('/') == base }) continue
        val key = Sources.keyOf(s.link).ifEmpty { s.link }
        if (!seen.add(key)) continue
        out.add(folderRecFor(ctx, tree, e, s))
    }
    return out
}

/**
 * Catatan folder yang menunjuk folder tujuan `.part` [e]: catatan folder yang foldernya memuat `.part` itu dipakai
 * apa adanya; selain itu catatan folder buatan (tidak disimpan) yang menunjuk folder tersimpan kalau `.part` ada di
 * dalamnya, kalau tidak folder akar Berkas. Folder itu sudah berizin (dipilih user), jadi tidak ada tree subfolder
 * baru. Lanjutkan lewat jalur biasa: Cek link, ringkasan folder, lalu `FolderSink` meneruskan dari byte terakhir
 * kalau identitas (atau, tanpa identitas, nama dan ukuran) cocok.
 */
private fun folderRecFor(ctx: Context, tree: Uri, e: Entry, s: DlSession): DlSession {
    if (s.folder) {
        val id = treeIdOf(s, tree)
        if (id != null) {
            val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
            if (e.docId.startsWith(prefix)) return s
        }
    }
    var dest: Uri = tree
    Prefs.lastFolder(ctx)?.let { saved ->
        try {
            val u = Uri.parse(saved)
            if (u.authority == tree.authority) {
                val id = DocumentsContract.getTreeDocumentId(u)
                val prefix = if (id.endsWith("/") || id.endsWith(":")) id else "$id/"
                if (e.docId.startsWith(prefix)) dest = u
            }
        } catch (_: Exception) {
            // folder tersimpan tidak terbaca: pakai akar Berkas
        }
    }
    val name = try {
        DocumentsContract.getTreeDocumentId(dest).substringAfterLast('/').substringAfterLast(':')
    } catch (_: Exception) {
        ""
    }
    return s.copy(zipUri = dest.toString(), zipName = name, folder = true)
}
