package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Receipt
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TrendingDown
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.TransactionEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.ui.MainUiState
import com.example.ui.components.MonthSwitcher
import com.example.ui.components.SectionHeader
import com.example.ui.components.TransactionRow
import com.example.ui.theme.HeroAmberEnd
import com.example.ui.theme.HeroAmberStart
import com.example.ui.theme.HeroCrimsonEnd
import com.example.ui.theme.HeroCrimsonStart
import com.example.ui.theme.HeroEmeraldEnd
import com.example.ui.theme.HeroEmeraldStart
import com.example.ui.theme.LocalFinanceColors
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class HomeTxnFilter(val label: String) {
    ALL("All"),
    SPENT("Spent"),
    RECEIVED("Received")
}

private data class WeekDayRingData(
    val dayKey: String,
    val weekdayLetter: String,
    val dayOfMonth: Int,
    val dateMillis: Long,
    val spentMinorUnits: Long,
    val isToday: Boolean,
    val inSelectedMonth: Boolean
)

@Composable
fun HomeScreen(
    uiState: MainUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onOpenManualAdd: () -> Unit,
    onOpenVoice: () -> Unit,
    onOpenOcr: () -> Unit,
    onOpenUpiAlerts: () -> Unit,
    onOpenGmail: () -> Unit,
    onOpenReviewInbox: () -> Unit,
    onOpenBudgets: () -> Unit,
    onOpenSplit: () -> Unit,
    onOpenTax: () -> Unit,
    onOpenAccounts: () -> Unit,
    onOpenTransactions: () -> Unit,
    onSelectTransaction: (TransactionEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code
    val summary = uiState.summary
    val selectedYm = uiState.selectedYearMonth
    val currentYm = remember { MoneyUtils.currentYearMonth() }
    val isCurrentMonth = selectedYm == currentYm

    var homeFilter by remember { mutableStateOf(HomeTxnFilter.ALL) }

    val dayKeyFmt = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val todayCal = remember { Calendar.getInstance() }
    val todayKey = remember { dayKeyFmt.format(todayCal.time) }
    var selectedDayKey by remember { mutableStateOf(todayKey) }
    var filterBySelectedDay by remember { mutableStateOf(true) }

    // Keep selected date inside the currently viewed month when switching months
    LaunchedEffect(selectedYm) {
        if (selectedYm == currentYm) {
            selectedDayKey = todayKey
        } else if (!selectedDayKey.startsWith("$selectedYm-")) {
            selectedDayKey = "$selectedYm-01"
        }
        filterBySelectedDay = true
    }

    val monthBudget = remember(uiState.budgets, selectedYm) {
        val inMonth = uiState.budgets.filter { it.yearMonth == selectedYm }
        inMonth.firstOrNull { it.category == null } ?: inMonth.firstOrNull()
    }
    val budgetSpent = remember(monthBudget, summary) {
        if (monthBudget == null) 0L
        else if (monthBudget.category == null) summary.netOutflowMinorUnits
        else summary.categorySpend.firstOrNull { it.first == monthBudget.category }?.second ?: 0L
    }
    val budgetPct = if (monthBudget != null && monthBudget.limitMinorUnits > 0L) {
        ((budgetSpent * 100L) / monthBudget.limitMinorUnits).toInt()
    } else 0

    // STRICTLY selected month's committed transactions (NOT lifetime!)
    val monthTransactions = remember(uiState.committedTransactions, selectedYm) {
        uiState.committedTransactions.filter { txn ->
            txn.transactionDateMillis != null && MoneyUtils.yearMonthOf(txn.transactionDateMillis) == selectedYm
        }
    }

    val filteredMonthTxns = remember(monthTransactions, homeFilter, filterBySelectedDay, selectedDayKey) {
        val byDate = if (filterBySelectedDay) {
            monthTransactions.filter { txn ->
                txn.transactionDateMillis != null &&
                    dayKeyFmt.format(Date(txn.transactionDateMillis)) == selectedDayKey
            }
        } else {
            monthTransactions
        }
        when (homeFilter) {
            HomeTxnFilter.ALL -> byDate
            HomeTxnFilter.SPENT -> byDate.filter { it.direction == TransactionDirection.OUTFLOW }
            HomeTxnFilter.RECEIVED -> byDate.filter { it.direction == TransactionDirection.INFLOW }
        }
    }

    // Calendar bounds for the selected month
    val monthBounds = remember(selectedYm) {
        val cal = Calendar.getInstance().apply {
            val parts = selectedYm.split("-")
            val y = parts.getOrNull(0)?.toIntOrNull() ?: get(Calendar.YEAR)
            val m = (parts.getOrNull(1)?.toIntOrNull() ?: (get(Calendar.MONTH) + 1)) - 1
            set(y, m, 1, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val shortMonth = SimpleDateFormat("MMM", Locale.getDefault()).format(cal.time)
        val fullMonth = SimpleDateFormat("MMMM", Locale.getDefault()).format(cal.time)
        Triple(maxDay, shortMonth, fullMonth)
    }
    val daysInMonth = monthBounds.first
    val shortMonthName = monthBounds.second
    val fullMonthName = monthBounds.third

    val dayOfMonthNow = if (isCurrentMonth) todayCal.get(Calendar.DAY_OF_MONTH).coerceAtMost(daysInMonth) else daysInMonth
    val remainingDaysInMonth = (daysInMonth - dayOfMonthNow + 1).coerceAtLeast(1)

    // Daily expense maps strictly for committed expenses/payments in the active currency (excludes income, intake, transfers, refunds, reversals, cashback, and failed)
    val (dailySpendMap, dailySpendByKey) = remember(monthTransactions, daysInMonth, currency) {
        val byDay = (1..daysInMonth).associateWith { 0L }.toMutableMap()
        val byKey = mutableMapOf<String, Long>()
        val cal = Calendar.getInstance()
        for (txn in monthTransactions) {
            if (!txn.currency.equals(currency, ignoreCase = true) ||
                txn.status == TransactionStatus.FAILED ||
                txn.status == TransactionStatus.REFUNDED ||
                txn.status == TransactionStatus.REVERSED ||
                txn.direction != TransactionDirection.OUTFLOW ||
                (txn.kind != TransactionKind.EXPENSE && txn.kind != TransactionKind.PAYMENT) ||
                DefaultCategories.isInvestment(txn.kind, txn.category)
            ) continue
            val dt = txn.transactionDateMillis ?: continue
            cal.timeInMillis = dt
            val d = cal.get(Calendar.DAY_OF_MONTH)
            byDay[d] = (byDay[d] ?: 0L) + txn.amountMinorUnits
            val key = MoneyUtils.dayKeyOf(dt)
            byKey[key] = (byKey[key] ?: 0L) + txn.amountMinorUnits
        }
        byDay to byKey
    }

    // Full scrollable month circular date strip (every day 1..daysInMonth of selectedYm)
    val monthDays = remember(selectedYm, daysInMonth, dailySpendByKey, todayKey) {
        val parts = selectedYm.split("-")
        val y = parts.getOrNull(0)?.toIntOrNull() ?: Calendar.getInstance().get(Calendar.YEAR)
        val m = (parts.getOrNull(1)?.toIntOrNull() ?: (Calendar.getInstance().get(Calendar.MONTH) + 1)) - 1
        val cal = Calendar.getInstance().apply {
            set(y, m, 1, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val dayLetterMap = mapOf(
            Calendar.MONDAY to "M",
            Calendar.TUESDAY to "T",
            Calendar.WEDNESDAY to "W",
            Calendar.THURSDAY to "T",
            Calendar.FRIDAY to "F",
            Calendar.SATURDAY to "S",
            Calendar.SUNDAY to "S"
        )
        List(daysInMonth) { _ ->
            val key = dayKeyFmt.format(cal.time)
            val entry = WeekDayRingData(
                dayKey = key,
                weekdayLetter = dayLetterMap[cal.get(Calendar.DAY_OF_WEEK)] ?: "D",
                dayOfMonth = cal.get(Calendar.DAY_OF_MONTH),
                dateMillis = cal.timeInMillis,
                spentMinorUnits = dailySpendByKey[key] ?: 0L,
                isToday = key == todayKey,
                inSelectedMonth = true
            )
            cal.add(Calendar.DAY_OF_MONTH, 1)
            entry
        }
    }

    val dateStripState = rememberLazyListState()
    LaunchedEffect(selectedYm, monthDays.size) {
        val targetIndex = monthDays.indexOfFirst { it.dayKey == selectedDayKey }.takeIf { it >= 0 } ?: 0
        dateStripState.scrollToItem((targetIndex - 2).coerceAtLeast(0))
    }

    val selectedDayNumber = remember(selectedDayKey, selectedYm) {
        if (selectedDayKey.startsWith("$selectedYm-")) {
            selectedDayKey.substringAfterLast("-").toIntOrNull()
        } else null
    }

    val safeDailyBudgetMinor = remember(monthBudget, budgetSpent, remainingDaysInMonth, daysInMonth) {
        if (monthBudget == null || monthBudget.limitMinorUnits <= 0L) {
            null
        } else {
            val remaining = (monthBudget.limitMinorUnits - budgetSpent).coerceAtLeast(0L)
            remaining / remainingDaysInMonth
        }
    }

    // Fixed 10k daily scale for date circle rings (10,000 major units = full 360° green circle)
    val dailyRingFullMinor = 10_000L * 100L

    val todaySpent = dailySpendByKey[todayKey] ?: 0L
    val activeDaySpent = if (isCurrentMonth && selectedDayKey == todayKey) todaySpent else dailySpendByKey[selectedDayKey] ?: 0L
    val activeDayLabel = remember(selectedDayKey, todayKey) {
        if (selectedDayKey == todayKey) "today"
        else runCatching {
            val d = dayKeyFmt.parse(selectedDayKey)!!
            SimpleDateFormat("d MMM", Locale.getDefault()).format(d)
        }.getOrDefault(selectedDayKey)
    }

    val accountLookup = remember(uiState.accounts) {
        uiState.accounts.associate { it.id to it.displayName }
    }

    val monthDayGroups = remember(filteredMonthTxns) {
        filteredMonthTxns.groupBy { MoneyUtils.formatDayHeader(it.transactionDateMillis) }
            .entries.map { it.key to it.value }
    }

    val todayDisplayTitle = remember {
        SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date())
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Header (matches clean date header + search shortcut)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (isCurrentMonth) todayDisplayTitle else MoneyUtils.formatMonthLabel(selectedYm),
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1
                            )
                            if (uiState.preferences.appLockEnabled) {
                                Icon(
                                    Icons.Filled.Lock,
                                    contentDescription = "App lock active",
                                    tint = sem.inflow,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        Text(
                            text = if (uiState.upiListenerEnabled) {
                                "Auto-reading payment notifications"
                            } else {
                                "Tap UPI Alert to enable notification reader"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onOpenTransactions,
                            modifier = Modifier.testTag("home_search_button")
                        ) {
                            Icon(Icons.Filled.Search, contentDescription = "Search all transactions")
                        }
                    }
                }
            }

            // Month Switcher
            item {
                MonthSwitcher(
                    yearMonth = selectedYm,
                    onPrevious = onPrevMonth,
                    onNext = onNextMonth,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Scrollable Full-Month Circular Daily Expense Rings
            item {
                LazyRow(
                    state = dateStripState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .testTag("home_month_date_strip"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(monthDays, key = { it.dayKey }) { day ->
                        val isSelected = filterBySelectedDay && day.dayKey == selectedDayKey
                        val ringFraction = if (day.spentMinorUnits <= 0L) 0f
                        else (day.spentMinorUnits.toFloat() / dailyRingFullMinor.toFloat()).coerceIn(0.05f, 1f)
                        val ringColor = if (day.spentMinorUnits <= 0L) Color.Transparent else sem.inflow

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .widthIn(min = 48.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    if (filterBySelectedDay && selectedDayKey == day.dayKey) {
                                        filterBySelectedDay = false
                                    } else {
                                        selectedDayKey = day.dayKey
                                        filterBySelectedDay = true
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .testTag("week_ring_${day.dayOfMonth}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> MaterialTheme.colorScheme.onBackground
                                            day.isToday -> MaterialTheme.colorScheme.surfaceVariant
                                            else -> Color.Transparent
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = day.weekdayLetter,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = when {
                                        isSelected -> MaterialTheme.colorScheme.background
                                        day.isToday -> MaterialTheme.colorScheme.onBackground
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
                                        else Color.Transparent
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                val trackColor = if (isSelected) {
                                    MaterialTheme.colorScheme.onBackground.copy(alpha = 0.45f)
                                } else {
                                    sem.cardBorder
                                }
                                Canvas(modifier = Modifier.size(36.dp)) {
                                    drawCircle(
                                        color = trackColor,
                                        style = Stroke(width = if (isSelected) 2.2.dp.toPx() else 1.8.dp.toPx())
                                    )
                                    if (ringFraction > 0f) {
                                        drawArc(
                                            color = ringColor,
                                            startAngle = -90f,
                                            sweepAngle = ringFraction * 360f,
                                            useCenter = false,
                                            style = Stroke(
                                                width = 3.2.dp.toPx(),
                                                cap = if (ringFraction >= 1f) StrokeCap.Butt else StrokeCap.Round
                                            )
                                        )
                                    }
                                }
                                Text(
                                    text = day.dayOfMonth.toString(),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected || day.isToday) FontWeight.Bold else FontWeight.Medium,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }
                        }
                    }
                }
            }

            // Bold Daily Headline + Compact Budget Pacing Bar (matches screenshot!)
            item {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (activeDaySpent <= 0L) {
                            "Nothing spent $activeDayLabel yet."
                        } else {
                            "${MoneyUtils.format(activeDaySpent, currency)} spent $activeDayLabel."
                        },
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(14.dp))

                    // Monthly Pacing Bar
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenBudgets)
                            .padding(vertical = 4.dp)
                            .testTag("home_budget_pacing")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(fullMonthName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = if (monthBudget != null) {
                                    "${MoneyUtils.format(budgetSpent, currency)} of ${MoneyUtils.format(monthBudget.limitMinorUnits, currency)}"
                                } else {
                                    "${MoneyUtils.format(summary.netOutflowMinorUnits, currency)} spent • Set budget"
                                },
                                style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(Modifier.height(8.dp))

                        val progressRatio = if (monthBudget != null && monthBudget.limitMinorUnits > 0L) {
                            (budgetSpent.toFloat() / monthBudget.limitMinorUnits.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        val paceRatio = (dayOfMonthNow.toFloat() / daysInMonth.toFloat()).coerceIn(0.02f, 0.98f)
                        val barFillColor = when {
                            monthBudget != null && budgetPct >= 100 -> sem.outflow
                            monthBudget != null && budgetPct >= monthBudget.alertThresholdPercent -> sem.caution
                            else -> sem.inflow
                        }
                        val trackBg = MaterialTheme.colorScheme.surfaceVariant
                        val paceDotColor = sem.transfer

                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                        ) {
                            val barH = 5.dp.toPx()
                            val centerY = size.height / 2f
                            drawRoundRect(
                                color = trackBg,
                                topLeft = Offset(0f, centerY - barH / 2f),
                                size = Size(size.width, barH),
                                cornerRadius = CornerRadius(barH, barH)
                            )
                            val fillW = (size.width * progressRatio).coerceAtLeast(if (budgetSpent > 0L) 8.dp.toPx() else 0f)
                            if (fillW > 0f) {
                                drawRoundRect(
                                    color = barFillColor,
                                    topLeft = Offset(0f, centerY - barH / 2f),
                                    size = Size(fillW, barH),
                                    cornerRadius = CornerRadius(barH, barH)
                                )
                            }
                            // Month time pace marker dot
                            val paceX = (size.width * paceRatio).coerceIn(6.dp.toPx(), size.width - 6.dp.toPx())
                            drawCircle(
                                color = paceDotColor,
                                radius = 5.5.dp.toPx(),
                                center = Offset(paceX, centerY)
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                monthBudget == null -> "Tap to set a monthly budget for daily safe-spend guidance."
                                budgetSpent >= monthBudget.limitMinorUnits -> "Budget exceeded by ${MoneyUtils.format(budgetSpent - monthBudget.limitMinorUnits, currency)} for $fullMonthName."
                                safeDailyBudgetMinor != null -> "${MoneyUtils.format(safeDailyBudgetMinor, currency)} a day keeps you under ${MoneyUtils.format(monthBudget.limitMinorUnits, currency)} till $daysInMonth $shortMonthName."
                                else -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Compact Daily Expense Mini-Chart for the Selected Month (user-requested!)
            item {
                val dailyList = remember(dailySpendMap) {
                    dailySpendMap.entries.sortedBy { it.key }.map { it.key to it.value }
                }
                val totalDailyExpense = remember(dailyList) {
                    dailyList.sumOf { it.second }
                }
                val maxDaySpend = (dailyList.maxOfOrNull { it.second } ?: 0L).coerceAtLeast(1L)
                val chartMax = maxOf(maxDaySpend, monthBudget?.let { it.limitMinorUnits / daysInMonth } ?: 1L)
                val dailyTargetLine = monthBudget?.let { it.limitMinorUnits / daysInMonth }

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, sem.cardBorder)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Daily Expense Tracker", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Avg ${MoneyUtils.format(totalDailyExpense / dayOfMonthNow.coerceAtLeast(1), currency)}/day",
                                style = MaterialTheme.typography.labelSmall,
                                color = sem.outflow
                            )
                        }
                        val trackColor = MaterialTheme.colorScheme.surfaceVariant
                        val overColor = sem.outflow
                        val okColor = sem.outflow.copy(alpha = 0.65f)
                        val guideColor = sem.transfer.copy(alpha = 0.7f)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(68.dp)
                        ) {
                            val count = dailyList.size.coerceAtLeast(1)
                            val gap = 2.dp.toPx()
                            val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)

                            if (dailyTargetLine != null && dailyTargetLine > 0L) {
                                val targetY = size.height - ((dailyTargetLine.toFloat() / chartMax.toFloat()).coerceIn(0.05f, 0.95f) * size.height)
                                drawLine(
                                    color = guideColor,
                                    start = Offset(0f, targetY),
                                    end = Offset(size.width, targetY),
                                    strokeWidth = 1.2.dp.toPx()
                                )
                            }

                            dailyList.forEachIndexed { idx, (dayNum, amount) ->
                                val x = idx * (barW + gap)
                                val isBarSelected = filterBySelectedDay && selectedDayNumber == dayNum
                                drawRoundRect(
                                    color = if (isBarSelected) guideColor.copy(alpha = 0.35f) else trackColor,
                                    topLeft = Offset(x, 0f),
                                    size = Size(barW, size.height),
                                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                )
                                if (amount > 0L) {
                                    val barH = (amount.toFloat() / chartMax.toFloat()).coerceIn(0.10f, 1f) * size.height
                                    val color = if (dailyTargetLine != null && amount > dailyTargetLine) overColor else okColor
                                    drawRoundRect(
                                        color = color,
                                        topLeft = Offset(x, size.height - barH),
                                        size = Size(barW, barH),
                                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                                    )
                                } else if (isBarSelected || (isCurrentMonth && dayNum == dayOfMonthNow)) {
                                    drawCircle(
                                        color = guideColor,
                                        radius = 2.dp.toPx(),
                                        center = Offset(x + barW / 2f, size.height - 4.dp.toPx())
                                    )
                                }
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("1 $shortMonthName", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (dailyTargetLine != null && dailyTargetLine > 0L) {
                                Text(
                                    "Target ${MoneyUtils.format(dailyTargetLine, currency)}/d",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = sem.transfer
                                )
                            }
                            Text("$daysInMonth $shortMonthName", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            // Draft Review Alert Banner
            if (uiState.draftTransactions.isNotEmpty()) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenReviewInbox)
                            .testTag("home_review_drafts_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = sem.cautionContainer,
                        border = BorderStroke(1.dp, sem.caution.copy(alpha = 0.35f))
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Warning, contentDescription = null, tint = sem.caution, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${uiState.draftTransactions.size} draft transaction(s) awaiting review",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = sem.onCautionContainer
                                )
                                Text(
                                    text = "Excluded from totals until approved.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.onCautionContainer.copy(alpha = 0.85f)
                                )
                            }
                            Text("Review", style = MaterialTheme.typography.labelLarge, color = sem.caution)
                        }
                    }
                }
            }

            // Compact Hero Cashflow Card for Selected Month
            item {
                val (gradStart, gradEnd) = when {
                    monthBudget != null && budgetPct >= 100 -> HeroCrimsonStart to HeroCrimsonEnd
                    monthBudget != null && budgetPct >= monthBudget.alertThresholdPercent -> HeroAmberStart to HeroAmberEnd
                    else -> HeroEmeraldStart to HeroEmeraldEnd
                }
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = gradStart
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Image(
                            painter = painterResource(R.drawable.img_hero_finance_banner),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .matchParentSize()
                                .alpha(0.24f)
                        )
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(gradStart.copy(alpha = 0.86f), gradEnd.copy(alpha = 0.72f))
                                    )
                                )
                        )
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "${fullMonthName.uppercase()} NET CASH FLOW",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.78f)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = MoneyUtils.format(
                                    summary.netCashflowMinorUnits,
                                    currency,
                                    showSign = summary.netCashflowMinorUnits > 0L
                                ),
                                style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"),
                                color = Color.White
                            )
                            Spacer(Modifier.height(12.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                HeroStatPill(
                                    label = "Received",
                                    value = MoneyUtils.format(summary.totalInflowWithCashbackMinorUnits, currency),
                                    icon = Icons.Filled.TrendingUp,
                                    modifier = Modifier.weight(1f)
                                )
                                HeroStatPill(
                                    label = "Spent",
                                    value = MoneyUtils.format(summary.netOutflowMinorUnits, currency),
                                    icon = Icons.Filled.TrendingDown,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (summary.investmentsMinorUnits > 0L) {
                                Spacer(Modifier.height(8.dp))
                                HeroStatPill(
                                    label = "Invested",
                                    value = MoneyUtils.format(summary.investmentsMinorUnits, currency),
                                    icon = Icons.Filled.Savings,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }

            // Quick Actions Strip
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    item { QuickActionChip("Add", Icons.Filled.Add, sem.inflowContainer, sem.inflow, "qa_manual", onOpenManualAdd) }
                    item { QuickActionChip("Voice", Icons.Filled.Mic, sem.transferContainer, sem.transfer, "qa_voice", onOpenVoice) }
                    item { QuickActionChip("Scan OCR", Icons.Filled.DocumentScanner, sem.cautionContainer, sem.caution, "qa_ocr", onOpenOcr) }
                    item { QuickActionChip("UPI Alert", Icons.Filled.NotificationsActive, sem.inflowContainer, sem.inflow, "qa_upi", onOpenUpiAlerts) }
                    item { QuickActionChip("Gmail", Icons.Filled.Email, sem.transferContainer, sem.transfer, "qa_gmail", onOpenGmail) }
                    item { QuickActionChip("Split Bill", Icons.Filled.CallSplit, sem.transferContainer, sem.transfer, "qa_split", onOpenSplit) }
                    item { QuickActionChip("Tax Month", Icons.Filled.Receipt, MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, "qa_tax", onOpenTax) }
                }
            }

            // Home Filter Chips (All / Spent / Received — matches screenshot!)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HomeTxnFilter.entries.forEach { f ->
                            FilterChip(
                                selected = homeFilter == f,
                                onClick = { homeFilter = f },
                                label = { Text(f.label) },
                                modifier = Modifier.testTag("home_filter_${f.name.lowercase()}")
                            )
                        }
                    }
                }
            }

            // Selected Date (or Whole Month) Transactions ONLY (never lifetime payments!)
            item {
                val sectionTitle = if (filterBySelectedDay) {
                    val label = if (selectedDayKey == todayKey) "Today" else activeDayLabel
                    "$label Entries (${filteredMonthTxns.size})"
                } else {
                    "$fullMonthName Entries (${filteredMonthTxns.size})"
                }
                SectionHeader(
                    title = sectionTitle,
                    actionLabel = if (filterBySelectedDay) "Whole month" else "All history",
                    onActionClick = {
                        if (filterBySelectedDay) filterBySelectedDay = false else onOpenTransactions()
                    }
                )
            }

            if (monthDayGroups.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, sem.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                when {
                                    filterBySelectedDay && selectedDayKey == todayKey -> "Nothing logged today yet"
                                    filterBySelectedDay -> "No entries on $activeDayLabel"
                                    isCurrentMonth -> "Nothing logged in $fullMonthName yet"
                                    else -> "No entries recorded in $fullMonthName"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                if (filterBySelectedDay) {
                                    "Scroll the date circles above to inspect another day, tap Whole month to see all $fullMonthName entries, or add one now."
                                } else {
                                    "This Home view shows only $fullMonthName's entries. Enable UPI Notification Access for automatic alerts, speak \"200 on coffee\", or tap + to add one."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(onClick = onOpenManualAdd, modifier = Modifier.testTag("empty_add_manual")) {
                                    Text("Add Entry")
                                }
                                if (filterBySelectedDay) {
                                    OutlinedButton(
                                        onClick = { filterBySelectedDay = false },
                                        modifier = Modifier.testTag("empty_show_whole_month")
                                    ) {
                                        Text("Whole month")
                                    }
                                } else {
                                    OutlinedButton(onClick = onOpenVoice, modifier = Modifier.testTag("empty_try_voice")) {
                                        Text("Try Voice")
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                monthDayGroups.forEach { (dayLabel, txnsInDay) ->
                    item(key = "home_hdr_$dayLabel") {
                        Text(
                            text = dayLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    items(txnsInDay, key = { it.id }) { txn ->
                        TransactionRow(
                            transaction = txn,
                            currencyCode = currency,
                            accountName = txn.accountId?.let { accountLookup[it] },
                            onClick = { onSelectTransaction(txn) }
                        )
                    }
                }
            }

            item { Spacer(Modifier.height(84.dp)) }
        }
    }
}

@Composable
private fun HeroStatPill(
    label: String,
    value: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(8.dp))
        Column {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.78f))
            Text(
                value,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: ImageVector,
    bg: Color,
    fg: Color,
    tag: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .clickable(onClick = onClick)
            .testTag(tag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalFinanceColors.current.cardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(bg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            }
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}
