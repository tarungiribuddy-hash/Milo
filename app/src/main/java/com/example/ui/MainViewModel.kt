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
import com.example.integrations.ocr.OcrResult
import com.example.integrations.ocr.OcrService
import com.example.integrations.upi.UpiNotificationListenerService
import com.example.integrations.voice.VoiceCaptureManager
import com.example.integrations.voice.VoiceUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    private val _alertDuplicateWarning = MutableStateFlow<String?>(null)
    private val _bannerMessage = MutableStateFlow<String?>(null)
    private val _isLocked = MutableStateFlow(false)
    private var lockInitialized = false

    private val transientFlow = combine(
        _ocrInProgress,
        _ocrError,
        _activeOcrResult,
        _activeVoiceCandidate,
        _activeAlertCandidate
    ) { ocrBusy, ocrErr, ocrRes, voiceCand, alertCand ->
        TransientIntake(ocrBusy, ocrErr, ocrRes, voiceCand, alertCand)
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

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            repository.allTransactions,
            repository.allAccounts,
            repository.allBudgets,
            repository.allSplits,
            repository.allIntakeRecords
        ) { txns, accounts, budgets, splits, intake ->
            DataBundle(txns, accounts, budgets, splits, intake)
        },
        prefsManager.preferencesFlow,
        transientFlow,
        metaFlow
    ) { data, prefs, transient, meta ->
        if (!lockInitialized) {
            lockInitialized = true
            if (prefs.appLockEnabled && prefs.hasPinSet) {
                _isLocked.value = true
            }
        }
        val prevYm = MoneyUtils.shiftYearMonth(meta.yearMonth, -1)
        MainUiState(
            selectedYearMonth = meta.yearMonth,
            transactions = data.txns,
            committedTransactions = data.txns.filter { !it.isDraft },
            draftTransactions = data.txns.filter { it.isDraft },
            accounts = data.accounts,
            budgets = data.budgets,
            splits = data.splits,
            intakeRecords = data.intake,
            summary = FinanceCalculator.summarize(data.txns, meta.yearMonth, prefs.currency.code),
            previousMonthSummary = FinanceCalculator.summarize(data.txns, prevYm, prefs.currency.code),
            preferences = prefs,
            entitlement = container.entitlementService.currentStatus(),
            upiListenerEnabled = meta.upiOn,
            ocrInProgress = transient.ocrBusy,
            ocrError = transient.ocrErr,
            activeOcrResult = transient.ocrRes,
            activeVoiceCandidate = transient.voiceCand,
            activeAlertCandidate = transient.alertCand,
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
        val candidate = TransactionParser.parseUpiOrAlertText(
            rawText = rawText,
            source = source,
            notificationTimestampMillis = null // Don't fabricate timestamp for pasted alert unless stated
        )
        _activeAlertCandidate.value = candidate
        _alertDuplicateWarning.value = null
    }

    fun ingestAlertAsDraft(rawText: String, source: TransactionSource = TransactionSource.TEXT_PASTE) {
        if (rawText.isBlank()) return
        viewModelScope.launch {
            val prefs = uiState.value.preferences
            val cleaned = com.example.domain.parser.DuplicateDetector.stripCarrierPrefix(rawText)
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

    private data class TransientIntake(
        val ocrBusy: Boolean,
        val ocrErr: String?,
        val ocrRes: OcrResult?,
        val voiceCand: ParsedCandidate?,
        val alertCand: ParsedCandidate?
    )

    private data class MetaFlags(
        val yearMonth: String,
        val upiOn: Boolean,
        val dupWarn: String?,
        val banner: String?,
        val locked: Boolean
    )
}
