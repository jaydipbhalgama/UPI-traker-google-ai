package com.example.upitracker.data.backup

import androidx.room.withTransaction
import com.example.upitracker.data.local.database.AppDatabase
import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.settings.BackupPreferencesStore
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

data class BackupDatabaseSnapshot(
    val transactions: List<Transaction>,
    val merchantRules: List<MerchantRule>,
    val merchantAliases: List<MerchantAlias>,
    val budgets: List<Budget>
)

data class DbRestoreCounts(
    val transactionsInserted: Int,
    val transactionsSkipped: Int,
    val merchantRulesInserted: Int,
    val merchantAliasesInserted: Int,
    val budgetsInserted: Int
)

interface BackupDatabaseStore {
    suspend fun readSnapshotData(): BackupDatabaseSnapshot
    suspend fun restore(payload: BackupPayload, mode: RestoreMode): DbRestoreCounts
}

class RoomBackupDatabaseStore(
    private val database: AppDatabase
) : BackupDatabaseStore {

    override suspend fun readSnapshotData(): BackupDatabaseSnapshot = database.withTransaction {
        BackupDatabaseSnapshot(
            transactions = database.transactionDao().getAllOnce(),
            merchantRules = database.merchantRuleDao().getAll(),
            merchantAliases = database.merchantAliasDao().getAll(),
            budgets = database.budgetDao().getAll()
        )
    }

    override suspend fun restore(payload: BackupPayload, mode: RestoreMode): DbRestoreCounts =
        database.withTransaction {
            val transactionDao = database.transactionDao()
            val ruleDao = database.merchantRuleDao()
            val aliasDao = database.merchantAliasDao()
            val budgetDao = database.budgetDao()

            val uniqueTransactions = payload.transactions
                .distinctBy { it.smsHash }
                .map { it.copy(id = 0L) }
            val uniqueRules = payload.merchantRules.distinctBy { it.merchantKey }
            val uniqueAliases = payload.merchantAliases.distinctBy { it.aliasKey }
            val uniqueBudgets = payload.budgets.distinctBy { it.budgetKey }

            when (mode) {
                RestoreMode.REPLACE -> {
                    transactionDao.deleteAll()
                    ruleDao.deleteAll()
                    aliasDao.deleteAll()
                    budgetDao.deleteAll()

                    var txInserted = 0
                    uniqueTransactions.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        val rowIds = transactionDao.insertAll(chunk)
                        txInserted += rowIds.count { it != -1L }
                    }
                    uniqueRules.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        ruleDao.upsertAll(chunk)
                    }
                    uniqueAliases.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        aliasDao.upsertAll(chunk)
                    }
                    uniqueBudgets.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        budgetDao.upsertAll(chunk)
                    }

                    DbRestoreCounts(
                        transactionsInserted = txInserted,
                        transactionsSkipped = (payload.transactions.size - txInserted).coerceAtLeast(0),
                        merchantRulesInserted = uniqueRules.size,
                        merchantAliasesInserted = uniqueAliases.size,
                        budgetsInserted = uniqueBudgets.size
                    )
                }

                RestoreMode.MERGE -> {
                    var txInserted = 0
                    uniqueTransactions.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        val rowIds = transactionDao.insertAll(chunk)
                        txInserted += rowIds.count { it != -1L }
                    }

                    var rulesInserted = 0
                    uniqueRules.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        val rowIds = ruleDao.insertMissing(chunk)
                        rulesInserted += rowIds.count { it != -1L }
                    }

                    var aliasesInserted = 0
                    uniqueAliases.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        val rowIds = aliasDao.insertMissing(chunk)
                        aliasesInserted += rowIds.count { it != -1L }
                    }

                    var budgetsInserted = 0
                    uniqueBudgets.chunked(SQLITE_CHUNK_SIZE).forEach { chunk ->
                        val rowIds = budgetDao.insertMissing(chunk)
                        budgetsInserted += rowIds.count { it != -1L }
                    }

                    DbRestoreCounts(
                        transactionsInserted = txInserted,
                        transactionsSkipped = (payload.transactions.size - txInserted).coerceAtLeast(0),
                        merchantRulesInserted = rulesInserted,
                        merchantAliasesInserted = aliasesInserted,
                        budgetsInserted = budgetsInserted
                    )
                }
            }
        }

    companion object {
        private const val SQLITE_CHUNK_SIZE = 400
    }
}

data class BackupExportResult(
    val bytes: ByteArray,
    val summary: BackupSummary
)

