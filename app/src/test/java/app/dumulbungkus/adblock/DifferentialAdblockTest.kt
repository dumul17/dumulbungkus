package app.dumulbungkus.adblock

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.36.530: differential test adblock sisi Kotlin. Korpus bersama
 * (`src/test/resources/differential-korpus.tsv`) yang sama dijalankan sisi JS oleh
 * `scripts/differential-adblock.js` (node, langkah CI sendiri) terhadap mkBad asli NETFAIL_JS.
 * Di sini tiap kasus dijalankan ke [BlockPolicy.decide] (sub=true, cermin transport JS) dengan
 * Env palsu berdaftar terkendali kecil dari kepala korpus; vonisnya harus sama dengan kolom
 * kotlin korpus, dan relasinya (sama/js-lolos-saja/js-blokir-saja) mengunci arah divergensi yang
 * disengaja supaya tidak berbalik diam-diam. Nol perubahan perilaku produksi.
 */
class DifferentialAdblockTest {
    private class Korpus(
        val bundled: Set<String>,
        val rules: Set<String>,
        val extra: Set<String>,
        val rulePaths: List<String>,
        val allow: Set<String>,
        val kasus: List<Array<String>>,
    )

    private fun bacaKorpus(): Korpus {
        val teks = checkNotNull(javaClass.getResourceAsStream("/differential-korpus.tsv")) {
            "differential-korpus.tsv tidak ketemu di test resources"
        }.bufferedReader().readText()
        val daftar = HashMap<String, List<String>>()
        val kasus = ArrayList<Array<String>>()
        for (baris in teks.lineSequence()) {
            if (baris.isBlank()) continue
            if (baris.startsWith("#")) {
                val m = Regex("^#(bundled|rules|extra|rulepaths|allow)=(.*)$").find(baris)
                if (m != null) daftar[m.groupValues[1]] = m.groupValues[2].split(",").filter { it.isNotEmpty() }
                continue
            }
            kasus.add(baris.split("\t").toTypedArray())
        }
        fun ambil(nama: String) = checkNotNull(daftar[nama]) { "kepala korpus #$nama tidak ada" }
        return Korpus(
            ambil("bundled").toSet(), ambil("rules").toSet(), ambil("extra").toSet(),
            ambil("rulepaths"), ambil("allow").toSet(), kasus,
        )
    }

    /** Env palsu: hostOf meniru [AdBlock.hostOfUri], izin meniru AdPrefs.allowedIn, NEVER asli [ListParser]. */
    private class Env(private val k: Korpus, private val extraBesar: Boolean) : BlockPolicy.Env {
        override fun hostOf(url: String): String {
            if ("://" !in url) return ""
            val authority = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#')
            val hostPort = authority.substringAfterLast('@')
            return hostPort.substringBefore(':').lowercase().removeSuffix(".").removePrefix("www.")
        }

        override fun isAllowed(host: String): Boolean {
            var h = host
            while (true) {
                if (h in k.allow) return true
                val i = h.indexOf('.')
                if (i < 0) return false
                h = h.substring(i + 1)
                if (!h.contains('.')) return false
            }
        }

        override fun isNever(host: String): Boolean = ListParser.isNever(host)

        override fun rulesPathHit(text: String, end: Int): Boolean =
            k.rulePaths.any { text.substring(0, end).contains(it) }

        override fun ruleHosts(): Set<String> = k.rules
        override fun bundledHosts(): Set<String> = k.bundled
        override fun scoreAktif(): Boolean = true
        override fun aturanTanganAktif(): Boolean = true

        // extraBesar: daftar unduhan >6000 host (yang dibuang dari JS, AdFrames.NETFAIL_EXTRA_MAX)
        override fun extraHosts(): Set<String> =
            if (extraBesar) k.extra + (1..6001).map { "h$it.example" } else k.extra
    }

    @Test fun korpusDifferentialKotlinCocok() {
        val k = bacaKorpus()
        assertTrue("jumlah kasus di luar 60-120: ${k.kasus.size}", k.kasus.size in 60..120)
        val meleset = ArrayList<String>()
        for (c in k.kasus) {
            check(c.size == 7) { "baris korpus bukan 7 kolom: ${c.joinToString("|")}" }
            val relasi = c[0]; val kotlin = c[1]; val method = c[2]; val page = c[3]
            val flags = c[4]; val url = c[5]; val alasan = c[6]
            assertTrue("relasi tidak dikenal: $relasi", relasi in setOf("sama", "js-lolos-saja", "js-blokir-saja"))
            val f = if (flags == "-") emptySet() else flags.split(",").toSet()
            val vonis = BlockPolicy.decide(
                url = url,
                pageHost = if (page == "-") "" else page,
                media = "media" in f,
                sub = true,
                host = null,
                enabled = true,
                strictVideo = "strict" in f,
                env = Env(k, "extraBesar" in f),
                method = method,
                rum = "rum" in f,
            )
            if (vonis != (kotlin == "1")) {
                meleset.add("$url method=$method page=$page flags=$flags relasi=$relasi korpus kotlin=$kotlin nyata=$vonis ($alasan)")
            }
        }
        assertTrue("differential Kotlin meleset:\n" + meleset.joinToString("\n"), meleset.isEmpty())
    }
}
