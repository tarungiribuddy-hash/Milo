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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.TransactionEntity
import com.example.domain.model.DefaultCategories
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.ui.MainUiState
import com.example.ui.components.TransactionRow
import com.example.ui.theme.LocalFinanceColors

private enum class LedgerFilter(val label: String) {
    ALL("All"),
    OUTFLOW("Expenses"),
    INVESTMENT("Investments"),
    INFLOW("Income"),
    TRANSFER("Transfers"),
    REFUND_CB("Refund/Cashback"),
    DRAFTS("Drafts"),
    FAILED("Failed")
}

private enum class LedgerSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    HIGHEST("Highest amount"),
    LOWEST("Lowest amount")
}

@Composable
fun TransactionsScreen(
    uiState: MainUiState,
    onSelectTransaction: (TransactionEntity) -> Unit,
    onOpenManualAdd: () -> Unit,
    modifier: Modifier = Modifier
) {
    var query by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(LedgerFilter.ALL) }
    var selectedSource by remember { mutableStateOf<TransactionSource?>(null) }
    var sortOrder by remember { mutableStateOf(LedgerSort.NEWEST) }
    var showSortMenu by remember { mutableStateOf(false) }

    val accountLookup = remember(uiState.accounts) {
        uiState.accounts.associate { it.id to it.displayName }
    }

    val filtered = remember(uiState.transactions, query, selectedFilter, selectedSource, sortOrder) {
        val q = query.trim().lowercase()
        val list = uiState.transactions.filter { txn ->
            val matchesFilter = when (selectedFilter) {
                LedgerFilter.ALL -> !txn.isDraft
                LedgerFilter.OUTFLOW -> !txn.isDraft && txn.direction == TransactionDirection.OUTFLOW && !DefaultCategories.isInvestment(txn.kind, txn.category)
                LedgerFilter.INVESTMENT -> !txn.isDraft && DefaultCategories.isInvestment(txn.kind, txn.category)
                LedgerFilter.INFLOW -> !txn.isDraft && txn.direction == TransactionDirection.INFLOW
                LedgerFilter.TRANSFER -> !txn.isDraft && txn.direction == TransactionDirection.TRANSFER
                LedgerFilter.REFUND_CB -> !txn.isDraft && (txn.kind == TransactionKind.REFUND || txn.kind == TransactionKind.CASHBACK || txn.kind == TransactionKind.REVERSAL)
                LedgerFilter.DRAFTS -> txn.isDraft
                LedgerFilter.FAILED -> txn.status == TransactionStatus.FAILED
            }
            val matchesSource = selectedSource == null || txn.source == selectedSource
            val matchesQuery = q.isEmpty() ||
                txn.counterparty.lowercase().contains(q) ||
                txn.category.lowercase().contains(q) ||
                txn.notes.orEmpty().lowercase().contains(q)
            matchesFilter && matchesSource && matchesQuery
        }
        when (sortOrder) {
            LedgerSort.NEWEST -> list.sortedByDescending { it.transactionDateMillis ?: it.createdAtMillis }
            LedgerSort.OLDEST -> list.sortedBy { it.transactionDateMillis ?: it.createdAtMillis }
            LedgerSort.HIGHEST -> list.sortedByDescending { it.amountMinorUnits }
            LedgerSort.LOWEST -> list.sortedBy { it.amountMinorUnits }
        }
    }

    val grouped = remember(filtered, sortOrder) {
        if (sortOrder == LedgerSort.HIGHEST || sortOrder == LedgerSort.LOWEST) {
            listOf("Sorted by amount (${filtered.size})" to filtered)
        } else {
            filtered.groupBy { MoneyUtils.formatDayHeader(it.transactionDateMillis) }.entries.map { it.key to it.value }
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Transactions", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "${filtered.size} record(s) • ${uiState.draftTransactions.size} draft(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }, modifier = Modifier.testTag("txn_sort_button")) {
                            Icon(Icons.Filled.Sort, contentDescription = "Sort transactions")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            LedgerSort.entries.forEach { order ->
                                DropdownMenuItem(
                                    text = { Text(order.label) },
                                    onClick = {
                                        sortOrder = order
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search merchant, category, notes...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("txn_search_input")
                )
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LedgerFilter.entries) { filter ->
                        val label = if (filter == LedgerFilter.DRAFTS && uiState.draftTransactions.isNotEmpty()) {
                            "Drafts (${uiState.draftTransactions.size})"
                        } else filter.label
                        FilterChip(
                            selected = selectedFilter == filter,
                            onClick = { selectedFilter = filter },
                            label = { Text(label) },
                            modifier = Modifier.testTag("filter_${filter.name.lowercase()}")
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = selectedSource == null,
                            onClick = { selectedSource = null },
                            label = { Text("All sources") }
                        )
                    }
                    items(TransactionSource.entries) { src ->
                        FilterChip(
                            selected = selectedSource == src,
                            onClick = { selectedSource = if (selectedSource == src) null else src },
                            label = { Text(src.shortLabel) }
                        )
                    }
                }
            }

            if (filtered.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, LocalFinanceColors.current.cardBorder)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("No matching transactions", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Adjust your filters or add a new transaction using manual, voice, OCR, or UPI alert entry.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                grouped.forEach { (header, itemsInGroup) ->
                    item(key = "hdr_$header") {
                        Text(
                            text = header,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                        )
                    }
                    items(itemsInGroup, key = { it.id }) { txn ->
                        TransactionRow(
                            transaction = txn,
                            currencyCode = uiState.preferences.currency.code,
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
