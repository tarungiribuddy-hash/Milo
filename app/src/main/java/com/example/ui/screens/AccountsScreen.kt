package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.AccountEntity
import com.example.domain.model.AccountType
import com.example.domain.money.MoneyUtils
import com.example.ui.MainUiState
import com.example.ui.theme.LocalFinanceColors

@Composable
fun AccountsScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onSaveAccount: (AccountEntity) -> Unit,
    onDeleteAccount: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code
    var editing by remember { mutableStateOf<AccountEntity?>(null) }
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text("Accounts & Cards", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Local only — never enter full card numbers, CVVs, or PINs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                Button(
                    onClick = { editing = null; showDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Add Account, UPI or Card")
                }
            }

            if (uiState.accounts.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("No accounts configured", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Add bank accounts, UPI handles, or cards to group spending on the Spend by Card screen and set opening balances.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(uiState.accounts, key = { it.id }) { acc ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .background(sem.transferContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (acc.type == AccountType.CREDIT_CARD || acc.type == AccountType.DEBIT_CARD) {
                                        Icons.Filled.CreditCard
                                    } else {
                                        Icons.Filled.AccountBalance
                                    },
                                    contentDescription = null,
                                    tint = sem.transfer
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(acc.displayName, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    buildString {
                                        append(acc.type.label)
                                        if (acc.institution.isNotBlank()) append(" • ${acc.institution}")
                                        if (!acc.lastFour.isNullOrBlank()) append(" • •••• ${acc.lastFour}")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (acc.openingBalanceMinorUnits != null) {
                                    Text(
                                        "Balance: ${MoneyUtils.format(acc.openingBalanceMinorUnits, currency)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = sem.inflow
                                    )
                                }
                            }
                            IconButton(onClick = { editing = acc; showDialog = true }) {
                                Icon(Icons.Filled.Edit, contentDescription = "Edit account")
                            }
                            IconButton(onClick = { onDeleteAccount(acc.id) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete account", tint = sem.outflow)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showDialog) {
        var name by remember { mutableStateOf(editing?.displayName.orEmpty()) }
        var inst by remember { mutableStateOf(editing?.institution.orEmpty()) }
        var type by remember { mutableStateOf(editing?.type ?: AccountType.UPI) }
        var lastFour by remember { mutableStateOf(editing?.lastFour.orEmpty()) }
        var balanceInput by remember { mutableStateOf(MoneyUtils.toPlainDecimalInput(editing?.openingBalanceMinorUnits)) }

        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(if (editing == null) "Add Account / Card" else "Edit Account / Card") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Display name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(AccountType.entries) { t ->
                            FilterChip(selected = type == t, onClick = { type = t }, label = { Text(t.label) })
                        }
                    }
                    OutlinedTextField(
                        value = inst,
                        onValueChange = { inst = it },
                        label = { Text("Bank / Issuer (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = lastFour,
                        onValueChange = { lastFour = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Last 4 digits only (optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = balanceInput,
                        onValueChange = { balanceInput = it },
                        label = { Text("Configured balance ($currency, optional)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isBlank()) return@Button
                        val bal = if (balanceInput.isBlank()) null else MoneyUtils.parseToMinorUnits(balanceInput)
                        onSaveAccount(
                            (editing ?: AccountEntity(displayName = name.trim())).copy(
                                displayName = name.trim(),
                                institution = inst.trim(),
                                type = type,
                                lastFour = lastFour.ifBlank { null },
                                openingBalanceMinorUnits = bal
                            )
                        )
                        showDialog = false
                    }
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showDialog = false }) { Text("Cancel") } }
        )
    }
}
