package app.dumulbungkus.core

/**
 * v0.36.474 (tema ekspor-impor, patch 1): baca/tulis berkas tema JSON, murni Kotlin (tanpa org.json, yang di test JVM hanya stub
 * Android). Berkas tema datang dari luar, jadi diperlakukan seperti impor vault/CSV: tidak dipercaya.
 *
 * Bentuk: `{"bungkusTema": 1, "nama": "Hijau Daun", "warna": {"background": "#28733A", ...}}`, warna `#RRGGBB` atau `#AARRGGBB`.
 * - `bungkusTema` wajib; versi lebih baru dari [VERSI] ditolak, bukan ditebak.
 * - nilai warna tidak valid -> SELURUH impor ditolak dan pesannya menyebut kuncinya (tidak diam-diam jadi hitam).
 * - kunci hilang -> jatuh ke [ThemePalette.Bawaan] per kunci; kunci tak dikenal diabaikan (dilaporkan di [Hasil.Ok.kunciTakDikenal]).
 * - batas [MAKS_KARAKTER] untuk seluruh teks, [MAKS_NAMA] untuk nama (karakter kontrol dibuang), kedalaman JSON dibatasi.
 */
object ThemeJson {
    const val VERSI = 1
    const val MAKS_KARAKTER = 64 * 1024

    /** Batas BYTE berkas yang dibaca dari luar (sebelum didekode), supaya berkas raksasa tidak pernah dimuat utuh ke memori. */
    const val MAKS_BYTES = 64 * 1024

    const val PESAN_TERLALU_BESAR = "Berkas terlalu besar (maksimal 64 KB)"

    /** Nama tema bawaan di berkas ekspor (tema aktif bawaan tidak punya nama tersimpan). */
    const val NAMA_BAWAAN = "Bungkus Gelap"
    const val MAKS_NAMA = 40
    private const val MAKS_DALAM = 8

    sealed class Hasil {
        data class Ok(val nama: String, val palet: ThemePalette, val kunciTakDikenal: List<String>) : Hasil()
        data class Gagal(val pesan: String) : Hasil()
    }

    /** `#RRGGBB` (alpha penuh) atau `#AARRGGBB` -> ARGB; null kalau bentuknya salah. */
    fun parseWarna(s: String): Long? {
        val t = s.trim()
        if (t.length != 7 && t.length != 9) return null
        if (t[0] != '#') return null
        var v = 0L
        for (i in 1 until t.length) {
            val d = Character.digit(t[i], 16)
            if (d < 0) return null
            v = (v shl 4) or d.toLong()
        }
        return if (t.length == 7) v or 0xFF000000L else v
    }

    /** ARGB -> `#RRGGBB` kalau alpha penuh, selain itu `#AARRGGBB`; huruf besar. */
    fun formatWarna(v: Long): String {
        val a = ((v shr 24) and 0xFF).toInt()
        val rgb = (v and 0xFFFFFF).toInt()
        return if (a == 0xFF) "#%06X".format(rgb) else "#%02X%06X".format(a, rgb)
    }

