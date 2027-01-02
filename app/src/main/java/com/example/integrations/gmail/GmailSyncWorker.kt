package com.example.integrations.gmail

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkManager
import androidx.work.WorkerParameters

/**
 * Upgrade-safe cleanup stub for legacy periodic Gmail background sync.
 * Gmail syncing now runs exclusively on app open (or manual Sync Now) for zero background battery drain.
 */
class GmailSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = Result.success()
}

object GmailSyncScheduler {
    private const val UNIQUE_WORK_NAME = "milo_gmail_sync"

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK_NAME)
    }
}
