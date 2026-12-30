package com.example.integrations.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AboutMoneyDatabase
import com.example.data.local.AppPreferences
import com.example.data.local.PreferencesManager
import com.example.domain.calc.FinanceCalculator
import com.example.domain.money.MoneyUtils
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

const val EXTRA_REPORT_PERIOD = "extra_report_period"
const val ACTION_POST_REPORT_NOTIFICATION = "com.example.ACTION_POST_REPORT_NOTIFICATION"

enum class ReportPeriod(
    val extraValue: String,
    val notificationId: Int,
    val requestCode: Int,
    val titleLabel: String
) {
    WEEK("week", 4101, 5101, "Weekly Spending Report"),
    MONTH("month", 4102, 5102, "Month-End Spending Report"),
    YEAR("year", 4103, 5103, "Year-End Spending Report");

    companion object {
        fun fromExtra(value: String?): ReportPeriod? =
            entries.firstOrNull { it.extraValue.equals(value, ignoreCase = true) }
    }
}

object ReportNotificationHelper {
    const val CHANNEL_REPORTS = "aboutmoney_reports"

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java) ?: return
            val existing = manager.getNotificationChannel(CHANNEL_REPORTS)
            if (existing != null) return
            val channel = NotificationChannel(
                CHANNEL_REPORTS,
                context.getString(R.string.notification_channel_reports),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notification_channel_reports_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        val runtimeGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        return runtimeGranted && NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    fun scheduleAll(context: Context, prefs: AppPreferences) {
        ensureChannel(context)
        if (prefs.weeklyReportNotifEnabled) schedule(context, ReportPeriod.WEEK) else cancel(context, ReportPeriod.WEEK)
        if (prefs.monthEndReportNotifEnabled) schedule(context, ReportPeriod.MONTH) else cancel(context, ReportPeriod.MONTH)
        if (prefs.yearEndReportNotifEnabled) schedule(context, ReportPeriod.YEAR) else cancel(context, ReportPeriod.YEAR)
    }

    fun schedule(context: Context, period: ReportPeriod, nowMillis: Long = System.currentTimeMillis()) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val triggerAt = nextTriggerMillis(period, nowMillis)
        val pendingIntent = buildAlarmPendingIntent(context, period)
        // Uses standard inexact idle-safe alarm (no SCHEDULE_EXACT_ALARM special permission required)
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pendingIntent)
    }

    fun cancel(context: Context, period: ReportPeriod) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        alarmManager.cancel(buildAlarmPendingIntent(context, period))
    }

    private fun buildAlarmPendingIntent(context: Context, period: ReportPeriod): PendingIntent {
        val intent = Intent(context, ReportAlarmReceiver::class.java).apply {
            action = ACTION_POST_REPORT_NOTIFICATION
            putExtra(EXTRA_REPORT_PERIOD, period.extraValue)
        }
        return PendingIntent.getBroadcast(
            context,
            period.requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun nextTriggerMillis(period: ReportPeriod, nowMillis: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val minFuture = nowMillis + 60_000L
        return when (period) {
            ReportPeriod.WEEK -> {
                // Sunday 20:00 local time
                cal.set(Calendar.HOUR_OF_DAY, 20)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                val daysUntilSunday = (Calendar.SUNDAY - cal.get(Calendar.DAY_OF_WEEK) + 7) % 7
                cal.add(Calendar.DAY_OF_YEAR, daysUntilSunday)
                if (cal.timeInMillis <= minFuture) {
                    cal.add(Calendar.DAY_OF_YEAR, 7)
                }
                cal.timeInMillis
            }
            ReportPeriod.MONTH -> {
                // Last day of current month at 20:30 local time
                cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                cal.set(Calendar.HOUR_OF_DAY, 20)
                cal.set(Calendar.MINUTE, 30)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (cal.timeInMillis <= minFuture) {
                    cal.set(Calendar.DAY_OF_MONTH, 1)
                    cal.add(Calendar.MONTH, 1)
                    cal.set(Calendar.DAY_OF_MONTH, cal.getActualMaximum(Calendar.DAY_OF_MONTH))
                }
                cal.timeInMillis
            }
            ReportPeriod.YEAR -> {
                // December 31 at 20:30 local time
                cal.set(Calendar.MONTH, Calendar.DECEMBER)
                cal.set(Calendar.DAY_OF_MONTH, 31)
                cal.set(Calendar.HOUR_OF_DAY, 20)
                cal.set(Calendar.MINUTE, 30)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
                if (cal.timeInMillis <= minFuture) {
                    cal.add(Calendar.YEAR, 1)
                }
                cal.timeInMillis
            }
        }
    }

    /** Returns [startInclusive, endExclusive) millis for the Monday–Sunday week containing [anchorMillis]. */
    fun weekBoundsMillis(anchorMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = anchorMillis
            firstDayOfWeek = Calendar.MONDAY
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val offsetFromMonday = if (dayOfWeek == Calendar.SUNDAY) -6 else Calendar.MONDAY - dayOfWeek
        cal.add(Calendar.DAY_OF_YEAR, offsetFromMonday)
        val start = cal.timeInMillis
        cal.add(Calendar.DAY_OF_YEAR, 7)
        return start to cal.timeInMillis
    }

    /** Returns [startInclusive, endExclusive) millis for the calendar month containing [anchorMillis]. */
    fun monthBoundsMillis(anchorMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = anchorMillis
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.MONTH, 1)
        return start to cal.timeInMillis
    }

    /** Returns [startInclusive, endExclusive) millis for the calendar year containing [anchorMillis]. */
    fun yearBoundsMillis(anchorMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply {
            timeInMillis = anchorMillis
            set(Calendar.MONTH, Calendar.JANUARY)
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = cal.timeInMillis
        cal.add(Calendar.YEAR, 1)
        return start to cal.timeInMillis
    }

    fun formatPeriodRangeLabel(period: ReportPeriod, anchorMillis: Long): String = when (period) {
        ReportPeriod.WEEK -> {
            val (start, endExclusive) = weekBoundsMillis(anchorMillis)
            val fmt = SimpleDateFormat("dd MMM", Locale.getDefault())
            val endInclusive = endExclusive - 1L
            "${fmt.format(Date(start))} – ${fmt.format(Date(endInclusive))}"
        }
        ReportPeriod.MONTH -> MoneyUtils.formatMonthLabel(MoneyUtils.yearMonthOf(anchorMillis))
        ReportPeriod.YEAR -> SimpleDateFormat("yyyy", Locale.US).format(Date(anchorMillis))
    }

    suspend fun postReportNotification(
        context: Context,
        period: ReportPeriod,
        anchorMillis: Long = System.currentTimeMillis()
    ): Boolean {
        ensureChannel(context)
        if (!hasNotificationPermission(context)) return false

        val prefs = PreferencesManager(context).preferencesFlow.first()
        val db = AboutMoneyDatabase.getInstance(context)
        val txns = db.transactionDao().getAllSnapshot()
        val (start, end) = when (period) {
            ReportPeriod.WEEK -> weekBoundsMillis(anchorMillis)
            ReportPeriod.MONTH -> monthBoundsMillis(anchorMillis)
            ReportPeriod.YEAR -> yearBoundsMillis(anchorMillis)
        }
        val summary = FinanceCalculator.summarizeRange(txns, start, end, prefs.currency.code)
        val rangeLabel = formatPeriodRangeLabel(period, anchorMillis)
        val hideAmounts = prefs.appLockEnabled && prefs.hideWidgetAmountsWhenLocked

        val body = if (hideAmounts) {
            "Your $rangeLabel summary is ready. Open Milo to unlock and view totals."
        } else {
            val spent = MoneyUtils.format(summary.netOutflowMinorUnits, prefs.currency.code)
            val received = MoneyUtils.format(summary.totalInflowWithCashbackMinorUnits, prefs.currency.code)
            val topCat = summary.categorySpend.firstOrNull()?.let { (cat, amt) ->
                " Top: $cat (${MoneyUtils.format(amt, prefs.currency.code)})."
            }.orEmpty()
            "$rangeLabel: Spent $spent • Received $received.$topCat Tap to view breakdown."
        }

        val tapIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_REPORT_PERIOD, period.extraValue)
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            period.requestCode + 100,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_REPORTS)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(period.titleLabel)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        return try {
            NotificationManagerCompat.from(context).notify(period.notificationId, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }
}
