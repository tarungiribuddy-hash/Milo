package com.example

import android.app.Application
import android.content.Context
import com.example.data.local.AboutMoneyDatabase
import com.example.data.local.PreferencesManager
import com.example.data.repository.FinanceRepository
import com.example.domain.entitlement.EntitlementService
import com.example.domain.entitlement.LocalEntitlementService
import com.example.integrations.gmail.GmailSyncScheduler
import com.example.integrations.notifications.ReportNotificationHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: AboutMoneyDatabase = AboutMoneyDatabase.getInstance(context)
    val repository: FinanceRepository = FinanceRepository(context, database)
    val preferencesManager: PreferencesManager = PreferencesManager(context)
    val entitlementService: EntitlementService = LocalEntitlementService()
}

class AboutMoneyApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(applicationContext)
        appScope.launch {
            ReportNotificationHelper.ensureChannel(applicationContext)
            val prefs = container.preferencesManager.preferencesFlow.first()
            ReportNotificationHelper.scheduleAll(applicationContext, prefs)
            GmailSyncScheduler.cancel(applicationContext)
        }
    }
}
