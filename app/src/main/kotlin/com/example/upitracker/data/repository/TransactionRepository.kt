package com.example.upitracker.data.repository

import com.example.upitracker.data.category.AutoCategorizer
import com.example.upitracker.data.local.dao.MerchantAliasDao
import com.example.upitracker.data.local.dao.MerchantRuleDao
import com.example.upitracker.data.local.dao.TransactionDao
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.data.sms.ParsedTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class IngestionStatus {
    INSERTED,
    DUPLICATE_IGNORED,
    ENRICHED_EXISTING
}

data class IngestionResult(
    val status: IngestionStatus,
    val transactionId: Long = -1L,
    val type: TransactionType? = null
)

interface TransactionRepository {
    suspend fun insert(transaction: Transaction): Long
    suspend fun insertAll(transactions: List<Transaction>): List<Long>
    suspend fun update(transaction: Transaction)
    suspend fun delete(transaction: Transaction)
    fun getAllTransactions(): Flow<List<Transaction>>
    fun getTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>>
    fun getTotalByTypeBetween(type: TransactionType, start: Long, end: Long): Flow<Long?>
    fun getLatestBalancePaise(): Flow<Long?>
    fun getLatestBalanceTransaction(): Flow<Transaction?>
    fun getOldestTransactionTimestamp(): Flow<Long?>
    fun getOldestTimestamp(): Flow<Long?>
    fun getCount(): Flow<Int>
    suspend fun getAllOnce(): List<Transaction>

    // Phase 4
    suspend fun updateCategory(id: Long, category: String)
    suspend fun updateNote(id: Long, note: String?)
    suspend fun updateCategoryForMerchantKey(merchantKey: String, category: String)
    suspend fun countByMerchantKey(merchantKey: String): Int
    suspend fun getUncategorizedTransactions(): List<Transaction>
    suspend fun updateCategoryBatch(updates: List<Pair<Long, String>>)
    suspend fun upsertMerchantRule(rule: MerchantRule)
    suspend fun getAllMerchantRules(): List<MerchantRule>
    fun getAllMerchantRulesFlow(): Flow<List<MerchantRule>>

    /**
     * Atomically saves a manual edit:
     *  1. Updates [category] and [note] for the given transaction [id].
     *  2. If [applyToAll] is true and [merchantKey] is non-blank/non-unknown:
     *     upserts a MerchantRule and bulk-updates all matching transactions.
     */
    suspend fun saveTransactionEdit(
        id: Long,
        category: String,
        note: String?,
        merchantKey: String,
        applyToAll: Boolean
    )

    suspend fun ingestNotificationTransaction(
        parsed: ParsedTransaction,
        timestamp: Long,
        notifHash: String
    ): IngestionResult

    suspend fun ingestSmsTransaction(
        parsed: ParsedTransaction,
        timestamp: Long,
        smsHash: String,
        preloadedRules: Map<String, String>? = null
    ): IngestionResult

    // Merchant Normalization & Aliasing
    fun getDistinctMerchantsFlow(): Flow<List<String>>
    fun getAllMerchantAliasesFlow(): Flow<List<MerchantAlias>>
    suspend fun getAllMerchantAliases(): List<MerchantAlias>
    suspend fun resolveCanonicalMerchant(rawMerchant: String): String
    suspend fun mergeMerchantAliases(rawMerchants: List<String>, canonicalName: String): Int
    suspend fun removeMerchantAlias(aliasKey: String)
}

