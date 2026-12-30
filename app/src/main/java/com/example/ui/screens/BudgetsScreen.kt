package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.BudgetEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.money.MoneyUtils
import com.example.ui.MainUiState
import com.example.ui.components.MonthSwitcher
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalFinanceColors

@Composable
fun BudgetsScreen(
    uiState: MainUiState,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    onSaveBudget: (BudgetEntity) -> Unit,
    onDeleteBudget: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code
    val monthBudgets = remember(uiState.budgets, uiState.selectedYearMonth) {
        uiState.budgets.filter { it.yearMonth == uiState.selectedYearMonth }
    }
    var editingBudget by remember { mutableStateOf<BudgetEntity?>(null) }
    var showDialog by remember { mutableStateOf(false) }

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
                    Text("Budgets", style = MaterialTheme.typography.headlineMedium)
                    MonthSwitcher(
                        yearMonth = uiState.selectedYearMonth,
                        onPrevious = onPrevMonth,
                        onNext = onNextMonth
                    )
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = sem.inflowContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Widgets, contentDescription = null, tint = sem.inflow)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Synced with Budget Widget",
                                style = MaterialTheme.typography.titleSmall,
                                color = sem.onInflowContainer
                            )
                            Text(
                                "Failed transactions and transfers are excluded; refunds reduce spending. Category caps and thresholds are reconstruction enhancements.",
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.onInflowContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        editingBudget = null
                        showDialog = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("budget_add_button")
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Create Budget for ${MoneyUtils.formatMonthLabel(uiState.selectedYearMonth)}")
                }
            }

            if (monthBudgets.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No budget set yet", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Create a monthly total cap or category budget to track utilization and update the home-screen widget.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(monthBudgets, key = { it.id }) { budget ->
                    val spent = if (budget.category == null) {
                        uiState.summary.netOutflowMinorUnits
                    } else {
                        uiState.summary.categorySpend.firstOrNull { it.first == budget.category }?.second ?: 0L
                    }
                    val pct = if (budget.limitMinorUnits > 0L) ((spent * 100L) / budget.limitMinorUnits).toInt() else 0
                    val remaining = budget.limitMinorUnits - spent
                    val isExceeded = pct >= 100
                    val isWarning = pct >= budget.alertThresholdPercent && !isExceeded

                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, if (isExceeded) sem.outflow.copy(alpha = 0.5f) else sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(budget.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        budget.category ?: "Overall monthly cap",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    label = when {
                                        isExceeded -> "Exceeded • $pct%"
                                        isWarning -> "Alert • $pct%"
                                        else -> "$pct% used"
                                    },
                                    containerColor = when {
                                        isExceeded -> sem.outflowContainer
                                        isWarning -> sem.cautionContainer
                                        else -> sem.inflowContainer
                                    },
                                    contentColor = when {
                                        isExceeded -> sem.onOutflowContainer
                                        isWarning -> sem.onCautionContainer
                                        else -> sem.onInflowContainer
                                    }
                                )
                            }

                            LinearProgressIndicator(
                                progress = { (pct / 100f).coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(10.dp)
                                    .clip(RoundedCornerShape(6.dp)),
                                color = when {
                                    isExceeded -> sem.outflow
                                    isWarning -> sem.caution
                                    else -> sem.inflow
                                },
                                trackColor = MaterialTheme.colorScheme.surfaceVariant
                            )

                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(
                                    "${MoneyUtils.format(spent, currency)} of ${MoneyUtils.format(budget.limitMinorUnits, currency)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    if (remaining >= 0) "${MoneyUtils.format(remaining, currency)} left"
                                    else "${MoneyUtils.format(-remaining, currency)} over",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (remaining >= 0) sem.inflow else sem.outflow
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Warning threshold: ${budget.alertThresholdPercent}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row {
                                    IconButton(onClick = { editingBudget = budget; showDialog = true }) {
                                        Icon(Icons.Filled.Edit, contentDescription = "Edit budget")
                                    }
                                    IconButton(onClick = { onDeleteBudget(budget.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete budget", tint = sem.outflow)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showDialog) {
        BudgetFormDialog(
            existing = editingBudget,
            yearMonth = uiState.selectedYearMonth,
            currencyCode = currency,
            onDismiss = { showDialog = false },
            onSave = { budget ->
                onSaveBudget(budget)
                showDialog = false
            }
        )
    }
}

@Composable
private fun BudgetFormDialog(
    existing: BudgetEntity?,
    yearMonth: String,
    currencyCode: String,
    onDismiss: () -> Unit,
    onSave: (BudgetEntity) -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "Monthly Budget") }
    var amountInput by remember { mutableStateOf(MoneyUtils.toPlainDecimalInput(existing?.limitMinorUnits)) }
    var selectedCategory by remember { mutableStateOf(existing?.category) }
    var threshold by remember { mutableFloatStateOf((existing?.alertThresholdPercent ?: 80).toFloat()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "New Budget" else "Edit Budget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Budget name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = amountInput,
                    onValueChange = { amountInput = it; error = null },
                    label = { Text("Limit ($currencyCode)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("budget_limit_input")
                )
                Text("Scope", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = selectedCategory == null,
                            onClick = { selectedCategory = null },
                            label = { Text("All spending") }
                        )
                    }
                    items(DefaultCategories.outflowCategories) { cat ->
                        FilterChip(
                            selected = selectedCategory == cat,
                            onClick = { selectedCategory = cat; if (name == "Monthly Budget") name = cat },
                            label = { Text(cat) }
                        )
                    }
                }
                Text("Alert threshold: ${threshold.toInt()}%", style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = threshold,
                    onValueChange = { threshold = it },
                    valueRange = 50f..100f
                )
                if (error != null) {
                    Text(error!!, style = MaterialTheme.typography.bodySmall, color = LocalFinanceColors.current.outflow)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val minor = MoneyUtils.parseToMinorUnits(amountInput)
                    if (minor == null || minor <= 0L) {
                        error = "Enter a valid positive limit."
                        return@Button
                    }
                    onSave(
                        (existing ?: BudgetEntity(name = name, limitMinorUnits = minor, yearMonth = yearMonth)).copy(
                            name = name.trim().ifBlank { selectedCategory ?: "Monthly Budget" },
                            limitMinorUnits = minor,
                            yearMonth = yearMonth,
                            category = selectedCategory,
                            alertThresholdPercent = threshold.toInt()
                        )
                    )
                },
                modifier = Modifier.testTag("budget_save_button")
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
