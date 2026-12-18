package app.dumulbungkus.vault

import java.security.SecureRandom

/**
 * v0.36.395 (password manager, batch 2): generator kata sandi. Sumber acak [SecureRandom], pilihan seragam (`nextInt(batas)`, tanpa
 * modulo yang berat sebelah). Tiap kelas yang dinyalakan dijamin muncul minimal sekali, sisanya dari gabungan kelas, lalu diacak
 * (Fisher-Yates) supaya posisi karakter wajib tidak bisa ditebak. [avoidAmbiguous] membuang `I l 1 O 0 o`.
 */
object PasswordGenerator {
    const val MIN_LENGTH = 8
    const val MAX_LENGTH = 128
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{};:,.?"
    private const val AMBIGUOUS = "Il1O0o"
    private val secure = SecureRandom()

    class Options(
        val length: Int = 20,
        val lower: Boolean = true,
        val upper: Boolean = true,
        val digits: Boolean = true,
        val symbols: Boolean = true,
        val avoidAmbiguous: Boolean = true,
    )

    /** [nextInt] (batas) -> bilangan di [0, batas); bawaan [SecureRandom]. Melempar [IllegalArgumentException] untuk opsi tidak sah. */
    fun generate(o: Options = Options(), nextInt: (Int) -> Int = { b -> secure.nextInt(b) }): String {
        val pools = ArrayList<String>()
        if (o.lower) pools.add(LOWER)
        if (o.upper) pools.add(UPPER)
        if (o.digits) pools.add(DIGITS)
        if (o.symbols) pools.add(SYMBOLS)
        require(pools.isNotEmpty()) { "pilih minimal satu jenis karakter" }
        require(o.length in MIN_LENGTH..MAX_LENGTH) { "panjang harus $MIN_LENGTH sampai $MAX_LENGTH" }
        val usable = pools.map { p -> if (o.avoidAmbiguous) p.filter { it !in AMBIGUOUS } else p }
        val all = usable.joinToString("")
        val out = CharArray(o.length)
        for (i in usable.indices) out[i] = usable[i][nextInt(usable[i].length)]
        for (i in usable.size until o.length) out[i] = all[nextInt(all.length)]
        for (i in o.length - 1 downTo 1) {
            val j = nextInt(i + 1)
            val t = out[i]
            out[i] = out[j]
            out[j] = t
        }
        return String(out)
    }
}