class DefaultTransactionRepository(
    private val transactionDao: TransactionDao,
    private val merchantRuleDao: MerchantRuleDao,
    private val merchantAliasDao: MerchantAliasDao? = null,
    private val onDataChanged: () -> Unit = {}
) : TransactionRepository {

    companion object {
        const val DEDUP_WINDOW_MILLIS: Long = 180_000L
        val GENERIC_NOTIFICATION_BANKS: Set<String> = setOf(
            "GPay",
            "PhonePe",
            "Paytm",
            "BHIM",
            "UPI Lite"
        )
    }

    private val ingestionMutex = Mutex()

    override suspend fun insert(transaction: Transaction): Long {
        val rowId = transactionDao.insert(transaction)
        if (rowId != -1L) onDataChanged()
        return rowId
    }

    override suspend fun insertAll(transactions: List<Transaction>): List<Long> {
        val rows = transactionDao.insertAll(transactions)
        if (rows.any { it != -1L }) onDataChanged()
        return rows
    }

    override suspend fun update(transaction: Transaction) {
        transactionDao.update(transaction)
        onDataChanged()
    }

    override suspend fun delete(transaction: Transaction) {
        transactionDao.delete(transaction)
        onDataChanged()
    }

    override fun getAllTransactions(): Flow<List<Transaction>> =
        transactionDao.getAllTransactions()

    override fun getTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>> =
        transactionDao.getTransactionsBetween(start, end)

    override fun getTotalByTypeBetween(type: TransactionType, start: Long, end: Long): Flow<Long?> =
        transactionDao.getTotalByTypeBetween(type, start, end)

    override fun getLatestBalancePaise(): Flow<Long?> =
        transactionDao.getLatestBalancePaise()

    override fun getLatestBalanceTransaction(): Flow<Transaction?> =
        transactionDao.getLatestBalanceTransaction()

    override fun getOldestTransactionTimestamp(): Flow<Long?> =
        transactionDao.getOldestTransactionTimestamp()

    override fun getOldestTimestamp(): Flow<Long?> =
        transactionDao.getOldestTimestamp()

    override fun getCount(): Flow<Int> =
        transactionDao.getCount()

    override suspend fun getAllOnce(): List<Transaction> =
        transactionDao.getAllOnce()

    override suspend fun updateCategory(id: Long, category: String) {
        transactionDao.updateCategory(id, category)
        onDataChanged()
    }

    override suspend fun updateNote(id: Long, note: String?) {
        transactionDao.updateNote(id, note)
        onDataChanged()
    }

    override suspend fun updateCategoryForMerchantKey(merchantKey: String, category: String) {
        transactionDao.updateCategoryForMerchantKey(merchantKey, category)
        onDataChanged()
    }

    override suspend fun countByMerchantKey(merchantKey: String): Int =
        transactionDao.countByMerchantKey(merchantKey)

    override suspend fun getUncategorizedTransactions(): List<Transaction> =
        transactionDao.getUncategorizedTransactions()

    override suspend fun updateCategoryBatch(updates: List<Pair<Long, String>>) {
        transactionDao.updateCategoryBatch(updates)
        if (updates.isNotEmpty()) onDataChanged()
    }

    override suspend fun upsertMerchantRule(rule: MerchantRule) =
        merchantRuleDao.upsert(rule)

    override suspend fun getAllMerchantRules(): List<MerchantRule> =
        merchantRuleDao.getAll()

    override fun getAllMerchantRulesFlow(): Flow<List<MerchantRule>> =
        merchantRuleDao.getAllFlow()

    override suspend fun saveTransactionEdit(
        id: Long,
        category: String,
        note: String?,
        merchantKey: String,
        applyToAll: Boolean
    ) {
        // 1. Always update the single transaction
        transactionDao.updateCategory(id, category)
        transactionDao.updateNote(id, note)

        // 2. Apply rule to all matching transactions (never for blank or "unknown")
        val isValidMerchant = merchantKey.isNotBlank() && merchantKey != "unknown"
        if (applyToAll && isValidMerchant) {
            merchantRuleDao.upsert(
                MerchantRule(
                    merchantKey = merchantKey,
                    category = category,
                    updatedAt = System.currentTimeMillis()
                )
            )
            transactionDao.updateCategoryForMerchantKey(merchantKey, category)
        }
        onDataChanged()
    }

    override suspend fun ingestNotificationTransaction(
        parsed: ParsedTransaction,
        timestamp: Long,
        notifHash: String
    ): IngestionResult = ingestionMutex.withLock {
        if (transactionDao.findBySmsHash(notifHash) != null) {
            return@withLock IngestionResult(
                status = IngestionStatus.DUPLICATE_IGNORED,
                type = parsed.type
            )
        }

        val nearbyMatch = transactionDao.findNearbyMatch(
            type = parsed.type,
            amountPaise = parsed.amountPaise,
            timestamp = timestamp,
            windowMillis = DEDUP_WINDOW_MILLIS
        )
        if (nearbyMatch != null) {
            return@withLock IngestionResult(
                status = IngestionStatus.DUPLICATE_IGNORED,
                transactionId = nearbyMatch.id,
                type = parsed.type
            )
        }

        val resolvedMerchant = resolveCanonicalMerchantInternal(parsed.merchant)
        val rulesMap = loadRulesMap()
        val category = AutoCategorizer.categorize(
            merchant = resolvedMerchant,
            type = parsed.type,
            rules = rulesMap
        )

        val rowId = transactionDao.insert(
            Transaction(
                amountPaise = parsed.amountPaise,
                type = parsed.type,
                merchant = resolvedMerchant,
                category = category.label,
                timestamp = timestamp,
                bankName = parsed.bankName,
                balanceAfterPaise = parsed.balanceAfterPaise,
                smsHash = notifHash,
                note = null
            )
        )

        if (rowId == -1L) {
            IngestionResult(status = IngestionStatus.DUPLICATE_IGNORED, type = parsed.type)
        } else {
            onDataChanged()
            IngestionResult(
                status = IngestionStatus.INSERTED,
                transactionId = rowId,
                type = parsed.type
            )
        }
    }

    override suspend fun ingestSmsTransaction(
        parsed: ParsedTransaction,
        timestamp: Long,
        smsHash: String,
        preloadedRules: Map<String, String>?
    ): IngestionResult = ingestionMutex.withLock {
        if (transactionDao.findBySmsHash(smsHash) != null) {
            return@withLock IngestionResult(
                status = IngestionStatus.DUPLICATE_IGNORED,
                type = parsed.type
            )
        }

        val nearbyMatch = transactionDao.findNearbyMatch(
            type = parsed.type,
            amountPaise = parsed.amountPaise,
            timestamp = timestamp,
            windowMillis = DEDUP_WINDOW_MILLIS
        )
        if (nearbyMatch != null) {
            val shouldEnrichBank = parsed.bankName != null &&
                (nearbyMatch.bankName.isNullOrBlank() || nearbyMatch.bankName in GENERIC_NOTIFICATION_BANKS)
            val enrichedBankName = if (shouldEnrichBank) parsed.bankName else nearbyMatch.bankName

            val shouldEnrichBalance = parsed.balanceAfterPaise != null && nearbyMatch.balanceAfterPaise == null
            val enrichedBalance = if (shouldEnrichBalance) parsed.balanceAfterPaise else nearbyMatch.balanceAfterPaise

            return@withLock if (shouldEnrichBank || shouldEnrichBalance) {
                transactionDao.updateBankAndBalance(
                    id = nearbyMatch.id,
                    bankName = enrichedBankName,
                    balanceAfterPaise = enrichedBalance
                )
                onDataChanged()
                IngestionResult(
                    status = IngestionStatus.ENRICHED_EXISTING,
                    transactionId = nearbyMatch.id,
                    type = nearbyMatch.type
                )
            } else {
                IngestionResult(
                    status = IngestionStatus.DUPLICATE_IGNORED,
                    transactionId = nearbyMatch.id,
                    type = nearbyMatch.type
                )
            }
        }

        val resolvedMerchant = resolveCanonicalMerchantInternal(parsed.merchant)
        val rulesMap = preloadedRules ?: loadRulesMap()
        val category = AutoCategorizer.categorize(
            merchant = resolvedMerchant,
            type = parsed.type,
            rules = rulesMap
        )

        val rowId = transactionDao.insert(
            Transaction(
                amountPaise = parsed.amountPaise,
                type = parsed.type,
                merchant = resolvedMerchant,
                category = category.label,
                timestamp = timestamp,
                bankName = parsed.bankName,
                balanceAfterPaise = parsed.balanceAfterPaise,
                smsHash = smsHash,
                note = null
            )
        )

        if (rowId == -1L) {
            IngestionResult(status = IngestionStatus.DUPLICATE_IGNORED, type = parsed.type)
        } else {
            onDataChanged()
            IngestionResult(
                status = IngestionStatus.INSERTED,
                transactionId = rowId,
                type = parsed.type
            )
        }
    }

    override fun getDistinctMerchantsFlow(): Flow<List<String>> =
        transactionDao.getDistinctMerchantsFlow()

    override fun getAllMerchantAliasesFlow(): Flow<List<MerchantAlias>> =
        merchantAliasDao?.getAllFlow() ?: flowOf(emptyList())

    override suspend fun getAllMerchantAliases(): List<MerchantAlias> =
        merchantAliasDao?.getAll() ?: emptyList()

    override suspend fun resolveCanonicalMerchant(rawMerchant: String): String =
        resolveCanonicalMerchantInternal(rawMerchant)

    override suspend fun mergeMerchantAliases(rawMerchants: List<String>, canonicalName: String): Int =
        ingestionMutex.withLock {
            val cleanCanonical = canonicalName.trim()
            if (cleanCanonical.isBlank() || cleanCanonical.equals("unknown", ignoreCase = true)) {
                return@withLock 0
            }

            val canonicalKeys = buildSet {
                rawMerchants.forEach { raw ->
                    val normalized = AutoCategorizer.merchantKey(raw)
                    if (normalized.isNotBlank() && normalized != "unknown") {
                        add(normalized)
                    }
                }
            }
            if (canonicalKeys.isEmpty()) return@withLock 0

            val sqlLookupKeys = buildSet {
                addAll(canonicalKeys)
                rawMerchants.forEach { raw ->
                    val trimmedLower = raw.trim().lowercase()
                    if (trimmedLower.isNotBlank() && trimmedLower != "unknown") {
                        add(trimmedLower)
                    }
                }
            }.toList()

            val now = System.currentTimeMillis()
            val aliasDao = merchantAliasDao
            if (aliasDao != null) {
                val existingAliases = aliasDao.getAll()
                val transitiveUpdates = existingAliases
                    .filter { existing ->
                        AutoCategorizer.merchantKey(existing.canonicalName) in canonicalKeys &&
                            existing.canonicalName != cleanCanonical
                    }
                    .map { it.copy(canonicalName = cleanCanonical, updatedAt = now) }

                val newAliases = canonicalKeys.map { key ->
                    MerchantAlias(
                        aliasKey = key,
                        canonicalName = cleanCanonical,
                        updatedAt = now
                    )
                }
                aliasDao.upsertAll((newAliases + transitiveUpdates).distinctBy { it.aliasKey })
            }

            // Migrate any existing category rule from merged aliases to canonical key if needed
            val targetMerchantKey = AutoCategorizer.merchantKey(cleanCanonical)
            val existingRules = loadRulesMap()
            val inheritedCategory = existingRules[targetMerchantKey]
                ?: canonicalKeys.firstNotNullOfOrNull { existingRules[it] }
            if (inheritedCategory != null && targetMerchantKey !in existingRules) {
                merchantRuleDao.upsert(
                    MerchantRule(
                        merchantKey = targetMerchantKey,
                        category = inheritedCategory,
                        updatedAt = now
                    )
                )
            }

            // Retroactively update existing transactions in SQLite-safe chunks
            sqlLookupKeys.chunked(500).forEach { chunk ->
                transactionDao.updateMerchantForKeys(chunk, cleanCanonical)
            }
            if (inheritedCategory != null) {
                transactionDao.updateCategoryForMerchantKey(targetMerchantKey, inheritedCategory)
            }

            onDataChanged()
            canonicalKeys.size
        }

    override suspend fun removeMerchantAlias(aliasKey: String) {
        val cleanKey = AutoCategorizer.merchantKey(aliasKey)
        if (cleanKey.isBlank()) return
        merchantAliasDao?.deleteByAliasKey(cleanKey)
    }

    private suspend fun resolveCanonicalMerchantInternal(rawMerchant: String): String {
        val trimmed = rawMerchant.trim()
        if (trimmed.isBlank()) return "Unknown"
        val key = AutoCategorizer.merchantKey(trimmed)
        if (key == "unknown") return "Unknown"
        val mapped = merchantAliasDao?.findCanonicalName(key)?.trim()
        return if (!mapped.isNullOrBlank()) mapped else trimmed
    }

    private suspend fun loadRulesMap(): Map<String, String> = try {
        merchantRuleDao.getAll().associate { it.merchantKey to it.category }
    } catch (_: Exception) {
        emptyMap()
    }
}
