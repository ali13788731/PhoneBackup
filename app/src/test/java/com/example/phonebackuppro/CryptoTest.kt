package com.example.phonebackuppro

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Pure JVM tests of the backup encryption: no phone needed. */
class CryptoTest {
    private val text = "{\"contacts\":[{\"name\":\"علی\"}]}".toByteArray(Charsets.UTF_8)

    @Test
    fun roundTrip() {
        val enc = BackupCrypto.encrypt(text, "correct horse battery")
        assertTrue(BackupCrypto.isEncrypted(enc))
        assertFalse(BackupCrypto.isEncrypted(text))
        assertArrayEquals(text, BackupCrypto.decrypt(enc, "correct horse battery"))
    }

    @Test
    fun wrongPasswordIsRejected() {
        val enc = BackupCrypto.encrypt(text, "correct horse battery")
        try {
            BackupCrypto.decrypt(enc, "wrong password!")
            fail("must not decrypt")
        } catch (_: WrongPasswordException) { }
    }

    @Test
    fun anyChangedByteIsDetected() {
        val enc = BackupCrypto.encrypt(text, "correct horse battery")
        for (pos in listOf(10, 20, 40, enc.size - 1)) {      // iterations, salt, iv, tag
            val bad = enc.copyOf()
            bad[pos] = (bad[pos].toInt() xor 1).toByte()
            try {
                BackupCrypto.decrypt(bad, "correct horse battery")
                fail("change at $pos not detected")
            } catch (_: WrongPasswordException) { }
        }
    }

    @Test
    fun twoEncryptionsDiffer() {
        val a = BackupCrypto.encrypt(text, "same password")
        val b = BackupCrypto.encrypt(text, "same password")
        assertFalse(a.contentEquals(b))      // random salt and iv
    }
}
