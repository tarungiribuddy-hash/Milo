package com.example.integrations.ai

import android.util.Log
import com.example.domain.model.DefaultCategories
import com.example.domain.model.ParseConfidence
import com.example.domain.model.ParsedCandidate
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import com.example.domain.parser.DuplicateDetector
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.roundToLong

enum class AlertMessageClass(val label: String, val isTransaction: Boolean) {
    TRANSACTION("Real Transaction", true),
    SPAM("Spam / Scam", false),
    OTP("OTP / Verification", false),
    PROMO("Promo / Offer", false),
    REMINDER("Bill / Mandate Notice", false),
    BALANCE_ONLY("Balance Update Only", false),
    NON_FINANCIAL("Non-Financial", false);

    companion object {
        fun fromWire(value: String): AlertMessageClass =
            entries.firstOrNull { it.name.equals(value.trim(), ignoreCase = true) } ?: NON_FINANCIAL
    }
}

data class AiAlertAnalysis(
    val classification: AlertMessageClass,
    val reason: String,
    val candidate: ParsedCandidate?,
    val extractedReferenceId: String? = null
)

sealed interface AiAlertUiState {
    data object Idle : AiAlertUiState
    data object Loading : AiAlertUiState
    data class Success(val analysis: AiAlertAnalysis) : AiAlertUiState
    data class Error(val message: String) : AiAlertUiState
}

/**
 * Gemini-powered SMS / UPI / bank notification classifier & structured extractor
 * using Firebase AI Logic (no API key required).
 */