class BackupRestoreRepository(
    private val databaseStore: BackupDatabaseStore,
    private val preferencesStore: BackupPreferencesStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val cryptoDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val onRestoreCompleted: (BackupSettings) -> Unit = {}
) {

    suspend fun createBackup(passphrase: String? = null): BackupExportResult {
        val dbSnapshot = withContext(ioDispatcher) {
            databaseStore.readSnapshotData()
        }
        val settings = preferencesStore.snapshotSettings()
        val now = clock()
        val payload = BackupPayload(
            version = BackupFormat.CURRENT_VERSION,
            createdAt = now,
            transactions = dbSnapshot.transactions,
            merchantRules = dbSnapshot.merchantRules,
            merchantAliases = dbSnapshot.merchantAliases,
            budgets = dbSnapshot.budgets,
            settings = settings
        )

        val cleanPassphrase = passphrase?.takeIf { it.isNotBlank() }
        val isEncrypted = cleanPassphrase != null

        val bytes = withContext(cryptoDispatcher) {
            val envelope = if (cleanPassphrase != null) {
                val payloadJson = BackupJsonCodec.encodePayload(payload)
                val cryptoHeader = BackupCrypto.encrypt(
                    plaintext = payloadJson.toByteArray(StandardCharsets.UTF_8),
                    passphrase = cleanPassphrase
                )
                BackupEnvelope.Encrypted(
                    createdAt = now,
                    crypto = cryptoHeader
                )
            } else {
                BackupEnvelope.Plain(
                    createdAt = now,
                    payload = payload
                )
            }
            BackupJsonCodec.encodeEnvelope(envelope).toByteArray(StandardCharsets.UTF_8)
        }

        val summary = BackupSummary(
            createdAt = now,
            transactionCount = payload.transactions.size,
            merchantRuleCount = payload.merchantRules.size,
            merchantAliasCount = payload.merchantAliases.size,
            budgetCount = payload.budgets.size,
            encrypted = isEncrypted
        )
        return BackupExportResult(bytes = bytes, summary = summary)
    }

    suspend fun inspectBackup(bytes: ByteArray): BackupInspectResult = withContext(cryptoDispatcher) {
        if (bytes.isEmpty()) {
            throw InvalidBackupFormatException("Selected backup file is empty")
        }
        if (bytes.size > MAX_BACKUP_BYTES) {
            throw InvalidBackupFormatException("Selected file is too large to be a UPI Tracker backup")
        }
        val text = decodeUtf8Strictly(bytes)
        when (val envelope = BackupJsonCodec.decodeEnvelope(text)) {
            is BackupEnvelope.Plain -> BackupInspectResult.Plain(
                payload = envelope.payload,
                summary = summarizePayload(envelope.payload, encrypted = false)
            )
            is BackupEnvelope.Encrypted -> BackupInspectResult.Encrypted(
                version = envelope.version,
                createdAt = envelope.createdAt,
                crypto = envelope.crypto
            )
        }
    }

    suspend fun decryptBackup(
        encrypted: BackupInspectResult.Encrypted,
        passphrase: String
    ): BackupInspectResult.Plain = withContext(cryptoDispatcher) {
        val plaintextBytes = BackupCrypto.decrypt(encrypted.crypto, passphrase)
        val jsonText = decodeUtf8Strictly(plaintextBytes)
        val payload = BackupJsonCodec.decodePayload(jsonText)
        BackupInspectResult.Plain(
            payload = payload,
            summary = summarizePayload(payload, encrypted = true)
        )
    }

    suspend fun restoreBackup(
        payload: BackupPayload,
        mode: RestoreMode
    ): RestoreSummary {
        BackupJsonCodec.validatePayload(payload)
        val counts = withContext(ioDispatcher) {
            databaseStore.restore(payload, mode)
        }
        preferencesStore.applyRestoredSettings(payload.settings, mode)
        val finalSettings = preferencesStore.snapshotSettings()
        onRestoreCompleted(finalSettings)
        return RestoreSummary(
            mode = mode,
            transactionsRestored = counts.transactionsInserted,
            transactionsSkipped = counts.transactionsSkipped,
            merchantRulesRestored = counts.merchantRulesInserted,
            merchantAliasesRestored = counts.merchantAliasesInserted,
            budgetsRestored = counts.budgetsInserted,
            dailySummaryEnabled = finalSettings.dailySummaryEnabled,
            upiNotificationCaptureEnabled = finalSettings.upiNotificationCaptureEnabled
        )
    }

    private fun summarizePayload(payload: BackupPayload, encrypted: Boolean): BackupSummary =
        BackupSummary(
            createdAt = payload.createdAt,
            transactionCount = payload.transactions.size,
            merchantRuleCount = payload.merchantRules.size,
            merchantAliasCount = payload.merchantAliases.size,
            budgetCount = payload.budgets.size,
            encrypted = encrypted
        )

    private fun decodeUtf8Strictly(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw InvalidBackupFormatException("Selected file is not a valid UTF-8 UPI Tracker backup", e)
        }
    }

    companion object {
        const val MAX_BACKUP_BYTES = 50 * 1024 * 1024
    }
}
