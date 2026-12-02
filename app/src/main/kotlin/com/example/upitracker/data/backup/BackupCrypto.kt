package com.example.upitracker.data.backup

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object BackupCrypto {

    private const val MIN_ITERATIONS = 10_000
    private const val MAX_ITERATIONS = 2_000_000

    fun encrypt(
        plaintext: ByteArray,
        passphrase: String,
        iterations: Int = BackupFormat.DEFAULT_PBKDF2_ITERATIONS,
        random: SecureRandom = SecureRandom()
    ): BackupCryptoHeader {
        require(passphrase.isNotEmpty()) { "Passphrase must not be empty for encryption" }
        val salt = ByteArray(BackupFormat.SALT_BYTES).also { random.nextBytes(it) }
        val iv = ByteArray(BackupFormat.IV_BYTES).also { random.nextBytes(it) }
        val keyBytes = deriveKey(passphrase, salt, iterations)
        return try {
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(BackupFormat.CIPHER_AES_GCM)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                secretKey,
                GCMParameterSpec(BackupFormat.GCM_TAG_BITS, iv)
            )
            val ciphertext = cipher.doFinal(plaintext)
            BackupCryptoHeader(
                kdf = BackupFormat.KDF_PBKDF2_SHA256,
                iterations = iterations,
                saltBase64 = Base64Codec.encode(salt),
                ivBase64 = Base64Codec.encode(iv),
                cipher = BackupFormat.CIPHER_AES_GCM,
                ciphertextBase64 = Base64Codec.encode(ciphertext)
            )
        } catch (e: GeneralSecurityException) {
            throw InvalidBackupFormatException("Failed to encrypt backup", e)
        } finally {
            keyBytes.fill(0)
        }
    }

    fun decrypt(
        header: BackupCryptoHeader,
        passphrase: String
    ): ByteArray {
        if (passphrase.isEmpty()) {
            throw WrongPassphraseException("Enter the backup passphrase to unlock this file")
        }
        if (header.kdf != BackupFormat.KDF_PBKDF2_SHA256) {
            throw InvalidBackupFormatException("Unsupported key derivation algorithm: ${header.kdf}")
        }
        if (header.cipher != BackupFormat.CIPHER_AES_GCM) {
            throw InvalidBackupFormatException("Unsupported encryption cipher: ${header.cipher}")
        }
        if (header.iterations !in MIN_ITERATIONS..MAX_ITERATIONS) {
            throw InvalidBackupFormatException("Unsupported key derivation iterations: ${header.iterations}")
        }

        val salt = Base64Codec.decode(header.saltBase64)
        val iv = Base64Codec.decode(header.ivBase64)
        val ciphertext = Base64Codec.decode(header.ciphertextBase64)

        if (salt.size !in 8..64 || iv.size !in 12..16 || ciphertext.size < BackupFormat.GCM_TAG_BITS / 8) {
            throw InvalidBackupFormatException("Corrupted encryption parameters in backup file")
        }

        val keyBytes = deriveKey(passphrase, salt, header.iterations)
        return try {
            val secretKey = SecretKeySpec(keyBytes, "AES")
            val cipher = Cipher.getInstance(BackupFormat.CIPHER_AES_GCM)
            cipher.init(
                Cipher.DECRYPT_MODE,
                secretKey,
                GCMParameterSpec(BackupFormat.GCM_TAG_BITS, iv)
            )
            cipher.doFinal(ciphertext)
        } catch (e: AEADBadTagException) {
            throw WrongPassphraseException("Incorrect passphrase or tampered backup file", e)
        } catch (e: GeneralSecurityException) {
            throw InvalidBackupFormatException("Unable to decrypt backup file", e)
        } finally {
            keyBytes.fill(0)
        }
    }

    private fun deriveKey(
        passphrase: String,
        salt: ByteArray,
        iterations: Int
    ): ByteArray {
        val factory = SecretKeyFactory.getInstance(BackupFormat.KDF_PBKDF2_SHA256)
        val spec = PBEKeySpec(
            passphrase.toCharArray(),
            salt,
            iterations,
            BackupFormat.KEY_BITS
        )
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

/**
 * Pure Kotlin RFC-4648 Base64 encoder/decoder so unit tests run identically
 * on standard JVM and Android API 24+ without Android framework stubs.
 */
internal object Base64Codec {
    private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
    private val DECODE_TABLE = IntArray(128) { -1 }.apply {
        for (i in ALPHABET.indices) {
            this[ALPHABET[i].code] = i
        }
    }

    fun encode(data: ByteArray): String {
        if (data.isEmpty()) return ""
        val out = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val hasB1 = i + 1 < data.size
            val hasB2 = i + 2 < data.size
            val b1 = if (hasB1) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) data[i + 2].toInt() and 0xFF else 0

            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(ALPHABET[(triple ushr 18) and 0x3F])
            out.append(ALPHABET[(triple ushr 12) and 0x3F])
            out.append(if (hasB1) ALPHABET[(triple ushr 6) and 0x3F] else '=')
            out.append(if (hasB2) ALPHABET[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decode(input: String): ByteArray {
        val cleaned = input.filterNot { it == ' ' || it == '\n' || it == '\r' || it == '\t' }
        if (cleaned.isEmpty()) return ByteArray(0)
        if (cleaned.length % 4 != 0) {
            throw InvalidBackupFormatException("Invalid Base64 length in backup file")
        }

        val padding = when {
            cleaned.endsWith("==") -> 2
            cleaned.endsWith("=") -> 1
            else -> 0
        }
        val expectedLength = (cleaned.length / 4) * 3 - padding
        val out = ByteArray(expectedLength)
        var outIndex = 0
        var i = 0
        while (i < cleaned.length) {
            val c0 = decodeChar(cleaned[i])
            val c1 = decodeChar(cleaned[i + 1])
            val ch2 = cleaned[i + 2]
            val ch3 = cleaned[i + 3]

            val isLastGroup = i + 4 == cleaned.length
            val c2 = if (ch2 == '=' && isLastGroup && ch3 == '=') 0 else decodeChar(ch2)
            val c3 = if (ch3 == '=' && isLastGroup) 0 else decodeChar(ch3)

            if ((ch2 == '=' || ch3 == '=') && !isLastGroup) {
                throw InvalidBackupFormatException("Malformed Base64 padding in backup file")
            }

            val triple = (c0 shl 18) or (c1 shl 12) or (c2 shl 6) or c3
            out[outIndex++] = ((triple ushr 16) and 0xFF).toByte()
            if (ch2 != '=') {
                out[outIndex++] = ((triple ushr 8) and 0xFF).toByte()
            }
            if (ch3 != '=') {
                out[outIndex++] = (triple and 0xFF).toByte()
            }
            i += 4
        }
        return out
    }

    private fun decodeChar(ch: Char): Int {
        val code = ch.code
        if (code >= DECODE_TABLE.size || DECODE_TABLE[code] == -1) {
            throw InvalidBackupFormatException("Invalid Base64 character in backup file")
        }
        return DECODE_TABLE[code]
    }
}
