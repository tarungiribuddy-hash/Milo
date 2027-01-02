package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.local.TransactionEntity
import com.example.domain.model.TransactionSource
import com.example.domain.money.MoneyUtils
import com.example.integrations.gmail.GmailApiClient
import com.example.integrations.gmail.GmailAuthOutcome
import com.example.integrations.gmail.GmailSyncUiState
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.components.TransactionRow
import com.example.ui.theme.LocalFinanceColors
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import kotlinx.coroutines.launch

/**
 * Helper composable that owns the ActivityResultLauncher for Google Identity Services
 * AuthorizationClient so Gmail read-only consent stays decoupled from ViewModel.
 */
@Composable
fun rememberGmailSyncStarter(viewModel: MainViewModel): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        runCatching {
            Identity.getAuthorizationClient(context)
                .getAuthorizationResultFromIntent(result.data)
        }.onSuccess { authResult ->
            val token = authResult.accessToken
            if (!token.isNullOrBlank()) {
                viewModel.syncGmailWithToken(token)
            } else {
                viewModel.onGmailAuthFailed("Gmail authorization was cancelled or returned no token.")
            }
        }.onFailure { err ->
            val apiMsg = formatAuthError(err)
            viewModel.onGmailAuthFailed(apiMsg)
        }
    }

    return remember(context, viewModel, launcher) {
        {
            scope.launch {
                viewModel.onGmailAuthStarted()
                runCatching { GmailApiClient.authorizeReadOnly(context) }
                    .onSuccess { outcome ->
                        when (outcome) {
                            is GmailAuthOutcome.Authorized -> viewModel.syncGmailWithToken(outcome.accessToken)
                            is GmailAuthOutcome.NeedsResolution -> {
                                launcher.launch(
                                    IntentSenderRequest.Builder(outcome.pendingIntent.intentSender).build()
                                )
                            }
                        }
                    }
                    .onFailure { err ->
                        viewModel.onGmailAuthFailed(formatAuthError(err))
                    }
            }
        }
    }
}

private fun formatAuthError(err: Throwable): String {
    if (err is ApiException) {
        return when (err.statusCode) {
            10, 12500 -> "Google OAuth client isn't matched for this app build yet (status ${err.statusCode}). Make sure an Android OAuth client for package com.aistudio.aboutmoney.kqzmpw and its signing SHA-1 is added in Google Cloud Console."
            16, 12501 -> "Gmail permission prompt was cancelled."
            else -> err.localizedMessage ?: "Google authorization failed (code ${err.statusCode})."
        }
    }
    return err.localizedMessage ?: "Could not start Google authorization."
}

fun LazyListScope.gmailCaptureSection(
    uiState: MainUiState,
    syncState: GmailSyncUiState,
    currencyCode: String,
    onStartSync: () -> Unit,
    onSelectDaysBack: (Int) -> Unit,
    onToggleAutoSyncOnOpen: (Boolean) -> Unit,
    onDisconnect: () -> Unit,
    onSelectTransaction: (TransactionEntity) -> Unit
) {
    val prefs = uiState.preferences
    val isBusy = syncState is GmailSyncUiState.Authorizing || syncState is GmailSyncUiState.Syncing

    item {
        val sem = LocalFinanceColors.current
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, sem.cardBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (prefs.gmailSyncEnabled) Icons.Filled.CheckCircle else Icons.Filled.Email,
                        contentDescription = null,
                        tint = if (prefs.gmailSyncEnabled) sem.inflow else MaterialTheme.colorScheme.primary
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (prefs.gmailSyncEnabled) "Gmail Connected" else "Import from Gmail",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = if (prefs.gmailLastSyncMillis > 0L) {
                                "Last sync: ${MoneyUtils.formatDateLabel(prefs.gmailLastSyncMillis)}"
                            } else {
                                "Read bank, UPI, card & investment alert emails when SMS stops"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = sem.transferContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            tint = sem.transfer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Uses read-only Gmail access to scan transaction alerts only (skips promotions, social, spam & OTPs). Your access token stays in memory only and is never stored on disk.",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.onTransferContainer
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Initial scan window",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val windows = listOf(
                            0 to "New only",
                            1 to "Today",
                            7 to "7 days",
                            30 to "30 days"
                        )
                        items(windows.size) { idx ->
                            val (days, label) = windows[idx]
                            FilterChip(
                                selected = prefs.gmailSyncDaysBack == days,
                                onClick = { onSelectDaysBack(days) },
                                enabled = !isBusy,
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.testTag("gmail_days_$days")
                            )
                        }
                    }
                    Text(
                        text = "After the first check, Milo only fetches emails arriving after your last sync — old mail is skipped.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Sync on app open", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Checks new mail silently when you open Milo (5-min cooldown, zero background battery drain)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = prefs.gmailAutoSyncOnOpen,
                        onCheckedChange = onToggleAutoSyncOnOpen,
                        modifier = Modifier.testTag("gmail_auto_sync_open_switch")
                    )
                }

                if (prefs.gmailLastSyncSummary.isNotBlank() && syncState !is GmailSyncUiState.Syncing) {
                    Text(
                        text = prefs.gmailLastSyncSummary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when (syncState) {
                    GmailSyncUiState.Idle -> Unit
                    GmailSyncUiState.Authorizing -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text("Waiting for Google permission...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is GmailSyncUiState.Syncing -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(syncState.message, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is GmailSyncUiState.Success -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = sem.inflowContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gmail_sync_success_card")
                        ) {
                            Text(
                                text = when {
                                    syncState.baselineInitialized -> "Ready — tracking only new emails arriving from now on."
                                    syncState.scannedCount == 0 -> "Inbox is up to date — no new transaction emails found."
                                    else -> "Imported ${syncState.importedCount} new • skipped ${syncState.duplicateCount} duplicate(s) • ignored ${syncState.filteredCount} non-transaction email(s)."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.onInflowContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    is GmailSyncUiState.Error -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = sem.outflowContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("gmail_sync_error_card")
                        ) {
                            Text(
                                text = syncState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = sem.onOutflowContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartSync,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("gmail_sync_button")
                    ) {
                        Icon(
                            imageVector = if (prefs.gmailSyncEnabled) Icons.Filled.Refresh else Icons.Filled.Email,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (prefs.gmailSyncEnabled) "Sync Now" else "Connect & Sync Gmail",
                            maxLines = 1
                        )
                    }
                    if (prefs.gmailSyncEnabled) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            enabled = !isBusy,
                            modifier = Modifier.testTag("gmail_disconnect_button")
                        ) {
                            Text("Disconnect")
                        }
                    }
                }
            }
        }
    }

    val emailTxns = uiState.transactions.filter { it.source == TransactionSource.EMAIL }
    if (emailTxns.isNotEmpty()) {
        item {
            Text(
                text = "Imported from Gmail (${emailTxns.size})",
                style = MaterialTheme.typography.titleMedium
            )
        }
        items(emailTxns.take(20), key = { "gmail_txn_${it.id}" }) { txn ->
            TransactionRow(
                transaction = txn,
                currencyCode = currencyCode,
                onClick = { onSelectTransaction(txn) }
            )
        }
    }
}
