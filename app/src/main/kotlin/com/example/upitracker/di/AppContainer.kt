package com.example.upitracker.di

import android.content.Context
import com.example.upitracker.data.backup.BackupRestoreRepository
import com.example.upitracker.data.backup.RoomBackupDatabaseStore
import com.example.upitracker.data.local.database.AppDatabase
import com.example.upitracker.data.repository.BudgetRepository
import com.example.upitracker.data.repository.DefaultBudgetRepository
import com.example.upitracker.data.repository.DefaultTransactionRepository
import com.example.upitracker.data.repository.TransactionRepository
import com.example.upitracker.data.settings.SettingsRepository
import com.example.upitracker.data.sms.SmsSyncManager
import com.example.upitracker.domain.MonthSelection
import com.example.upitracker.service.BudgetAlertChecker
import com.example.upitracker.service.DailySummaryReceiver
import com.example.upitracker.service.DailySummaryScheduler
import com.example.upitracker.widget.WidgetUpdateHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual Dependency Injection container for the application.
 */
interface AppContainer {
    val transactionRepository: TransactionRepository
    val budgetRepository: BudgetRepository
    val budgetAlertChecker: BudgetAlertChecker
    val smsSyncManager: SmsSyncManager
    val monthSelection: MonthSelection
    val settingsRepository: SettingsRepository
    val backupRestoreRepository: BackupRestoreRepository
}

class DefaultAppContainer(private val context: Context) : AppContainer {
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val database: AppDatabase by lazy {
        AppDatabase.getDatabase(context)
    }

    override val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(context.applicationContext)
    }

    override val transactionRepository: TransactionRepository by lazy {
        val appContext = context.applicationContext
        DefaultTransactionRepository(
            transactionDao = database.transactionDao(),
            merchantRuleDao = database.merchantRuleDao(),
            merchantAliasDao = database.merchantAliasDao(),
            onDataChanged = { WidgetUpdateHelper.requestUpdate(appContext) }
        )
    }

    override val budgetRepository: BudgetRepository by lazy {
        val appContext = context.applicationContext
        DefaultBudgetRepository(
            budgetDao = database.budgetDao(),
            onDataChanged = { WidgetUpdateHelper.requestUpdate(appContext) }
        )
    }

    override val budgetAlertChecker: BudgetAlertChecker by lazy {
        BudgetAlertChecker(
            context = context.applicationContext,
            budgetRepository = budgetRepository,
            transactionRepository = transactionRepository
        )
    }

    override val smsSyncManager: SmsSyncManager by lazy {
        SmsSyncManager(context, transactionRepository)
    }

    override val monthSelection: MonthSelection by lazy {
        MonthSelection(
            oldestTimestampFlow = transactionRepository.getOldestTimestamp(),
            scope = applicationScope
        )
    }

    override val backupRestoreRepository: BackupRestoreRepository by lazy {
        val appContext = context.applicationContext
        BackupRestoreRepository(
            databaseStore = RoomBackupDatabaseStore(database),
            preferencesStore = settingsRepository,
            onRestoreCompleted = { finalSettings ->
                WidgetUpdateHelper.requestUpdate(appContext)
                if (finalSettings.dailySummaryEnabled) {
                    DailySummaryReceiver.createNotificationChannel(appContext)
                    DailySummaryScheduler.scheduleNext(appContext)
                } else {
                    DailySummaryScheduler.cancel(appContext)
                }
            }
        )
    }
}
