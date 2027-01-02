package com.example.ui.screens

import android.app.DatePickerDialog
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.AccountEntity
import com.example.data.local.TransactionEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.ui.components.ConfidenceBadge
import com.example.ui.theme.LocalFinanceColors
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionEditorSheet(
    existing: TransactionEntity?,
    currencyCode: String,
    accounts: List<AccountEntity>,
    onDismiss: () -> Unit,
    onSave: (TransactionEntity) -> Unit,
    onDelete: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sem = LocalFinanceColors.current

    var counterparty by remember { mutableStateOf(existing?.counterparty.orEmpty()) }
    var amountInput by remember { mutableStateOf(MoneyUtils.toPlainDecimalInput(existing?.amountMinorUnits)) }
    var direction by remember { mutableStateOf(existing?.direction ?: TransactionDirection.OUTFLOW) }
    var kind by remember { mutableStateOf(existing?.kind ?: TransactionKind.EXPENSE) }
    var status by remember { mutableStateOf(existing?.status ?: TransactionStatus.SUCCESS) }
    var category by remember {
        mutableStateOf(
            existing?.category ?: DefaultCategories.forDirection(direction).first()
        )
    }
    var dateMillis by remember { mutableStateOf(existing?.transactionDateMillis) }
    var selectedAccountId by remember { mutableStateOf(existing?.accountId) }
    var notes by remember { mutableStateOf(existing?.notes.orEmpty()) }
    var validationError by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val availableCategories = remember(direction) { DefaultCategories.forDirection(direction) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when {
                        existing == null -> "Add Transaction"
                        existing.isDraft -> "Review Draft Transaction"
                        else -> "Transaction Details"
                    },
                    style = MaterialTheme.typography.headlineMedium
                )
                if (existing != null && onDelete != null) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("txn_delete_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = sem.outflow)
                    }
                }
            }

            if (existing != null && (existing.source != TransactionSource.MANUAL || existing.sourceRawText != null)) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Source: ${existing.source.label}",
                                style = MaterialTheme.typography.labelMedium
                            )
                            ConfidenceBadge(existing.parseConfidence)
                        }
                        val sourceAppTag = existing.notes
                            ?.split("•")
                            ?.map { it.trim() }
                            ?.firstOrNull { it.startsWith("App:", ignoreCase = true) }
                        if (!sourceAppTag.isNullOrBlank()) {
                            Text(
                                "Captured from $sourceAppTag",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (existing.originalAmountMinorUnits != null && existing.originalAmountMinorUnits != existing.amountMinorUnits) {
                            Text(
                                "Original parsed amount: ${MoneyUtils.format(existing.originalAmountMinorUnits, currencyCode)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (!existing.sourceRawText.isNullOrBlank()) {
                            Text(
                                existing.sourceRawText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Direction chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TransactionDirection.entries) { dir ->
                    FilterChip(
                        selected = direction == dir,
                        onClick = {
                            direction = dir
                            kind = when (dir) {
                                TransactionDirection.OUTFLOW -> TransactionKind.EXPENSE
                                TransactionDirection.INFLOW -> TransactionKind.INCOME
                                TransactionDirection.TRANSFER -> TransactionKind.TRANSFER
                            }
                            category = DefaultCategories.forDirection(dir).first()
                        },
                        label = { Text(dir.label) }
                    )
                }
            }

            // Semantic kind chips
            val kindChoices = remember(direction) {
                when (direction) {
                    TransactionDirection.OUTFLOW -> listOf(
                        TransactionKind.EXPENSE,
                        TransactionKind.PAYMENT,
                        TransactionKind.INVESTMENT
                    )
                    TransactionDirection.INFLOW -> listOf(
                        TransactionKind.INCOME, TransactionKind.SALARY,
                        TransactionKind.CASHBACK, TransactionKind.REFUND, TransactionKind.REVERSAL
                    )
                    TransactionDirection.TRANSFER -> listOf(TransactionKind.TRANSFER)
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(kindChoices) { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = {
                            kind = k
                            if (k == TransactionKind.INVESTMENT) {
                                category = DefaultCategories.INVESTMENTS_CATEGORY
                            } else if (direction == TransactionDirection.OUTFLOW && DefaultCategories.isInvestmentCategory(category)) {
                                category = DefaultCategories.outflowCategories.first()
                            }
                        },
                        label = { Text(k.label) }
                    )
                }
            }

            OutlinedTextField(
                value = amountInput,
                onValueChange = { amountInput = it; validationError = null },
                label = { Text("Amount ($currencyCode)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("txn_amount_input")
            )

            OutlinedTextField(
                value = counterparty,
                onValueChange = { counterparty = it; validationError = null },
                label = { Text("Counterparty / Merchant / Payer") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("txn_counterparty_input")
            )

            // Nullable Date Picker row (never forces a fake date)
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, sem.cardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.CalendarToday, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = MoneyUtils.formatDateLabel(dateMillis),
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (dateMillis == null) sem.caution else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (dateMillis != null) {
                        IconButton(onClick = { dateMillis = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear date")
                        }
                    }
                    TextButton(onClick = {
                        val cal = Calendar.getInstance().apply {
                            if (dateMillis != null) timeInMillis = dateMillis!!
                        }
                        DatePickerDialog(
                            context,
                            { _, y, m, d ->
                                cal.set(y, m, d, 12, 0, 0)
                                cal.set(Calendar.MILLISECOND, 0)
                                dateMillis = cal.timeInMillis
                            },
                            cal.get(Calendar.YEAR),
                            cal.get(Calendar.MONTH),
                            cal.get(Calendar.DAY_OF_MONTH)
                        ).show()
                    }) {
                        Text(if (dateMillis == null) "Pick date" else "Change")
                    }
                }
            }

            Text("Status", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TransactionStatus.entries) { st ->
                    FilterChip(
                        selected = status == st,
                        onClick = { status = st },
                        label = { Text(st.label) }
                    )
                }
            }

            Text("Category", style = MaterialTheme.typography.labelLarge)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(availableCategories) { cat ->
                    FilterChip(
                        selected = category == cat,
                        onClick = {
                            category = cat
                            if (direction == TransactionDirection.OUTFLOW) {
                                if (DefaultCategories.isInvestmentCategory(cat)) {
                                    kind = TransactionKind.INVESTMENT
                                } else if (kind == TransactionKind.INVESTMENT) {
                                    kind = TransactionKind.EXPENSE
                                }
                            }
                        },
                        label = { Text(cat) }
                    )
                }
            }

            if (accounts.isNotEmpty()) {
                Text("Account / Card", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedAccountId == null,
                            onClick = { selectedAccountId = null },
                            label = { Text("None") }
                        )
                    }
                    items(accounts) { acc ->
                        FilterChip(
                            selected = selectedAccountId == acc.id,
                            onClick = { selectedAccountId = acc.id },
                            label = { Text(acc.displayName) }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes (optional)") },
                modifier = Modifier.fillMaxWidth()
            )

            if (validationError != null) {
                Text(validationError!!, style = MaterialTheme.typography.bodySmall, color = sem.outflow)
            }

            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) { Text("Cancel") }
                Button(
                    onClick = {
                        val minor = MoneyUtils.parseToMinorUnits(amountInput)
                        if (minor == null || minor <= 0L) {
                            validationError = "Enter a valid positive amount."
                            return@Button
                        }
                        val party = counterparty.trim()
                        if (party.isEmpty()) {
                            validationError = "Enter a merchant, payer, or payee name."
                            return@Button
                        }
                        val updated = (existing ?: TransactionEntity(
                            counterparty = party,
                            amountMinorUnits = minor,
                            currency = currencyCode,
                            direction = direction,
                            kind = kind,
                            category = category
                        )).copy(
                            counterparty = party,
                            amountMinorUnits = minor,
                            currency = currencyCode,
                            transactionDateMillis = dateMillis,
                            direction = direction,
                            kind = kind,
                            status = status,
                            category = category,
                            accountId = selectedAccountId,
                            notes = notes.trim().ifBlank { null },
                            isDraft = false // Confirming saves directly to ledger
                        )
                        onSave(updated)
                        onDismiss()
                    },
                    modifier = Modifier
                        .weight(1.4f)
                        .testTag("txn_save_button")
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (existing?.isDraft == true) "Approve & Save" else "Save")
                }
            }
        }
    }

    if (showDeleteConfirm && existing != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete transaction?") },
            text = { Text("This will remove \"${existing.counterparty}\" and immediately recalculate your totals, budgets, and reports.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDelete(existing.id)
                        showDeleteConfirm = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = sem.outflow)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
