package com.example.integrations.gmail

import android.util.Log
import com.example.data.local.AppPreferences
import com.example.data.repository.FinanceRepository
import com.example.domain.model.TransactionSource
import com.example.domain.parser.DuplicateDetector
import com.example.domain.parser.TransactionParser
import com.example.integrations.ai.GeminiAlertParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex

sealed interface GmailSyncUiState {
    data object Idle : GmailSyncUiState
    data object Authorizing : GmailSyncUiState
    data class Syncing(val message: String) : GmailSyncUiState
    data class Success(
        val importedCount: Int,
        val duplicateCount: Int,
        val filteredCount: Int,
        val scannedCount: Int,
        val baselineInitialized: Boolean = false
    ) : GmailSyncUiState
    data class Error(
        val message: String,
        val needsReauth: Boolean = false
    ) : GmailSyncUiState
}

data class GmailSyncBatchResult(
    val importedCount: Int,
    val duplicateCount: Int,
    val filteredCount: Int,
    val scannedCount: Int,
    val newlyScannedIds: Set<String>,
    val nextCursorMillis: Long,
    val baselineInitialized: Boolean = false,
    val skippedBusy: Boolean = false
)

/**
 * Coordinates fetching matching Gmail messages, filtering non-transaction mail,
 * running Gemini AI (with safe offline rule fallback), and committing deduplicated
 * entries with `TransactionSource.EMAIL`.
 */
object GmailSyncCoordinator {
    private const val TAG = "GmailSyncCoordinator"
    private val syncMutex = Mutex()

    suspend fun syncMessages(
        accessToken: String,
        repository: FinanceRepository,
        prefs: AppPreferences,
        onProgress: (String) -> Unit
    ): GmailSyncBatchResult {
        val syncStartedMillis = System.currentTimeMillis()
        if (!syncMutex.tryLock()) {
            return GmailSyncBatchResult(
                importedCount = 0,
                duplicateCount = 0,
                filteredCount = 0,
                scannedCount = 0,
                newlyScannedIds = emptySet(),
                nextCursorMillis = prefs.gmailLastCursorMillis,
                skippedBusy = true
            )
        }
        try {
            // Baseline "New only" mode: set watermark now without importing any old mail
            if (prefs.gmailLastCursorMillis == 0L && prefs.gmailSyncDaysBack == 0) {
                return GmailSyncBatchResult(
                    importedCount = 0,
                    duplicateCount = 0,
                    filteredCount = 0,
                    scannedCount = 0,
                    newlyScannedIds = emptySet(),
                    nextCursorMillis = syncStartedMillis,
                    baselineInitialized = true
                )
            }

            onProgress("Searching Gmail for new transaction emails...")
            val messageIds = GmailApiClient.listTransactionMessageIds(
                accessToken = accessToken,
                afterCursorMillis = prefs.gmailLastCursorMillis,
                daysBack = prefs.gmailSyncDaysBack,
                maxResults = 20
            )

            val newIds = messageIds.filter { it !in prefs.gmailImportedMessageIds }
            if (newIds.isEmpty()) {
                return GmailSyncBatchResult(
                    importedCount = 0,
                    duplicateCount = 0,
                    filteredCount = 0,
                    scannedCount = 0,
                    newlyScannedIds = emptySet(),
                    nextCursorMillis = maxOf(prefs.gmailLastCursorMillis, syncStartedMillis)
                )
            }

            var imported = 0
            var duplicates = 0
            var filtered = 0
            var maxInternalDate = prefs.gmailLastCursorMillis
            val scannedSet = mutableSetOf<String>()
            val saveAsDraft = !prefs.autoSaveHighConfidenceUpi

            newIds.forEachIndexed { idx, msgId ->
                onProgress("Checking email ${idx + 1} of ${newIds.size}...")
                val msg = GmailApiClient.fetchMessage(accessToken, msgId)
                msg.internalDateMillis?.let { ts ->
                    if (ts > maxInternalDate) maxInternalDate = ts
                }
                val compactText = GmailHtmlUtils.compactForParsing(
                    subject = msg.subject,
                    sender = msg.from,
                    plainBody = msg.bodyPlainText
                )

                // Pre-filter OTPs, promos, newsletters, and mandate cancellations before AI or DB write
                if (!GmailHtmlUtils.looksLikeTransactionEmail(msg.from, msg.subject, compactText)) {
                    filtered++
                    scannedSet.add(msgId)
                    return@forEachIndexed
                }

            val aiResult = if (prefs.aiSmsParserEnabled) {
                try {
                    GeminiAlertParser.analyzeAlert(
                        rawText = compactText,
                        source = TransactionSource.EMAIL,
                        notificationTimestampMillis = msg.internalDateMillis,
                        sourceAppHint = "Gmail (${msg.from.take(40)})"
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "AI email parse fallback to local rules for $msgId", e)
                    null
                }
            } else {
                null
            }

            if (aiResult != null) {
                if (!aiResult.classification.isTransaction || aiResult.candidate == null) {
                    filtered++
                    repository.recordFilteredAlert(
                        rawText = compactText,
                        classificationLabel = aiResult.classification.label,
                        reason = aiResult.reason,
                        fileName = "Gmail • ${msg.subject.take(36)}",
                        source = TransactionSource.EMAIL,
                        redactSensitiveText = prefs.redactRawAlertText
                    )
                    scannedSet.add(msgId)
                    return@forEachIndexed
                }

                val refId = aiResult.extractedReferenceId?.takeIf { it.isNotBlank() }
                    ?: DuplicateDetector.extractReferenceId(compactText)
                val outcome = repository.ingestParsedCandidate(
                    candidate = aiResult.candidate.copy(source = TransactionSource.EMAIL),
                    currency = prefs.currency.code,
                    fileName = "Gmail • ${msg.subject.take(36)}",
                    forceDraft = saveAsDraft,
                    checkDuplicates = prefs.duplicateDetectionEnabled,
                    redactSensitiveText = prefs.redactRawAlertText,
                    overrideRefId = refId
                )
                when {
                    outcome.isDuplicate -> duplicates++
                    outcome.draftTransaction != null -> imported++
                    else -> filtered++
                }
                scannedSet.add(msgId)
            } else {
                val parsed = TransactionParser.parseUpiOrAlertText(
                    rawText = compactText,
                    source = TransactionSource.EMAIL,
                    notificationTimestampMillis = msg.internalDateMillis
                )
                if (parsed.amountMinorUnits == null) {
                    filtered++
                    scannedSet.add(msgId)
                    return@forEachIndexed
                }
                val refId = DuplicateDetector.extractReferenceId(compactText)
                val outcome = repository.ingestParsedCandidate(
                    candidate = parsed,
                    currency = prefs.currency.code,
                    fileName = "Gmail • ${msg.subject.take(36)}",
                    forceDraft = saveAsDraft,
                    checkDuplicates = prefs.duplicateDetectionEnabled,
                    redactSensitiveText = prefs.redactRawAlertText,
                    overrideRefId = refId
                )
                when {
                    outcome.isDuplicate -> duplicates++
                    outcome.draftTransaction != null -> imported++
                    else -> filtered++
                }
                scannedSet.add(msgId)
            }
        }

            return GmailSyncBatchResult(
                importedCount = imported,
                duplicateCount = duplicates,
                filteredCount = filtered,
                scannedCount = newIds.size,
                newlyScannedIds = scannedSet,
                nextCursorMillis = maxOf(maxInternalDate, syncStartedMillis)
            )
        } finally {
            syncMutex.unlock()
        }
    }
}
