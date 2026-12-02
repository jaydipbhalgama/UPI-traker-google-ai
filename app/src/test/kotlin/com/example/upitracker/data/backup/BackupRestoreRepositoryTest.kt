package com.example.upitracker.data.backup

import com.example.upitracker.data.local.entity.Budget
import com.example.upitracker.data.local.entity.MerchantAlias
import com.example.upitracker.data.local.entity.MerchantRule
import com.example.upitracker.data.local.entity.Transaction
import com.example.upitracker.data.local.entity.TransactionType
import com.example.upitracker.data.settings.BackupPreferencesStore
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupRestoreRepositoryTest {

    private class FakeBackupDatabaseStore(
        initialTransactions: List<Transaction> = emptyList(),
        initialRules: List<MerchantRule> = emptyList(),
        initialAliases: List<MerchantAlias> = emptyList(),
        initialBudgets: List<Budget> = emptyList()
    ) : BackupDatabaseStore {
        val transactions = initialTransactions.toMutableList()
        val rules = initialRules.toMutableList()
        val aliases = initialAliases.toMutableList()
        val budgets = initialBudgets.toMutableList()
        private var nextTxId = (initialTransactions.maxOfOrNull { it.id } ?: 0L) + 1L

        override suspend fun readSnapshotData(): BackupDatabaseSnapshot =
            BackupDatabaseSnapshot(
                transactions = transactions.toList(),
                merchantRules = rules.toList(),
                merchantAliases = aliases.toList(),
                budgets = budgets.toList()
            )

        override suspend fun restore(payload: BackupPayload, mode: RestoreMode): DbRestoreCounts {
            val uniqueTx = payload.transactions.distinctBy { it.smsHash }
            val uniqueRules = payload.merchantRules.distinctBy { it.merchantKey }
            val uniqueAliases = payload.merchantAliases.distinctBy { it.aliasKey }
            val uniqueBudgets = payload.budgets.distinctBy { it.budgetKey }

            if (mode == RestoreMode.REPLACE) {
                transactions.clear()
                rules.clear()
                aliases.clear()
                budgets.clear()
            }

            var txInserted = 0
            val existingHashes = transactions.map { it.smsHash }.toMutableSet()
            uniqueTx.forEach { tx ->
                if (existingHashes.add(tx.smsHash)) {
                    transactions.add(tx.copy(id = nextTxId++))
                    txInserted++
                }
            }

            var rulesInserted = 0
            val existingRuleKeys = rules.map { it.merchantKey }.toMutableSet()
            uniqueRules.forEach { rule ->
                if (existingRuleKeys.add(rule.merchantKey)) {
                    rules.add(rule)
                    rulesInserted++
                }
            }

            var aliasesInserted = 0
            val existingAliasKeys = aliases.map { it.aliasKey }.toMutableSet()
            uniqueAliases.forEach { alias ->
                if (existingAliasKeys.add(alias.aliasKey)) {
                    aliases.add(alias)
                    aliasesInserted++
                }
            }

            var budgetsInserted = 0
            val existingBudgetKeys = budgets.map { it.budgetKey }.toMutableSet()
            uniqueBudgets.forEach { budget ->
                if (existingBudgetKeys.add(budget.budgetKey)) {
                    budgets.add(budget)
                    budgetsInserted++
                }
            }

            return DbRestoreCounts(
                transactionsInserted = txInserted,
                transactionsSkipped = (payload.transactions.size - txInserted).coerceAtLeast(0),
                merchantRulesInserted = rulesInserted,
                merchantAliasesInserted = aliasesInserted,
                budgetsInserted = budgetsInserted
            )
        }
    }

    private class FakePreferencesStore(
        var settings: BackupSettings = BackupSettings(
            dailySummaryEnabled = true,
            upiNotificationCaptureEnabled = true,
            dismissedRecurringMerchants = emptySet()
        )
    ) : BackupPreferencesStore {
        override fun snapshotSettings(): BackupSettings = settings

        override fun applyRestoredSettings(settings: BackupSettings, mode: RestoreMode) {
            this.settings = when (mode) {
                RestoreMode.MERGE -> this.settings.copy(
                    dismissedRecurringMerchants = this.settings.dismissedRecurringMerchants +
                        settings.dismissedRecurringMerchants
                )
                RestoreMode.REPLACE -> settings
            }
        }
    }

    private fun tx(id: Long, smsHash: String, merchant: String, amountPaise: Long) = Transaction(
        id = id,
        amountPaise = amountPaise,
        type = TransactionType.DEBIT,
        merchant = merchant,
        category = "Food & Dining",
        timestamp = 1_764_000_000_000L + id,
        bankName = "HDFC",
        balanceAfterPaise = 500_000L,
        smsHash = smsHash,
        note = null
    )

    @Test
    fun `encrypted backup exports, inspects, decrypts, and restores cleanly`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val sourceDb = FakeBackupDatabaseStore(
            initialTransactions = listOf(tx(1L, "h1", "Zomato", 34900L)),
            initialRules = listOf(MerchantRule("zomato", "Food & Dining", 100L)),
            initialAliases = listOf(MerchantAlias("zomato media", "Zomato", 100L)),
            initialBudgets = listOf(Budget(Budget.TOTAL_BUDGET_KEY, 1_500_000L, 100L))
        )
        val sourcePrefs = FakePreferencesStore(
            BackupSettings(
                dailySummaryEnabled = false,
                upiNotificationCaptureEnabled = false,
                dismissedRecurringMerchants = setOf("spotify")
            )
        )
        val exporter = BackupRestoreRepository(
            databaseStore = sourceDb,
            preferencesStore = sourcePrefs,
            ioDispatcher = dispatcher,
            cryptoDispatcher = dispatcher,
            clock = { 1_764_672_000_000L }
        )

        val export = exporter.createBackup(passphrase = "my-secret-passphrase")
        assertTrue(export.summary.encrypted)
        assertEquals(1, export.summary.transactionCount)

        val targetDb = FakeBackupDatabaseStore()
        val targetPrefs = FakePreferencesStore()
        var completedSettings: BackupSettings? = null
        val importer = BackupRestoreRepository(
            databaseStore = targetDb,
            preferencesStore = targetPrefs,
            ioDispatcher = dispatcher,
            cryptoDispatcher = dispatcher,
            onRestoreCompleted = { completedSettings = it }
        )

        val inspected = importer.inspectBackup(export.bytes) as BackupInspectResult.Encrypted
        val decrypted = importer.decryptBackup(inspected, "my-secret-passphrase")
        val summary = importer.restoreBackup(decrypted.payload, RestoreMode.REPLACE)

        assertEquals(1, summary.transactionsRestored)
        assertEquals(1, targetDb.transactions.size)
        assertEquals(34900L, targetDb.transactions.single().amountPaise)
        assertEquals(false, targetPrefs.settings.dailySummaryEnabled)
        assertEquals(false, targetPrefs.settings.upiNotificationCaptureEnabled)
        assertEquals(setOf("spotify"), targetPrefs.settings.dismissedRecurringMerchants)
        assertEquals(targetPrefs.settings, completedSettings)
    }

    @Test
    fun `merge mode skips duplicate smsHash, preserves existing rules and toggles, and unions dismissed bills`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val targetDb = FakeBackupDatabaseStore(
            initialTransactions = listOf(tx(1L, "existing-hash", "Swiggy", 25000L)),
            initialRules = listOf(MerchantRule("swiggy", "Groceries", 500L)),
            initialBudgets = listOf(Budget(Budget.TOTAL_BUDGET_KEY, 2_000_000L, 500L))
        )
        val targetPrefs = FakePreferencesStore(
            BackupSettings(
                dailySummaryEnabled = true,
                upiNotificationCaptureEnabled = false,
                dismissedRecurringMerchants = setOf("netflix")
            )
        )
        val importer = BackupRestoreRepository(
            databaseStore = targetDb,
            preferencesStore = targetPrefs,
            ioDispatcher = dispatcher,
            cryptoDispatcher = dispatcher
        )

        val incomingPayload = BackupPayload(
            createdAt = 1_764_672_000_000L,
            transactions = listOf(
                tx(99L, "existing-hash", "Swiggy", 99999L), // duplicate smsHash must be skipped
                tx(100L, "new-hash", "Uber", 18500L)
            ),
            merchantRules = listOf(
                MerchantRule("swiggy", "Food & Dining", 100L), // existing rule must be kept
                MerchantRule("uber", "Transport", 100L)
            ),
            merchantAliases = listOf(
                MerchantAlias("uber india", "Uber", 100L)
            ),
            budgets = listOf(
                Budget(Budget.TOTAL_BUDGET_KEY, 500_000L, 100L), // existing budget must be kept
                Budget("Transport", 300_000L, 100L)
            ),
            settings = BackupSettings(
                dailySummaryEnabled = false,
                upiNotificationCaptureEnabled = true,
                dismissedRecurringMerchants = setOf("jiofiber")
            )
        )

        val summary = importer.restoreBackup(incomingPayload, RestoreMode.MERGE)

        assertEquals(1, summary.transactionsRestored)
        assertEquals(1, summary.transactionsSkipped)
        assertEquals(1, summary.merchantRulesRestored)
        assertEquals(1, summary.merchantAliasesRestored)
        assertEquals(1, summary.budgetsRestored)

        // Existing values untouched
        assertEquals(2, targetDb.transactions.size)
        assertEquals(25000L, targetDb.transactions.first { it.smsHash == "existing-hash" }.amountPaise)
        assertEquals("Groceries", targetDb.rules.first { it.merchantKey == "swiggy" }.category)
        assertEquals(2_000_000L, targetDb.budgets.first { it.budgetKey == Budget.TOTAL_BUDGET_KEY }.limitPaise)

        // Merge keeps existing toggles and unions dismissed recurring merchants
        assertEquals(true, targetPrefs.settings.dailySummaryEnabled)
        assertEquals(false, targetPrefs.settings.upiNotificationCaptureEnabled)
        assertEquals(setOf("netflix", "jiofiber"), targetPrefs.settings.dismissedRecurringMerchants)
    }

    @Test
    fun `replace mode clears existing records and overwrites preferences`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val targetDb = FakeBackupDatabaseStore(
            initialTransactions = listOf(
                tx(1L, "old-1", "Old Merchant", 10000L),
                tx(2L, "old-2", "Old Merchant 2", 20000L)
            ),
            initialRules = listOf(MerchantRule("old", "Other", 500L)),
            initialBudgets = listOf(Budget(Budget.TOTAL_BUDGET_KEY, 9_000_000L, 500L))
        )
        val targetPrefs = FakePreferencesStore(
            BackupSettings(
                dailySummaryEnabled = true,
                upiNotificationCaptureEnabled = true,
                dismissedRecurringMerchants = setOf("old-sub")
            )
        )
        val importer = BackupRestoreRepository(
            databaseStore = targetDb,
            preferencesStore = targetPrefs,
            ioDispatcher = dispatcher,
            cryptoDispatcher = dispatcher
        )

        val incomingPayload = BackupPayload(
            createdAt = 1_764_672_000_000L,
            transactions = listOf(tx(10L, "new-1", "Fresh Merchant", 45000L)),
            merchantRules = listOf(MerchantRule("fresh merchant", "Shopping", 900L)),
            merchantAliases = emptyList(),
            budgets = listOf(Budget(Budget.TOTAL_BUDGET_KEY, 1_200_000L, 900L)),
            settings = BackupSettings(
                dailySummaryEnabled = false,
                upiNotificationCaptureEnabled = false,
                dismissedRecurringMerchants = setOf("new-sub")
            )
        )

        val summary = importer.restoreBackup(incomingPayload, RestoreMode.REPLACE)

        assertEquals(RestoreMode.REPLACE, summary.mode)
        assertEquals(1, summary.transactionsRestored)
        assertEquals(listOf("new-1"), targetDb.transactions.map { it.smsHash })
        assertEquals(listOf("fresh merchant"), targetDb.rules.map { it.merchantKey })
        assertEquals(1_200_000L, targetDb.budgets.single().limitPaise)
        assertEquals(false, targetPrefs.settings.dailySummaryEnabled)
        assertEquals(false, targetPrefs.settings.upiNotificationCaptureEnabled)
        assertEquals(setOf("new-sub"), targetPrefs.settings.dismissedRecurringMerchants)
    }
}
