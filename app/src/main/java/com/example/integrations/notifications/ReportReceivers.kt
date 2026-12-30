package com.example.integrations.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.PreferencesManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class ReportAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val period = ReportPeriod.fromExtra(intent.getStringExtra(EXTRA_REPORT_PERIOD)) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = PreferencesManager(context).preferencesFlow.first()
                val enabled = when (period) {
                    ReportPeriod.WEEK -> prefs.weeklyReportNotifEnabled
                    ReportPeriod.MONTH -> prefs.monthEndReportNotifEnabled
                    ReportPeriod.YEAR -> prefs.yearEndReportNotifEnabled
                }
                if (enabled) {
                    ReportNotificationHelper.postReportNotification(context, period)
                    ReportNotificationHelper.schedule(context, period)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

class BootRescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = PreferencesManager(context).preferencesFlow.first()
                ReportNotificationHelper.scheduleAll(context, prefs)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