object GeminiAlertParser {
    private const val TAG = "GeminiAlertParser"
    private const val PRIMARY_MODEL = "gemini-4-hydrogen"
    private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L

    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
        "unavailable", "overloaded", "high demand", "resource exhausted",
        "resource_exhausted", "quota", "rate limit", "too many requests", "deadline exceeded"
    )

    private val allAllowedCategories: List<String> = (
        DefaultCategories.outflowCategories +
            DefaultCategories.inflowCategories +
            DefaultCategories.transferCategories
        ).distinct()

    private val alertSchema = Schema.obj(
        properties = mapOf(
            "classification" to Schema.enumeration(
                values = AlertMessageClass.entries.map { it.name },
                description = "TRANSACTION for an actual debit, credit, UPI transfer, card spend, refund, cashback, or failed/pending payment attempt; SPAM for phishing/scam/lottery/KYC threat; OTP for one-time passwords; PROMO for marketing offers, loans, or reward-claim teasers without a completed payment; REMINDER for due bills or mandate setup/pause/cancel; BALANCE_ONLY for balance/limit statements with no txn; NON_FINANCIAL otherwise."
            ),
            "reason" to Schema.string(
                description = "Short 1-sentence explanation of why this message was classified that way."
            ),
            "counterparty" to Schema.string(
                description = "Clean merchant, brand, or person name (e.g. BookMyShow, Swiggy, Zepto, Katta Sirisha, *ha95@okaxis). Null if none or non-transaction. Never return generic filler words like 'your purchase' or bank card numbers.",
                nullable = true
            ),
            "amount" to Schema.double(
                description = "Primary transaction amount in major currency units (e.g. 363.72, 15.0). Exclude Avl Limit, Avl Bal, Minimum Due, or promotional 'up to' amounts. Null if not a real transaction.",
                nullable = true
            ),
            "currency" to Schema.string(
                description = "3-letter currency code such as INR, USD, EUR, GBP.",
                nullable = true
            ),
            "direction" to Schema.enumeration(
                values = TransactionDirection.entries.map { it.name },
                description = "OUTFLOW for spend/debit/purchase/payment made, INFLOW for money credited/received/refund/cashback/salary, TRANSFER for own-account or card-bill transfer."
            ),
            "kind" to Schema.enumeration(
                values = TransactionKind.entries.map { it.name },
                description = "Semantic transaction kind."
            ),
            "status" to Schema.enumeration(
                values = TransactionStatus.entries.map { it.name },
                description = "Transaction outcome status."
            ),
            "category" to Schema.enumeration(
                values = allAllowedCategories,
                description = "Best matching Milo category for the transaction."
            ),
            "cardOrAccountLastFour" to Schema.string(
                description = "Exact 4 trailing digits of the bank account or card if mentioned (e.g. 6479 or 2006), digits only.",
                nullable = true
            ),
            "dateIso" to Schema.string(
                description = "Explicit transaction date in YYYY-MM-DD format if stated in the message (interpret DD/MM/YY such as 31/12/26 as 2026-12-31). Null if unstated.",
                nullable = true
            ),
            "referenceId" to Schema.string(
                description = "UPI Ref, UTR, RRN, or transaction reference ID if present.",
                nullable = true
            )
        ),
        optionalProperties = listOf(
            "counterparty", "amount", "currency", "cardOrAccountLastFour", "dateIso", "referenceId"
        )
    )

    private val systemPrompt = content {
        text(
            """
            You are a precise financial SMS and notification parser for Milo (an expense tracker primarily used in India and globally).
            Analyze the raw notification/SMS text (and optional source app hint) and output strict JSON:
            1. Classify accurately:
               - TRANSACTION: Real money movement or payment attempt (UPI, IMPS, NEFT, RTGS, deposit, credit/debit card spend, auto-debit, refund, cashback credited, failed/pending payment). Includes bare-amount SBI alerts ("debited by 6610.62 on date 24Dec26 trf to Agodacom Refno ..."), HDFC card alerts ("Rs.1233 spent on HDFC Bank Card x3386 at CALIFORNIA BURRITO on 2024-07-15:22:54:36"), HDFC NEFT/RTGS deposit alerts ("Update! INR 1,12,800.00 deposited in HDFC Bank A/c XX6479 on 01-JAN-27 for NEFT Cr-HSBC0110005-ERNST + YOUNG LLP-TARUNGIRI K R-HSBCN00123986706.Avl bal INR 1,12,840.46. Cheque deposits in A/C are subject to clearing" -> INFLOW, INCOME, amount 112800.00, counterparty "ERNST + YOUNG LLP", referenceId "HSBCN00123986706"), and Credit Alerts ("Rs.10.00 credited to HDFC Bank A/c XX6479 on 30-12-26 from VPA *ha95@okaxis (UPI 291501650112)").
               - SPAM: Phishing, KYC suspension scams, lottery/prize wins, malicious links.
               - OTP: Verification codes / 2FA alerts EVEN IF a merchant and amount are mentioned ("OTP is 596423 for txn of INR 1230.75 at LINK-COM* O on HDFC Bank card ending 3386. Valid till 09:08").
               - PROMO: Promotional offers, DLT "-P" headers (including 6-digit IDs like VM-650012-P), credit limit increases ("FREE limit increase from Rs 80000 to Rs 96000"), credit card promos ("Lifetime FREE HDFC Bank UPI RuPay Credit Card. Rs.500 benefits + up to 3% CashPoints"), loan/processing-fee offers ("Insta Loan on Credit Card ... Processing Fee now just Rs.199 ... T&C"), telecom recharge offers ("Offer for 9944XXX679! Recharge with Rs. 399 & get unlimited calls..."), and reward scratch-card teasers WITHOUT a completed payment.
               - REMINDER: Upcoming EMI/bill due alerts, or UPI mandate created/paused/cancelled/revoked notices ("Your UPI-Mandate is successfully cancelled towards AWS India for 15000.00").
               - BALANCE_ONLY: Balance or credit limit check messages with no new transaction.
               - NON_FINANCIAL: Regular messages, government announcements (-G), deliveries without payment txn, general app alerts.
            2. Wrapped payment + reward teaser rule:
               If an alert says "Good news! You've earned a reward! Your payment of ₹363.72 for your purchase on BookMyShow was successfully completed. Click here to claim your reward", the real financial event is a TRANSACTION -> OUTFLOW, EXPENSE, amount 363.72, counterparty "BookMyShow", category "Entertainment". Never flip a purchase/payment into INFLOW/Cashback just because of a reward teaser!
            3. Ignore "Avl Limit", "Avl Bal", "Outstanding", "Min Due", boilerplate disclaimers like "Cheque deposits in A/C are subject to clearing", and toll-free/SMS BLOCK helpline numbers (1800..., 7308080808).
            4. Dates in Indian SMS like "31/12/26", "01-JAN-27", or "30-Dec-26" use DD/MM/YY -> 2026-12-31 / 2027-01-01 / 2026-12-30.
            5. TRAI DLT Sender IDs (if provided in Source app hint): "-T" = Transactional (banking OTPs & critical alerts), "-S" = Service (txn alerts, balance updates, order updates), "-P" = Promotional (block as PROMO), "-G" = Government (block as NON_FINANCIAL unless real bank payment).
            6. Investments rule: Outflows to LIC, mutual funds (MF), SIP, ELSS, PPF, NPS, SGB, demat, Zerodha, Groww, Kuvera, Upstox, Angel One, INDmoney, ETMoney, CAMS, KFintech, or AMCs must use direction="OUTFLOW", kind="INVESTMENT", category="Investments".
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = alertSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL,
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = systemPrompt
        )
    }

    private val fallbackModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = systemPrompt
        )
    }

    /** Fast gate before waking Gemini on background notifications so non-numeric chat/system noise never uses quota. */
    private val financialAiCueRegex = Regex(
        """(?i)(?:₹|\$|€|£|\b(?:rs\.?|inr|usd|eur|gbp|upi|bank|a/c|acct|card|debited|credited|deposited|deposit|paid|spent|received|purchase|payment|neft|rtgs|imps|refund|cashback|otp|mandate|kyc|emi|txn|utr|rrn|ref(?:\s*no\.?)?|avl\.?\s*(?:bal|lmt|limit)|due|block)\b)"""
    )
    private val strongScamOrPromoAiCueRegex = Regex(
        """(?i)\b(?:congratulations|lottery|claim\s+(?:your|now)|won\s+(?:a|rs|₹|inr)|reward\s+link|kyc\s+(?:update|expir|blocked|suspend)|account\s+(?:will\s+be\s+)?(?:blocked|suspended)|pre[- ]?approved|instant\s+loan|free\s+limit\s+increase|scratch\s*card)\b"""
    )

    fun shouldCheckWithAi(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 10) return false
        val hasDigit = trimmed.any { it.isDigit() }
        if (strongScamOrPromoAiCueRegex.containsMatchIn(trimmed)) return true
        return hasDigit && financialAiCueRegex.containsMatchIn(trimmed)
    }

    suspend fun analyzeAlert(
        rawText: String,
        source: TransactionSource = TransactionSource.UPI_NOTIFICATION,
        notificationTimestampMillis: Long? = null,
        sourceAppHint: String? = null
    ): AiAlertAnalysis {
        val prompt = buildString {
            if (!sourceAppHint.isNullOrBlank()) {
                appendLine("Source app: $sourceAppHint")
            }
            appendLine("Message:")
            append(rawText.trim())
        }

        val jsonString = runWithFallback { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                }
            }
            buffer.toString()
        }

        if (jsonString.isBlank()) {
            throw IllegalStateException("AI returned an empty response.")
        }

        return parseClassificationJson(
            jsonString = jsonString,
            rawText = rawText,
            source = source,
            notificationTimestampMillis = notificationTimestampMillis
        )
    }

    internal fun parseClassificationJson(
        jsonString: String,
        rawText: String,
        source: TransactionSource = TransactionSource.UPI_NOTIFICATION,
        notificationTimestampMillis: Long? = null
    ): AiAlertAnalysis {
        val json = JSONObject(jsonString)
        val classification = AlertMessageClass.fromWire(json.optString("classification", "NON_FINANCIAL"))
        val reason = json.optString("reason").trim().ifBlank { classification.label }
        val extractedRefId = json.optString("referenceId").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }

        if (!classification.isTransaction) {
            return AiAlertAnalysis(
                classification = classification,
                reason = reason,
                candidate = null,
                extractedReferenceId = extractedRefId
            )
        }

        val amountMajor = if (json.has("amount") && !json.isNull("amount")) {
            json.optDouble("amount", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        } else {
            null
        }
        val amountMinor = amountMajor?.let { (it * 100.0).roundToLong() }

        val direction = runCatching {
            TransactionDirection.valueOf(json.optString("direction", "OUTFLOW").trim().uppercase(Locale.US))
        }.getOrDefault(TransactionDirection.OUTFLOW)

        val kind = runCatching {
            TransactionKind.valueOf(json.optString("kind", direction.let {
                when (it) {
                    TransactionDirection.INFLOW -> TransactionKind.INCOME.name
                    TransactionDirection.OUTFLOW -> TransactionKind.EXPENSE.name
                    TransactionDirection.TRANSFER -> TransactionKind.TRANSFER.name
                }
            }).trim().uppercase(Locale.US))
        }.getOrDefault(
            when (direction) {
                TransactionDirection.INFLOW -> TransactionKind.INCOME
                TransactionDirection.OUTFLOW -> TransactionKind.EXPENSE
                TransactionDirection.TRANSFER -> TransactionKind.TRANSFER
            }
        )

        val status = runCatching {
            TransactionStatus.valueOf(json.optString("status", TransactionStatus.SUCCESS.name).trim().uppercase(Locale.US))
        }.getOrDefault(TransactionStatus.SUCCESS)

        val rawCounterparty = json.optString("counterparty").trim()
        val counterparty = if (rawCounterparty.isNotBlank() && !rawCounterparty.equals("null", true)) {
            rawCounterparty.take(40)
        } else {
            "Unknown Merchant"
        }

        val rawCategory = json.optString("category").trim()
        val category = if (rawCategory in allAllowedCategories) {
            rawCategory
        } else {
            DefaultCategories.forDirection(direction).last()
        }

        val cardLastFour = json.optString("cardOrAccountLastFour")
            .filter { it.isDigit() }
            .takeLast(4)
            .takeIf { it.length == 4 }
            ?: DuplicateDetector.extractCardLastFour(rawText)

        val dateIso = json.optString("dateIso").trim().takeIf { it.isNotBlank() && !it.equals("null", true) }
        val explicitDateMillis = dateIso?.let(::parseIsoDateNoon)
        val mergedDateMillis = mergeDateWithNotificationTime(explicitDateMillis, notificationTimestampMillis)

        val confidence = when {
            amountMinor == null -> ParseConfidence.LOW
            counterparty == "Unknown Merchant" -> ParseConfidence.MEDIUM
            status == TransactionStatus.FAILED || status == TransactionStatus.PENDING -> ParseConfidence.MEDIUM
            else -> ParseConfidence.HIGH
        }

        val notesParts = mutableListOf<String>()
        if (cardLastFour != null) notesParts.add("Card/Ac XX$cardLastFour")
        notesParts.add("AI Parsed")

        val candidate = ParsedCandidate(
            counterparty = counterparty,
            amountMinorUnits = amountMinor,
            candidateAmountsMinorUnits = listOfNotNull(amountMinor),
            direction = direction,
            kind = kind,
            status = status,
            category = category,
            dateMillis = mergedDateMillis,
            confidence = confidence,
            rawText = rawText.trim(),
            source = source,
            notes = notesParts.joinToString(" • "),
            cardLastFour = cardLastFour
        )

        return AiAlertAnalysis(
            classification = classification,
            reason = reason,
            candidate = candidate,
            extractedReferenceId = extractedRefId
        )
    }

    private fun parseIsoDateNoon(iso: String): Long? = runCatching {
        val parsed = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }.parse(iso)
            ?: return null
        Calendar.getInstance().apply {
            time = parsed
            set(Calendar.HOUR_OF_DAY, 12)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }.getOrNull()

    private fun mergeDateWithNotificationTime(
        explicitDateMillis: Long?,
        notificationTimestampMillis: Long?
    ): Long? {
        if (explicitDateMillis == null) return notificationTimestampMillis
        if (notificationTimestampMillis == null) return explicitDateMillis
        val expCal = Calendar.getInstance().apply { timeInMillis = explicitDateMillis }
        val notifCal = Calendar.getInstance().apply { timeInMillis = notificationTimestampMillis }
        val sameDay = expCal.get(Calendar.YEAR) == notifCal.get(Calendar.YEAR) &&
            expCal.get(Calendar.DAY_OF_YEAR) == notifCal.get(Calendar.DAY_OF_YEAR)
        return if (sameDay) notificationTimestampMillis else explicitDateMillis
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase(Locale.US)
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back to $FALLBACK_MODEL", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back to $FALLBACK_MODEL", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }
}
