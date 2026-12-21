package app.dumulbungkus.core

import kotlin.math.pow

/**
 * v0.36.476 (tema ekspor-impor, patch 3): kontras warna teks terhadap latarnya, murni (JVM). Dipakai pratinjau impor tema untuk
 * MEMPERINGATKAN, tidak pernah memblokir: tema itu milik pengguna, yang penting dia tidak kaget ("teks di latar cuma 2,1:1").
 *
 * Rumus WCAG: kecerahan relatif sRGB, rasio = (terang + 0,05) / (gelap + 0,05). Permukaan kartu tembus pandang, jadi dihitung setelah
 * ditumpuk di atas warna tengah latar ([ThemePalette.background]); teks bertransparansi juga ditumpuk di atas latarnya dulu.
 * Palet bawaan harus lolos semua pemeriksaan (dikunci `ThemeContrastTest`).
 */
object ThemeContrast {
    /** Teks: WCAG AA. */
    const val MIN_TEKS = 4.5

    /** Warna antarmuka non-teks (aksen di atas kartu): WCAG 1.4.11. */
    const val MIN_AKSEN = 3.0

    private fun lin(c: Int): Double {
        val s = c / 255.0
        return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4)
    }

    /** Kecerahan relatif 0..1 dari bagian RGB sebuah ARGB (alpha diabaikan). */
    fun kecerahan(argb: Long): Double {
        val r = ((argb shr 16) and 0xFF).toInt()
        val g = ((argb shr 8) and 0xFF).toInt()
        val b = (argb and 0xFF).toInt()
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    /** Tumpuk [depan] (boleh tembus pandang) di atas [belakang]; hasilnya buram. */
    fun tumpuk(depan: Long, belakang: Long): Long {
        val a = ((depan shr 24) and 0xFF) / 255.0
        fun mix(shift: Int): Long {
            val f = ((depan shr shift) and 0xFF).toDouble()
            val k = ((belakang shr shift) and 0xFF).toDouble()
            return Math.round(f * a + k * (1 - a))
        }
        return 0xFF000000L or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }

    /** Rasio kontras 1..21 antara dua warna (yang tembus pandang dibaca apa adanya pada RGB-nya). */
    fun rasio(a: Long, b: Long): Double {
        val x = kecerahan(a)
        val y = kecerahan(b)
        return (maxOf(x, y) + 0.05) / (minOf(x, y) + 0.05)
    }

    /** Satu angka dengan koma desimal ala Indonesia, satu desimal ("2,1"). */
    fun teks(r: Double): String = String.format(java.util.Locale.US, "%.1f", r).replace('.', ',')

    /** Daftar peringatan kontras untuk [p] (kosong = aman). Urutan tetap. */
    fun peringatan(p: ThemePalette): List<String> {
        val out = mutableListOf<String>()
        val kartu = tumpuk(p.surface, p.background)
        fun periksa(nama: String, depan: Long, latar: Long, min: Double, akhir: String) {
            val r = rasio(tumpuk(depan, latar), latar)
            if (r < min) out += "$nama cuma ${teks(r)}:1 (butuh ${teks(min).removeSuffix(",0")}:1), $akhir"
        }
        // teks di latar: yang terburuk dari tiga ujung gradien
        val terburuk = listOf(p.backgroundTop, p.background, p.backgroundBottom).minByOrNull { rasio(tumpuk(p.onBackground, it), it) }!!
        periksa("Teks di latar", p.onBackground, terburuk, MIN_TEKS, "susah dibaca")
        periksa("Teks di kartu", p.onSurface, kartu, MIN_TEKS, "susah dibaca")
        periksa("Teks kedua di kartu", p.onSurfaceVariant, kartu, MIN_TEKS, "susah dibaca")
        periksa("Teks tombol utama", p.onPrimary, p.primary, MIN_TEKS, "susah dibaca")
        periksa("Warna utama di kartu", p.primary, kartu, MIN_AKSEN, "susah terlihat")
        return out
    }
}
