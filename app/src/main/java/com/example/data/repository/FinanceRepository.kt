package com.example.data.repository

import android.content.Context
import com.example.data.local.AboutMoneyDatabase
import com.example.data.local.AccountEntity
import com.example.data.local.BudgetEntity
import com.example.data.local.IntakeRecordEntity
import com.example.data.local.SplitEntity
import com.example.data.local.TransactionEntity
import com.example.domain.model.ParseConfidence
import com.example.domain.model.ParsedCandidate
import com.example.domain.model.ReviewState
import com.example.domain.model.SplitParticipant
import com.example.domain.model.TransactionSource
import com.example.domain.parser.DuplicateDetector
import com.example.widgets.WidgetUpdater
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class IntakeOutcome(
    val record: IntakeRecordEntity,
    val draftTransaction: TransactionEntity?,
    val isDuplicate: Boolean,
    val duplicateOfTxnId: String?
)

class FinanceRepository(
    private val appContext: Context,
    private val database: AboutMoneyDatabase
) {
    private val txnDao = database.transactionDao()
    private val accountDao = database.accountDao()
    private val budgetDao = database.budgetDao()
    private val splitDao = database.splitDao()
    private val intakeDao = database.intakeRecordDao()
    private val intakeMutex = Mutex()

    val allTransactions: Flow<List<TransactionEntity>> = txnDao.observeAll()
    val committedTransactions: Flow<List<TransactionEntity>> = txnDao.observeCommitted()
    val draftTransactions: Flow<List<TransactionEntity>> = txnDao.observeDrafts()
    val allAccounts: Flow<List<AccountEntity>> = accountDao.observeAll()
    val allBudgets: Flow<List<BudgetEntity>> = budgetDao.observeAll()
    val allSplits: Flow<List<SplitEntity>> = splitDao.observeAll()
    val allIntakeRecords: Flow<List<IntakeRecordEntity>> = intakeDao.observeAll()

    suspend fun saveTransaction(txn: TransactionEntity) {
        val updated = txn.copy(updatedAtMillis = System.currentTimeMillis())
        txnDao.upsert(updated)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteTransaction(id: String) {
        txnDao.deleteById(id)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun approveDraft(draft: TransactionEntity) {
        txnDao.upsert(
            draft.copy(
                isDraft = false,
                updatedAtMillis = System.currentTimeMillis()
            )
        )
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveAccount(account: AccountEntity) {
        // Ensure at most 4 digits are ever stored for card lastFour
        val sanitized = account.copy(
            lastFour = account.lastFour?.filter { it.isDigit() }?.takeLast(4)?.ifEmpty { null }
        )
        accountDao.upsert(sanitized)
    }

    suspend fun deleteAccount(id: String) {
        accountDao.deleteById(id)
    }

    suspend fun saveBudget(budget: BudgetEntity) {
        budgetDao.upsert(budget)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteBudget(id: String) {
        budgetDao.deleteById(id)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun saveSplit(split: SplitEntity) {
        splitDao.upsert(split)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteSplit(id: String) {
        splitDao.deleteById(id)
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun deleteIntakeRecord(id: String) {
        intakeDao.deleteById(id)
    }

    suspend fun clearIntakeRecords() {
        intakeDao.deleteAll()
    }

    suspend fun clearAllTransactions() {
        txnDao.deleteAll()
        intakeDao.deleteAll()
        WidgetUpdater.refreshAll(appContext)
    }

    suspend fun buildCsvExport(): String {
        val txns = txnDao.getAllSnapshot()
        val sb = StringBuilder()
        sb.appendLine("id,counterparty,amount,currency,date,direction,kind,status,category,source,is_draft,notes")
        for (t in txns) {
            val amount = com.example.domain.money.MoneyUtils.toPlainDecimalInput(t.amountMinorUnits)
            val dateStr = t.transactionDateMillis?.let { com.example.domain.money.MoneyUtils.formatDateLabel(it) }.orEmpty()
            val row = listOf(
                t.id, t.counterparty, amount, t.currency, dateStr,
                t.direction.name, t.kind.name, t.status.name, t.category,
                t.source.name, t.isDraft.toString(), t.notes.orEmpty()
            ).joinToString(",") { cell -> escapeCsvCell(cell) }
            sb.appendLine(row)
        }
        return sb.toString()
    }

    /**
     * Serialized with [intakeMutex] so concurrent SMS/UPI notifications cannot race past duplicate detection.
     * When [forceDraft] is false and an amount is parsed, entries save straight to the Ledger (still editable anytime).
     */
    suspend fun ingestParsedCandidate(
        candidate: ParsedCandidate,
        currency: String,
        fileName: String? = null,
        forceDraft: Boolean = false,
        checkDuplicates: Boolean = true,
        redactSensitiveText: Boolean = true,
        overrideRefId: String? = null
    ): IntakeOutcome = intakeMutex.withLock {
        val textHash = DuplicateDetector.hashText(candidate.rawText)
        val rawRefId = overrideRefId?.takeIf { it.isNotBlank() }
            ?: DuplicateDetector.extractReferenceId(candidate.rawText)
        val packedSourceRef = DuplicateDetector.packSourceReference(textHash, rawRefId)
        val allTxns = if (checkDuplicates) txnDao.getAllSnapshot() else emptyList()
        val existingByHash = if (checkDuplicates) intakeDao.findByHash(textHash) else null
        val refHashMatchesExisting = existingByHash?.duplicateOfTxnId != null &&
            allTxns.any { it.id == existingByHash.duplicateOfTxnId }

        val duplicateTxn = allTxns.firstOrNull { existing ->
            DuplicateDetector.isLikelyDuplicate(
                existingHash = existing.sourceReference,
                existingAmount = existing.amountMinorUnits,
                existingCounterparty = existing.counterparty,
                existingDateMillis = existing.transactionDateMillis ?: existing.createdAtMillis,
                newHash = packedSourceRef,
                newAmount = candidate.amountMinorUnits,
                newCounterparty = candidate.counterparty,
                newDateMillis = candidate.dateMillis ?: System.currentTimeMillis(),
                existingDirection = existing.direction.name,
                newDirection = candidate.direction.name,
                existingCardLastFour = DuplicateDetector.extractCardLastFour(existing.notes)
                    ?: DuplicateDetector.extractCardLastFour(existing.sourceRawText),
                newCardLastFour = candidate.cardLastFour,
                existingSource = existing.source.name,
                newSource = candidate.source.name
            )
        }

        val isDup = checkDuplicates && (duplicateTxn != null || refHashMatchesExisting)
        val dupId = duplicateTxn?.id ?: existingByHash?.duplicateOfTxnId?.takeIf { refHashMatchesExisting }
        val storedRawText = if (redactSensitiveText) redactSensitiveAlertDetails(candidate.rawText) else candidate.rawText

        val matchedAccountId = if (!candidate.cardLastFour.isNullOrBlank()) {
            accountDao.getAllSnapshot()
                .firstOrNull { it.lastFour == candidate.cardLastFour }?.id
        } else null

        if (isDup && duplicateTxn != null) {
            val enriched = enrichDuplicateTransaction(
                existing = duplicateTxn,
                candidate = candidate,
                matchedAccountId = matchedAccountId,
                rawRefId = rawRefId
            )
            if (enriched != duplicateTxn) {
                txnDao.upsert(enriched)
                WidgetUpdater.refreshAll(appContext)
            }
        }

        val record = IntakeRecordEntity(
            sourceType = candidate.source,
            fileName = fileName,
            rawText = storedRawText,
            parsedCounterparty = candidate.counterparty,
            parsedAmountMinorUnits = candidate.amountMinorUnits,
            confidence = candidate.confidence,
            reviewState = when {
                isDup -> ReviewState.DISMISSED
                !forceDraft && candidate.amountMinorUnits != null -> ReviewState.APPROVED
                else -> ReviewState.PENDING
            },
            duplicateOfTxnId = dupId,
            textHash = textHash
        )
        intakeDao.upsert(record)

        val savedTxn = if (!isDup && candidate.amountMinorUnits != null) {
            val txn = TransactionEntity(
                counterparty = candidate.counterparty,
                amountMinorUnits = candidate.amountMinorUnits,
                currency = currency,
                transactionDateMillis = candidate.dateMillis, // Preserve real timestamp from SMS/alert; null only if unstated in paste
                direction = candidate.direction,
                kind = candidate.kind,
                status = candidate.status,
                category = candidate.category,
                source = candidate.source,
                sourceReference = packedSourceRef,
                sourceRawText = storedRawText,
                originalAmountMinorUnits = candidate.amountMinorUnits,
                parseConfidence = candidate.confidence,
                isDraft = forceDraft,
                accountId = matchedAccountId,
                notes = candidate.notes
            )
            txnDao.upsert(txn)
            WidgetUpdater.refreshAll(appContext)
            txn
        } else {
            null
        }

        IntakeOutcome(
            record = record,
            draftTransaction = savedTxn,
            isDuplicate = isDup,
            duplicateOfTxnId = dupId
        )
    }

    suspend fun recordFilteredAlert(
        rawText: String,
        classificationLabel: String,
        reason: String,
        fileName: String? = null,
        source: TransactionSource = TransactionSource.UPI_NOTIFICATION,
        redactSensitiveText: Boolean = true
    ) = intakeMutex.withLock {
        val textHash = DuplicateDetector.hashText(rawText)
        val storedRawText = if (redactSensitiveText) redactSensitiveAlertDetails(rawText) else rawText
        val record = IntakeRecordEntity(
            sourceType = source,
            fileName = fileName,
            rawText = storedRawText,
            parsedCounterparty = "Filtered ($classificationLabel): $reason",
            parsedAmountMinorUnits = null,
            confidence = ParseConfidence.HIGH,
            reviewState = ReviewState.DISMISSED,
            duplicateOfTxnId = null,
            textHash = textHash
        )
        intakeDao.upsert(record)
    }

    suspend fun commitNewTransactionFromCandidate(
        candidate: ParsedCandidate,
        currency: String,
        asDraft: Boolean,
        counterpartyOverride: String,
        amountMinorUnits: Long,
        dateMillis: Long?,
        category: String,
        accountId: String?,
        notes: String?
    ) {
        val textHash = if (candidate.rawText.isNotBlank()) DuplicateDetector.hashText(candidate.rawText) else null
        val txn = TransactionEntity(
            counterparty = counterpartyOverride.trim().ifBlank { "Untitled Entry" },
            amountMinorUnits = amountMinorUnits,
            currency = currency,
            transactionDateMillis = dateMillis,
            direction = candidate.direction,
            kind = candidate.kind,
            status = candidate.status,
            category = category,
            source = candidate.source,
            sourceReference = textHash,
            sourceRawText = candidate.rawText.ifBlank { null },
            originalAmountMinorUnits = candidate.amountMinorUnits,
            parseConfidence = candidate.confidence,
            isDraft = asDraft,
            accountId = accountId,
            notes = notes?.trim()?.ifBlank { null }
        )
        txnDao.upsert(txn)
        WidgetUpdater.refreshAll(appContext)
    }

    companion object {
        private fun isWeakCounterparty(name: String): Boolean {
            val lower = name.trim().lowercase()
            return lower in setOf("unknown merchant", "unlabeled entry", "untitled entry", "check", "view") ||
                name.contains("*") ||
                name.contains("@")
        }

        fun enrichDuplicateTransaction(
            existing: TransactionEntity,
            candidate: ParsedCandidate,
            matchedAccountId: String?,
            rawRefId: String?
        ): TransactionEntity {
            val betterCounterparty = if (
                isWeakCounterparty(existing.counterparty) &&
                !isWeakCounterparty(candidate.counterparty)
            ) {
                candidate.counterparty
            } else {
                existing.counterparty
            }
            val betterAccountId = existing.accountId ?: matchedAccountId
            val betterNotes = when {
                candidate.notes.isNullOrBlank() -> existing.notes
                existing.notes.isNullOrBlank() -> candidate.notes
                !candidate.cardLastFour.isNullOrBlank() &&
                    !existing.notes.contains(candidate.cardLastFour) -> "${existing.notes} • Card/Ac XX${candidate.cardLastFour}"
                else -> existing.notes
            }
            val existingBody = DuplicateDetector.extractBodyHash(existing.sourceReference)
            val existingRef = DuplicateDetector.extractPackedRefHash(existing.sourceReference)
            val betterSourceRef = if (existingRef == null && !rawRefId.isNullOrBlank() && !existingBody.isNullOrBlank()) {
                DuplicateDetector.packSourceReference(existingBody, rawRefId)
            } else {
                existing.sourceReference
            }
            return existing.copy(
                counterparty = betterCounterparty,
                accountId = betterAccountId,
                notes = betterNotes,
                sourceReference = betterSourceRef,
                updatedAtMillis = System.currentTimeMillis()
            )
        }

        /** Neutralizes spreadsheet formula injection (CWE-1236) and applies RFC-4180 quoting. */
        fun escapeCsvCell(raw: String): String {
            val trimmedStart = raw.trimStart()
            val needsNeutralize = raw.isNotEmpty() && (
                raw[0] in charArrayOf('=', '+', '-', '@', '\t', '\r') ||
                    (trimmedStart.isNotEmpty() && trimmedStart[0] in charArrayOf('=', '+', '-', '@'))
                )
            val safe = if (needsNeutralize) "'$raw" else raw
            return "\"${safe.replace("\"", "\"\"")}\""
        }

        private val sensitiveBalanceLimitRegex = Regex(
            """(?i)((?:avl\.?\s*(?:lmt|limit|bal|balance)|available\s*(?:credit\s*)?(?:lmt|limit|bal|balance)|updated\s*(?:bal|balance)|new\s*(?:bal|balance)|closing\s*bal(?:ance)?|credit\s*limit|total\s*due|min(?:imum)?\s*due)\s*[:=-]?\s*)(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?"""
        )
        private val longDigitsRegex = Regex("""\b([0-9]{6,})\b""")

        /** Masks sensitive balance/limit amounts and long reference/phone digits before storing raw text. */
        fun redactSensitiveAlertDetails(raw: String): String {
            return raw
                .replace(sensitiveBalanceLimitRegex, "$1[REDACTED]")
                .replace(longDigitsRegex) { m ->
                    val v = m.groupValues[1]
                    "••••${v.takeLast(2)}"
                }
        }

        fun serializeParticipants(list: List<SplitParticipant>): String =
            list.joinToString(";;") { p ->
                val safeName = p.name.replace("|", " ").replace(";;", " ")
                "$safeName|${p.shareMinorUnits}|${p.isPaid}"
            }

        fun deserializeParticipants(serialized: String): List<SplitParticipant> {
            if (serialized.isBlank()) return emptyList()
            return serialized.split(";;").mapNotNull { chunk ->
                val parts = chunk.split("|")
                if (parts.size < 3) return@mapNotNull null
                val share = parts[1].toLongOrNull() ?: return@mapNotNull null
                SplitParticipant(
                    name = parts[0],
                    shareMinorUnits = share,
                    isPaid = parts[2].toBooleanStrictOrNull() ?: false
                )
            }
        }
    }
}
