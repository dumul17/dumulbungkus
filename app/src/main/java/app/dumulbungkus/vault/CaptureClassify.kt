package app.dumulbungkus.vault

/**
 * v0.36.400 (password manager, batch 5 capture): logika murni penangkapan kredensial dari form login — parse payload jembatan,
 * klasifikasi kandidat lawan isi vault, pending username multi-langkah, dan rem prompt. Tanpa Android; pemasangan skrip/jembatan
 * ada di `browser.page.CaptureScript`, prompt native di `browser.shell.CapturePrompt`.
 *
 * Batas yang dijaga di sini (keamanan): payload halaman TIDAK dipercaya — origin tidak pernah dibaca dari payload (native memakai
 * `sourceOrigin` dari WebView), kunci asing/duplikat ditolak, username/password melebihi batas entri ditolak utuh (tidak dipotong:
 * password terpotong yang tersimpan = kredensial salah). Klasifikasi tidak memberi balasan apa pun ke halaman, jadi tidak ada oracle
 * keberadaan entri; ia hanya menentukan prompt native yang dilihat user.
 */

/** Jenis kiriman skrip capture: login, daftar/ganti password (`new-password`), atau langkah username saja (multi-langkah). */
enum class CaptureKind(val code: String) {
    LOGIN("login"),
    NEW("new"),
    USERNAME_ONLY("user"),

    /** v0.36.407: field login/password terpercaya dapat fokus / kehilangan fokus. Tanpa nilai apa pun, hanya sinyal tampil bar. */
    FOCUS("focus"),
    BLUR("blur");

    companion object {
        fun of(code: String): CaptureKind? = entries.firstOrNull { it.code == code }
    }
}

/** Kandidat dari satu submit terpercaya. [password] kosong hanya untuk [CaptureKind.USERNAME_ONLY]. */
data class CaptureCandidate(val kind: CaptureKind, val username: String, val password: String)

object CapturePayload {
    /** Payload sah terbesar: username 320 + password 1024 + kerangka JSON + escape unicode terburuk; di atas ini bukan kiriman skrip kita. */
    const val MAX_MESSAGE = 8192

    /**
     * Parse payload `{"k":..,"u":..,"p":..}` dari jembatan. Hanya tiga kunci itu, semuanya string, tanpa duplikat dan tanpa sisa
     * di belakang objek. Username di-trim (konsisten entri form manual); password TIDAK di-trim. Null = buang pesan diam-diam.
     */
    fun parse(data: String): CaptureCandidate? {
        if (data.isEmpty() || data.length > MAX_MESSAGE) return null
        val fields = JsonStrings.parseObject(data) ?: return null
        if (fields.keys.any { it !in setOf("k", "u", "p") }) return null
        val kind = CaptureKind.of(fields["k"] ?: return null) ?: return null
        val username = (fields["u"] ?: return null).trim()
        val password = fields["p"] ?: return null
        if (username.length > VaultEntry.MAX_USERNAME) return null
        if (password.length > VaultEntry.MAX_PASSWORD) return null
        return when (kind) {
            CaptureKind.FOCUS, CaptureKind.BLUR ->
                if (username.isEmpty() && password.isEmpty()) CaptureCandidate(kind, "", "") else null
            CaptureKind.USERNAME_ONLY ->
                if (username.isNotEmpty() && password.isEmpty()) CaptureCandidate(kind, username, "") else null
            CaptureKind.LOGIN, CaptureKind.NEW ->
                if (password.isNotEmpty()) CaptureCandidate(kind, username, password) else null
        }
    }
}

