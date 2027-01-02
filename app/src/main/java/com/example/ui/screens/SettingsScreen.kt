package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.Manifest
import android.os.Build
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.OutlinedButton
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.CurrencyOption
import com.example.domain.model.ThemeMode
import com.example.integrations.icons.AppIconOption
import com.example.integrations.notifications.ReportNotificationHelper
import com.example.integrations.notifications.ReportPeriod
import com.example.integrations.security.BiometricUnlockHelper
import com.example.integrations.upi.UpiNotificationListenerService
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.theme.LocalFinanceColors
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    viewModel: MainViewModel,
    onOpenAccounts: () -> Unit,
    onOpenSplit: () -> Unit,
    onOpenCaptureUpi: () -> Unit,
    onOpenGmailImport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sem = LocalFinanceColors.current
    val prefs = uiState.preferences

    var showPinDialog by remember { mutableStateOf(false) }
    var showAppIconDialog by remember { mutableStateOf(false) }
    var showTrustedAppsDialog by remember { mutableStateOf(false) }
    var showClearDialog by remember { mutableStateOf(false) }
    val blockedAlertPackages by UpiNotificationListenerService.recentBlockedAlertPackages.collectAsStateWithLifecycle()
    var showAboutSpecDialog by remember { mutableStateOf(false) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var notifPermissionGranted by remember {
        mutableStateOf(ReportNotificationHelper.hasNotificationPermission(context))
    }
    var pendingTestPeriod by remember { mutableStateOf<ReportPeriod?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifPermissionGranted = granted && ReportNotificationHelper.hasNotificationPermission(context)
        val pending = pendingTestPeriod
        pendingTestPeriod = null
        if (granted && pending != null) {
            viewModel.sendTestReportNotification(pending)
        }
    }

    val csvExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val csv = viewModel.exportCsvContent()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(csv.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    exportStatus = "CSV exported successfully."
                }.onFailure {
                    exportStatus = "Export failed: ${it.message}"
                }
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
                Column {
                    Text("Settings", style = MaterialTheme.typography.headlineMedium)
                    Text(
                        "Appearance, privacy, automation, widgets & data",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Appearance & Currency
            item {
                SettingsCard("Appearance & Currency") {
                    Text("Theme mode", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ThemeMode.entries) { mode ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Default currency", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(CurrencyOption.entries) { opt ->
                            FilterChip(
                                selected = prefs.currency == opt,
                                onClick = { viewModel.setCurrency(opt) },
                                label = { Text("${opt.symbol} ${opt.code}") }
                            )
                        }
                    }
                    val activeIcon = AppIconOption.fromId(prefs.appIconId)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showAppIconDialog = true }
                            .padding(vertical = 8.dp)
                            .testTag("app_icon_row"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(activeIcon.previewResId),
                            contentDescription = "${activeIcon.label} app icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    width = 1.dp,
                                    color = LocalFinanceColors.current.cardBorder,
                                    shape = RoundedCornerShape(10.dp)
                                )
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text("App Icon", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "${activeIcon.label} • Tap to change",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Quick Modules
            item {
                SettingsCard("Modules") {
                    SettingsRowItem(
                        icon = Icons.Filled.AccountBalance,
                        title = "Accounts & Cards",
                        subtitle = "${uiState.accounts.size} configured (last 4 digits only)",
                        onClick = onOpenAccounts
                    )
                    SettingsRowItem(
                        icon = Icons.Filled.CallSplit,
                        title = "Split Bill Calculator",
                        subtitle = "${uiState.splits.size} saved split(s) • synced to widget",
                        onClick = onOpenSplit
                    )
                    SettingsRowItem(
                        icon = Icons.Filled.NotificationsActive,
                        title = "Automatic UPI Notification Reader",
                        subtitle = if (uiState.upiListenerEnabled) "Access enabled" else "Disabled — tap to configure",
                        onClick = onOpenCaptureUpi
                    )
                    SettingsRowItem(
                        icon = Icons.Filled.Email,
                        title = "Gmail Transaction Reader",
                        subtitle = if (prefs.gmailSyncEnabled) "Connected — tap to sync emails" else "Read bank & UPI alerts from Gmail",
                        onClick = onOpenGmailImport
                    )
                }
            }

            // Automation Preferences
            item {
                SettingsCard("Transaction Capture Rules") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("AI SMS & Spam Analyzer", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Uses Gemini via Firebase AI to classify spam, OTPs & promos and parse complex bank alerts (with offline rule fallback)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.aiSmsParserEnabled,
                            onCheckedChange = { viewModel.setAiSmsParserEnabled(it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Duplicate detection", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Prevents double-counting matching alerts",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.duplicateDetectionEnabled,
                            onCheckedChange = { viewModel.setDuplicateDetectionEnabled(it) }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-add SMS & UPI to Ledger", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Saves automatically without approval; tap any entry to edit",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.autoSaveHighConfidenceUpi,
                            onCheckedChange = { viewModel.setAutoSaveHighConfidenceUpi(it) }
                        )
                    }
                    val defaultSmsPkg = remember(context) { UpiNotificationListenerService.getDefaultSmsPackage(context) }
                    val defaultSmsLabel = remember(context, defaultSmsPkg) {
                        defaultSmsPkg?.let { UpiNotificationListenerService.resolveAppLabel(context, it) }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Trusted SMS & bank apps only", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                buildString {
                                    append("Auto-trusts your Default SMS app")
                                    if (!defaultSmsLabel.isNullOrBlank()) append(" ($defaultSmsLabel)")
                                    append(" & blocks chat apps")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.restrictNotificationsToTrustedApps,
                            onCheckedChange = { viewModel.setRestrictNotificationsToTrustedApps(it) }
                        )
                    }
                    if (prefs.restrictNotificationsToTrustedApps) {
                        val customCount = prefs.customTrustedPackages.size
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { showTrustedAppsDialog = true }
                                .padding(vertical = 6.dp)
                                .testTag("manage_custom_sms_apps"),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Custom messaging apps", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    when {
                                        blockedAlertPackages.isNotEmpty() ->
                                            "${blockedAlertPackages.size} blocked app detected — tap to allow"
                                        customCount > 0 ->
                                            "$customCount custom app(s) allowed • Tap to manage"
                                        else ->
                                            "Using a custom non-default SMS app? Tap to allow"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (blockedAlertPackages.isNotEmpty()) sem.caution else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Redact balances & refs in raw logs", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Masks Avl Limit/Bal and long IDs before saving",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.redactRawAlertText,
                            onCheckedChange = { viewModel.setRedactRawAlertText(it) }
                        )
                    }
                }
            }

            // Periodic Spending Report Notifications
            item {
                SettingsCard("Report Notifications") {
                    if (!notifPermissionGranted) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = sem.cautionContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    "Allow notifications so Milo can alert you with weekly, month-end, and year-end spending summaries.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = sem.onCautionContainer
                                )
                                Button(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    },
                                    modifier = Modifier.testTag("enable_report_notifications_button")
                                ) { Text("Allow Notifications") }
                            }
                        }
                    }

                    ReportToggleRow(
                        title = "Weekend Report",
                        subtitle = "Every Sunday at 8:00 PM — opens Week view",
                        checked = prefs.weeklyReportNotifEnabled,
                        onCheckedChange = { checked ->
                            viewModel.setWeeklyReportNotifEnabled(checked)
                            if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                    ReportToggleRow(
                        title = "Month-End Report",
                        subtitle = "Last day of month at 8:30 PM — opens Month view",
                        checked = prefs.monthEndReportNotifEnabled,
                        onCheckedChange = { checked ->
                            viewModel.setMonthEndReportNotifEnabled(checked)
                            if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )
                    ReportToggleRow(
                        title = "Year-End Report",
                        subtitle = "31 December at 8:30 PM — opens Year view",
                        checked = prefs.yearEndReportNotifEnabled,
                        onCheckedChange = { checked ->
                            viewModel.setYearEndReportNotifEnabled(checked)
                            if (checked && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifPermissionGranted) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    )

                    Text("Send preview notification now", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(
                            ReportPeriod.WEEK to "Week",
                            ReportPeriod.MONTH to "Month",
                            ReportPeriod.YEAR to "Year"
                        ).forEach { (period, label) ->
                            OutlinedButton(
                                onClick = {
                                    if (ReportNotificationHelper.hasNotificationPermission(context)) {
                                        viewModel.sendTestReportNotification(period)
                                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        pendingTestPeriod = period
                                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    } else {
                                        viewModel.sendTestReportNotification(period)
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("test_report_notif_${period.extraValue}")
                            ) {
                                Text(label, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Security / App Lock
            item {
                SettingsCard("Security & Privacy") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("4-Digit PIN App Lock", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "PBKDF2-HMAC-SHA256 hash with brute-force lockout",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = prefs.appLockEnabled,
                            onCheckedChange = { checked ->
                                if (checked) showPinDialog = true else viewModel.disableAppLock()
                            }
                        )
                    }
                    if (prefs.appLockEnabled) {
                        val bioStatus = remember(context) { BiometricUnlockHelper.checkStatus(context) }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Fingerprint / Biometric unlock", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    bioStatus.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = prefs.biometricUnlockEnabled && bioStatus.canAuthenticate,
                                enabled = bioStatus.canAuthenticate,
                                onCheckedChange = { viewModel.setBiometricUnlockEnabled(it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-lock on background", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = prefs.autoLockOnBackground,
                                onCheckedChange = { viewModel.setAutoLockOnBackground(it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Block screenshots & Recents preview", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = prefs.blockScreenshotsWhenLocked,
                                onCheckedChange = { viewModel.setBlockScreenshotsWhenLocked(it) }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Hide amounts on widgets", style = MaterialTheme.typography.bodyMedium)
                            Switch(
                                checked = prefs.hideWidgetAmountsWhenLocked,
                                onCheckedChange = { viewModel.setHideWidgetAmountsWhenLocked(it) }
                            )
                        }
                        TextButton(onClick = { showPinDialog = true }) { Text("Change PIN") }
                    }
                }
            }

            // Data Management
            item {
                SettingsCard("Data Management") {
                    SettingsRowItem(
                        icon = Icons.Filled.Download,
                        title = "Export Transactions to CSV",
                        subtitle = exportStatus ?: "Saves locally via Android file picker",
                        onClick = { csvExporter.launch("milo_export.csv") }
                    )
                    SettingsRowItem(
                        icon = Icons.Filled.DeleteForever,
                        title = "Clear All Transactions & Logs",
                        subtitle = "Permanently deletes local ledger entries",
                        onClick = { showClearDialog = true },
                        tintDestructive = true
                    )
                }
            }

            // Entitlement / Free vs Premium (honest — no fake prices!)
            item {
                SettingsCard("Subscription Architecture") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Filled.WorkspacePremium, contentDescription = null, tint = sem.caution)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(uiState.entitlement.tierLabel, style = MaterialTheme.typography.titleSmall)
                            Text(
                                uiState.entitlement.detailNote,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Reconstruction Transparency
            item {
                SettingsCard("About") {
                    SettingsRowItem(
                        icon = Icons.Filled.Info,
                        title = "Verified vs. Inferred Features",
                        subtitle = "Static APK evidence transparency & assumptions",
                        onClick = { showAboutSpecDialog = true }
                    )
                    Text(
                        "Milo v1.0 • Local-only Room storage",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item { Spacer(Modifier.height(84.dp)) }
        }
    }

    if (showTrustedAppsDialog) {
        val installedSmsApps = remember(context) {
            UpiNotificationListenerService.queryInstalledSmsPackages(context)
        }
        val defaultSmsPkg = remember(context) { UpiNotificationListenerService.getDefaultSmsPackage(context) }
        var manualPkgInput by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showTrustedAppsDialog = false },
            title = { Text("Allowed Messaging Apps") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!defaultSmsPkg.isNullOrBlank()) {
                        val label = remember(context, defaultSmsPkg) {
                            UpiNotificationListenerService.resolveAppLabel(context, defaultSmsPkg)
                        }
                        Text(
                            "Default SMS app: $label ($defaultSmsPkg) — automatically trusted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = sem.inflow
                        )
                    }
                    if (blockedAlertPackages.isNotEmpty()) {
                        Text("Recently skipped payment alert apps:", style = MaterialTheme.typography.labelLarge)
                        blockedAlertPackages.forEach { pkg ->
                            val label = remember(context, pkg) { UpiNotificationListenerService.resolveAppLabel(context, pkg) }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.bodySmall)
                                    Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton(onClick = { viewModel.addCustomTrustedPackage(pkg, label) }) {
                                    Text("Allow")
                                }
                            }
                        }
                    }
                    if (installedSmsApps.isNotEmpty()) {
                        Text("Installed SMS apps:", style = MaterialTheme.typography.labelLarge)
                        installedSmsApps.forEach { (pkg, label) ->
                            val isDefault = pkg == defaultSmsPkg
                            val isTrusted = isDefault || pkg in prefs.customTrustedPackages
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(label, style = MaterialTheme.typography.bodySmall)
                                    Text(pkg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isDefault) {
                                    Text("Default", style = MaterialTheme.typography.labelSmall, color = sem.inflow)
                                } else {
                                    Switch(
                                        checked = isTrusted,
                                        onCheckedChange = { checked ->
                                            if (checked) viewModel.addCustomTrustedPackage(pkg, label)
                                            else viewModel.removeCustomTrustedPackage(pkg)
                                        }
                                    )
                                }
                            }
                        }
                    }
                    if (prefs.customTrustedPackages.isNotEmpty()) {
                        Text("Custom trusted packages:", style = MaterialTheme.typography.labelLarge)
                        prefs.customTrustedPackages.forEach { pkg ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(pkg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                TextButton(onClick = { viewModel.removeCustomTrustedPackage(pkg) }) {
                                    Text("Remove", color = sem.outflow)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = manualPkgInput,
                        onValueChange = { manualPkgInput = it },
                        label = { Text("Add custom package ID (optional)") },
                        placeholder = { Text("com.example.smsapp") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (manualPkgInput.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.addCustomTrustedPackage(manualPkgInput.trim())
                                manualPkgInput = ""
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Add Package")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTrustedAppsDialog = false }) { Text("Done") }
            }
        )
    }

    if (showAppIconDialog) {
        val activeIcon = AppIconOption.fromId(prefs.appIconId)
        AlertDialog(
            onDismissRequest = { showAppIconDialog = false },
            title = { Text("Choose App Icon") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Some launchers take a few seconds to refresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AppIconOption.entries.chunked(4).forEach { rowIcons ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowIcons.forEach { option ->
                                val selected = option == activeIcon
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            if (!selected) viewModel.selectAppIcon(option)
                                            showAppIconDialog = false
                                        }
                                        .padding(vertical = 2.dp)
                                        .testTag("app_icon_${option.id}"),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .aspectRatio(1f)
                                            .then(
                                                if (selected) {
                                                    Modifier.border(
                                                        width = 2.5.dp,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        shape = RoundedCornerShape(14.dp)
                                                    )
                                                } else {
                                                    Modifier.border(
                                                        width = 1.dp,
                                                        color = LocalFinanceColors.current.cardBorder,
                                                        shape = RoundedCornerShape(14.dp)
                                                    )
                                                }
                                            )
                                            .padding(3.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Image(
                                            painter = painterResource(option.previewResId),
                                            contentDescription = "${option.label} app icon",
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .clip(RoundedCornerShape(11.dp))
                                        )
                                        if (selected) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .padding(1.dp)
                                                    .size(18.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Icon(
                                                    Icons.Filled.Check,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.size(12.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAppIconDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPinDialog) {
        var pin by remember { mutableStateOf("") }
        var pinErr by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Set 4-Digit App Lock PIN") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pin,
                        onValueChange = { pin = it.filter { ch -> ch.isDigit() }.take(4); pinErr = null },
                        label = { Text("4-digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pinErr != null) {
                        Text(pinErr!!, style = MaterialTheme.typography.bodySmall, color = sem.outflow)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (pin.length != 4) {
                        pinErr = "Enter exactly 4 digits."
                        return@Button
                    }
                    viewModel.enablePinLock(pin)
                    showPinDialog = false
                }) { Text("Enable PIN") }
            },
            dismissButton = { TextButton(onClick = { showPinDialog = false }) { Text("Cancel") } }
        )
    }

    if (showClearDialog) {
        AlertDialog(
            onDismissRequest = { showClearDialog = false },
            title = { Text("Clear all transactions?") },
            text = { Text("This deletes every transaction and intake log from local Room storage. Consider exporting CSV first.") },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.clearAllTransactions()
                        showClearDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = sem.outflow)
                ) { Text("Clear All") }
            },
            dismissButton = { TextButton(onClick = { showClearDialog = false }) { Text("Cancel") } }
        )
    }

    if (showAboutSpecDialog) {
        AlertDialog(
            onDismissRequest = { showAboutSpecDialog = false },
            title = { Text("Verified vs. Inferred Map") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Verified in APK: transaction grammar (counterparty, amount, nullable date, direction, status, category), UPI NotificationListenerService, ML Kit OCR for receipts/PDFs, SpeechRecognizer voice entry, Budget/Split/Voice widgets, Spend-by-Card screen, Tax month selector, billing/app-lock indicators.", style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(4.dp))
                    Text("Inferred / Proposed: exact layouts & theme palette, category budget caps & alert thresholds, split calculator workflow, PIN unlock implementation, CSV export, and Play Billing products/prices (intentionally omitted until configured).", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { showAboutSpecDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, LocalFinanceColors.current.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tintDestructive: Boolean = false
) {
    val sem = LocalFinanceColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (tintDestructive) sem.outflow else MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (tintDestructive) sem.outflow else MaterialTheme.colorScheme.onSurface
            )
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ReportToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
