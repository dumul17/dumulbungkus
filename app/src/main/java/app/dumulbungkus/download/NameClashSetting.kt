package app.dumulbungkus.download

import android.content.Context
import app.dumulbungkus.storage.Prefs

/**
 * v0.36.223 (Fase 4, P4a): pembaca setelan "nama file bentrok" di mode folder. `Prefs` cuma menyimpan kuncinya apa adanya
 * ([Prefs.clashStored]); arti kunci dan bawaannya ([NameClash.of]: kosong atau tidak dikenal = AUTO) dibaca di sini, jadi `Prefs`
 * tidak perlu tahu tipe kebijakan unduhan. [NameClash] sendiri tetap JDK murni.
 */
object NameClashSetting {
    /** Pilihan user; bawaan [NameClash.AUTO], perilaku sebelum setelan ini ada (v0.36.124). */
    fun chosen(ctx: Context): NameClash = NameClash.of(Prefs.clashStored(ctx))

    fun choose(ctx: Context, value: NameClash) = Prefs.setClashStored(ctx, value.key)
}
