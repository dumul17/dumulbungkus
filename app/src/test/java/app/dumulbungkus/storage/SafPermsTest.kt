package app.dumulbungkus.storage

import org.junit.Assert.assertEquals
import org.junit.Test

/** v0.36.629: pemangkasan izin persisten SAF hanya melepas yang tidak dirujuk, tertua dulu, sampai di bawah ambang. */
class SafPermsTest {
    @Test fun diBawahAmbangTidakAdaYangDilepas() {
        assertEquals(emptyList<String>(), SafPerms.stale(listOf("a", "b"), emptySet(), cap = 2))
        assertEquals(emptyList<String>(), SafPerms.stale(emptyList(), emptySet()))
    }

    @Test fun lepasTertuaYangTidakDirujukSampaiAmbang() {
        val persisted = listOf("lama1", "sesi", "lama2", "folder", "lama3")
        assertEquals(listOf("lama1", "lama2"), SafPerms.stale(persisted, setOf("sesi", "folder"), cap = 3))
    }

    @Test fun semuaDirujukTidakAdaYangDilepasWalauDiAtasAmbang() {
        val persisted = listOf("a", "b", "c")
        assertEquals(emptyList<String>(), SafPerms.stale(persisted, setOf("a", "b", "c"), cap = 1))
    }

    @Test fun treeYangMenaungiDokumenDirujukTidakDilepas() {
        val persisted = listOf("content://x/tree/a", "content://x/tree/ab", "content://x/tree/b")
        assertEquals(
            listOf("content://x/tree/ab"),
            SafPerms.stale(persisted, setOf("content://x/tree/a/document/a%2Ff.zip"), cap = 2),
        )
    }
}
