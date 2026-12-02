package com.example.upitracker.data.backup

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction

object BackupFormat {
    const val FORMAT_ID = "upi-tracker-backup"
    const val CURRENT_VERSION = 1
    const val FILE_EXTENSION = "utbk"
    const val KDF_PBKDF2_SHA256 = "PBKDF2WithHmacSHA256"
    const val CIPHER_AES_GCM = "AES/GCM/NoPadding"
    const val DEFAULT_PBKDF2_ITERATIONS = 120_000
    const val GCM_TAG_BITS = 128
    const val SALT_BYTES = 16
    const val IV_BYTES = 12
    const val KEY_BITS = 256
}

enum class RestoreMode {
    MERGE,
    REPLACE
}

data class BackupSettings(
    val dailySummaryEnabled: Boolean,
    val upiNotificationCaptureEnabled: Boolean,
    val dismissedRecurringMerchants: Set<String>
)

data class BackupPayload(
    val version: Int = BackupFormat.CURRENT_VERSION,
    val createdAt: Long,
    val transactions: List<Transaction>,
    val merchantRules: List<MerchantRule>,
    val merchantAliases: List<MerchantAlias>,
    val budgets: List<Budget>,
    val settings: BackupSettings
)

data class BackupCryptoHeader(
    val kdf: String,
    val iterations: Int,
    val saltBase64: String,
    val ivBase64: String,
    val cipher: String,
    val ciphertextBase64: String
)

sealed interface BackupEnvelope {
    val format: String
    val version: Int
    val createdAt: Long

    data class Plain(
        override val format: String = BackupFormat.FORMAT_ID,
        override val version: Int = BackupFormat.CURRENT_VERSION,
        override val createdAt: Long,
        val payload: BackupPayload
    ) : BackupEnvelope

    data class Encrypted(
        override val format: String = BackupFormat.FORMAT_ID,
        override val version: Int = BackupFormat.CURRENT_VERSION,
        override val createdAt: Long,
        val crypto: BackupCryptoHeader
    ) : BackupEnvelope
}

data class BackupSummary(
    val createdAt: Long,
    val transactionCount: Int,
    val merchantRuleCount: Int,
    val merchantAliasCount: Int,
    val budgetCount: Int,
    val encrypted: Boolean
)

sealed interface BackupInspectResult {
    data class Plain(
        val payload: BackupPayload,
        val summary: BackupSummary
    ) : BackupInspectResult

    data class Encrypted(
        val version: Int,
        val createdAt: Long,
        val crypto: BackupCryptoHeader
    ) : BackupInspectResult
}

data class RestoreSummary(
    val mode: RestoreMode,
    val transactionsRestored: Int,
    val transactionsSkipped: Int,
    val merchantRulesRestored: Int,
    val merchantAliasesRestored: Int,
    val budgetsRestored: Int,
    val dailySummaryEnabled: Boolean,
    val upiNotificationCaptureEnabled: Boolean
)

class InvalidBackupFormatException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

class UnsupportedBackupVersionException(
    val version: Int
) : Exception("Backup version $version is not supported by this version of UPI Tracker")

class WrongPassphraseException(
    message: String = "Incorrect passphrase or tampered backup file",
    cause: Throwable? = null
) : Exception(message, cause)
