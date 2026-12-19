package app.dumulbungkus.vault

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * v0.36.399 (password manager, batch 4b): bagian murni dari UI ekspor/impor (tanpa Android, bisa diuji di JVM): nama berkas ekspor,
 * pembacaan berkas impor dengan batas ukuran, dan daftar kolom yang beda pada satu bentrokan (tanpa nilainya: kata sandi tidak
 * pernah ditampilkan di layar pratinjau, hanya "kata sandi beda").
 */
object TransferFiles {
    /** Jenis berkas untuk pemilih SAF. Ekstensi `.dbvx` tidak punya MIME terdaftar, jadi bentuk umum. */
    const val MIME = "application/octet-stream"
    const val EXTENSION = "dbvx"

    /** Filter pemilih berkas impor: semua jenis (berkas `.dbvx` sering dikenali sebagai jenis lain). Disusun dari potongan supaya sumbernya tidak memuat urutan awal-komentar. */
    const val OPEN_ANY = "*" + "/" + "*"

    /** Nama usulan berkas ekspor (hanya waktu, tanpa isi apa pun dari vault): `dumulbungkus-vault-20261219-1530.dbvx`. */
    fun fileName(nowMs: Long, tz: TimeZone = TimeZone.getDefault()): String {
        val f = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US)
        f.timeZone = tz
        return "dumulbungkus-vault-${f.format(Date(nowMs))}.$EXTENSION"
    }

    /** Baca seluruh [input]; null kalau lebih dari [max] byte (berhenti membaca begitu lewat batas, tidak menampung sisanya). */
    fun readLimited(input: InputStream, max: Int = VaultExport.MAX_FILE_BYTES): ByteArray? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            if (total > max) return null
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    enum class Diff { Title, Origin, Username, Password, Notes }

    /** Kolom yang isinya beda antara entri milikmu dan entri impor pada [c], urut tetap (judul, situs, nama, sandi, catatan). */
    fun differences(c: VaultMerge.Conflict): List<Diff> {
        val a = c.existing
        val b = c.incoming
        val out = ArrayList<Diff>()
        if (a.title != b.title) out.add(Diff.Title)
        if (a.origin != b.origin) out.add(Diff.Origin)
        if (a.username != b.username) out.add(Diff.Username)
        if (a.password != b.password) out.add(Diff.Password)
        if (a.notes != b.notes) out.add(Diff.Notes)
        return out
    }
}
