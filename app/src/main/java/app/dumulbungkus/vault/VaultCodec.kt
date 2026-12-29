package app.dumulbungkus.vault

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

/** Isi/struktur vault tidak wajar (terpotong, panjang tidak masuk akal, entri tidak sah, ...). */
class VaultFormatException(message: String) : Exception(message)

/**
 * v0.36.395 (password manager, batch 2): isi vault (daftar entri) <-> byte, format biner sederhana: skema 1 byte, jumlah entri
 * (int), lalu per entri string berawalan panjang (UTF-8 ketat), penanda origin 0/1, dan dua cap waktu. Sengaja bukan JSON:
 * tanpa org.json (stub di tes JVM) dan tanpa kunci teks yang membocorkan bentuk isi. Pembaca tahan input jahat: batas jumlah
 * entri dan panjang string dicek SEBELUM mengalokasi, panjang yang melebihi sisa data ditolak, sisa byte di ujung ditolak.
 */
object VaultCodec {
    const val SCHEMA = 1
    const val MAX_ENTRIES = 5_000
    private const val MAX_STRING_BYTES = 32_768

    fun encode(entries: List<VaultEntry>): ByteArray {
        require(entries.size <= MAX_ENTRIES) { "terlalu banyak entri" }
        val bos = BufferHapus()
        try {
            val out = DataOutputStream(bos)
            out.writeByte(SCHEMA)
            out.writeInt(entries.size)
            for (e in entries) {
                writeStr(out, e.id)
                writeStr(out, e.title)
                val origin = e.origin
                if (origin == null) {
                    out.writeByte(0)
                } else {
                    out.writeByte(1)
                    writeStr(out, origin)
                }
                writeStr(out, e.username)
                writeStr(out, e.password)
                writeStr(out, e.notes)
                out.writeLong(e.createdAt)
                out.writeLong(e.updatedAt)
            }
            out.flush()
            return bos.toByteArray()
        } finally { bos.hapus() }
    }

    /** Melempar [VaultFormatException] untuk input apa pun yang tidak wajar (tidak pernah exception jenis lain). */
    fun decode(bytes: ByteArray): List<VaultEntry> {
        val bin = ByteArrayInputStream(bytes)
        val inp = DataInputStream(bin)
        try {
            if (inp.readUnsignedByte() != SCHEMA) throw VaultFormatException("skema vault tidak dikenal")
            val n = inp.readInt()
            if (n < 0 || n > MAX_ENTRIES) throw VaultFormatException("jumlah entri tidak wajar")
            val list = ArrayList<VaultEntry>(minOf(n, 64))
            val seen = HashSet<String>()
            for (i in 0 until n) {
                val id = readStr(inp, bin)
                val title = readStr(inp, bin)
                val origin = when (inp.readUnsignedByte()) {
                    0 -> null
                    1 -> readStr(inp, bin)
                    else -> throw VaultFormatException("penanda origin tidak sah")
                }
                val username = readStr(inp, bin)
                val password = readStr(inp, bin)
                val notes = readStr(inp, bin)
                val created = inp.readLong()
                val updated = inp.readLong()
                val e = VaultEntry(id, title, origin, username, password, notes, created, updated)
                val masalah = e.problem()
                if (masalah != null) throw VaultFormatException("entri tidak sah: $masalah")
                if (!seen.add(e.id)) throw VaultFormatException("id entri ganda")
                list.add(e)
            }
            if (bin.available() != 0) throw VaultFormatException("sisa data tak terduga")
            return list
        } catch (e: EOFException) {
            throw VaultFormatException("data vault terpotong")
        } catch (e: IOException) {
            throw VaultFormatException("data vault rusak")
        }
    }

    /** v0.36.713 r2: array lama yang ditinggal saat buffer tumbuh ikut dinolin, bukan cuma yang terakhir. */
    private class BufferHapus : ByteArrayOutputStream() {
        override fun write(b: Int) {
            val lama = buf
            super.write(b)
            if (buf !== lama) lama.fill(0)
        }
        override fun write(b: ByteArray, off: Int, len: Int) {
            val lama = buf
            super.write(b, off, len)
            if (buf !== lama) lama.fill(0)
        }
        fun hapus() = buf.fill(0)
    }

    private fun writeStr(out: DataOutputStream, s: String) {
        val b = s.toByteArray(Charsets.UTF_8)
        require(b.size <= MAX_STRING_BYTES) { "string terlalu panjang" }
        out.writeInt(b.size)
        try { out.write(b) } finally { b.fill(0) }
    }

    private fun readStr(inp: DataInputStream, bin: ByteArrayInputStream): String {
        val len = inp.readInt()
        if (len < 0 || len > MAX_STRING_BYTES || len > bin.available()) throw VaultFormatException("panjang string tidak wajar")
        val b = ByteArray(len)
        try {
            inp.readFully(b)
            return Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(b)).toString()
        } finally { b.fill(0) }
    }
}
