package app.dumulbungkus

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** v0.36.105: [RemuxCheck]. */
class RemuxCheckTest {
    @Test fun tmpMustMatchPlannedBytes() {
        assertNull(RemuxCheck.tmpProblem(1000, 1000))
        assertNotNull(RemuxCheck.tmpProblem(999, 1000)) // terpotong (disk penuh)
        assertNotNull(RemuxCheck.tmpProblem(0, 1000))
        assertNotNull(RemuxCheck.tmpProblem(1001, 1000))
    }

    @Test fun copyMustBeComplete() {
        assertNull(RemuxCheck.copyProblem(10, 10))
        assertNotNull(RemuxCheck.copyProblem(9, 10))
        assertNotNull(RemuxCheck.copyProblem(11, 10))
    }

    @Test fun outputMustMatchWhenProviderReportsSize() {
        assertNull(RemuxCheck.outputProblem(5000, 5000))
        assertNotNull(RemuxCheck.outputProblem(4999, 5000))
        assertNotNull(RemuxCheck.outputProblem(0, 5000)) // tujuan kosong
        assertNotNull(RemuxCheck.outputProblem(5001, 5000)) // sisa byte lama di ekor
    }

    @Test fun unknownSizesAreNotChecked() {
        assertNull(RemuxCheck.outputProblem(-1, 5000)) // penyedia tidak melaporkan ukuran
        assertNull(RemuxCheck.outputProblem(5000, -1))
    }
}
