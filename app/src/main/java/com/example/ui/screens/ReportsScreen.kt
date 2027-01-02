package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.domain.calc.FinanceCalculator
import com.example.domain.model.DefaultCategories
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.integrations.notifications.ReportNotificationHelper
import com.example.integrations.notifications.ReportPeriod
import com.example.ui.MainUiState
import com.example.ui.components.CategoryDonutChart
import com.example.ui.components.DailySpendSparkBars
import com.example.ui.components.IncomeExpenseBarChart
import com.example.ui.components.MonthSwitcher
import com.example.ui.theme.LocalFinanceColors
import java.util.Calendar

@Composable
fun ReportsScreen(
    uiState: MainUiState,
    initialTab: Int = 0,
    initialPeriod: ReportPeriod = ReportPeriod.MONTH,
    periodSignal: Int = 0,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSelectMonth: (String) -> Unit,
    onOpenAccounts: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code
    var selectedTab by remember(initialTab, periodSignal) { mutableIntStateOf(initialTab) }
    var selectedPeriod by remember { mutableStateOf(initialPeriod) }
    var anchorMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var showTaxMonthDialog by remember { mutableStateOf(false) }

    LaunchedEffect(periodSignal, initialPeriod) {
        if (periodSignal > 0) {
            selectedPeriod = initialPeriod
            anchorMillis = System.currentTimeMillis()
            selectedTab = 0
        }
    }

    val periodBounds = remember(selectedPeriod, anchorMillis, uiState.selectedYearMonth) {
        when (selectedPeriod) {
            ReportPeriod.WEEK -> ReportNotificationHelper.weekBoundsMillis(anchorMillis)
            ReportPeriod.MONTH -> {
                val cal = Calendar.getInstance().apply {
                    val parts = uiState.selectedYearMonth.split("-")
                    val y = parts.getOrNull(0)?.toIntOrNull() ?: get(Calendar.YEAR)
                    val m = (parts.getOrNull(1)?.toIntOrNull() ?: (get(Calendar.MONTH) + 1)) - 1
                    set(Calendar.YEAR, y)
                    set(Calendar.MONTH, m)
                    set(Calendar.DAY_OF_MONTH, 1)
                }
                ReportNotificationHelper.monthBoundsMillis(cal.timeInMillis)
            }
            ReportPeriod.YEAR -> ReportNotificationHelper.yearBoundsMillis(anchorMillis)
        }
    }

    val periodLabel = remember(selectedPeriod, anchorMillis, uiState.selectedYearMonth) {
        when (selectedPeriod) {
            ReportPeriod.MONTH -> MoneyUtils.formatMonthLabel(uiState.selectedYearMonth)
            ReportPeriod.WEEK, ReportPeriod.YEAR ->
                ReportNotificationHelper.formatPeriodRangeLabel(selectedPeriod, anchorMillis)
        }
    }

    val activeSummary = remember(
        uiState.transactions,
        selectedPeriod,
        periodBounds,
        uiState.selectedYearMonth,
        currency
    ) {
        if (selectedPeriod == ReportPeriod.MONTH) {
            uiState.summary
        } else {
            FinanceCalculator.summarizeRange(
                transactions = uiState.transactions,
                startMillisInclusive = periodBounds.first,
                endMillisExclusive = periodBounds.second,
                activeCurrency = currency
            )
        }
    }

    val rhythmBars = remember(uiState.committedTransactions, selectedPeriod, periodBounds, currency) {
        val (start, end) = periodBounds
        val filtered = uiState.committedTransactions.filter {
            it.currency.equals(currency, ignoreCase = true) &&
                it.status != TransactionStatus.FAILED &&
                it.direction == TransactionDirection.OUTFLOW &&
                (it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.PAYMENT) &&
                !DefaultCategories.isInvestment(it.kind, it.category) &&
                it.status != TransactionStatus.REFUNDED &&
                it.status != TransactionStatus.REVERSED &&
                it.transactionDateMillis != null &&
                it.transactionDateMillis in start until end
        }
        val cal = Calendar.getInstance()
        when (selectedPeriod) {
            ReportPeriod.WEEK -> {
                val map = (1..7).associateWith { 0L }.toMutableMap()
                filtered.forEach { txn ->
                    val dt = txn.transactionDateMillis ?: return@forEach
                    cal.timeInMillis = dt
                    val dow = cal.get(Calendar.DAY_OF_WEEK)
                    val idx = if (dow == Calendar.SUNDAY) 7 else dow - 1 // Mon=1 .. Sun=7
                    map[idx] = (map[idx] ?: 0L) + txn.amountMinorUnits
                }
                map.entries.sortedBy { it.key }.map { it.key to it.value }
            }
            ReportPeriod.MONTH -> {
                val map = (1..31).associateWith { 0L }.toMutableMap()
                filtered.forEach { txn ->
                    val dt = txn.transactionDateMillis ?: return@forEach
                    cal.timeInMillis = dt
                    val day = cal.get(Calendar.DAY_OF_MONTH)
                    map[day] = (map[day] ?: 0L) + txn.amountMinorUnits
                }
                map.entries.sortedBy { it.key }.map { it.key to it.value }
            }
            ReportPeriod.YEAR -> {
                val map = (1..12).associateWith { 0L }.toMutableMap()
                filtered.forEach { txn ->
                    val dt = txn.transactionDateMillis ?: return@forEach
                    cal.timeInMillis = dt
                    val month = cal.get(Calendar.MONTH) + 1
                    map[month] = (map[month] ?: 0L) + txn.amountMinorUnits
                }
                map.entries.sortedBy { it.key }.map { it.key to it.value }
            }
        }
    }

    val merchantSpend = remember(uiState.committedTransactions, periodBounds, currency) {
        val (start, end) = periodBounds
        uiState.committedTransactions
            .filter {
                it.currency.equals(currency, ignoreCase = true) &&
                    it.status != TransactionStatus.FAILED &&
                    it.direction == TransactionDirection.OUTFLOW &&
                    (it.kind == TransactionKind.EXPENSE || it.kind == TransactionKind.PAYMENT) &&
                    !DefaultCategories.isInvestment(it.kind, it.category) &&
                    it.status != TransactionStatus.REFUNDED &&
                    it.status != TransactionStatus.REVERSED &&
                    it.transactionDateMillis != null &&
                    it.transactionDateMillis in start until end
            }
            .groupBy { it.counterparty }
            .mapValues { (_, list) -> list.sumOf { it.amountMinorUnits } }
            .entries.sortedByDescending { it.value }
            .take(6)
    }

    fun shiftPeriod(delta: Int) {
        when (selectedPeriod) {
            ReportPeriod.WEEK -> {
                anchorMillis = Calendar.getInstance().apply {
                    timeInMillis = anchorMillis
                    add(Calendar.DAY_OF_YEAR, 7 * delta)
                }.timeInMillis
            }
            ReportPeriod.MONTH -> if (delta < 0) onPrevMonth() else onNextMonth()
            ReportPeriod.YEAR -> {
                anchorMillis = Calendar.getInstance().apply {
                    timeInMillis = anchorMillis
                    add(Calendar.YEAR, delta)
                }.timeInMillis
            }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Reports", style = MaterialTheme.typography.headlineMedium)
                    if (selectedPeriod == ReportPeriod.MONTH) {
                        MonthSwitcher(
                            yearMonth = uiState.selectedYearMonth,
                            onPrevious = onPrevMonth,
                            onNext = onNextMonth,
                            onMonthClick = { showTaxMonthDialog = true }
                        )
                    } else {
                        PeriodRangeSwitcher(
                            label = periodLabel,
                            onPrevious = { shiftPeriod(-1) },
                            onNext = { shiftPeriod(1) }
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        ReportPeriod.WEEK to "Week",
                        ReportPeriod.MONTH to "Month",
                        ReportPeriod.YEAR to "Year"
                    ).forEach { (period, label) ->
                        FilterChip(
                            selected = selectedPeriod == period,
                            onClick = { selectedPeriod = period },
                            label = { Text(label) },
                            modifier = Modifier.testTag("reports_period_${period.extraValue}")
                        )
                    }
                }
            }

            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Overview", "Spend by Card", "Tax Month").forEachIndexed { idx, label ->
                        FilterChip(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            label = { Text(label) },
                            modifier = Modifier.testTag("reports_tab_$idx")
                        )
                    }
                }
            }

            when (selectedTab) {
                0 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Cash Flow — $periodLabel", style = MaterialTheme.typography.titleMedium)
                                IncomeExpenseBarChart(
                                    incomeMinorUnits = activeSummary.totalInflowWithCashbackMinorUnits,
                                    outflowMinorUnits = activeSummary.netOutflowMinorUnits,
                                    investmentsMinorUnits = activeSummary.investmentsMinorUnits,
                                    transfersMinorUnits = activeSummary.transfersMinorUnits,
                                    currencyCode = currency
                                )
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Refunds: ${MoneyUtils.format(activeSummary.refundsMinorUnits, currency)}", style = MaterialTheme.typography.bodySmall, color = sem.transfer)
                                    Text("Cashback: ${MoneyUtils.format(activeSummary.cashbackMinorUnits, currency)}", style = MaterialTheme.typography.bodySmall, color = sem.inflow)
                                }
                                Text(
                                    buildString {
                                        append("Excluded: ${activeSummary.failedExcludedCount} failed, ${activeSummary.draftExcludedCount} draft(s), ${activeSummary.undatedCount} undated")
                                        if (activeSummary.otherCurrencyExcludedCount > 0) {
                                            append(", ${activeSummary.otherCurrencyExcludedCount} other-currency")
                                        }
                                        append(".")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text("Category Distribution", style = MaterialTheme.typography.titleMedium)
                                if (activeSummary.categorySpend.isEmpty()) {
                                    Text(
                                        "No categorized spending recorded in $periodLabel.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else {
                                    CategoryDonutChart(
                                        items = activeSummary.categorySpend,
                                        currencyCode = currency
                                    )
                                }
                            }
                        }
                    }

                    item {
                        val (title, left, mid, right) = when (selectedPeriod) {
                            ReportPeriod.WEEK -> Quad("Weekly Spending Rhythm", "Mon", "Thu", "Sun")
                            ReportPeriod.MONTH -> Quad("Daily Spending Rhythm", "Day 1", "Mid-month", "Day 31")
                            ReportPeriod.YEAR -> Quad("Monthly Spending Rhythm", "Jan", "Jun", "Dec")
                        }
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(title, style = MaterialTheme.typography.titleMedium)
                                DailySpendSparkBars(
                                    dailySpend = rhythmBars,
                                    leftLabel = left,
                                    midLabel = mid,
                                    rightLabel = right
                                )
                            }
                        }
                    }

                    if (merchantSpend.isNotEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("Top Merchants", style = MaterialTheme.typography.titleMedium)
                                    merchantSpend.forEach { (merchant, amt) ->
                                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            Text(merchant, style = MaterialTheme.typography.bodyMedium)
                                            Text(
                                                MoneyUtils.format(amt, currency),
                                                style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                                color = sem.outflow
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // SpendByCardHomeScreen equivalent
                1 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = sem.transferContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Info, contentDescription = null, tint = sem.transfer)
                                Text(
                                    "Groups tracked spending in $periodLabel by your local accounts/cards. No live bank or card sync is claimed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.onTransferContainer
                                )
                            }
                        }
                    }

                    val accountsMap = uiState.accounts.associateBy { it.id }
                    val entries = activeSummary.cardSpend.entries.sortedByDescending { it.value }
                    if (entries.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("No card spending in $periodLabel", style = MaterialTheme.typography.titleMedium)
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "Assign an account or card when saving transactions to view Spend by Card.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.height(10.dp))
                                    TextButton(onClick = onOpenAccounts) { Text("Manage Accounts & Cards") }
                                }
                            }
                        }
                    } else {
                        items(entries, key = { it.key }) { (accId, total) ->
                            val acc = accountsMap[accId]
                            val count = activeSummary.cardTxnCount[accId] ?: 0
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Box(
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(CircleShape)
                                                .background(sem.outflowContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Filled.CreditCard, contentDescription = null, tint = sem.outflow)
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column {
                                            Text(acc?.displayName ?: "Unassigned Payment", style = MaterialTheme.typography.titleSmall)
                                            val lastFourText = acc?.lastFour?.takeIf { it.isNotBlank() }?.let { " • •••• $it" }.orEmpty()
                                            Text(
                                                "${acc?.type?.label ?: "No account linked"}$lastFourText • $count txn(s)",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    Text(
                                        MoneyUtils.format(total, currency),
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                                        color = sem.outflow
                                    )
                                }
                            }
                        }
                    }
                }

                // TaxHomeScreenMonthSelectorDialog candidate screen
                2 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = sem.cautionContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Filled.Info, contentDescription = null, tint = sem.caution)
                                Text(
                                    "Candidate screen based on APK TaxHomeScreenMonthSelectorDialog identifier. Displays raw monthly totals only — no tax rules, advice, or filing integration are assumed.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.onCautionContainer
                                )
                            }
                        }
                    }

                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showTaxMonthDialog = true }
                                .testTag("tax_month_selector_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        Text("Selected Tax Month", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(MoneyUtils.formatMonthLabel(uiState.selectedYearMonth), style = MaterialTheme.typography.titleMedium)
                                    }
                                }
                                Text("Change", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }

                    item {
                        val salaryTotal = uiState.committedTransactions
                            .filter {
                                it.currency.equals(currency, ignoreCase = true) &&
                                    it.status != TransactionStatus.FAILED &&
                                    it.kind == TransactionKind.SALARY &&
                                    it.transactionDateMillis != null &&
                                    MoneyUtils.yearMonthOf(it.transactionDateMillis) == uiState.selectedYearMonth
                            }
                            .sumOf { it.amountMinorUnits }

                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Informational Month Summary", style = MaterialTheme.typography.titleMedium)
                                SummaryLine("Salary inflows", MoneyUtils.format(salaryTotal, currency), sem.inflow)
                                SummaryLine("Other inflows", MoneyUtils.format((uiState.summary.incomeMinorUnits - salaryTotal).coerceAtLeast(0L), currency), sem.inflow)
                                SummaryLine("Cashback (separate)", MoneyUtils.format(uiState.summary.cashbackMinorUnits, currency), sem.inflow)
                                SummaryLine("Net expenses", MoneyUtils.format(uiState.summary.netOutflowMinorUnits, currency), sem.outflow)
                                if (uiState.summary.investmentsMinorUnits > 0L) {
                                    SummaryLine("Investments (separate)", MoneyUtils.format(uiState.summary.investmentsMinorUnits, currency), sem.caution)
                                }
                                SummaryLine("Refunds / reversals", MoneyUtils.format(uiState.summary.refundsMinorUnits + uiState.summary.reversalsMinorUnits, currency), sem.transfer)
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showTaxMonthDialog) {
        val months = remember(uiState.selectedYearMonth) {
            (-6..2).map { delta -> MoneyUtils.shiftYearMonth(uiState.selectedYearMonth, delta) }.reversed()
        }
        AlertDialog(
            onDismissRequest = { showTaxMonthDialog = false },
            title = { Text("Select Month") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    months.forEach { ym ->
                        val selected = ym == uiState.selectedYearMonth
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (selected) sem.inflowContainer else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectMonth(ym)
                                    selectedPeriod = ReportPeriod.MONTH
                                    showTaxMonthDialog = false
                                }
                        ) {
                            Text(
                                text = MoneyUtils.formatMonthLabel(ym),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (selected) sem.onInflowContainer else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTaxMonthDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun PeriodRangeSwitcher(
    label: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val sem = LocalFinanceColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, sem.cardBorder)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous period")
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            IconButton(onClick = onNext) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next period")
            }
        }
    }
}

private data class Quad(val title: String, val left: String, val mid: String, val right: String)

@Composable
private fun SummaryLine(label: String, value: String, valueColor: androidx.compose.ui.graphics.Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"), color = valueColor)
    }
}
