package com.example.upitracker.data.repository

import com.example.upitracker.data.category.AutoCategorizer
import com.example.upitracker.data.local.dao.MerchantAliasDao
import com.example.upitracker.data.local.dao.MerchantRuleDao
import com.example.upitracker.data.local.dao.TransactionDao
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.data.sms.NotificationParser
import com.example.upitracker.data.sms.ParsedTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TransactionDeduplicationTest {

    private val baseTime = 1710000000000L

    private fun createRepository(): Pair<DefaultTransactionRepository, InMemoryTransactionDao> {
        val txDao = InMemoryTransactionDao()
        val ruleDao = InMemoryMerchantRuleDao()
        return DefaultTransactionRepository(txDao, ruleDao) to txDao
    }

    @Test
    fun gpayNotificationThenDelayedBankSms_deduplicatesAndEnrichesBankAndBalanceKeepingUpiMerchant() = runTest {
        val (repo, dao) = createRepository()

        val notifParsed = ParsedTransaction(
            amountPaise = 50000L,
            type = TransactionType.DEBIT,
            merchant = "Ramesh Kumar",
            bankName = "GPay",
            balanceAfterPaise = null
        )
        val notifHash = NotificationParser.computeNotificationHash(
            "com.google.android.apps.nbu.paisa.user",
            baseTime,
            "Paid ₹500 to Ramesh Kumar",
            "Via Google Pay"
        )

        val notifResult = repo.ingestNotificationTransaction(notifParsed, baseTime, notifHash)
        assertEquals(IngestionStatus.INSERTED, notifResult.status)
        assertEquals(1, dao.items.size)

        // Matching bank SMS arrives 15 seconds later with VPA merchant, AXIS bank, and balance
        val smsParsed = ParsedTransaction(
            amountPaise = 50000L,
            type = TransactionType.DEBIT,
            merchant = "ramesh.k@okaxis",
            bankName = "AXIS",
            balanceAfterPaise = 1452050L
        )
        val smsResult = repo.ingestSmsTransaction(
            parsed = smsParsed,
            timestamp = baseTime + 15_000L,
            smsHash = "sms_hash_1"
        )

        assertEquals(IngestionStatus.ENRICHED_EXISTING, smsResult.status)
        assertEquals(1, dao.items.size)

        val stored = dao.items.single()
        assertEquals("Ramesh Kumar", stored.merchant) // Keeps cleaner UPI app merchant name
        assertEquals("AXIS", stored.bankName)         // Enriched from generic "GPay"
        assertEquals(1452050L, stored.balanceAfterPaise)
        assertTrue(stored.smsHash.startsWith("notif_"))
    }

    @Test
    fun bankSmsFirstThenGpayNotification_ignoresDuplicateNotification() = runTest {
        val (repo, dao) = createRepository()

        val smsParsed = ParsedTransaction(
            amountPaise = 25000L,
            type = TransactionType.DEBIT,
            merchant = "Swiggy",
            bankName = "HDFC",
            balanceAfterPaise = 800000L
        )
        val smsResult = repo.ingestSmsTransaction(smsParsed, baseTime, "sms_hash_first")
        assertEquals(IngestionStatus.INSERTED, smsResult.status)

        val notifParsed = ParsedTransaction(
            amountPaise = 25000L,
            type = TransactionType.DEBIT,
            merchant = "Swiggy Limited",
            bankName = "GPay",
            balanceAfterPaise = null
        )
        val notifResult = repo.ingestNotificationTransaction(
            notifParsed,
            baseTime + 10_000L,
            "notif_hash_second"
        )

        assertEquals(IngestionStatus.DUPLICATE_IGNORED, notifResult.status)
        assertEquals(1, dao.items.size)
        assertEquals("HDFC", dao.items.single().bankName)
    }

    @Test
    fun sameAmountOutsideThreeMinuteWindow_insertsSeparateTransactions() = runTest {
        val (repo, dao) = createRepository()

        val tx1 = ParsedTransaction(5000L, TransactionType.DEBIT, "Chai Point", "UPI Lite", null)
        val tx2 = ParsedTransaction(5000L, TransactionType.DEBIT, "Chai Point", "UPI Lite", null)

        val res1 = repo.ingestNotificationTransaction(tx1, baseTime, "notif_1")
        val res2 = repo.ingestNotificationTransaction(tx2, baseTime + 300_000L, "notif_2") // 5 min later

        assertEquals(IngestionStatus.INSERTED, res1.status)
        assertEquals(IngestionStatus.INSERTED, res2.status)
        assertEquals(2, dao.items.size)
    }

    @Test
    fun differentTypesWithinWindow_doNotDeduplicateAgainstEachOther() = runTest {
        val (repo, dao) = createRepository()

        val debit = ParsedTransaction(10000L, TransactionType.DEBIT, "Amit", "GPay", null)
        val credit = ParsedTransaction(10000L, TransactionType.CREDIT, "Amit", "GPay", null)

        assertEquals(
            IngestionStatus.INSERTED,
            repo.ingestNotificationTransaction(debit, baseTime, "notif_debit").status
        )
        assertEquals(
            IngestionStatus.INSERTED,
            repo.ingestNotificationTransaction(credit, baseTime + 5_000L, "notif_credit").status
        )
        assertEquals(2, dao.items.size)
    }

    @Test
    fun merchantRuleIsAppliedWhenNotificationTransactionInserted() = runTest {
        val txDao = InMemoryTransactionDao()
        val ruleDao = InMemoryMerchantRuleDao().apply {
            upsert(
                MerchantRule(
                    merchantKey = AutoCategorizer.merchantKey("Tea Stall"),
                    category = com.example.upitracker.data.category.Category.FOOD_AND_DINING.label,
                    updatedAt = baseTime
                )
            )
        }
        val repo = DefaultTransactionRepository(txDao, ruleDao)

        val parsed = ParsedTransaction(2000L, TransactionType.DEBIT, "Tea Stall", "UPI Lite", null)
        val result = repo.ingestNotificationTransaction(parsed, baseTime, "notif_rule_test")

        assertEquals(IngestionStatus.INSERTED, result.status)
        assertEquals(
            com.example.upitracker.data.category.Category.FOOD_AND_DINING.label,
            txDao.items.single().category
        )
    }

    @Test
    fun mergeMerchantAliases_updatesPastTransactionsAndAutoNormalizesFutureEntries() = runTest {
        val txDao = InMemoryTransactionDao()
        val ruleDao = InMemoryMerchantRuleDao()
        val aliasDao = InMemoryMerchantAliasDao()
        var refreshCount = 0
        val repo = DefaultTransactionRepository(
            transactionDao = txDao,
            merchantRuleDao = ruleDao,
            merchantAliasDao = aliasDao,
            onDataChanged = { refreshCount++ }
        )

        txDao.insert(
            Transaction(
                amountPaise = 25000L,
                type = TransactionType.DEBIT,
                merchant = "ZOMATO MEDIA PVT",
                category = "Food & Dining",
                timestamp = baseTime,
                bankName = "HDFC",
                balanceAfterPaise = null,
                smsHash = "old_1"
            )
        )
        txDao.insert(
            Transaction(
                amountPaise = 18000L,
                type = TransactionType.DEBIT,
                merchant = "Zomato Limited",
                category = "Food & Dining",
                timestamp = baseTime + 86_400_000L,
                bankName = "GPay",
                balanceAfterPaise = null,
                smsHash = "old_2"
            )
        )

        val merged = repo.mergeMerchantAliases(
            rawMerchants = listOf("ZOMATO MEDIA PVT", "Zomato Limited"),
            canonicalName = "Zomato"
        )

        assertEquals(2, merged)
        assertTrue(refreshCount >= 1)
        assertEquals(listOf("Zomato", "Zomato"), txDao.items.map { it.merchant })

        // Future incoming SMS and Notification for those aliases auto-normalize
        val futureSms = ParsedTransaction(32000L, TransactionType.DEBIT, "ZOMATO MEDIA PVT", "HDFC", 500000L)
        val futureNotif = ParsedTransaction(15000L, TransactionType.DEBIT, "Zomato Limited", "GPay", null)

        repo.ingestSmsTransaction(futureSms, baseTime + 200_000_000L, "future_sms")
        repo.ingestNotificationTransaction(futureNotif, baseTime + 300_000_000L, "notif_future")

        assertEquals(4, txDao.items.size)
        assertTrue(txDao.items.all { it.merchant == "Zomato" })
    }

    @Test
    fun mergeMerchantAliases_updatesTransitiveChains() = runTest {
        val txDao = InMemoryTransactionDao()
        val ruleDao = InMemoryMerchantRuleDao()
        val aliasDao = InMemoryMerchantAliasDao()
        val repo = DefaultTransactionRepository(txDao, ruleDao, aliasDao)

        repo.mergeMerchantAliases(listOf("SWIGGY INSTAMART"), "Swiggy Instamart")
        repo.mergeMerchantAliases(listOf("Swiggy Instamart", "SWIGGY BUNDL"), "Swiggy")

        assertEquals("Swiggy", repo.resolveCanonicalMerchant("SWIGGY INSTAMART"))
        assertEquals("Swiggy", repo.resolveCanonicalMerchant("SWIGGY BUNDL"))
    }

    private class InMemoryTransactionDao : TransactionDao {
        val items = mutableListOf<Transaction>()
        private val flow = MutableStateFlow<List<Transaction>>(emptyList())
        private var nextId = 1L

        private fun publish() {
            flow.value = items.sortedByDescending { it.timestamp }
        }

        override suspend fun insert(transaction: Transaction): Long {
            if (items.any { it.smsHash == transaction.smsHash }) return -1L
            val inserted = transaction.copy(id = nextId++)
            items += inserted
            publish()
            return inserted.id
        }

        override suspend fun insertAll(transactions: List<Transaction>): List<Long> =
            transactions.map { insert(it) }

        override suspend fun update(transaction: Transaction) {
            val idx = items.indexOfFirst { it.id == transaction.id }
            if (idx >= 0) {
                items[idx] = transaction
                publish()
            }
        }

        override suspend fun delete(transaction: Transaction) {
            items.removeAll { it.id == transaction.id }
            publish()
        }

        override fun getAllTransactions(): Flow<List<Transaction>> = flow

        override fun getTransactionsBetween(start: Long, end: Long): Flow<List<Transaction>> =
            flow.map { list -> list.filter { it.timestamp in start until end } }

        override fun getTotalByTypeBetween(type: TransactionType, start: Long, end: Long): Flow<Long?> =
            flow.map { list ->
                list.filter { it.type == type && it.timestamp in start until end }
                    .sumOf { it.amountPaise }
            }

        override fun getLatestBalancePaise(): Flow<Long?> =
            flow.map { list -> list.firstOrNull { it.balanceAfterPaise != null }?.balanceAfterPaise }

        override fun getLatestBalanceTransaction(): Flow<Transaction?> =
            flow.map { list -> list.firstOrNull { it.balanceAfterPaise != null } }

        override fun getOldestTransactionTimestamp(): Flow<Long?> =
            flow.map { list -> list.minOfOrNull { it.timestamp } }

        override fun getOldestTimestamp(): Flow<Long?> = getOldestTransactionTimestamp()

        override fun getCount(): Flow<Int> = flow.map { it.size }

        override suspend fun updateCategory(id: Long, category: String) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(category = category)
                publish()
            }
        }

        override suspend fun updateNote(id: Long, note: String?) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(note = note)
                publish()
            }
        }

        override suspend fun updateCategoryForMerchantKey(merchantKey: String, category: String) {
            items.replaceAll {
                if (it.merchant.trim().lowercase() == merchantKey) it.copy(category = category) else it
            }
            publish()
        }

        override suspend fun countByMerchantKey(merchantKey: String): Int =
            items.count { it.merchant.trim().lowercase() == merchantKey }

        override suspend fun getUncategorizedTransactions(): List<Transaction> =
            items.filter { it.category == "Uncategorized" }

        override suspend fun getAllOnce(): List<Transaction> =
            items.sortedWith(compareBy<Transaction> { it.timestamp }.thenBy { it.id })

        override suspend fun findBySmsHash(smsHash: String): Transaction? =
            items.firstOrNull { it.smsHash == smsHash }

        override suspend fun findNearbyMatch(
            type: TransactionType,
            amountPaise: Long,
            timestamp: Long,
            windowMillis: Long
        ): Transaction? = items
            .filter {
                it.type == type &&
                    it.amountPaise == amountPaise &&
                    abs(it.timestamp - timestamp) <= windowMillis
            }
            .minWithOrNull(compareBy<Transaction> { abs(it.timestamp - timestamp) }.thenBy { it.id })

        override suspend fun updateBankAndBalance(id: Long, bankName: String?, balanceAfterPaise: Long?) {
            val idx = items.indexOfFirst { it.id == id }
            if (idx >= 0) {
                items[idx] = items[idx].copy(
                    bankName = bankName,
                    balanceAfterPaise = balanceAfterPaise
                )
                publish()
            }
        }

        override fun getDistinctMerchantsFlow(): Flow<List<String>> =
            flow.map { list -> list.map { it.merchant }.distinct().sorted() }

        override suspend fun updateMerchantForKeys(aliasKeys: List<String>, canonicalName: String) {
            val keySet = aliasKeys.map { it.trim().lowercase() }.toSet()
            items.replaceAll { tx ->
                if (tx.merchant.trim().lowercase() in keySet) {
                    tx.copy(merchant = canonicalName)
                } else {
                    tx
                }
            }
            publish()
        }

        override suspend fun deleteAll() {
            items.clear()
            publish()
        }
    }

    private class InMemoryMerchantRuleDao : MerchantRuleDao {
        private val rules = linkedMapOf<String, MerchantRule>()
        private val flow = MutableStateFlow<List<MerchantRule>>(emptyList())

        override suspend fun upsert(rule: MerchantRule) {
            rules[rule.merchantKey] = rule
            flow.value = rules.values.toList()
        }

        override suspend fun insertMissing(rules: List<MerchantRule>): List<Long> {
            var next = 1L
            val results = rules.map { rule ->
                if (this.rules.containsKey(rule.merchantKey)) {
                    -1L
                } else {
                    this.rules[rule.merchantKey] = rule
                    next++
                }
            }
            flow.value = this.rules.values.toList()
            return results
        }

        override suspend fun upsertAll(rules: List<MerchantRule>) {
            rules.forEach { this.rules[it.merchantKey] = it }
            flow.value = this.rules.values.toList()
        }

        override suspend fun deleteAll() {
            rules.clear()
            flow.value = emptyList()
        }

        override suspend fun getAll(): List<MerchantRule> = rules.values.toList()

        override fun getAllFlow(): Flow<List<MerchantRule>> = flow
    }

    private class InMemoryMerchantAliasDao : MerchantAliasDao {
        private val aliases = linkedMapOf<String, MerchantAlias>()
        private val flow = MutableStateFlow<List<MerchantAlias>>(emptyList())

        override fun getAllFlow(): Flow<List<MerchantAlias>> = flow

        override suspend fun getAll(): List<MerchantAlias> = aliases.values.toList()

        override suspend fun findCanonicalName(aliasKey: String): String? =
            aliases[aliasKey]?.canonicalName

        override suspend fun upsert(alias: MerchantAlias) {
            aliases[alias.aliasKey] = alias
            flow.value = aliases.values.toList()
        }

        override suspend fun upsertAll(aliases: List<MerchantAlias>) {
            aliases.forEach { this.aliases[it.aliasKey] = it }
            flow.value = this.aliases.values.toList()
        }

        override suspend fun insertMissing(aliases: List<MerchantAlias>): List<Long> {
            var next = 1L
            val results = aliases.map { alias ->
                if (this.aliases.containsKey(alias.aliasKey)) {
                    -1L
                } else {
                    this.aliases[alias.aliasKey] = alias
                    next++
                }
            }
            flow.value = this.aliases.values.toList()
            return results
        }

        override suspend fun deleteByAliasKey(aliasKey: String) {
            aliases.remove(aliasKey)
            flow.value = aliases.values.toList()
        }

        override suspend fun deleteByCanonicalKey(canonicalKey: String) {
            aliases.entries.removeAll { it.value.canonicalName.trim().lowercase() == canonicalKey }
            flow.value = aliases.values.toList()
        }

        override suspend fun deleteAll() {
            aliases.clear()
            flow.value = emptyList()
        }
    }
}
