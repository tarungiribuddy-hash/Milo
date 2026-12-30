package com.example.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.local.AboutMoneyDatabase
import com.example.data.local.PreferencesManager
import com.example.domain.calc.FinanceCalculator
import com.example.domain.money.MoneyUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

const val EXTRA_WIDGET_DEST = "extra_widget_destination"
const val DEST_BUDGETS = "budgets"
const val DEST_SPLIT = "split"
const val DEST_VOICE = "voice"

private fun buildLaunchIntent(context: Context, destination: String, requestCode: Int): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra(EXTRA_WIDGET_DEST, destination)
    }
    return PendingIntent.getActivity(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

object WidgetUpdater {
    fun refreshAll(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val appCtx = context.applicationContext

        val budgetIds = manager.getAppWidgetIds(ComponentName(appCtx, BudgetWidgetProvider::class.java))
        if (budgetIds.isNotEmpty()) BudgetWidgetProvider.updateWidgets(appCtx, manager, budgetIds, null)

        val splitIds = manager.getAppWidgetIds(ComponentName(appCtx, SplitWidgetProvider::class.java))
        if (splitIds.isNotEmpty()) SplitWidgetProvider.updateWidgets(appCtx, manager, splitIds, null)

        val voiceIds = manager.getAppWidgetIds(ComponentName(appCtx, VoiceWidgetProvider::class.java))
        if (voiceIds.isNotEmpty()) VoiceWidgetProvider.updateWidgets(appCtx, manager, voiceIds)
    }
}

class BudgetWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pendingResult = goAsync()
        updateWidgets(context.applicationContext, manager, ids, pendingResult)
    }

    companion object {
        fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            pendingResult: PendingResult?
        ) {
            val pending = buildLaunchIntent(context, DEST_BUDGETS, 1001)
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val prefs = PreferencesManager(context).preferencesFlow.first()
                    val hideAmounts = prefs.appLockEnabled && prefs.hideWidgetAmountsWhenLocked
                    val currency = prefs.currency.code

                    val views = RemoteViews(context.packageName, R.layout.widget_budget).apply {
                        setOnClickPendingIntent(R.id.widget_budget_root, pending)
                        if (hideAmounts) {
                            setTextViewText(R.id.widget_budget_amount, "Amounts hidden")
                            setProgressBar(R.id.widget_budget_progress, 100, 0, false)
                            setTextViewText(R.id.widget_budget_subtitle, "Unlock Milo to view")
                        } else {
                            val db = AboutMoneyDatabase.getInstance(context)
                            val ym = MoneyUtils.currentYearMonth()
                            val budgets = db.budgetDao().getForMonthSnapshot(ym)
                            val overall = budgets.firstOrNull { it.category == null } ?: budgets.firstOrNull()
                            val txns = db.transactionDao().getAllSnapshot()
                            val summary = FinanceCalculator.summarize(txns, ym, currency)

                            if (overall == null || overall.limitMinorUnits <= 0L) {
                                setTextViewText(R.id.widget_budget_amount, context.getString(R.string.widget_budget_empty))
                                setProgressBar(R.id.widget_budget_progress, 100, 0, false)
                                setTextViewText(R.id.widget_budget_subtitle, MoneyUtils.formatMonthLabel(ym))
                            } else {
                                val spent = if (overall.category == null) {
                                    summary.netOutflowMinorUnits
                                } else {
                                    summary.categorySpend.firstOrNull { it.first == overall.category }?.second ?: 0L
                                }
                                val pct = ((spent * 100L) / overall.limitMinorUnits).toInt().coerceIn(0, 100)
                                val remaining = overall.limitMinorUnits - spent
                                val remainText = if (remaining >= 0) {
                                    "${MoneyUtils.format(remaining, currency)} left"
                                } else {
                                    "${MoneyUtils.format(-remaining, currency)} over"
                                }
                                setTextViewText(
                                    R.id.widget_budget_amount,
                                    "${MoneyUtils.format(spent, currency)} / ${MoneyUtils.format(overall.limitMinorUnits, currency)}"
                                )
                                setProgressBar(R.id.widget_budget_progress, 100, pct, false)
                                setTextViewText(R.id.widget_budget_subtitle, "${overall.name} • $remainText ($pct%)")
                            }
                        }
                    }
                    ids.forEach { manager.updateAppWidget(it, views) }
                } finally {
                    pendingResult?.finish()
                }
            }
        }
    }
}

class SplitWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pendingResult = goAsync()
        updateWidgets(context.applicationContext, manager, ids, pendingResult)
    }

    companion object {
        fun updateWidgets(
            context: Context,
            manager: AppWidgetManager,
            ids: IntArray,
            pendingResult: PendingResult?
        ) {
            val pending = buildLaunchIntent(context, DEST_SPLIT, 1002)
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val prefs = PreferencesManager(context).preferencesFlow.first()
                    val hideAmounts = prefs.appLockEnabled && prefs.hideWidgetAmountsWhenLocked
                    val latest = AboutMoneyDatabase.getInstance(context).splitDao().getLatestSnapshot()
                    val views = RemoteViews(context.packageName, R.layout.widget_split).apply {
                        setOnClickPendingIntent(R.id.widget_split_root, pending)
                        when {
                            hideAmounts -> {
                                setTextViewText(R.id.widget_split_title, "Split Bill")
                                setTextViewText(R.id.widget_split_subtitle, "Unlock to view")
                            }
                            latest != null -> {
                                setTextViewText(R.id.widget_split_title, latest.title)
                                setTextViewText(
                                    R.id.widget_split_subtitle,
                                    "Total ${MoneyUtils.format(latest.totalMinorUnits, latest.currency)}"
                                )
                            }
                            else -> {
                                setTextViewText(R.id.widget_split_title, "Split Bill")
                                setTextViewText(R.id.widget_split_subtitle, context.getString(R.string.widget_split_empty))
                            }
                        }
                    }
                    ids.forEach { manager.updateAppWidget(it, views) }
                } finally {
                    pendingResult?.finish()
                }
            }
        }
    }
}

class VoiceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        updateWidgets(context, manager, ids)
    }

    companion object {
        fun updateWidgets(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val pending = buildLaunchIntent(context, DEST_VOICE, 1003)
            val views = RemoteViews(context.packageName, R.layout.widget_voice).apply {
                setOnClickPendingIntent(R.id.widget_voice_root, pending)
            }
            ids.forEach { manager.updateAppWidget(it, views) }
        }
    }
}
