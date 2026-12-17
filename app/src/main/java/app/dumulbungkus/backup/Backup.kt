package app.dumulbungkus.backup

import android.content.Context
import android.os.Build
import android.util.Base64
import app.dumulbungkus.extract.CookieStore
import app.dumulbungkus.extract.DriveAuth
import app.dumulbungkus.storage.History
import app.dumulbungkus.storage.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Cadangan pengaturan: satu berkas JSON berisi pengaturan unduhan, riwayat link, dan (opsional) login TeraBox dan
 * Google. Kalau login ikut, seluruh isi dienkripsi: kunci AES-256 dari kata sandi lewat PBKDF2 (garam acak), mode
 * AES-GCM (kata sandi salah atau berkas diubah = gagal dibuka). Tanpa login, berkas berupa JSON biasa.
 * Kata sandi tidak disimpan di mana pun.
 */
object Backup {
    const val MIN_PASSWORD = 6
    private const val APP = "dumulbungkus-backup"
    private const val SCHEMA = 1
    private const val ITERATIONS = 120_000
    private const val MAX_BYTES = 1_000_000

    /** Isi cadangan yang sudah dibaca, belum diterapkan. */
    class Payload(
        val settings: JSONObject,
        val historyJson: String,
        val historyCount: Int,
        val teraCookie: String?,
        val teraSnap: String?,
        val googleRefresh: String?,
    ) {
        val hasTera: Boolean get() = !teraCookie.isNullOrEmpty()
        val hasGoogle: Boolean get() = !googleRefresh.isNullOrEmpty()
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
            val refresh = DriveAuth.exportRefresh(ctx)
            if (refresh.isNotEmpty()) login.put("google", JSONObject().put("refresh", refresh))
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
        val kdf = if (Build.VERSION.SDK_INT >= 26) "PBKDF2WithHmacSHA256" else "PBKDF2WithHmacSHA1"
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(password, salt, kdf, ITERATIONS), GCMParameterSpec(128, iv))
        val data = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("app", APP)
            .put("schema", SCHEMA)
            .put(
                "enc",
                JSONObject()
                    .put("kdf", kdf)
                    .put("iter", ITERATIONS)
                    .put("salt", b64(salt))
                    .put("iv", b64(iv)),
            )
            .put("data", b64(data))
            .toString()
    }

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
        require(iter in 10_000..1_000_000) { "parameter enkripsi tidak wajar" }
        val kdf = enc.getString("kdf")
        require(kdf == "PBKDF2WithHmacSHA256" || kdf == "PBKDF2WithHmacSHA1") { "algoritma tidak dikenal" }
        require(!(kdf == "PBKDF2WithHmacSHA256" && Build.VERSION.SDK_INT < 26)) { "berkas ini butuh Android 8 atau lebih baru" }
        val salt = Base64.decode(enc.getString("salt"), Base64.NO_WRAP)
        val iv = Base64.decode(enc.getString("iv"), Base64.NO_WRAP)
        val data = Base64.decode(o.getString("data"), Base64.NO_WRAP)
        require(iv.size == 12) { "parameter enkripsi tidak wajar" }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(password, salt, kdf, iter), GCMParameterSpec(128, iv))
            String(cipher.doFinal(data), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            null
        }
    }

    /** Baca JSON polos jadi [Payload]; melempar kalau bukan cadangan Bungkus atau versinya tidak dikenal. */
    fun parse(plain: String): Payload {
        val o = JSONObject(plain)
        require(o.optString("app") == APP) { "bukan berkas cadangan Bungkus" }
        require(o.optInt("schema") in 1..SCHEMA) { "versi berkas cadangan tidak dikenal" }
        val hist = o.optJSONArray("history") ?: JSONArray()
        val login = o.optJSONObject("login")
        val tera = login?.optJSONObject("terabox")
        val google = login?.optJSONObject("google")
        return Payload(
            settings = o.optJSONObject("settings") ?: JSONObject(),
            historyJson = hist.toString(),
            historyCount = hist.length(),
            teraCookie = tera?.optString("cookie"),
            teraSnap = tera?.optString("snap"),
            googleRefresh = google?.optString("refresh"),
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
        if (p.hasGoogle) DriveAuth.importRefresh(ctx, p.googleRefresh.orEmpty())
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

    private fun key(password: CharArray, salt: ByteArray, kdf: String, iterations: Int): SecretKeySpec {
        val spec = PBEKeySpec(password, salt, iterations, 256)
        try {
            return SecretKeySpec(SecretKeyFactory.getInstance(kdf).generateSecret(spec).encoded, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)
}
