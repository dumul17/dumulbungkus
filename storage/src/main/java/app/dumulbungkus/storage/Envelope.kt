package app.dumulbungkus.storage

import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * v0.36.394 (password manager, batch 1): kripto envelope bersama, diturunkan dari `Backup` ke `storage` (daun) supaya `vault`
 * (lapisan sejajar `backup`) bisa memakainya tanpa mengimpor `backup`. Murni JDK (javax.crypto): tanpa Context, Base64 Android,
 * atau org.json, jadi bisa diuji di JVM dengan vektor emas ([EnvelopeTest]).
 *
 * Isinya persis operasi yang dulu ada di `Backup` (PBKDF2 -> kunci AES-256, AES-256-GCM tag 128 bit, IV 12 byte), jadi berkas cadangan
 * lama tetap terbuka. Satu-satunya tambahan: parameter AAD opsional (null = perilaku lama), dipakai vault untuk mengikat header.
 * Pemilihan KDF, batas iterasi, format JSON, dan Base64 tetap milik pemanggil.
 * v0.36.397 (password manager, batch 3): [seal] dan [open] meminta kunci tepat [KEY_BYTES] (32) secara eksplisit. Dulu kunci 16 atau 24 byte
 * diam-diam jadi AES-128/192; semua pemanggil sekarang (turunan PBKDF2, kunci vault acak) memang 32 byte, jadi perilakunya tidak berubah.
 */
object Envelope {
    const val KDF_SHA256 = "PBKDF2WithHmacSHA256"
    const val KDF_SHA1 = "PBKDF2WithHmacSHA1"
    const val IV_BYTES = 12
    const val TAG_BITS = 128
    private const val KEY_BITS = 256
    const val KEY_BYTES = KEY_BITS / 8

    fun isKnownKdf(kdf: String): Boolean = kdf == KDF_SHA256 || kdf == KDF_SHA1

    /** Kunci AES-256 (32 byte) dari [password] lewat PBKDF2. BLOKIR: ratusan ribu putaran, panggil dari thread IO. */
    fun deriveKey(password: CharArray, salt: ByteArray, kdf: String, iterations: Int): ByteArray {
        require(isKnownKdf(kdf)) { "algoritma tidak dikenal" }
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance(kdf).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    /** AES-256-GCM: hasil = ciphertext + tag 16 byte. [iv] 12 byte dan harus baru tiap [key] yang sama. [aad] ikut diautentikasi, tidak dienkripsi. */
    fun seal(key: ByteArray, iv: ByteArray, plain: ByteArray, aad: ByteArray? = null): ByteArray {
        require(key.size == KEY_BYTES) { "kunci harus 32 byte" }
        require(iv.size == IV_BYTES) { "parameter enkripsi tidak wajar" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
        if (aad != null) cipher.updateAAD(aad)
        return cipher.doFinal(plain)
    }

    /** Kebalikan [seal]; null kalau kunci salah, isi atau [aad] diubah (tag tidak cocok). */
    fun open(key: ByteArray, iv: ByteArray, data: ByteArray, aad: ByteArray? = null): ByteArray? {
        require(key.size == KEY_BYTES) { "kunci harus 32 byte" }
        require(iv.size == IV_BYTES) { "parameter enkripsi tidak wajar" }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(TAG_BITS, iv))
            if (aad != null) cipher.updateAAD(aad)
            cipher.doFinal(data)
        } catch (e: GeneralSecurityException) {
            null
        }
    }
}
