package app.dumulbungkus.vault

/**
 * v0.36.398 (password manager, batch 4 inti): gabung entri impor ke isi vault, murni dan deterministik (tanpa jam, tanpa acak: id baru
 * datang dari pemanggil). Entri impor dicocokkan ke entri yang sudah ada lewat (1) id yang sama, kalau tidak ada (2) origin + username
 * yang sama (hanya kalau entri punya origin web; entri tanpa origin tidak pernah bentrok lewat jalur ini). Hasil pencocokan:
 * - tidak cocok = baru, ditambahkan;
 * - cocok dan isinya sama (judul, origin, username, kata sandi, catatan; id dan cap waktu diabaikan) = dilewati diam-diam;
 * - cocok tapi isinya beda = bentrok, diputuskan user per entri lewat [Resolution] (bawaan [Resolution.KeepMine]: tidak pernah menimpa
 *   tanpa pilihan eksplisit).
 *
 * Urutan hasil: entri lama menurut urutan lama (yang ditimpa tetap di tempatnya), lalu entri baru dan salinan "simpan keduanya"
 * menurut urutan di berkas impor. Kalau dua entri impor bentrok ke entri lama yang sama dan keduanya minta [Resolution.UseImport],
 * yang kedua jadi salinan ([Resolution.KeepBoth]) supaya tidak ada data impor yang hilang diam-diam.
 */
object VaultMerge {
    enum class Resolution { KeepMine, UseImport, KeepBoth }

    class Conflict(val existing: VaultEntry, val incoming: VaultEntry)

    class Plan internal constructor(internal val rows: List<Row>) {
        internal class Row(val incoming: VaultEntry, val existing: VaultEntry?, val identical: Boolean)

        /** Entri impor yang tidak cocok dengan apa pun: akan ditambahkan. */
        val fresh: List<VaultEntry> get() = rows.filter { it.existing == null }.map { it.incoming }

        /** Entri impor yang isinya sama persis dengan entri yang ada: dilewati. */
        val identical: List<VaultEntry> get() = rows.filter { it.existing != null && it.identical }.map { it.incoming }

        /** Entri impor yang cocok tapi isinya beda: butuh keputusan user. */
        val conflicts: List<Conflict> get() = rows.filter { it.existing != null && !it.identical }.map { Conflict(it.existing!!, it.incoming) }
    }

    class Merged(
        val entries: List<VaultEntry>,
        val added: Int,
        val replaced: Int,
        val keptBoth: Int,
        val keptMine: Int,
        val identical: Int,
    )

    private fun key(e: VaultEntry): String? = e.origin?.let { it + "\u0000" + e.username }

    private fun sameContent(a: VaultEntry, b: VaultEntry): Boolean =
        a.title == b.title && a.origin == b.origin && a.username == b.username && a.password == b.password && a.notes == b.notes

    /** Cocokkan [incoming] ke [current] (tanpa mengubah apa pun); dasar pratinjau "N baru, M bentrok". */
    fun plan(current: List<VaultEntry>, incoming: List<VaultEntry>): Plan {
        val byId = HashMap<String, VaultEntry>()
        val byKey = HashMap<String, VaultEntry>()
        for (e in current) {
            byId.putIfAbsent(e.id, e)
            key(e)?.let { byKey.putIfAbsent(it, e) }
        }
        val rows = incoming.map { inc ->
            val match = byId[inc.id] ?: key(inc)?.let { byKey[it] }
            Plan.Row(inc, match, match != null && sameContent(match, inc))
        }
        return Plan(rows)
    }

    /**
     * Terapkan. [choices] berkunci id entri impor; yang tidak ada di sana memakai [default]. [newId] dipanggil hanya untuk salinan
     * "simpan keduanya" (dan tabrakan id yang sangat langka); hasilnya dijamin tidak bentrok dengan id yang sudah dipakai.
     */
    fun merge(
        current: List<VaultEntry>,
        incoming: List<VaultEntry>,
        choices: Map<String, Resolution>,
        default: Resolution,
        newId: () -> String,
    ): Merged {
        val out = ArrayList<VaultEntry>(current)
        val index = HashMap<String, Int>()
        current.forEachIndexed { i, e -> index.putIfAbsent(e.id, i) }
        val used = HashSet<String>()
        for (e in current) used.add(e.id)
        val replacedIds = HashSet<String>()
        var added = 0
        var replaced = 0
        var keptBoth = 0
        var keptMine = 0
        var identical = 0

        fun freshId(): String {
            repeat(100) {
                val id = newId()
                if (used.add(id)) return id
            }
            throw IllegalStateException("tidak bisa membuat id baru")
        }

        for (row in plan(current, incoming).rows) {
            val inc = row.incoming
            val ex = row.existing
            if (ex == null) {
                out.add(if (used.add(inc.id)) inc else inc.copy(id = freshId()))
                added++
                continue
            }
            if (row.identical) {
                identical++
                continue
            }
            var choice = choices[inc.id] ?: default
            if (choice == Resolution.UseImport && ex.id in replacedIds) choice = Resolution.KeepBoth
            when (choice) {
                Resolution.KeepMine -> keptMine++
                Resolution.UseImport -> {
                    out[index.getValue(ex.id)] = inc.copy(id = ex.id)
                    replacedIds.add(ex.id)
                    replaced++
                }
                Resolution.KeepBoth -> {
                    out.add(inc.copy(id = freshId()))
                    keptBoth++
                }
            }
        }
        return Merged(out, added, replaced, keptBoth, keptMine, identical)
    }
}
