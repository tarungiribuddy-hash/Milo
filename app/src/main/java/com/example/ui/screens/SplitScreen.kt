package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.local.SplitEntity
import com.example.data.repository.FinanceRepository
import com.example.domain.calc.FinanceCalculator
import com.example.domain.model.SplitMethod
import com.example.domain.model.SplitParticipant
import com.example.domain.money.MoneyUtils
import com.example.ui.MainUiState
import com.example.ui.components.StatusPill
import com.example.ui.theme.LocalFinanceColors
import java.math.BigDecimal
import java.math.RoundingMode

@Composable
fun SplitScreen(
    uiState: MainUiState,
    onBack: () -> Unit,
    onSaveSplit: (SplitEntity) -> Unit,
    onDeleteSplit: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code

    var title by remember { mutableStateOf("") }
    var totalInput by remember { mutableStateOf("") }
    var splitMethod by remember { mutableStateOf(SplitMethod.EQUAL) }
    var usePercentMode by remember { mutableStateOf(false) }
    val participantNames = remember { mutableStateListOf("You", "Friend 1") }
    val customInputs = remember { mutableStateListOf("", "") }
    var newParticipantName by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }

    val totalMinor = MoneyUtils.parseToMinorUnits(totalInput) ?: 0L
    val equalShares = remember(totalMinor, participantNames.size) {
        FinanceCalculator.computeEqualSplit(totalMinor, participantNames.size)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text("Split Bill", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "Inferred bill-split calculator (synced to Split widget)",
                            style = MaterialTheme.typography.bodySmall,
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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Bill title (e.g. Dinner)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("split_title_input")
                        )
                        OutlinedTextField(
                            value = totalInput,
                            onValueChange = { totalInput = it; validationError = null },
                            label = { Text("Total amount ($currency)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("split_total_input")
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = splitMethod == SplitMethod.EQUAL,
                                onClick = { splitMethod = SplitMethod.EQUAL; usePercentMode = false },
                                label = { Text("Equal") }
                            )
                            FilterChip(
                                selected = splitMethod == SplitMethod.CUSTOM && !usePercentMode,
                                onClick = { splitMethod = SplitMethod.CUSTOM; usePercentMode = false },
                                label = { Text("Custom $currency") }
                            )
                            FilterChip(
                                selected = splitMethod == SplitMethod.CUSTOM && usePercentMode,
                                onClick = { splitMethod = SplitMethod.CUSTOM; usePercentMode = true },
                                label = { Text("Percent %") }
                            )
                        }

                        participantNames.forEachIndexed { idx, name ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                if (splitMethod == SplitMethod.EQUAL) {
                                    Text(
                                        MoneyUtils.format(equalShares.getOrElse(idx) { 0L }, currency),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                } else {
                                    OutlinedTextField(
                                        value = customInputs.getOrElse(idx) { "" },
                                        onValueChange = { v ->
                                            while (customInputs.size <= idx) customInputs.add("")
                                            customInputs[idx] = v
                                            validationError = null
                                        },
                                        label = { Text(if (usePercentMode) "%" else currency) },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        singleLine = true,
                                        modifier = Modifier.width(120.dp)
                                    )
                                }
                                if (participantNames.size > 2) {
                                    IconButton(onClick = {
                                        participantNames.removeAt(idx)
                                        if (idx < customInputs.size) customInputs.removeAt(idx)
                                    }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Remove participant", tint = sem.outflow)
                                    }
                                }
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newParticipantName,
                                onValueChange = { newParticipantName = it },
                                label = { Text("Add person") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = {
                                    val clean = newParticipantName.trim()
                                    if (clean.isNotEmpty()) {
                                        participantNames.add(clean)
                                        customInputs.add("")
                                        newParticipantName = ""
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.Add, contentDescription = "Add participant")
                            }
                        }

                        if (validationError != null) {
                            Text(validationError!!, style = MaterialTheme.typography.bodySmall, color = sem.outflow)
                        }

                        Button(
                            onClick = {
                                if (totalMinor <= 0L) {
                                    validationError = "Enter a valid positive total bill amount."
                                    return@Button
                                }
                                val participants = if (splitMethod == SplitMethod.EQUAL) {
                                    participantNames.mapIndexed { i, n ->
                                        SplitParticipant(n, equalShares.getOrElse(i) { 0L }, i == 0)
                                    }
                                } else if (usePercentMode) {
                                    val pcts = participantNames.indices.map { i ->
                                        customInputs.getOrElse(i) { "0" }.toBigDecimalOrNull() ?: BigDecimal.ZERO
                                    }
                                    val pctSum = pcts.fold(BigDecimal.ZERO) { a, b -> a + b }
                                    if (pctSum.compareTo(BigDecimal(100)) != 0) {
                                        validationError = "Percentages must total exactly 100% (currently $pctSum%)."
                                        return@Button
                                    }
                                    val shares = pcts.map { pct ->
                                        BigDecimal.valueOf(totalMinor)
                                            .multiply(pct)
                                            .divide(BigDecimal(100), 0, RoundingMode.HALF_UP)
                                            .toLong()
                                    }.toMutableList()
                                    // Adjust rounding drift on first person
                                    val drift = totalMinor - shares.sum()
                                    if (shares.isNotEmpty()) shares[0] = shares[0] + drift
                                    participantNames.mapIndexed { i, n -> SplitParticipant(n, shares[i], i == 0) }
                                } else {
                                    val shares = participantNames.indices.map { i ->
                                        MoneyUtils.parseToMinorUnits(customInputs.getOrElse(i) { "" }) ?: 0L
                                    }
                                    if (shares.sum() != totalMinor) {
                                        validationError = "Custom shares (${MoneyUtils.format(shares.sum(), currency)}) must equal total (${MoneyUtils.format(totalMinor, currency)})."
                                        return@Button
                                    }
                                    participantNames.mapIndexed { i, n -> SplitParticipant(n, shares[i], i == 0) }
                                }

                                onSaveSplit(
                                    SplitEntity(
                                        title = title.trim().ifBlank { "Shared Bill" },
                                        totalMinorUnits = totalMinor,
                                        currency = currency,
                                        splitMethod = splitMethod,
                                        participantsSerialized = FinanceRepository.serializeParticipants(participants)
                                    )
                                )
                                title = ""
                                totalInput = ""
                                customInputs.indices.forEach { customInputs[it] = "" }
                            },
                            modifier = Modifier.fillMaxWidth().testTag("split_save_button")
                        ) {
                            Text("Save Split Draft")
                        }
                    }
                }
            }

            if (uiState.splits.isNotEmpty()) {
                item {
                    Text("Saved Splits", style = MaterialTheme.typography.titleMedium)
                }
                items(uiState.splits, key = { it.id }) { split ->
                    val participants = remember(split.participantsSerialized) {
                        FinanceRepository.deserializeParticipants(split.participantsSerialized)
                    }
                    val outstanding = participants.filter { !it.isPaid }.sumOf { it.shareMinorUnits }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, sem.cardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(split.title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Total ${MoneyUtils.format(split.totalMinorUnits, split.currency)}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                StatusPill(
                                    label = if (outstanding == 0L) "Settled" else "${MoneyUtils.format(outstanding, split.currency)} due",
                                    containerColor = if (outstanding == 0L) sem.inflowContainer else sem.cautionContainer,
                                    contentColor = if (outstanding == 0L) sem.onInflowContainer else sem.onCautionContainer
                                )
                                IconButton(onClick = { onDeleteSplit(split.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete split", tint = sem.outflow)
                                }
                            }
                            participants.forEachIndexed { idx, p ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            val updatedList = participants.toMutableList()
                                            updatedList[idx] = p.copy(isPaid = !p.isPaid)
                                            onSaveSplit(
                                                split.copy(
                                                    participantsSerialized = FinanceRepository.serializeParticipants(updatedList)
                                                )
                                            )
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(
                                            imageVector = if (p.isPaid) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                                            contentDescription = if (p.isPaid) "Paid" else "Unpaid",
                                            tint = if (p.isPaid) sem.inflow else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(p.name, style = MaterialTheme.typography.bodyMedium)
                                    }
                                    Text(
                                        MoneyUtils.format(p.shareMinorUnits, split.currency),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(60.dp)) }
        }
    }
}
