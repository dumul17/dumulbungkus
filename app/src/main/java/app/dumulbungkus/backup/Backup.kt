package app.dumulbungkus.backup

import android.content.Context
import android.os.Build
import android.util.Base64
import app.dumulbungkus.extract.CookieStore
import app.dumulbungkus.storage.Envelope
import app.dumulbungkus.storage.History
import app.dumulbungkus.storage.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom

/**
 * Cadangan pengaturan: satu berkas JSON berisi pengaturan unduhan, riwayat link, dan (opsional) login TeraBox.
 * Kalau login ikut, seluruh isi dienkripsi: kunci AES-256 dari kata sandi lewat PBKDF2 (garam acak), mode
 * AES-GCM (kata sandi salah atau berkas diubah = gagal dibuka). Tanpa login, berkas berupa JSON biasa.
 * Kata sandi tidak disimpan di mana pun.
 * v0.36.394: operasi kripto (PBKDF2, AES-GCM) pindah ke [Envelope] di storage; format berkas dan perilaku tidak berubah.
 */
object Backup {
    const val MIN_PASSWORD = 6
    private const val APP = "dumulbungkus-backup"
    private const val SCHEMA = 1
    // v0.36.628: samakan kekuatan vault (VaultFile 600 ribu SHA-256 / 1,3 juta SHA-1); dulu 120 ribu.
    // Berkas lama tetap terbuka: iterasi dibaca dari berkasnya sendiri di decrypt.
    private const val ITERATIONS_SHA256 = 600_000
    private const val ITERATIONS_SHA1 = 1_300_000
    private const val MAX_BYTES = 1_000_000
    private val KUNCI = listOf("wifi_only", "keep_folders", "to_folder", "auto_delete_old_zip")

    /** Isi cadangan yang sudah dibaca, belum diterapkan. */
    class Payload(
        val settings: JSONObject,
        val historyJson: String,
        val historyCount: Int,
        val teraCookie: String?,
        val teraSnap: String?,
        // v0.36.693: berkas polos membawa login yang sengaja dibuang; dialog impor wajib mengabarkannya
        val loginDropped: Boolean = false,
    ) {
        val hasTera: Boolean get() = !teraCookie.isNullOrEmpty()
        val hasSettings: Boolean get() = KUNCI.any { settings.has(it) }
    }

    /** JSON polos (belum dienkripsi) dari keadaan app sekarang. */
    fun build(ctx: Context, withLogin: Boolean): String {
        val o = JSONObject()
            .put("app", APP)
            .put("schema", SCHEMA)
            .put("created", System.currentTimeMillis())
            .put(
                "settings",
                JSONObject()
                    .put("wifi_only", Prefs.wifiOnly(ctx))
                    .put("keep_folders", Prefs.keepFolders(ctx))
                    .put("to_folder", Prefs.toFolder(ctx))
                    .put("auto_delete_old_zip", Prefs.autoDeleteOldZip(ctx)),
            )
            .put("history", JSONArray(History.exportRaw(ctx)))
        if (withLogin) {
            val login = JSONObject()
            val (cookie, snap) = CookieStore.exportRaw(ctx)
            if (cookie.isNotEmpty()) login.put("terabox", JSONObject().put("cookie", cookie).put("snap", snap))
            o.put("login", login)
        }
        return o.toString()
    }

