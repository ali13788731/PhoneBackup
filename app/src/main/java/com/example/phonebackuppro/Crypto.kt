package com.example.phonebackuppro

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.OutputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Thrown when a file cannot be decrypted: wrong password, or the file was changed / damaged (GCM detects both). */
class WrongPasswordException : Exception("wrong password or damaged file")

/**
 * Password protection of backup files: AES-256-GCM, key from the password with PBKDF2-HMAC-SHA256 (210 000 rounds, random
 * salt, random IV). The header is authenticated too, so any change to the file makes decryption fail instead of
 * silently producing wrong data.
 *
 * File layout:  "PBPENC01" | iterations (4 bytes, big endian) | salt (16) | iv (12) | ciphertext + 16-byte tag
 */
object BackupCrypto {
    private val MAGIC = "PBPENC01".toByteArray(Charsets.US_ASCII)
    private const val ITER = 210_000
    private const val SALT = 16
    private const val IV = 12
    private const val TAG_BITS = 128
    private val HEADER = MAGIC.size + 4 + SALT + IV

    /** True when [head] (the first bytes of a file) starts with the encrypted-backup signature. */
    fun isEncrypted(head: ByteArray): Boolean =
        head.size >= MAGIC.size && MAGIC.indices.all { head[it] == MAGIC[it] }

    private fun key(password: String, salt: ByteArray, iter: Int): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, iter, 256)
        try {
            val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            return SecretKeySpec(raw, "AES")
        } finally {
            spec.clearPassword()
        }
    }

    private fun intBytes(v: Int) = byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun readInt(b: ByteArray, at: Int) =
        ((b[at].toInt() and 0xFF) shl 24) or ((b[at + 1].toInt() and 0xFF) shl 16) or
            ((b[at + 2].toInt() and 0xFF) shl 8) or (b[at + 3].toInt() and 0xFF)

    /**
     * Wraps [out]: everything written to the result is encrypted. **close() must be called** - it writes the
     * authentication tag that makes the file valid.
     */
    fun encrypt(out: OutputStream, password: String): OutputStream {
        val rnd = SecureRandom()
        val salt = ByteArray(SALT).also { rnd.nextBytes(it) }
        val iv = ByteArray(IV).also { rnd.nextBytes(it) }
        val header = MAGIC + intBytes(ITER) + salt + iv
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt, ITER), GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(header)
        out.write(header)
        return CipherOutputStream(out, c)
    }

    fun encrypt(data: ByteArray, password: String): ByteArray {
        val bos = java.io.ByteArrayOutputStream(data.size + 128)
        val s = encrypt(bos, password)
        s.write(data)
        s.close()
        return bos.toByteArray()
    }

    /** @throws WrongPasswordException wrong password, or the file is damaged / was modified */
    fun decrypt(data: ByteArray, password: String): ByteArray {
        if (data.size < HEADER + 16 || !isEncrypted(data)) throw WrongPasswordException()
        val iter = readInt(data, MAGIC.size)
        if (iter < 10_000 || iter > 2_000_000) throw WrongPasswordException()
        val saltAt = MAGIC.size + 4
        val salt = data.copyOfRange(saltAt, saltAt + SALT)
        val iv = data.copyOfRange(saltAt + SALT, HEADER)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(password, salt, iter), GCMParameterSpec(TAG_BITS, iv))
            c.updateAAD(data, 0, HEADER)
            c.doFinal(data, HEADER, data.size - HEADER)
        } catch (e: GeneralSecurityException) {
            throw WrongPasswordException()
        }
    }
}

/**
 * Keeps the backup password on this phone so scheduled (automatic) backups can be encrypted without asking.
 * The password is encrypted with a key that lives in the Android Keystore (it can not be read out of the phone),
 * and the stored value is never shown again. The user must still remember the password: it is the only way to
 * open the backup on another phone.
 */
object BackupSecrets {
    private const val ALIAS = "pbp_backup_pw"

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("secrets", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val g = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        g.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return g.generateKey()
    }

    /** A password has been set (it may still be unreadable if the Keystore key was lost: see [get]). */
    fun has(ctx: Context): Boolean = prefs(ctx).contains("pw")

    /** The password, or null when none is set / the Keystore key no longer exists. */
    fun get(ctx: Context): String? {
        val s = prefs(ctx).getString("pw", null) ?: return null
        return try {
            val raw = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw.copyOfRange(0, 12)))
            String(c.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }

    /** Stores [password]; null removes it (new backups are no longer encrypted). */
    fun set(ctx: Context, password: String?) {
        if (password == null) {
            prefs(ctx).edit().remove("pw").apply()
            return
        }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val packed = c.iv + c.doFinal(password.toByteArray(Charsets.UTF_8))
        prefs(ctx).edit().putString("pw", Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }
}