/** Parser JSON objek string-ke-string yang ketat dan kecil, supaya logika capture bisa diuji JVM tanpa org.json Android. */
private object JsonStrings {
    fun parseObject(s: String): Map<String, String>? {
        var i = 0
        fun ws() {
            while (i < s.length && s[i] in " \t\n\r") i++
        }
        fun string(): String? {
            if (i >= s.length || s[i] != '"') return null
            i++
            val out = StringBuilder()
            while (i < s.length) {
                val c = s[i++]
                when {
                    c == '"' -> return out.toString()
                    c == '\\' -> {
                        if (i >= s.length) return null
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> out.append(e)
                            'b' -> out.append('\b')
                            'f' -> out.append('')
                            'n' -> out.append('\n')
                            'r' -> out.append('\r')
                            't' -> out.append('\t')
                            'u' -> {
                                if (i + 4 > s.length) return null
                                val hex = s.substring(i, i + 4)
                                val code = hex.toIntOrNull(16) ?: return null
                                out.append(code.toChar())
                                i += 4
                            }
                            else -> return null
                        }
                    }
                    c < ' ' -> return null // kontrol mentah di string JSON tidak sah
                    else -> out.append(c)
                }
            }
            return null
        }
        ws()
        if (i >= s.length || s[i] != '{') return null
        i++
        val map = LinkedHashMap<String, String>()
        ws()
        if (i < s.length && s[i] == '}') {
            i++
            ws()
            return if (i == s.length) map else null
        }
        while (true) {
            ws()
            val key = string() ?: return null
            ws()
            if (i >= s.length || s[i] != ':') return null
            i++
            ws()
            val value = string() ?: return null
            if (map.put(key, value) != null) return null // kunci duplikat: bentuk aneh, buang
            ws()
            if (i >= s.length) return null
            when (s[i++]) {
                ',' -> continue
                '}' -> {
                    ws()
                    return if (i == s.length) map else null
                }
                else -> return null
            }
        }
    }
}

/** Hasil klasifikasi kandidat lawan isi vault untuk satu origin persis. */
sealed class CaptureClass {
    /** Origin+username+password sama persis dengan entri ada: tidak usah prompt (rem spam terkuat untuk login berulang). */
    object Same : CaptureClass()

    /** Origin+username sama, password beda: prompt perbarui; [entry] lama dipertahankan judul/catatan/id-nya. */
    class Update(val entry: VaultEntry) : CaptureClass()

    /** Username baru di origin ini, atau origin baru: prompt simpan. */
    object New : CaptureClass()
}

object CaptureClassify {
    /**
     * Klasifikasi [username]/[password] untuk [origin] kanonik. Username dibandingkan PERSIS (case-sensitive), konsisten kunci
     * dedupe `VaultMerge` — beda case hasilnya entri kedua, bukan kehilangan data. Beberapa entri berbagi origin+username:
     * yang pertama di daftar yang menang, sama seperti merge.
     */
    fun classify(entries: List<VaultEntry>, origin: String, username: String, password: String): CaptureClass {
        val same = entries.filter { it.origin == origin && it.username == username }
        if (same.isEmpty()) return CaptureClass.New
        // v0.36.711: duplikat origin+username dinilai dari semua, bukan yang pertama saja
        return if (same.any { it.password == password }) CaptureClass.Same else CaptureClass.Update(same.first())
    }

    /** Judul entri hasil capture: host origin (tanpa skema/port), dipotong ke batas judul. */
    fun titleFor(origin: String): String =
        origin.removePrefix("https://").substringBefore(':').take(VaultEntry.MAX_TITLE).ifBlank { origin.take(VaultEntry.MAX_TITLE) }
}

/**
 * Pending username multi-langkah: langkah email dulu, password di layar berikut. Hanya di memori, per tab+origin persis, umur
 * pendek; tidak pernah ditulis disk dan tidak pernah jadi entri sendiri. Kunci origin wajib sama persis saat diambil, jadi
 * username origin A tidak bisa menempel ke password origin B. Waktu disuntik ([now] milidetik monoton) supaya bisa diuji.
 */
class PendingUsernames(private val ttlMs: Long = 5 * 60_000L) {
    private data class Slot(val username: String, val at: Long)

    private val slots = HashMap<Pair<Long, String>, Slot>()

    fun put(tabKey: Long, origin: String, username: String, now: Long) {
        prune(now)
        slots[tabKey to origin] = Slot(username, now)
    }