    /** Bungkus JSON polos jadi berkas terenkripsi. BLOKIR (PBKDF2 ratusan ribu putaran): panggil dari thread IO. */
    fun encrypt(plain: String, password: CharArray): String {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        // PBKDF2 dengan SHA-256 baru ada sejak Android 8; HP lebih lama memakai SHA-1 (nama algoritma ikut tersimpan)
        val kdf = if (Build.VERSION.SDK_INT >= 26) Envelope.KDF_SHA256 else Envelope.KDF_SHA1
        val iterations = if (kdf == Envelope.KDF_SHA1) ITERATIONS_SHA1 else ITERATIONS_SHA256
        val data = Envelope.seal(Envelope.deriveKey(password, salt, kdf, iterations), iv, plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", APP)
            .put("schema", SCHEMA)
            .put(
                "enc",
                JSONObject()
                    .put("kdf", kdf)
                    .put("iter", iterations)
                    .put("salt", b64(salt))
                    .put("iv", b64(iv)),
            )
            .put("data", b64(data))
            .toString()
    }

    /**
     * v0.36.691: hasil akhir ekspor (polos maupun terenkripsi) wajib muat batas baca [readText];
     * tanpa ini cadangan besar lahir sudah tidak bisa diimpor lagi. Persis di batas masih boleh.
     */
    fun fitsLimit(text: String): Boolean = text.toByteArray(Charsets.UTF_8).size <= MAX_BYTES

    fun isEncrypted(text: String): Boolean = try {
        JSONObject(text).has("enc")
    } catch (e: Exception) {
        false
    }

    /**
     * Buka berkas terenkripsi: JSON polos, atau null kalau kata sandi salah atau isi berkas rusak. Melempar kalau
     * susunan berkasnya tidak wajar. BLOKIR: panggil dari thread IO.
     */
    fun decrypt(envelope: String, password: CharArray): String? {
        val o = JSONObject(envelope)
        val enc = o.getJSONObject("enc")
        val iter = enc.getInt("iter")
        require(iter in 100_000..2_000_000) { "parameter enkripsi tidak wajar" } // bawah: berkas lama 120 ribu; atas: SHA-1 baru 1,3 juta
        val kdf = enc.getString("kdf")
        require(Envelope.isKnownKdf(kdf)) { "algoritma tidak dikenal" }
        require(!(kdf == Envelope.KDF_SHA256 && Build.VERSION.SDK_INT < 26)) { "berkas ini butuh Android 8 atau lebih baru" }
        val salt = Base64.decode(enc.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(enc.getString("iv"), Base64.NO_WRAP)
        val data = Base64.decode(o.getString("data"), Base64.NO_WRAP)
        require(iv.size == Envelope.IV_BYTES) { "parameter enkripsi tidak wajar" }
        // derivasi kunci ikut di dalam try, seperti sebelum Envelope: kata sandi yang ditolak penyedia kripto = gagal buka, bukan crash
        return try {
            Envelope.open(Envelope.deriveKey(password, salt, kdf, iter), iv, data)?.let { String(it, Charsets.UTF_8) }
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    /**
     * Baca JSON polos jadi [Payload]; melempar kalau bukan cadangan Bungkus atau versinya tidak dikenal.
     * v0.36.693: [allowLogin] hanya true untuk isi yang baru dibuka dari berkas terenkripsi. Berkas polos
     * yang menyelipkan login tidak boleh menanam sesi TeraBox; loginnya dibuang dan ditandai
     * [Payload.loginDropped] supaya dialog impor mengabarkannya, isi lain tetap diterima.
     */
    fun parse(plain: String, allowLogin: Boolean): Payload {
        val o = JSONObject(plain)
        require(o.optString("app") == APP) { "bukan berkas cadangan Bungkus" }
        require(o.optInt("schema") in 1..SCHEMA) { "versi berkas cadangan tidak dikenal" }
        val hist = o.optJSONArray("history") ?: JSONArray()
        // v0.36.707: hitungan riwayat hanya entri yang benar-benar diterima mergeRaw (objek ber-link)
        val histValid = (0 until hist.length()).count { !hist.optJSONObject(it)?.optString("link").isNullOrEmpty() }
        val login = o.optJSONObject("login")
        val tera = login?.optJSONObject("terabox")
        val cookie = tera?.optString("cookie")
        // v0.36.716: tipe pengaturan divalidasi sebelum apa pun diterapkan, supaya pengaturan rusak tidak diterapkan diam-diam sebagai default
        val settings = o.optJSONObject("settings") ?: JSONObject()
        for (k in KUNCI) {
            require(!settings.has(k) || settings.opt(k) is Boolean) { "pengaturan cadangan rusak" }
        }
        // v0.36.707+730 (M8 sweep v720): cadangan kosong ditolak; pengaturan asing saja
        // tidak dihitung isi, apply-nya no-op tapi dialog mengklaim ada pengaturan
        require(KUNCI.any { settings.has(it) } || histValid > 0 || !cookie.isNullOrEmpty()) { "berkas cadangan kosong" }
        // v0.36.647: field google di cadangan lama sengaja diabaikan; token OAuth tidak dipasang lagi.
        return Payload(
            settings = settings,
            historyJson = hist.toString(),
            historyCount = histValid,
            teraCookie = if (allowLogin) cookie else null,
            teraSnap = if (allowLogin) tera?.optString("snap") else null,
            loginDropped = !allowLogin && !cookie.isNullOrEmpty(),
        )
    }

    /**
     * Terapkan ke app. Panggil dari thread utama (menyentuh cookie WebView). Pengaturan menimpa, riwayat digabung,
     * login (kalau ada di berkas) menimpa yang tersimpan; bagian yang tidak ada di berkas dibiarkan.
     */
    fun apply(ctx: Context, p: Payload) {
        val s = p.settings
        if (s.has("wifi_only")) Prefs.setWifiOnly(ctx, s.optBoolean("wifi_only"))
        if (s.has("keep_folders")) Prefs.setKeepFolders(ctx, s.optBoolean("keep_folders", true))
        if (s.has("to_folder")) Prefs.setToFolder(ctx, s.optBoolean("to_folder"))
        if (s.has("auto_delete_old_zip")) Prefs.setAutoDeleteOldZip(ctx, s.optBoolean("auto_delete_old_zip"))
        if (p.historyCount > 0) History.mergeRaw(ctx, p.historyJson)
        if (p.hasTera) CookieStore.importRaw(ctx, p.teraCookie.orEmpty(), p.teraSnap.orEmpty())
    }

    /** Baca teks dari berkas pilihan user, maksimal ±1 MB (berkas cadangan jauh lebih kecil); null kalau lebih besar. */
    fun readText(input: InputStream): String? {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > MAX_BYTES) return null
        }
        return out.toString("UTF-8")
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
}
