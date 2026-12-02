package com.example.upitracker.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import java.nio.charset.StandardCharsets

class BackupCryptoTest {

    @Test
    fun `encrypt and decrypt round-trip preserves UTF-8 payload`() {
        val original = """{"merchant":"Chai ₹45","paise":4500}""".toByteArray(StandardCharsets.UTF_8)
        val header = BackupCrypto.encrypt(
            plaintext = original,
            passphrase = "correct-horse-battery-staple",
            iterations = 20_000
        )

        val decrypted = BackupCrypto.decrypt(header, "correct-horse-battery-staple")
        assertArrayEquals(original, decrypted)
    }

    @Test
    fun `encrypt generates fresh random salt and iv on every call`() {
        val original = "same-plaintext".toByteArray(StandardCharsets.UTF_8)
        val first = BackupCrypto.encrypt(original, "secret", iterations = 20_000)
        val second = BackupCrypto.encrypt(original, "secret", iterations = 20_000)

        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.ivBase64, second.ivBase64)
        assertNotEquals(first.ciphertextBase64, second.ciphertextBase64)
    }

    @Test(expected = WrongPassphraseException::class)
    fun `decrypt throws WrongPassphraseException when passphrase is wrong`() {
        val header = BackupCrypto.encrypt("sensitive-data".toByteArray(), "pass-1", iterations = 20_000)
        BackupCrypto.decrypt(header, "pass-2")
    }

    @Test(expected = WrongPassphraseException::class)
    fun `decrypt throws WrongPassphraseException when ciphertext is tampered`() {
        val header = BackupCrypto.encrypt("sensitive-data".toByteArray(), "pass-1", iterations = 20_000)
        val raw = Base64Codec.decode(header.ciphertextBase64)
        raw[0] = (raw[0].toInt() xor 0xFF).toByte()
        val tampered = header.copy(ciphertextBase64 = Base64Codec.encode(raw))

        BackupCrypto.decrypt(tampered, "pass-1")
    }

    @Test(expected = InvalidBackupFormatException::class)
    fun `decrypt rejects unsupported KDF algorithm`() {
        val header = BackupCrypto.encrypt("data".toByteArray(), "pass", iterations = 20_000)
            .copy(kdf = "MD5")
        BackupCrypto.decrypt(header, "pass")
    }

    @Test
    fun `base64 codec handles arbitrary lengths cleanly`() {
        val inputs = listOf(
            ByteArray(0),
            byteArrayOf(1),
            byteArrayOf(1, 2),
            byteArrayOf(1, 2, 3),
            ByteArray(37) { it.toByte() }
        )
        inputs.forEach { bytes ->
            val encoded = Base64Codec.encode(bytes)
            val decoded = Base64Codec.decode(encoded)
            assertArrayEquals(bytes, decoded)
        }
    }
}
