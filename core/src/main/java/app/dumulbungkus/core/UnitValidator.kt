package app.dumulbungkus.core

/**
 * v0.36.675 (batch refactor 12): vonis validator satu potongan HLS, murni tanpa IO.
 *
 * Dulu keputusan yang sama ditulis dua kali di penulis sekuensial dan paralel
 * HlsTransport: ukuran terbukti ([knownSize] >= 0), deklarasi provisional sesi
 * lalu (disimpan negatif -ukuran-1), dan titik cek CRC catatan persisten +
 * ekor memori. Urutan cek dan bunyi pesannya beda nyata antar jalur, jadi
 * konteksnya eksplisit dan pemanggil tetap yang memformat pesan/melempar
 * FATAL; yang disatukan hanya keputusannya. Fetch potongan tidak digabung.
 */
object UnitValidator {

    /** Titik cek CRC: byte [len] pertama potongan [index] harus ber-CRC [crc]. */
    data class CekCrc(val index: Int, val len: Long, val crc: Long)

    enum class Konteks { SEKUENSIAL, PARALEL }

    /** Vonis gagal; null dari fungsi di bawah = lolos. Angka dibawa apa adanya untuk pesan pemanggil. */
    sealed interface Vonis {
        /** Potongan sekarang lebih pendek dari byte yang sudah tertulis. */
        data class Menyusut(val tertulis: Long, val sekarang: Long) : Vonis

        /** Ukuran berubah dari catatan terbukti [dulu]; [tertulis] byte sudah ada di tujuan. */
        data class BerubahUkuran(val dulu: Long, val sekarang: Long, val tertulis: Long) : Vonis

        /** Aliran melewati ukuran terbukti selagi dibaca; total akhir belum diketahui. */
        data class LebihPanjang(val dulu: Long) : Vonis

        /** Aliran melewati deklarasi provisional selagi dibaca. */
        data class LewatProvisional(val provisional: Long) : Vonis

        /** CRC byte yang sudah tertulis tidak cocok dengan versi sekarang. */
        data object BerubahIsi : Vonis
    }

    /** Deklarasi provisional dari catatan mentah: -ukuran-1 jadi ukuran, selain itu -1 (tidak ada). */
    fun provisionalDari(raw: Long): Long = if (raw < -1L) -raw - 1L else -1L

    /**
     * Titik cek CRC yang berlaku untuk potongan [index] dengan [already] byte
     * sudah tertulis: catatan persisten dulu, lalu ekor memori sesi ini hanya
     * bila lebih panjang dari catatan persisten. Catatan yang lebih panjang
     * dari [already] tidak dipakai (byte di tujuan lebih pendek dari catatan).
     */
    fun cekTerpilih(index: Int, already: Long, recorded: CekCrc?, tail: CekCrc?): List<CekCrc> {
        val rec = recorded?.takeIf { it.index == index && it.len in 1..already }
        val ekor = tail?.takeIf { it.index == index && it.len in 1..already && it.len > (rec?.len ?: 0L) }
        return listOfNotNull(rec, ekor)
    }

    /**
     * Cek deklarasi ukuran sebelum byte apa pun ditulis (sekuensial): hanya
     * bila ada byte tertulis sebelum pemotongan ekor ([writtenBefore]),
     * ukuran terbukti ada, tidak terenkripsi, dan deklarasi positif beda.
     */
    fun deklarasi(writtenBefore: Long, knownSize: Long, declared: Long, terenkripsi: Boolean): Vonis? {
        if (writtenBefore <= 0L || knownSize < 0L || terenkripsi) return null
        if (declared <= 0L || declared == knownSize) return null
        return if (declared < writtenBefore) Vonis.Menyusut(writtenBefore, declared)
        else Vonis.BerubahUkuran(knownSize, declared, writtenBefore)
    }

    /** Cek selagi aliran dibaca (sekuensial): total melewati catatan = versi lain. */
    fun aliran(already: Long, knownSize: Long, provisional: Long, total: Long): Vonis? {
        if (already > 0L && knownSize >= 0L && total > knownSize) return Vonis.LebihPanjang(knownSize)
        if (already > 0L && provisional >= 0L && total > provisional) return Vonis.LewatProvisional(provisional)
        return null
    }

    /**
     * Vonis ukuran akhir potongan. Urutan per konteks persis jalur lama:
     * sekuensial menilai catatan CRC lalu byte tertulis lalu [writtenBefore];
     * paralel menilai provisional (menyusut hanya tanpa catatan persisten)
     * lalu ukuran terbukti lawan [writtenBefore]. CRC dinilai terpisah
     * ([crc]) karena posisinya terhadap cek ukuran beda antar jalur.
     */
    fun akhir(
        konteks: Konteks,
        already: Long,
        writtenBefore: Long,
        knownSize: Long,
        provisional: Long,
        recordedLen: Long?,
        tailLen: Long?,
        total: Long,
    ): Vonis? {
        return when (konteks) {
        Konteks.SEKUENSIAL -> {
            if (recordedLen != null && total < recordedLen) return Vonis.Menyusut(already, total)
            if (tailLen != null && total < tailLen) return Vonis.Menyusut(already, total)
            // tanpa catatan ukuran, [already] bisa mencakup potongan berikutnya
            if ((knownSize >= 0L || (recordedLen == null && provisional >= 0L)) && total < already) {
                return Vonis.Menyusut(already, total)
            }
            if (writtenBefore > 0L && knownSize >= 0L && total != knownSize) {
                return if (total < writtenBefore) Vonis.Menyusut(writtenBefore, total)
                else Vonis.BerubahUkuran(knownSize, total, writtenBefore)
            }
            null
        }
        Konteks.PARALEL -> {
            if (already > 0L && provisional >= 0L && recordedLen == null && total < already) {
                return Vonis.Menyusut(already, total)
            }
            if (already > 0L && provisional >= 0L && total > provisional) {
                return Vonis.BerubahUkuran(provisional, total, already)
            }
            if (writtenBefore > 0L && knownSize >= 0L && total != knownSize) {
                return if (total < writtenBefore) Vonis.Menyusut(writtenBefore, total)
                else Vonis.BerubahUkuran(knownSize, total, writtenBefore)
            }
            null
        }
        }
    }

    /** Vonis satu titik cek CRC: aliran habis sebelum batas = menyusut, CRC beda = berubah isi. */
    fun crc(already: Long, checkLen: Long, total: Long, cocok: Boolean): Vonis? = when {
        total < checkLen -> Vonis.Menyusut(already, total)
        !cocok -> Vonis.BerubahIsi
        else -> null
    }
}
