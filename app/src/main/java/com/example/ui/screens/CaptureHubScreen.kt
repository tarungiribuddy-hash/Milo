package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.TransactionEntity
import com.example.domain.model.ParsedCandidate
import com.example.domain.money.MoneyUtils
import com.example.integrations.ai.AiAlertUiState
import com.example.integrations.upi.UpiNotificationListenerService
import com.example.integrations.voice.VoiceUiState
import com.example.ui.MainUiState
import com.example.ui.MainViewModel
import com.example.ui.components.ConfidenceBadge
import com.example.ui.components.TransactionRow
import com.example.ui.theme.LocalFinanceColors

@Composable
fun CaptureHubScreen(
    uiState: MainUiState,
    viewModel: MainViewModel,
    initialTab: Int = 0,
    onBack: () -> Unit,
    onSelectTransaction: (TransactionEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sem = LocalFinanceColors.current
    val currency = uiState.preferences.currency.code
    var selectedTab by remember(initialTab) { mutableIntStateOf(initialTab) }
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val gmailSyncState by viewModel.gmailSyncState.collectAsStateWithLifecycle()
    val startGmailSync = rememberGmailSyncStarter(viewModel)
    val blockedApps by UpiNotificationListenerService.recentBlockedAlertPackages.collectAsStateWithLifecycle()

    var voiceTextInput by remember { mutableStateOf("") }
    var alertTextInput by remember { mutableStateOf("") }
    var showPrivacyDialog by remember { mutableStateOf(false) }

    val micPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startVoiceListening()
    }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) viewModel.scanImageUri(uri)
    }

    // Zero-permission SAF PDF picker
    val pdfPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.scanPdfUri(uri)
    }

    LaunchedEffect(voiceState) {
        val current = voiceState
        if (current is VoiceUiState.Result) {
            voiceTextInput = current.transcript
            viewModel.parseVoicePhrase(current.transcript)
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("capture_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Column {
                        Text("Smart Capture", style = MaterialTheme.typography.headlineMedium)
                        Text(
                            "On-device voice, OCR, UPI alerts & review inbox",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val tabs = listOf(
                        "Voice",
                        "Scan OCR",
                        "UPI Alerts",
                        "Gmail",
                        "Inbox (${uiState.draftTransactions.size})"
                    )
                    items(tabs.size) { idx ->
                        FilterChip(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            label = { Text(tabs[idx]) },
                            modifier = Modifier.testTag("capture_tab_$idx")
                        )
                    }
                }
            }

            when (selectedTab) {
                // VOICE ENTRY
                0 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val isListening = voiceState is VoiceUiState.Listening
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .clip(CircleShape)
                                        .background(if (isListening) sem.outflowContainer else sem.inflowContainer)
                                        .clickable {
                                            if (isListening) {
                                                viewModel.stopVoiceListening()
                                            } else {
                                                val hasPerm = ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.RECORD_AUDIO
                                                ) == PackageManager.PERMISSION_GRANTED
                                                if (hasPerm) viewModel.startVoiceListening()
                                                else micPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                            }
                                        }
                                        .testTag("voice_mic_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isListening) Icons.Filled.Stop else Icons.Filled.Mic,
                                        contentDescription = if (isListening) "Stop listening" else "Start voice capture",
                                        tint = if (isListening) sem.outflow else sem.inflow,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                Text(
                                    text = when (val st = voiceState) {
                                        VoiceUiState.Idle -> "Tap microphone or type a phrase"
                                        is VoiceUiState.Listening -> st.partialText.ifBlank { "Listening..." }
                                        is VoiceUiState.Result -> "Heard: \"${st.transcript}\""
                                        is VoiceUiState.Error -> st.message
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (voiceState is VoiceUiState.Error) sem.outflow else MaterialTheme.colorScheme.onSurface
                                )

                                OutlinedTextField(
                                    value = voiceTextInput,
                                    onValueChange = { voiceTextInput = it },
                                    label = { Text("Try: \"200 on coffee\" or \"received 2000 from Rahul\"") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("voice_phrase_input")
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            voiceTextInput = "200 on coffee"
                                            viewModel.parseVoicePhrase("200 on coffee")
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Sample phrase") }
                                    Button(
                                        onClick = { viewModel.parseVoicePhrase(voiceTextInput) },
                                        enabled = voiceTextInput.isNotBlank(),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("voice_parse_button")
                                    ) { Text("Parse Draft") }
                                }
                            }
                        }
                    }

                    val candidate = uiState.activeVoiceCandidate
                    if (candidate != null) {
                        item {
                            ParsedPreviewCard(
                                candidate = candidate,
                                currencyCode = currency,
                                onSave = { amount, counterparty, asDraft ->
                                    viewModel.commitCandidate(
                                        candidate = candidate,
                                        asDraft = asDraft,
                                        counterparty = counterparty,
                                        amountMinorUnits = amount,
                                        dateMillis = candidate.dateMillis, // Keep null if unstated!
                                        category = candidate.category,
                                        accountId = null,
                                        notes = candidate.notes
                                    )
                                    viewModel.clearVoiceCandidate()
                                    voiceTextInput = ""
                                },
                                onDiscard = { viewModel.clearVoiceCandidate() }
                            )
                        }
                    }
                }

                // OCR RECEIPT / SCREENSHOT / PDF
                1 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, sem.cardBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(18.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.img_ocr_scan_guide),
                                    contentDescription = "Receipt OCR scan guide",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth(0.75f)
                                        .height(130.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                )
                                Text("On-Device ML Kit OCR", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Pick a receipt, payment screenshot, or PDF using Android's zero-permission pickers. Extracted text stays on your device.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Button(
                                        onClick = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("ocr_pick_image_button")
                                    ) {
                                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Image")
                                    }
                                    OutlinedButton(
                                        onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("ocr_pick_pdf_button")
                                    ) {
                                        Icon(Icons.Filled.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("PDF")
                                    }
                                }
                                if (uiState.ocrInProgress) {
                                    CircularProgressIndicator(modifier = Modifier.padding(8.dp))
                                }
                                if (uiState.ocrError != null) {
                                    Text(uiState.ocrError, style = MaterialTheme.typography.bodySmall, color = sem.outflow)
                                }
                            }
                        }
                    }

                    val ocrRes = uiState.activeOcrResult
                    if (ocrRes != null) {
                        item {
                            ParsedPreviewCard(
                                candidate = ocrRes.candidate,
                                currencyCode = currency,
                                fileLabel = "${ocrRes.fileName} (${ocrRes.pageCount} page${if (ocrRes.pageCount > 1) "s" else ""})",
                                onSave = { amount, counterparty, asDraft ->
                                    viewModel.commitCandidate(
                                        candidate = ocrRes.candidate,
                                        asDraft = asDraft,
                                        counterparty = counterparty,
                                        amountMinorUnits = amount,
                                        dateMillis = ocrRes.candidate.dateMillis,
                                        category = ocrRes.candidate.category,
                                        accountId = null,
                                        notes = ocrRes.candidate.notes
                                    )
                                    viewModel.clearOcrState()
                                },
                                onDiscard = { viewModel.clearOcrState() }
                            )
                        }
                    }
                }

                // UPI ALERTS & TEXT PARSER
                2 -> {
                    item {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (uiState.upiListenerEnabled) sem.inflowContainer else sem.cautionContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        Icons.Filled.NotificationsActive,
                                        contentDescription = null,
                                        tint = if (uiState.upiListenerEnabled) sem.inflow else sem.caution
                                    )
                                    Text(
                                        if (uiState.upiListenerEnabled) "UPI Notification Access Active" else "Notification Access Off",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = if (uiState.upiListenerEnabled) sem.onInflowContainer else sem.onCautionContainer
                                    )
                                }
                                val defaultSmsPkg = remember(context) { UpiNotificationListenerService.getDefaultSmsPackage(context) }
                                val defaultSmsLabel = remember(context, defaultSmsPkg) {
                                    defaultSmsPkg?.let { UpiNotificationListenerService.resolveAppLabel(context, it) }
                                }
                                Text(
                                    buildString {
                                        append("Uses Android NotificationListenerService locally on-device.")
                                        if (!defaultSmsLabel.isNullOrBlank()) {
                                            append(" Default SMS app ($defaultSmsLabel) is trusted automatically.")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.upiListenerEnabled) sem.onInflowContainer else sem.onCautionContainer
                                )
                                Button(
                                    onClick = { showPrivacyDialog = true },
                                    modifier = Modifier.testTag("upi_open_settings_button")
                                ) {
                                    Text(if (uiState.upiListenerEnabled) "Manage Access" else "Review Privacy & Enable")
                                }
                            }
                        }
                    }

                    if (uiState.preferences.restrictNotificationsToTrustedApps && blockedApps.isNotEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = sem.cautionContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text(
                                        "Custom SMS / Alert App Skipped",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = sem.onCautionContainer
                                    )
                                    Text(
                                        "A payment notification arrived from a messaging app that isn't trusted yet. Tap Allow if you built or trust it:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = sem.onCautionContainer
                                    )
                                    blockedApps.forEach { pkg ->
                                        val label = remember(context, pkg) { UpiNotificationListenerService.resolveAppLabel(context, pkg) }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(label, style = MaterialTheme.typography.bodyMedium, color = sem.onCautionContainer)
                                                Text(pkg, style = MaterialTheme.typography.labelSmall, color = sem.onCautionContainer.copy(alpha = 0.8f))
                                            }
                                            Button(onClick = { viewModel.addCustomTrustedPackage(pkg, label) }) {
                                                Text("Allow")
                                            }
                                        }
                                    }
                                }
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
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Paste or Test SMS & Alert", style = MaterialTheme.typography.titleMedium)
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (uiState.preferences.aiSmsParserEnabled) {
                                            sem.inflowContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceVariant
                                        }
                                    ) {
                                        Text(
                                            text = if (uiState.preferences.aiSmsParserEnabled) "AI Smart Filter On" else "Offline Rules",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (uiState.preferences.aiSmsParserEnabled) {
                                                sem.onInflowContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                                OutlinedTextField(
                                    value = alertTextInput,
                                    onValueChange = { alertTextInput = it },
                                    label = { Text("Paste bank card, SMS, UPI alert, or suspected spam") },
                                    minLines = 3,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("alert_paste_input")
                                )
                                var selectedPresetLabel by remember { mutableStateOf<String?>(null) }
                                Text(
                                    "Quick Test Presets",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val presets = remember {
                                    listOf(
                                        Triple(
                                            "HDFC UPI",
                                            "Sent Rs.117.00\nFrom HDFC Bank A/C *6479\nTo Zepto\nOn 24/12/26\nRef 672410233597\nNot You?\nCall 18002586161/SMS BLOCK UPI to 7308080808",
                                            "preset_hdfc_upi"
                                        ),
                                        Triple(
                                            "ICICI Card",
                                            "INR 733.00 spent using ICICI Bank Card XX2006 on 25-Dec-26 on AMAZON PAY IN E. Avl Limit: INR 1,06,405.00. If not you, call 1800 2662/SMS BLOCK 2006 to 9215676766.",
                                            "preset_icici_card"
                                        ),
                                        Triple(
                                            "SBI UPI",
                                            "Dear UPI user A/C X2414 debited by 6610.62 on date 24Dec26 trf to Agodacom Refno 008882553246 If not u? call-1800111109 for other services-18001234-SBI",
                                            "preset_sbi_upi"
                                        ),
                                        Triple(
                                            "Credit VPA",
                                            "Credit Alert!\nRs.10.00 credited to HDFC Bank A/c XX6479 on 30-12-26 from VPA *ha95@okaxis (UPI 291501650112)",
                                            "preset_credit_vpa"
                                        ),
                                        Triple(
                                            "HDFC Card",
                                            "Rs.2000 spent on HDFC Bank Card x3386 at SLN FUELS on 2024-07-15:14:36:45.Not U? To Block & Reissue Call 18002586161/SMS BLOCK CC 3386 to 7308080808",
                                            "preset_hdfc_card"
                                        ),
                                        Triple(
                                            "Short Date UPI",
                                            "Amt Sent Rs.100.00\nFrom HDFC Bank A/C *6479\nTo SAVAD P K\nOn 16-07\nRef 419890103654\nNot You? Call 18002586161/SMS BLOCK UPI to 7308080808",
                                            "preset_hdfc_short_date"
                                        ),
                                        Triple(
                                            "Reward Pay",
                                            "Good news! You've earned a reward. Your payment of ₹363.72 for your purchase on BookMyShow was successfully completed. Click here to claim your reward",
                                            "preset_reward_pay"
                                        ),
                                        Triple(
                                            "Bank OTP",
                                            "OTP is 596423 for txn of INR 1230.75 at LINK-COM* O on HDFC Bank card ending 3386. Valid till  09:08. Do not share OTP for security reasons",
                                            "preset_bank_otp"
                                        ),
                                        Triple(
                                            "Mandate Cancel",
                                            "Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00 from A/c No.XXXXXX2414. UMN:d3e6701c41ae44d9b7dad486be76d01f@axisb -SBI",
                                            "preset_mandate_cancel"
                                        ),
                                        Triple(
                                            "HDFC Offer",
                                            "JM-HDFCBN-P — Enjoy seamless spending with HDFC Bank. FREE limit increase from Rs 80000 to Rs 96000. Tap: https://1.hdfc.bank.in/HDFCBK/s/LEv1od87",
                                            "preset_hdfc_offer"
                                        ),
                                        Triple(
                                            "Airtel Offer",
                                            "AT-650001-P — Offer for 9944XXX679 ! Recharge with Rs. 399 & get unlimited calls, Unlimited 4G + 5G data on all handsets & 100 SMS/day, for 28 days. Recharge on Airtel Thanks App with ZERO CONVENIENCE FEE i.airtel.in/AirRech",
                                            "preset_airtel_offer"
                                        ),
                                        Triple(
                                            "NEFT Deposit",
                                            "AD-HDFCBK-S — Update! INR 1,12,800.00 deposited in HDFC Bank A/c XX6479 on 01-JAN-27 for NEFT Cr-HSBC0110005-ERNST + YOUNG LLP-TARUNGIRI K R-HSBCN00123986706.Avl bal INR 1,12,840.46. Cheque deposits in A/C are subject to clearing",
                                            "preset_neft_deposit"
                                        )
                                    )
                                }
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(presets, key = { it.third }) { (label, sampleText, tag) ->
                                        FilterChip(
                                            selected = selectedPresetLabel == label,
                                            onClick = {
                                                selectedPresetLabel = label
                                                alertTextInput = sampleText
                                                if (uiState.preferences.aiSmsParserEnabled) {
                                                    viewModel.analyzeAlertWithAi(sampleText, ingestIfTransaction = false)
                                                } else {
                                                    viewModel.parseAlertText(sampleText)
                                                }
                                            },
                                            label = { Text(label, maxLines = 1) },
                                            modifier = Modifier.testTag(tag)
                                        )
                                    }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    if (uiState.preferences.aiSmsParserEnabled) {
                                        OutlinedButton(
                                            onClick = { viewModel.analyzeAlertWithAi(alertTextInput, ingestIfTransaction = false) },
                                            enabled = alertTextInput.isNotBlank() && uiState.aiAlertState !is AiAlertUiState.Loading,
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("alert_ai_preview_button")
                                        ) {
                                            Text("Preview (AI)", maxLines = 1)
                                        }
                                    }
                                    Button(
                                        onClick = { viewModel.ingestAlertAsDraft(alertTextInput) },
                                        enabled = alertTextInput.isNotBlank() && uiState.aiAlertState !is AiAlertUiState.Loading,
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("alert_ingest_button")
                                    ) {
                                        Text(
                                            when {
                                                uiState.preferences.aiSmsParserEnabled && uiState.preferences.autoSaveHighConfidenceUpi -> "Verify & Add"
                                                uiState.preferences.aiSmsParserEnabled -> "Verify & Queue"
                                                uiState.preferences.autoSaveHighConfidenceUpi -> "Parse & Add"
                                                else -> "Parse & Queue"
                                            },
                                            maxLines = 1
                                        )
                                    }
                                }

                                when (val aiState = uiState.aiAlertState) {
                                    AiAlertUiState.Idle -> Unit
                                    AiAlertUiState.Loading -> {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(top = 4.dp)
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text(
                                                "Analyzing message with Gemini AI...",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    is AiAlertUiState.Success -> {
                                        val isTxn = aiState.analysis.classification.isTransaction
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = if (isTxn) sem.inflowContainer else sem.outflowContainer,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("ai_verdict_card")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                Text(
                                                    text = if (isTxn) {
                                                        "AI Verified: ${aiState.analysis.classification.label}"
                                                    } else {
                                                        "Blocked by AI: ${aiState.analysis.classification.label}"
                                                    },
                                                    style = MaterialTheme.typography.labelLarge,
                                                    color = if (isTxn) sem.onInflowContainer else sem.onOutflowContainer
                                                )
                                                Text(
                                                    text = aiState.analysis.reason,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = if (isTxn) sem.onInflowContainer else sem.onOutflowContainer
                                                )
                                            }
                                        }
                                    }
                                    is AiAlertUiState.Error -> {
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = sem.outflowContainer,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .testTag("ai_error_card")
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(12.dp),
                                                verticalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Text(
                                                    text = aiState.message,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = sem.onOutflowContainer
                                                )
                                                OutlinedButton(
                                                    onClick = { viewModel.ingestAlertOfflineRulesOnly(alertTextInput) },
                                                    enabled = alertTextInput.isNotBlank()
                                                ) {
                                                    Text("Use Offline Rule Parser")
                                                }
                                            }
                                        }
                                    }
                                }

                                if (uiState.alertDuplicateWarning != null) {
                                    Text(uiState.alertDuplicateWarning, style = MaterialTheme.typography.bodySmall, color = sem.caution)
                                }
                            }
                        }
                    }

                    val alertCand = uiState.activeAlertCandidate
                    if (alertCand != null) {
                        item {
                            ParsedPreviewCard(
                                candidate = alertCand,
                                currencyCode = currency,
                                onSave = { amount, counterparty, asDraft ->
                                    viewModel.commitCandidate(
                                        candidate = alertCand,
                                        asDraft = asDraft,
                                        counterparty = counterparty,
                                        amountMinorUnits = amount,
                                        dateMillis = alertCand.dateMillis,
                                        category = alertCand.category,
                                        accountId = null,
                                        notes = alertCand.notes
                                    )
                                    viewModel.clearAlertCandidate()
                                    alertTextInput = ""
                                },
                                onDiscard = { viewModel.clearAlertCandidate() }
                            )
                        }
                    }
                }

                // GMAIL TRANSACTION IMPORT
                3 -> {
                    gmailCaptureSection(
                        uiState = uiState,
                        syncState = gmailSyncState,
                        currencyCode = currency,
                        onStartSync = startGmailSync,
                        onSelectDaysBack = { viewModel.setGmailSyncDaysBack(it) },
                        onToggleAutoSyncOnOpen = { viewModel.setGmailAutoSyncOnOpen(it) },
                        onDisconnect = { viewModel.disconnectGmail() },
                        onSelectTransaction = onSelectTransaction
                    )
                }

                // REVIEW INBOX
                4 -> {
                    if (uiState.draftTransactions.isEmpty()) {
                        item {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Review inbox is clear", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "SMS and UPI alerts save straight to Ledger automatically when auto-add is enabled. Tap any entry in Home or Ledger to edit or delete it.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        items(uiState.draftTransactions, key = { it.id }) { draft ->
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                TransactionRow(
                                    transaction = draft,
                                    currencyCode = currency,
                                    onClick = { onSelectTransaction(draft) }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { viewModel.deleteTransaction(draft.id) },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Dismiss") }
                                    Button(
                                        onClick = { viewModel.approveDraft(draft) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Approve")
                                    }
                                }
                            }
                        }
                    }

                    if (uiState.intakeRecords.isNotEmpty()) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Intake Log (${uiState.intakeRecords.size})", style = MaterialTheme.typography.titleMedium)
                                TextButton(onClick = { viewModel.clearIntakeRecords() }) { Text("Clear all") }
                            }
                        }
                        items(uiState.intakeRecords, key = { it.id }) { rec ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, sem.cardBorder),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text("${rec.sourceType.shortLabel} • ${rec.reviewState.label}", style = MaterialTheme.typography.labelLarge)
                                        if (!rec.fileName.isNullOrBlank()) {
                                            Text(
                                                "App: ${rec.fileName}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        if (rec.parsedCounterparty?.startsWith("Filtered (") == true) {
                                            Text(
                                                rec.parsedCounterparty,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = sem.outflow
                                            )
                                        }
                                        Text(rec.rawText.take(120), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { viewModel.deleteIntakeRecord(rec.id) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete intake record", tint = sem.outflow)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(60.dp)) }
        }
    }

    if (showPrivacyDialog) {
        AlertDialog(
            onDismissRequest = { showPrivacyDialog = false },
            title = { Text("Notification Access Disclosure") },
            text = {
                Text(
                    "Android notification access lets Milo see notification text from other apps so it can detect payment alerts locally. Nothing is uploaded to external servers. You can revoke access anytime in Android Settings."
                )
            },
            confirmButton = {
                Button(onClick = {
                    viewModel.setUpiPrivacyAcknowledged(true)
                    showPrivacyDialog = false
                    context.startActivity(UpiNotificationListenerService.createSettingsIntent())
                }) { Text("Open Settings") }
            },
            dismissButton = {
                TextButton(onClick = { showPrivacyDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ParsedPreviewCard(
    candidate: ParsedCandidate,
    currencyCode: String,
    fileLabel: String? = null,
    onSave: (amountMinorUnits: Long, counterparty: String, asDraft: Boolean) -> Unit,
    onDiscard: () -> Unit
) {
    val sem = LocalFinanceColors.current
    var selectedAmount by remember(candidate) { mutableStateOf(candidate.amountMinorUnits ?: 0L) }
    var counterpartyEdit by remember(candidate) { mutableStateOf(candidate.counterparty) }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Parsed Preview", style = MaterialTheme.typography.titleMedium)
                ConfidenceBadge(candidate.confidence)
            }
            if (fileLabel != null) {
                Text(fileLabel, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(
                "Type: ${candidate.direction.label} (${candidate.kind.label}) • Status: ${candidate.status.label} • Category: ${candidate.category}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "Date: ${MoneyUtils.formatDateLabel(candidate.dateMillis)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (candidate.dateMillis == null) sem.caution else MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = counterpartyEdit,
                onValueChange = { counterpartyEdit = it },
                label = { Text("Counterparty") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            if (candidate.candidateAmountsMinorUnits.isNotEmpty()) {
                Text("Detected Amount(s) — tap to choose:", style = MaterialTheme.typography.labelMedium)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(candidate.candidateAmountsMinorUnits) { amt ->
                        val labelSuffix = candidate.amountLabels[amt]?.let { " ($it)" }.orEmpty()
                        FilterChip(
                            selected = selectedAmount == amt,
                            onClick = { selectedAmount = amt },
                            label = { Text("${MoneyUtils.format(amt, currencyCode)}$labelSuffix") }
                        )
                    }
                }
            } else {
                Text("No amount detected automatically. Edit raw text or add manually.", style = MaterialTheme.typography.bodySmall, color = sem.outflow)
            }

            if (candidate.rawText.isNotBlank()) {
                Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        candidate.rawText.take(280),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = onDiscard) { Text("Discard") }
                OutlinedButton(
                    onClick = { onSave(selectedAmount, counterpartyEdit, true) },
                    enabled = selectedAmount > 0L,
                    modifier = Modifier.weight(1f)
                ) { Text("Save Draft") }
                Button(
                    onClick = { onSave(selectedAmount, counterpartyEdit, false) },
                    enabled = selectedAmount > 0L,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("parsed_commit_button")
                ) { Text("Commit") }
            }
        }
    }
}
