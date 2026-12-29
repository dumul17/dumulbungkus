package app.dumulbungkus.vault

import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.security.SecureRandom

/**
 * v0.36.404 (password manager, sisipan impor CSV): impor CSV password Brave/Chrome (`name,url,username,password[,note]`) ke vault.
 * Arahnya SATU JALAN: CSV polos boleh masuk, ekspor CSV tidak pernah dibuat — berkas CSV berisi semua password dalam teks polos,
 * jadi sesudah impor UI wajib menyuruh user menghapus berkasnya. Murni JVM, tanpa API Android.
 *
 * Parser RFC 4180 sungguhan (kolom berkutip, koma/newline di dalam kutip, kutip ganda `""`, CRLF/LF, BOM UTF-8) — bukan `split(',')`,
 * karena password berisi koma/kutip adalah kasus normal. Header dikenali toleran urutan: wajib `url`, `username`, `password`;
 * `name` dan `note` opsional. Header tidak cocok / bukan UTF-8 = bukan CSV password, [parse] mengembalikan null dan pemanggil
 * menampilkan galat lama.
 *
 * Pemetaan baris: `name` -> judul (kosong -> host origin), `url` -> origin https kanonik lewat [VaultForm.normalizeOrigin];
 * URL yang tidak lolos origin (http, `android://`, bentuk aneh) TIDAK dibuang: masuk sebagai entri tanpa situs (origin null,
 * tidak ikut autofill) dengan URL asal di catatan. `username` dipangkas, `password` TIDAK dipangkas (spasi ujung bisa bagian
 * sandi). Baris rusak (kolom kurang, password kosong, melanggar batas [VaultEntry]) dilewati dan dihitung di [Result.skipped],
 * bukan menggagalkan seluruh impor. ID dibangkitkan baru — CSV tidak punya ID dan ID dari luar tidak boleh dipercaya.
 * Hasilnya `List<VaultEntry>` biasa: pratinjau/merge/simpan atomik memakai jalur impor `.dbvx` yang sama persis.
 */
object VaultCsv {
    class Result(val entries: List<VaultEntry>, val skipped: Int)

    private val random = SecureRandom()

    private fun newId(): String {
        val b = ByteArray(16)
        random.nextBytes(b)
        return b.joinToString("") { "%02x".format(it) }
    }

    /** Kenali + uraikan [bytes] sebagai CSV password; null kalau bukan. [now] jadi createdAt/updatedAt semua entri. */
    fun parse(bytes: ByteArray, now: Long, idOf: () -> String = ::newId): Result? {
        val text = decodeUtf8(bytes) ?: return null
        val (rows, terpotong) = rows(text)
        val head = rows.firstOrNull { it.any { c -> c.isNotBlank() } } ?: return null
        val cols = head.map { it.trim().lowercase() }
        val iUrl = cols.indexOf("url")
        val iUser = cols.indexOf("username")
        val iPass = cols.indexOf("password")
        if (iUrl < 0 || iUser < 0 || iPass < 0) return null
        val iName = cols.indexOf("name")
        val iNote = cols.indexOf("note").takeIf { it >= 0 } ?: cols.indexOf("notes")
        val need = maxOf(iUrl, iUser, iPass) + 1

        val entries = ArrayList<VaultEntry>()
        var skipped = 0
        var seenHeader = false
        val terlihat = HashSet<List<String?>>()
        for ((indeks, row) in rows.withIndex()) {
            // v0.36.698: kutip tak tertutup di akhir berkas = baris terakhir terpotong;
            // kata sandinya bisa salah tanpa kelihatan, jadi baris itu dilewati terhitung.
            // v0.36.719: tanpa baris baru penutup pun sama, potongan di tengah kata sandi
            // tanpa kutip tidak bisa dibedakan dari berkas sah; ekspor sah selalu menutup baris
            val tertutup = text.endsWith('\n') || text.endsWith('\r')
            if ((terpotong || !tertutup) && indeks == rows.lastIndex) {
                if (row.any { it.isNotBlank() }) skipped++
                continue
            }
            if (!seenHeader) {
                if (row === head) seenHeader = true
                continue
            }
            if (row.all { it.isBlank() }) continue
            if (entries.size >= VaultCodec.MAX_ENTRIES || row.size < need) {
                skipped++
                continue
            }
            val password = row[iPass]
            if (password.isEmpty()) {
                skipped++
                continue
            }
            val url = row[iUrl].trim()
            val origin: String?
            var notes = if (iNote >= 0 && iNote < row.size) row[iNote] else ""
            when (val o = VaultForm.normalizeOrigin(url)) {
                is VaultForm.OriginResult.Ok -> origin = o.origin
                is VaultForm.OriginResult.Bad -> {
                    origin = null
                    if (url.isNotEmpty()) notes = if (notes.isEmpty()) "URL asal: $url" else "$notes\nURL asal: $url"
                }
            }
            var title = if (iName >= 0 && iName < row.size) row[iName].trim() else ""
            if (title.isEmpty()) {
                title = when {
                    origin != null -> CaptureClassify.titleFor(origin)
                    url.isNotEmpty() -> url.substringAfter("://").substringBefore('/').ifBlank { url }
                    else -> "Impor CSV"
                }
            }
            val e = VaultEntry(idOf(), title, origin, row[iUser].trim(), password, notes, now, now)
            // baris identik persis di berkas yang sama masuk sekali saja, sisanya terhitung
            val kunci = listOf(e.title, e.origin, e.username, e.password, e.notes)
            if (e.problem() != null || !terlihat.add(kunci)) skipped++ else entries.add(e)
        }
        return Result(entries, skipped)
    }

    private fun decodeUtf8(bytes: ByteArray): String? {
        val start = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) 3 else 0
        return try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, start, bytes.size - start))
                .toString()
        } catch (e: Exception) {
            null
        }
    }

    /** Pecah teks jadi baris/kolom RFC 4180. Boolean kedua: kutip tak tertutup di akhir berkas (baris terakhir terpotong). */
    private fun rows(text: String): Pair<List<List<String>>, Boolean> {
        val out = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() {
            row.add(cell.toString())
            cell.setLength(0)
        }
        fun endRow() {
            endCell()
            out.add(row)
            row = ArrayList()
        }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted -> when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                        cell.append('"')
                        i++
                    }
                    c == '"' -> quoted = false
                    else -> cell.append(c)
                }
                c == '"' && cell.isEmpty() -> quoted = true
                c == ',' -> endCell()
                c == '\r' -> {
                    if (i + 1 < text.length && text[i + 1] == '\n') i++
                    endRow()
                }
                c == '\n' -> endRow()
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty() || quoted) endRow()
        return out to quoted
    }
}