    /** Ambil (sekaligus buang) pending untuk tab+origin ini; null kalau tidak ada/kedaluwarsa. Sekali pakai, tidak menginap. */
    fun take(tabKey: Long, origin: String, now: Long): String? {
        val slot = slots.remove(tabKey to origin) ?: return null
        return if (now - slot.at in 0..ttlMs) slot.username else null
    }

    /** Tab pindah ke [keepOrigin] (null = bukan https): pending origin lain di tab itu dibatalkan. */
    fun cancelOtherOrigins(tabKey: Long, keepOrigin: String?) {
        slots.keys.removeAll { it.first == tabKey && it.second != keepOrigin }
    }

    fun cancelTab(tabKey: Long) {
        slots.keys.removeAll { it.first == tabKey }
    }

    private fun prune(now: Long) {
        slots.entries.removeAll { now - it.value.at !in 0..ttlMs }
    }
}

/**
 * Rem prompt capture. Halaman jahat bisa mengirim kredensial palsu untuk origin-nya sendiri kapan pun lewat jembatan wide;
 * hasil akhirnya memang cuma prompt yang user tolak, tapi spam prompt adalah DoS perhatian. Dua rem di sini (satu slot dialog
 * ada di prompt native): [mute] sesudah user menolak origin+username yang sama (memori saja, tidak ditulis disk — daftar
 * permanen akan membocorkan situs), dan batas laju prompt global. Waktu disuntik supaya bisa diuji.
 */
class CapturePromptGate(
    private val muteMs: Long = 24 * 60 * 60_000L,
    private val maxPrompts: Int = 3,
    private val windowMs: Long = 5 * 60_000L,
    private val maxClassify: Int = 12,
) {
    private val muted = HashMap<Pair<String, String>, Long>()
    private val promptTimes = ArrayDeque<Long>()
    private val classifyTimes = ArrayDeque<Long>()

    fun isMuted(origin: String, username: String, now: Long): Boolean {
        val until = muted[origin to username] ?: return false
        if (now >= until) {
            muted.remove(origin to username)
            return false
        }
        return true
    }

    fun mute(origin: String, username: String, now: Long) {
        muted.entries.removeAll { now >= it.value }
        muted[origin to username] = now + muteMs
    }

    private fun prunePrompts(now: Long) {
        while (promptTimes.isNotEmpty() && (now - promptTimes.first()) !in 0L until windowMs) promptTimes.removeFirst()
    }

    /**
     * v0.36.561 (M1): intip jatah prompt tanpa menghitungnya. Dicek sebelum klasifikasi capture membaca
     * entri, supaya kiriman kandidat berkala dari halaman tidak menyalin daftar entri di IO tanpa rem
     * sesudah jatah prompt habis. Prompt yang benar-benar tampil tetap dihitung [allowPrompt].
     */
    fun canPrompt(now: Long): Boolean {
        prunePrompts(now)
        return promptTimes.size < maxPrompts
    }

    /**
     * v0.36.569 (sisa M1): rem klasifikasi. Kandidat Same tidak pernah mengonsumsi jatah prompt, jadi
     * tanpa rem ini halaman bisa memaksa salin daftar entri di IO berulang tanpa batas. Dihitung sebelum
     * entri dibaca; habis = kandidat dibuang diam sampai jendela lewat.
     */
    fun allowClassify(now: Long): Boolean {
        while (classifyTimes.isNotEmpty() && (now - classifyTimes.first()) !in 0L until windowMs) classifyTimes.removeFirst()
        if (classifyTimes.size >= maxClassify) return false
        classifyTimes.addLast(now)
        return true
    }

    /** true = prompt boleh tampil sekarang (dan dihitung); false = jatah prompt per jendela habis. */
    fun allowPrompt(now: Long): Boolean {
        prunePrompts(now)
        if (promptTimes.size >= maxPrompts) return false
        promptTimes.addLast(now)
        return true
    }
}
