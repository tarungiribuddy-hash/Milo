package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.AboutMoneyApp
import com.example.data.local.AccountEntity
import com.example.data.local.AppPreferences
import com.example.data.local.BudgetEntity
import com.example.data.local.IntakeRecordEntity
import com.example.data.local.SplitEntity
import com.example.data.local.TransactionEntity
import com.example.data.repository.IntakeOutcome
import com.example.domain.calc.AccountingSummary
import com.example.domain.calc.FinanceCalculator
import com.example.domain.entitlement.EntitlementStatus
import com.example.domain.model.CurrencyOption
import com.example.domain.model.ParsedCandidate
import com.example.domain.model.ThemeMode
import com.example.domain.model.TransactionSource
import com.example.domain.money.MoneyUtils
import com.example.domain.parser.TransactionParser
import android.util.Log
import com.example.integrations.ai.AiAlertAnalysis
import com.example.integrations.ai.AiAlertUiState
import com.example.integrations.ai.GeminiAlertParser
import com.example.integrations.gmail.GmailApiClient
import com.example.integrations.gmail.GmailApiException
import com.example.integrations.gmail.GmailSyncCoordinator
import com.example.integrations.gmail.GmailSyncScheduler
import com.example.integrations.gmail.GmailSyncUiState
import com.example.integrations.ocr.OcrResult
import com.example.integrations.ocr.OcrService
import com.example.integrations.upi.UpiNotificationListenerService
import com.example.integrations.voice.VoiceCaptureManager
import com.example.integrations.voice.VoiceUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class MainUiState(
    val selectedYearMonth: String = MoneyUtils.currentYearMonth(),
    val transactions: List<TransactionEntity> = emptyList(),
    val committedTransactions: List<TransactionEntity> = emptyList(),
    val draftTransactions: List<TransactionEntity> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    val budgets: List<BudgetEntity> = emptyList(),
    val splits: List<SplitEntity> = emptyList(),
    val intakeRecords: List<IntakeRecordEntity> = emptyList(),
    val summary: AccountingSummary = AccountingSummary(),
    val previousMonthSummary: AccountingSummary = AccountingSummary(),
    val preferences: AppPreferences = AppPreferences(),
    val entitlement: EntitlementStatus = EntitlementStatus(),
    val upiListenerEnabled: Boolean = false,
    val ocrInProgress: Boolean = false,
    val ocrError: String? = null,
    val activeOcrResult: OcrResult? = null,
    val activeVoiceCandidate: ParsedCandidate? = null,
    val activeAlertCandidate: ParsedCandidate? = null,
    val aiAlertState: AiAlertUiState = AiAlertUiState.Idle,
    val alertDuplicateWarning: String? = null,
    val statusBannerMessage: String? = null,
    val isLocked: Boolean = false
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as AboutMoneyApp).container
    private val repository = container.repository
    private val prefsManager = container.preferencesManager

    val voiceManager = VoiceCaptureManager(application.applicationContext)
    val voiceState: StateFlow<VoiceUiState> = voiceManager.state

    private val _selectedYearMonth = MutableStateFlow(MoneyUtils.currentYearMonth())
    private val _upiEnabled = MutableStateFlow(UpiNotificationListenerService.isEnabledNotificationListener(application))
    private val _ocrInProgress = MutableStateFlow(false)
    private val _ocrError = MutableStateFlow<String?>(null)
    private val _activeOcrResult = MutableStateFlow<OcrResult?>(null)
    private val _activeVoiceCandidate = MutableStateFlow<ParsedCandidate?>(null)
    private val _activeAlertCandidate = MutableStateFlow<ParsedCandidate?>(null)
    private val _aiAlertState = MutableStateFlow<AiAlertUiState>(AiAlertUiState.Idle)
    private val _alertDuplicateWarning = MutableStateFlow<String?>(null)
    private val _bannerMessage = MutableStateFlow<String?>(null)
    private val _isLocked = MutableStateFlow(false)
    private val _gmailSyncState = MutableStateFlow<GmailSyncUiState>(GmailSyncUiState.Idle)
    val gmailSyncState: StateFlow<GmailSyncUiState> = _gmailSyncState
    // Short-lived OAuth access token kept strictly in memory (never written to disk or logged)
    private var cachedGmailAccessToken: String? = null
    private var lockInitialized = false

    private val transientFlow = combine(
        _ocrInProgress,
        _ocrError,
        _activeOcrResult,
        _activeVoiceCandidate,
        combine(_activeAlertCandidate, _aiAlertState) { alertCand, aiState -> alertCand to aiState }
    ) { ocrBusy, ocrErr, ocrRes, voiceCand, (alertCand, aiState) ->
        TransientIntake(ocrBusy, ocrErr, ocrRes, voiceCand, alertCand, aiState)
    }

    private val metaFlow = combine(
        _selectedYearMonth,
        _upiEnabled,
        _alertDuplicateWarning,
        _bannerMessage,
        _isLocked
    ) { ym, upiOn, dupWarn, banner, locked ->
        MetaFlags(ym, upiOn, dupWarn, banner, locked)
    }

    private val dataBundleFlow = combine(
        repository.allTransactions,
        repository.allAccounts,
        repository.allBudgets,
        repository.allSplits,
        repository.allIntakeRecords
    ) { txns, accounts, budgets, splits, intake ->
        DataBundle(txns, accounts, budgets, splits, intake)
    }.distinctUntilChanged()

    private val coreFinanceFlow = combine(
        dataBundleFlow,
        prefsManager.preferencesFlow.map { it.currency.code }.distinctUntilChanged(),
        _selectedYearMonth
    ) { data, currencyCode, ym ->
        val prevYm = MoneyUtils.shiftYearMonth(ym, -1)
        CoreFinanceSnapshot(
            data = data,
            selectedYearMonth = ym,
            committed = data.txns.filter { !it.isDraft },
            drafts = data.txns.filter { it.isDraft },
            summary = FinanceCalculator.summarize(data.txns, ym, currencyCode),
            previousMonthSummary = FinanceCalculator.summarize(data.txns, prevYm, currencyCode)
        )
    }.flowOn(Dispatchers.Default)

    val uiState: StateFlow<MainUiState> = combine(
        coreFinanceFlow,
        prefsManager.preferencesFlow.distinctUntilChanged(),
        transientFlow,
        metaFlow
    ) { finance, prefs, transient, meta ->
        if (!lockInitialized) {
            lockInitialized = true
            if (prefs.appLockEnabled && prefs.hasPinSet) {
                _isLocked.value = true
            }
        }
        MainUiState(
            selectedYearMonth = finance.selectedYearMonth,
            transactions = finance.data.txns,
            committedTransactions = finance.committed,
            draftTransactions = finance.drafts,
            accounts = finance.data.accounts,
            budgets = finance.data.budgets,
            splits = finance.data.splits,
            intakeRecords = finance.data.intake,
            summary = finance.summary,
            previousMonthSummary = finance.previousMonthSummary,
            preferences = prefs,
            entitlement = container.entitlementService.currentStatus(),
            upiListenerEnabled = meta.upiOn,
            ocrInProgress = transient.ocrBusy,
            ocrError = transient.ocrErr,
            activeOcrResult = transient.ocrRes,
            activeVoiceCandidate = transient.voiceCand,
            activeAlertCandidate = transient.alertCand,
            aiAlertState = transient.aiState,
            alertDuplicateWarning = meta.dupWarn,
            statusBannerMessage = meta.banner,
            isLocked = meta.locked && prefs.appLockEnabled
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = MainUiState()
    )

    fun refreshUpiListenerStatus() {
        _upiEnabled.value = UpiNotificationListenerService.isEnabledNotificationListener(getApplication())
    }

    fun shiftMonth(delta: Int) {
        _selectedYearMonth.value = MoneyUtils.shiftYearMonth(_selectedYearMonth.value, delta)
    }

    fun setMonth(yearMonth: String) {
        _selectedYearMonth.value = yearMonth
    }

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun saveTransaction(txn: TransactionEntity) {
        viewModelScope.launch {
            repository.saveTransaction(txn)
            _bannerMessage.value = if (txn.isDraft) "Saved as draft for review" else "Transaction saved"
        }
    }

    fun approveDraft(draft: TransactionEntity) {
        viewModelScope.launch {
            repository.approveDraft(draft)
            _bannerMessage.value = "Draft approved and added to ledger"
        }
    }

    fun deleteTransaction(id: String) {
        viewModelScope.launch {
            repository.deleteTransaction(id)
            _bannerMessage.value = "Transaction deleted"
        }
    }

    fun saveAccount(account: AccountEntity) {
        viewModelScope.launch {
            repository.saveAccount(account)
            _bannerMessage.value = "Account saved"
        }
    }

    fun deleteAccount(id: String) {
        viewModelScope.launch {
            repository.deleteAccount(id)
            _bannerMessage.value = "Account removed"
        }
    }

    fun saveBudget(budget: BudgetEntity) {
        viewModelScope.launch {
            repository.saveBudget(budget)
            _bannerMessage.value = "Budget updated"
        }
    }

    fun deleteBudget(id: String) {
        viewModelScope.launch {
            repository.deleteBudget(id)
            _bannerMessage.value = "Budget deleted"
        }
    }

    fun saveSplit(split: SplitEntity) {
        viewModelScope.launch {
            repository.saveSplit(split)
            _bannerMessage.value = "Split saved"
        }
    }

    fun deleteSplit(id: String) {
        viewModelScope.launch {
            repository.deleteSplit(id)
            _bannerMessage.value = "Split deleted"
        }
    }

    fun deleteIntakeRecord(id: String) {
        viewModelScope.launch { repository.deleteIntakeRecord(id) }
    }

    fun clearIntakeRecords() {
        viewModelScope.launch {
            repository.clearIntakeRecords()
            _bannerMessage.value = "Intake log cleared"
        }
    }

    fun clearAllTransactions() {
        viewModelScope.launch {
            repository.clearAllTransactions()
            _bannerMessage.value = "All transactions & intake logs cleared"
        }
    }

    suspend fun exportCsvContent(): String = repository.buildCsvExport()

    // --- Voice Entry ---
    fun startVoiceListening() {
        voiceManager.startListening()
    }

    fun stopVoiceListening() {
        voiceManager.stop()
    }

    fun parseVoicePhrase(phrase: String) {
        if (phrase.isBlank()) return
        _activeVoiceCandidate.value = TransactionParser.parseVoice(phrase)
    }

    fun clearVoiceCandidate() {
        _activeVoiceCandidate.value = null
        voiceManager.reset()
    }

    // --- Alert / UPI Text Parser ---
    fun parseAlertText(rawText: String, source: TransactionSource = TransactionSource.TEXT_PASTE) {
        if (rawText.isBlank()) return
        val cleaned = com.example.domain.parser.DuplicateDetector.stripCarrierPrefix(rawText)
        _aiAlertState.value = AiAlertUiState.Idle
        _alertDuplicateWarning.value = null
        if (UpiNotificationListenerService.isPromotionalSenderHeader(rawText) ||
            !UpiNotificationListenerService.looksLikeFinancialAlert(cleaned)
        ) {
            _activeAlertCandidate.value = null
            _bannerMessage.value = "Blocked by offline rules (OTP / promo / non-transaction)"
            return
        }
        val candidate = TransactionParser.parseUpiOrAlertText(
            rawText = cleaned,
            source = source,
            notificationTimestampMillis = null // Don't fabricate timestamp for pasted alert unless stated
        )
        _activeAlertCandidate.value = candidate
    }

    fun analyzeAlertWithAi(
        rawText: String,
        ingestIfTransaction: Boolean = false,
        source: TransactionSource = TransactionSource.TEXT_PASTE
    ) {
        if (rawText.isBlank()) return
        viewModelScope.launch {
            _aiAlertState.value = AiAlertUiState.Loading
            _alertDuplicateWarning.value = null
            try {
                val cleaned = com.example.domain.parser.DuplicateDetector.stripCarrierPrefix(rawText)
                val analysis: AiAlertAnalysis = GeminiAlertParser.analyzeAlert(
                    rawText = cleaned,
                    source = source,
                    notificationTimestampMillis = null,
                    sourceAppHint = "Manual Paste"
                )
                _aiAlertState.value = AiAlertUiState.Success(analysis)

                val prefs = uiState.value.preferences
                if (!analysis.classification.isTransaction || analysis.candidate == null) {
                    _activeAlertCandidate.value = null
                    repository.recordFilteredAlert(
                        rawText = cleaned,
                        classificationLabel = analysis.classification.label,
                        reason = analysis.reason,
                        fileName = "Manual Paste",
                        source = source,
                        redactSensitiveText = prefs.redactRawAlertText
                    )
                    _bannerMessage.value = "Blocked (${analysis.classification.label}): ${analysis.reason}"
                } else {
                    val candidate = analysis.candidate
                    if (ingestIfTransaction) {
                        val saveAsDraft = !prefs.autoSaveHighConfidenceUpi
                        val outcome: IntakeOutcome = repository.ingestParsedCandidate(
                            candidate = candidate,
                            currency = prefs.currency.code,
                            fileName = "Manual Paste (AI)",
                            forceDraft = saveAsDraft,
                            checkDuplicates = prefs.duplicateDetectionEnabled,
                            redactSensitiveText = prefs.redactRawAlertText,
                            overrideRefId = analysis.extractedReferenceId
                        )
                        _activeAlertCandidate.value = candidate
                        _alertDuplicateWarning.value = if (outcome.isDuplicate) {
                            "Duplicate detected — skipped adding it again."
                        } else {
                            null
                        }
                        _bannerMessage.value = when {
                            outcome.isDuplicate -> "Duplicate alert skipped"
                            outcome.draftTransaction != null && !saveAsDraft -> "AI verified & added to Ledger"
                            outcome.draftTransaction != null -> "AI verified & queued in Review Inbox"
                            else -> "Saved raw text to intake log (no amount detected)"
                        }
                    } else {
                        _activeAlertCandidate.value = candidate
                    }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI alert analysis timed out", e)
                _aiAlertState.value = AiAlertUiState.Error(
                    "AI analysis timed out. Check your connection or use Offline Rule Parse."
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AI alert analysis failed", e)
                _aiAlertState.value = AiAlertUiState.Error(
                    e.localizedMessage ?: "AI analysis failed."
                )
            }
        }
    }

    fun ingestAlertAsDraft(rawText: String, source: TransactionSource = TransactionSource.TEXT_PASTE) {
        if (rawText.isBlank()) return
        if (uiState.value.preferences.aiSmsParserEnabled) {
            analyzeAlertWithAi(rawText, ingestIfTransaction = true, source = source)
        } else {
            ingestAlertOfflineRulesOnly(rawText, source)
        }
    }

    fun ingestAlertOfflineRulesOnly(rawText: String, source: TransactionSource = TransactionSource.TEXT_PASTE) {
        if (rawText.isBlank()) return
        viewModelScope.launch {
            val prefs = uiState.value.preferences
            val cleaned = com.example.domain.parser.DuplicateDetector.stripCarrierPrefix(rawText)
            if (UpiNotificationListenerService.isPromotionalSenderHeader(rawText) ||
                !UpiNotificationListenerService.looksLikeFinancialAlert(cleaned)
            ) {
                _activeAlertCandidate.value = null
                _alertDuplicateWarning.value = null
                repository.recordFilteredAlert(
                    rawText = cleaned,
                    classificationLabel = "Filtered (Rule)",
                    reason = "Detected OTP, promotional offer, mandate notice, or non-transaction alert",
                    fileName = "Manual Paste",
                    source = source,
                    redactSensitiveText = prefs.redactRawAlertText
                )
                _bannerMessage.value = "Blocked non-transaction alert (OTP / promo / offer)"
                return@launch
            }
            val candidate = TransactionParser.parseUpiOrAlertText(cleaned, source, null)
            val saveAsDraft = !prefs.autoSaveHighConfidenceUpi
            val outcome: IntakeOutcome = repository.ingestParsedCandidate(
                candidate = candidate,
                currency = prefs.currency.code,
                fileName = "Manual Paste",
                forceDraft = saveAsDraft,
                checkDuplicates = prefs.duplicateDetectionEnabled,
                redactSensitiveText = prefs.redactRawAlertText
            )
            _activeAlertCandidate.value = candidate
            _alertDuplicateWarning.value = if (outcome.isDuplicate) {
                "Duplicate detected — skipped adding it again."
            } else {
                null
            }
            _bannerMessage.value = when {
                outcome.isDuplicate -> "Duplicate alert skipped"
                outcome.draftTransaction != null && !saveAsDraft -> "Added to Ledger — tap to edit anytime"
                outcome.draftTransaction != null -> "Added to Draft Review Inbox"
                else -> "Saved raw text to intake log (no amount detected)"
            }
        }
    }

    fun clearAlertCandidate() {
        _activeAlertCandidate.value = null
        _aiAlertState.value = AiAlertUiState.Idle
        _alertDuplicateWarning.value = null
    }

    // --- OCR Import (Image & PDF) ---
    fun scanImageUri(uri: Uri) {
        viewModelScope.launch {
            _ocrInProgress.value = true
            _ocrError.value = null
            _activeOcrResult.value = null
            runCatching { OcrService.extractFromImage(getApplication(), uri) }
                .onSuccess { result ->
                    _activeOcrResult.value = result
                    if (result.rawText.isBlank()) {
                        _ocrError.value = "No readable text found in this image. Try a sharper receipt or screenshot."
                    }
                }
                .onFailure { err ->
                    _ocrError.value = err.message ?: "Failed to read image with ML Kit OCR."
                }
            _ocrInProgress.value = false
        }
    }

    fun scanPdfUri(uri: Uri) {
        viewModelScope.launch {
            _ocrInProgress.value = true
            _ocrError.value = null
            _activeOcrResult.value = null
            runCatching { OcrService.extractFromPdf(getApplication(), uri) }
                .onSuccess { result ->
                    _activeOcrResult.value = result
                    if (result.rawText.isBlank()) {
                        _ocrError.value = "No readable text found in the first ${result.pageCount} page(s) of this PDF."
                    }
                }
                .onFailure { err ->
                    _ocrError.value = err.message ?: "Failed to render or read selected PDF."
                }
            _ocrInProgress.value = false
        }
    }

    fun clearOcrState() {
        _activeOcrResult.value = null
        _ocrError.value = null
    }

    fun commitCandidate(
        candidate: ParsedCandidate,
        asDraft: Boolean,
        counterparty: String,
        amountMinorUnits: Long,
        dateMillis: Long?,
        category: String,
        accountId: String?,
        notes: String?
    ) {
        viewModelScope.launch {
            repository.commitNewTransactionFromCandidate(
                candidate = candidate,
                currency = uiState.value.preferences.currency.code,
                asDraft = asDraft,
                counterpartyOverride = counterparty,
                amountMinorUnits = amountMinorUnits,
                dateMillis = dateMillis,
                category = category,
                accountId = accountId,
                notes = notes
            )
            _bannerMessage.value = if (asDraft) "Saved as Draft" else "Transaction saved"
        }
    }

    // --- Preferences & Security ---
    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsManager.setThemeMode(mode) }
    }

    fun setCurrency(currency: CurrencyOption) {
        viewModelScope.launch { prefsManager.setCurrency(currency) }
    }

    fun selectAppIcon(option: com.example.integrations.icons.AppIconOption) {
        viewModelScope.launch {
            prefsManager.setAppIconId(option.id)
            com.example.integrations.icons.AppIconManager.applyIcon(getApplication(), option)
            _bannerMessage.value = "App icon changed to ${option.label}"
        }
    }

    fun setUpiPrivacyAcknowledged(ack: Boolean) {
        viewModelScope.launch { prefsManager.setUpiPrivacyAcknowledged(ack) }
    }

    fun setAutoSaveHighConfidenceUpi(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setAutoSaveHighConfidenceUpi(enabled) }
    }

    fun setDuplicateDetectionEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setDuplicateDetectionEnabled(enabled) }
    }

    fun setRestrictNotificationsToTrustedApps(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setRestrictNotificationsToTrustedApps(enabled) }
    }

    fun addCustomTrustedPackage(pkg: String, appLabel: String? = null) {
        viewModelScope.launch {
            prefsManager.addCustomTrustedPackage(pkg)
            UpiNotificationListenerService.dismissBlockedAlertPackage(pkg)
            _bannerMessage.value = "Allowed alerts from ${appLabel ?: pkg}"
        }
    }

    fun removeCustomTrustedPackage(pkg: String) {
        viewModelScope.launch {
            prefsManager.removeCustomTrustedPackage(pkg)
        }
    }

    fun setRedactRawAlertText(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setRedactRawAlertText(enabled) }
    }

    fun setAiSmsParserEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setAiSmsParserEnabled(enabled) }
    }

    // --- Gmail Read-Only Transaction Sync ---
    fun setGmailSyncDaysBack(days: Int) {
        viewModelScope.launch { prefsManager.setGmailSyncDaysBack(days) }
    }

    fun setGmailAutoSyncOnOpen(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setGmailAutoSyncOnOpen(enabled) }
    }

    fun onGmailAuthStarted() {
        _gmailSyncState.value = GmailSyncUiState.Authorizing
    }

    fun onGmailAuthFailed(message: String) {
        _gmailSyncState.value = GmailSyncUiState.Error(message = message, needsReauth = true)
    }

    fun autoSyncGmailIfDue() {
        val prefs = uiState.value.preferences
        if (!prefs.gmailSyncEnabled || !prefs.gmailAutoSyncOnOpen) return
        val busy = _gmailSyncState.value is GmailSyncUiState.Authorizing ||
            _gmailSyncState.value is GmailSyncUiState.Syncing
        if (busy) return
        val elapsed = System.currentTimeMillis() - prefs.gmailLastSyncMillis
        if (elapsed < RESUME_SYNC_COOLDOWN_MS) return

        viewModelScope.launch {
            val token = cachedGmailAccessToken
                ?: GmailApiClient.trySilentAuthorize(getApplication())
                ?: return@launch
            cachedGmailAccessToken = token
            try {
                val latestPrefs = uiState.value.preferences
                val result = GmailSyncCoordinator.syncMessages(
                    accessToken = token,
                    repository = repository,
                    prefs = latestPrefs,
                    onProgress = {}
                )
                if (result.skippedBusy) return@launch
                val summary = formatGmailSummary(result)
                prefsManager.recordGmailSyncSuccess(
                    newScannedIds = result.newlyScannedIds,
                    summaryText = summary,
                    nextCursorMillis = result.nextCursorMillis
                )
                if (result.importedCount > 0) {
                    _bannerMessage.value = "Gmail imported ${result.importedCount} new transaction(s)"
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GmailApiException) {
                if (e.statusCode == 401 || e.statusCode == 403) {
                    val stale = cachedGmailAccessToken
                    cachedGmailAccessToken = null
                    GmailApiClient.clearToken(getApplication(), stale)
                }
                Log.w(TAG, "Silent resume Gmail sync failed with HTTP ${e.statusCode}")
            } catch (e: Exception) {
                Log.w(TAG, "Silent resume Gmail sync skipped", e)
            }
        }
    }

    fun syncGmailWithToken(accessToken: String) {
        if (accessToken.isBlank()) {
            onGmailAuthFailed("Google did not return a Gmail access token.")
            return
        }
        cachedGmailAccessToken = accessToken
        viewModelScope.launch {
            _gmailSyncState.value = GmailSyncUiState.Syncing("Connecting to Gmail...")
            try {
                val prefs = uiState.value.preferences
                val result = GmailSyncCoordinator.syncMessages(
                    accessToken = accessToken,
                    repository = repository,
                    prefs = prefs,
                    onProgress = { msg -> _gmailSyncState.value = GmailSyncUiState.Syncing(msg) }
                )
                if (result.skippedBusy) {
                    _gmailSyncState.value = GmailSyncUiState.Idle
                    return@launch
                }
                val summary = formatGmailSummary(result)
                prefsManager.recordGmailSyncSuccess(
                    newScannedIds = result.newlyScannedIds,
                    summaryText = summary,
                    nextCursorMillis = result.nextCursorMillis
                )
                GmailSyncScheduler.cancel(getApplication())
                _gmailSyncState.value = GmailSyncUiState.Success(
                    importedCount = result.importedCount,
                    duplicateCount = result.duplicateCount,
                    filteredCount = result.filteredCount,
                    scannedCount = result.scannedCount,
                    baselineInitialized = result.baselineInitialized
                )
                _bannerMessage.value = when {
                    result.baselineInitialized -> "Gmail ready — tracking new emails from now"
                    result.importedCount > 0 -> "Gmail imported ${result.importedCount} transaction(s)"
                    else -> summary
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GmailApiException) {
                if (e.statusCode == 401 || e.statusCode == 403) {
                    val stale = cachedGmailAccessToken
                    cachedGmailAccessToken = null
                    GmailApiClient.clearToken(getApplication(), stale)
                    _gmailSyncState.value = GmailSyncUiState.Error(
                        message = if (e.statusCode == 401) {
                            "Gmail session expired. Tap Connect & Sync to re-authorize."
                        } else {
                            "Gmail permission denied or API disabled in your Google Cloud project (${e.message})."
                        },
                        needsReauth = true
                    )
                } else {
                    _gmailSyncState.value = GmailSyncUiState.Error(
                        message = "Gmail sync failed: ${e.message}"
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Gmail sync error", e)
                _gmailSyncState.value = GmailSyncUiState.Error(
                    message = e.localizedMessage ?: "Unable to read Gmail right now."
                )
            }
        }
    }

    private fun formatGmailSummary(result: com.example.integrations.gmail.GmailSyncBatchResult): String = when {
        result.baselineInitialized -> "Ready — tracking new emails from now"
        result.scannedCount == 0 -> "No new transaction emails found"
        else -> "Imported ${result.importedCount} • ${result.duplicateCount} duplicate(s) • ${result.filteredCount} ignored"
    }

    fun disconnectGmail() {
        val token = cachedGmailAccessToken
        cachedGmailAccessToken = null
        viewModelScope.launch {
            GmailSyncScheduler.cancel(getApplication())
            GmailApiClient.clearToken(getApplication(), token)
            prefsManager.clearGmailSyncState()
            _gmailSyncState.value = GmailSyncUiState.Idle
            _bannerMessage.value = "Gmail disconnected from Milo"
        }
    }

    fun setBlockScreenshotsWhenLocked(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setBlockScreenshotsWhenLocked(enabled) }
    }

    fun setHideWidgetAmountsWhenLocked(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setHideWidgetAmountsWhenLocked(enabled)
            com.example.widgets.WidgetUpdater.refreshAll(getApplication())
        }
    }

    fun setWeeklyReportNotifEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setWeeklyReportNotifEnabled(enabled)
            val app = getApplication<Application>()
            val period = com.example.integrations.notifications.ReportPeriod.WEEK
            if (enabled) com.example.integrations.notifications.ReportNotificationHelper.schedule(app, period)
            else com.example.integrations.notifications.ReportNotificationHelper.cancel(app, period)
        }
    }

    fun setMonthEndReportNotifEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setMonthEndReportNotifEnabled(enabled)
            val app = getApplication<Application>()
            val period = com.example.integrations.notifications.ReportPeriod.MONTH
            if (enabled) com.example.integrations.notifications.ReportNotificationHelper.schedule(app, period)
            else com.example.integrations.notifications.ReportNotificationHelper.cancel(app, period)
        }
    }

    fun setYearEndReportNotifEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefsManager.setYearEndReportNotifEnabled(enabled)
            val app = getApplication<Application>()
            val period = com.example.integrations.notifications.ReportPeriod.YEAR
            if (enabled) com.example.integrations.notifications.ReportNotificationHelper.schedule(app, period)
            else com.example.integrations.notifications.ReportNotificationHelper.cancel(app, period)
        }
    }

    fun sendTestReportNotification(period: com.example.integrations.notifications.ReportPeriod) {
        viewModelScope.launch {
            val posted = com.example.integrations.notifications.ReportNotificationHelper.postReportNotification(
                getApplication(),
                period
            )
            _bannerMessage.value = if (posted) {
                "${period.titleLabel} notification sent — tap it to open Reports"
            } else {
                "Allow notification permission first to receive report alerts"
            }
        }
    }

    fun setBiometricUnlockEnabled(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setBiometricUnlockEnabled(enabled) }
    }

    fun setAutoLockOnBackground(enabled: Boolean) {
        viewModelScope.launch { prefsManager.setAutoLockOnBackground(enabled) }
    }

    fun enablePinLock(pin: String) {
        viewModelScope.launch {
            prefsManager.setPin(pin)
            com.example.widgets.WidgetUpdater.refreshAll(getApplication())
            _bannerMessage.value = "App lock PIN enabled"
        }
    }

    fun disableAppLock() {
        viewModelScope.launch {
            prefsManager.disableAppLock()
            _isLocked.value = false
            com.example.widgets.WidgetUpdater.refreshAll(getApplication())
            _bannerMessage.value = "App lock disabled"
        }
    }

    fun clearPinLock() {
        viewModelScope.launch {
            prefsManager.clearPin()
            _isLocked.value = false
            com.example.widgets.WidgetUpdater.refreshAll(getApplication())
            _bannerMessage.value = "App lock PIN removed"
        }
    }

    fun lockIfEnabled() {
        val prefs = uiState.value.preferences
        if (prefs.appLockEnabled && prefs.hasPinSet && prefs.autoLockOnBackground) {
            _isLocked.value = true
        }
    }

    fun unlockWithBiometric() {
        _isLocked.value = false
        viewModelScope.launch { prefsManager.resetFailedPinAttempts() }
    }

    fun tryUnlockWithPin(enteredPin: String): Boolean {
        val prefs = uiState.value.preferences
        if (prefsManager.isPinLockedOut(prefs)) return false
        val ok = prefsManager.verifyPin(enteredPin, prefs)
        if (ok) {
            _isLocked.value = false
            viewModelScope.launch { prefsManager.resetFailedPinAttempts() }
        } else {
            viewModelScope.launch { prefsManager.recordFailedPinAttempt(prefs.failedPinAttempts) }
        }
        return ok
    }

    override fun onCleared() {
        super.onCleared()
        voiceManager.release()
    }

    private data class DataBundle(
        val txns: List<TransactionEntity>,
        val accounts: List<AccountEntity>,
        val budgets: List<BudgetEntity>,
        val splits: List<SplitEntity>,
        val intake: List<IntakeRecordEntity>
    )

    private data class CoreFinanceSnapshot(
        val data: DataBundle,
        val selectedYearMonth: String,
        val committed: List<TransactionEntity>,
        val drafts: List<TransactionEntity>,
        val summary: AccountingSummary,
        val previousMonthSummary: AccountingSummary
    )

    private data class TransientIntake(
        val ocrBusy: Boolean,
        val ocrErr: String?,
        val ocrRes: OcrResult?,
        val voiceCand: ParsedCandidate?,
        val alertCand: ParsedCandidate?,
        val aiState: AiAlertUiState
    )

    private data class MetaFlags(
        val yearMonth: String,
        val upiOn: Boolean,
        val dupWarn: String?,
        val banner: String?,
        val locked: Boolean
    )

    private companion object {
        private const val TAG = "MainViewModel"
        private const val RESUME_SYNC_COOLDOWN_MS = 5 * 60_000L
    }
}