    /**
     * v0.36.476: baca [input] paling banyak [MAKS_BYTES] byte; null kalau lebih besar. Berhenti membaca begitu melewati batas
     * (berkas dari luar tidak dipercaya, jangan baca sampai habis).
     */
    fun bacaBatas(input: java.io.InputStream): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAKS_BYTES) return null
        }
        return out.toByteArray()
    }

    /** Baca berkas dari luar dengan batas ukuran lalu [parse]: jalan masuk tunggal impor tema. */
    fun baca(input: java.io.InputStream): Hasil {
        val b = bacaBatas(input) ?: return Hasil.Gagal(PESAN_TERLALU_BESAR)
        return parseBytes(b)
    }

    /** Dekode UTF-8 lalu [parse]; melewati [MAKS_BYTES] ditolak dengan pesan yang sama dengan batas karakter. */
    fun parseBytes(b: ByteArray): Hasil {
        if (b.size > MAKS_BYTES) return Hasil.Gagal(PESAN_TERLALU_BESAR)
        return parse(String(b, Charsets.UTF_8))
    }

    /** Nama berkas ekspor: `bungkus-tema-<nama>.json`, nama dijadikan huruf kecil/angka/strip (ASCII); kosong jadi `tema`. */
    fun namaBerkas(nama: String): String {
        val slug = StringBuilder()
        for (c in nama.lowercase()) {
            val ok = c in 'a'..'z' || c in '0'..'9'
            if (ok) slug.append(c) else if (slug.isNotEmpty() && slug.last() != '-') slug.append('-')
        }
        val isi = slug.toString().trim('-').ifEmpty { "tema" }
        return "bungkus-tema-$isi.json"
    }

    fun bersihkanNama(s: String): String = s.filterNot { it.isISOControl() }.trim().take(MAKS_NAMA)

    /** Tulis palet LENGKAP (semua kunci) supaya berkas hasil ekspor selalu utuh. */
    fun serialize(nama: String, p: ThemePalette): String {
        val sb = StringBuilder()
        sb.append("{\n  \"bungkusTema\": ").append(VERSI).append(",\n  \"nama\": ").append(kutip(bersihkanNama(nama))).append(",\n  \"warna\": {\n")
        val m = p.toMap()
        var i = 0
        for ((k, v) in m) {
            sb.append("    ").append(kutip(k)).append(": ").append(kutip(formatWarna(v)))
            sb.append(if (++i < m.size) ",\n" else "\n")
        }
        sb.append("  }\n}\n")
        return sb.toString()
    }

    fun parse(teks: String): Hasil {
        if (teks.length > MAKS_KARAKTER) return Hasil.Gagal(PESAN_TERLALU_BESAR)
        val akar = try {
            Pembaca(teks.removePrefix("\uFEFF")).bacaDokumen()
        } catch (e: GalatJson) {
            return Hasil.Gagal("Bukan JSON yang valid: ${e.message}")
        }
        if (akar !is Map<*, *>) return Hasil.Gagal("Isi berkas harus berupa objek JSON")
        val ver = akar["bungkusTema"] ?: return Hasil.Gagal("Bukan berkas tema Bungkus (kunci \"bungkusTema\" tidak ada)")
        val verInt = (ver as? Angka)?.nilaiBulat() ?: return Hasil.Gagal("\"bungkusTema\" harus berupa angka bulat")
        if (verInt < 1) return Hasil.Gagal("\"bungkusTema\" tidak valid ($verInt)")
        if (verInt > VERSI) return Hasil.Gagal("Berkas tema versi $verInt, app ini baru mengenal versi $VERSI. Perbarui app dulu")
        val nama = when (val n = akar["nama"]) {
            null -> ""
            is String -> bersihkanNama(n)
            else -> return Hasil.Gagal("\"nama\" harus berupa teks")
        }
        val warna = when (val w = akar["warna"]) {
            null -> emptyMap<Any?, Any?>()
            is Map<*, *> -> w
            else -> return Hasil.Gagal("\"warna\" harus berupa objek")
        }
        val dikenal = ThemePalette.Bawaan.toMap().keys
        val nilai = linkedMapOf<String, Long>()
        val takDikenal = mutableListOf<String>()
        for ((k, v) in warna) {
            val kunci = k as String
            if (kunci !in dikenal) {
                takDikenal += kunci
                continue
            }
            val s = v as? String ?: return Hasil.Gagal("Warna \"$kunci\" harus berupa teks #RRGGBB atau #AARRGGBB")
            nilai[kunci] = parseWarna(s) ?: return Hasil.Gagal("Warna \"$kunci\" tidak valid: ${s.take(20)}")
        }
        return Hasil.Ok(nama, ThemePalette.fromMap(nilai), takDikenal)
    }

    private fun kutip(s: String): String {
        val sb = StringBuilder("\"")
        for (c in s) {
            when {
                c == '"' -> sb.append("\\\"")
                c == '\\' -> sb.append("\\\\")
                c.code < 0x20 -> sb.append("\\u%04x".format(c.code))
                else -> sb.append(c)
            }
        }
        return sb.append('"').toString()
    }

    private class GalatJson(msg: String) : Exception(msg)

    /** Angka JSON apa adanya (teks); hanya dipakai untuk versi. */
    private class Angka(val mentah: String) {
        fun nilaiBulat(): Int? = mentah.toIntOrNull()
    }

    /** Pembaca JSON kecil: objek, larik, teks, angka, true/false/null; kedalaman dan posisi dilaporkan di pesan galat. */
    private class Pembaca(private val s: String) {
        private var i = 0

        fun bacaDokumen(): Any? {
            lewatiSpasi()
            val v = bacaNilai(0)
            lewatiSpasi()
            if (i != s.length) gagal("sisa isi setelah objek")
            return v
        }

        private fun gagal(msg: String): Nothing = throw GalatJson("$msg (posisi $i)")

        private fun lewatiSpasi() {
            while (i < s.length && (s[i] == ' ' || s[i] == '\n' || s[i] == '\r' || s[i] == '\t')) i++
        }

        private fun bacaNilai(dalam: Int): Any? {
            if (dalam > MAKS_DALAM) gagal("terlalu bersarang")
            if (i >= s.length) gagal("berakhir mendadak")
            return when (val c = s[i]) {
                '{' -> bacaObjek(dalam)
                '[' -> bacaLarik(dalam)
                '"' -> bacaTeks()
                't' -> harfiah("true", true)
                'f' -> harfiah("false", false)
                'n' -> harfiah("null", null)
                else -> if (c == '-' || c in '0'..'9') bacaAngka() else gagal("karakter tak terduga '$c'")
            }
        }

        private fun harfiah(kata: String, nilai: Any?): Any? {
            if (!s.startsWith(kata, i)) gagal("karakter tak terduga")
            i += kata.length
            return nilai
        }

        private fun bacaAngka(): Angka {
            val mulai = i
            if (s[i] == '-') i++
            while (i < s.length && (s[i] in '0'..'9' || s[i] == '.' || s[i] == 'e' || s[i] == 'E' || s[i] == '+' || s[i] == '-')) i++
            if (i == mulai || (i == mulai + 1 && s[mulai] == '-')) gagal("angka tidak valid")
            return Angka(s.substring(mulai, i))
        }

        private fun bacaTeks(): String {
            i++ // "
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) gagal("teks tidak ditutup")
                val c = s[i++]
                when {
                    c == '"' -> return sb.toString()
                    c == '\\' -> {
                        if (i >= s.length) gagal("teks tidak ditutup")
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) gagal("escape \\u terpotong")
                                val kode = s.substring(i, i + 4).toIntOrNull(16) ?: gagal("escape \\u tidak valid")
                                sb.append(kode.toChar())
                                i += 4
                            }
                            else -> gagal("escape tidak dikenal")
                        }
                    }
                    c.code < 0x20 -> gagal("karakter kontrol di dalam teks")
                    else -> sb.append(c)
                }
            }
        }

        private fun bacaLarik(dalam: Int): List<Any?> {
            i++ // [
            val hasil = mutableListOf<Any?>()
            lewatiSpasi()
            if (i < s.length && s[i] == ']') {
                i++
                return hasil
            }
            while (true) {
                lewatiSpasi()
                hasil += bacaNilai(dalam + 1)
                lewatiSpasi()
                if (i >= s.length) gagal("larik tidak ditutup")
                when (s[i++]) {
                    ',' -> continue
                    ']' -> return hasil
                    else -> gagal("diharapkan , atau ]")
                }
            }
        }

        private fun bacaObjek(dalam: Int): Map<String, Any?> {
            i++ // {
            val hasil = linkedMapOf<String, Any?>()
            lewatiSpasi()
            if (i < s.length && s[i] == '}') {
                i++
                return hasil
            }
            while (true) {
                lewatiSpasi()
                if (i >= s.length || s[i] != '"') gagal("diharapkan nama kunci")
                val k = bacaTeks()
                lewatiSpasi()
                if (i >= s.length || s[i] != ':') gagal("diharapkan :")
                i++
                lewatiSpasi()
                hasil[k] = bacaNilai(dalam + 1)
                lewatiSpasi()
                if (i >= s.length) gagal("objek tidak ditutup")
                when (s[i++]) {
                    ',' -> continue
                    '}' -> return hasil
                    else -> gagal("diharapkan , atau }")
                }
            }
        }
    }
}
