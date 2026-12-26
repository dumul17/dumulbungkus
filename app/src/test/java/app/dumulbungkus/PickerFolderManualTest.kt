package app.dumulbungkus

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v0.36.629 r3: folder manual dari menu tidak kena toast proses mati; penanda eksplisit ikut saved state. */
class PickerFolderManualTest {

    @Test fun penandaManualFolderEksplisit() {
        val act = AkarSumber.berkas("browser/BrowserActivity.kt").readText()
        assertTrue(act.contains("private var folderPickManual: Boolean? = null"))
        assertTrue(act.contains("folderPickManual = then == null"))
        assertTrue(act.contains("if (next == null && manual != true)"))
        assertTrue(act.contains("next?.invoke()"))
        assertFalse(act.contains("if (next == null) {"))
        // penanda bertahan dibuat ulang selagi pemilih terbuka, dan dibersihkan sesudah hasil/batal/gagal launch
        assertTrue(act.contains("it.containsKey(STATE_FOLDER_PICK_MANUAL)"))
        assertTrue(act.contains("outState.putBoolean(STATE_FOLDER_PICK_MANUAL, it)"))
        assertTrue(act.split("folderPickManual = null").size - 1 >= 2)
    }
}
