package com.example.domain.parser

import com.example.domain.model.DefaultCategories
import com.example.domain.model.ParseConfidence
import com.example.domain.model.ParsedCandidate
import com.example.domain.model.TransactionDirection
import com.example.domain.model.TransactionKind
import com.example.domain.model.TransactionSource
import com.example.domain.model.TransactionStatus
import com.example.domain.money.MoneyUtils
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/**
 * Defensive local transaction parser for UPI notifications, Indian/global bank card SMS alerts,
 * receipts/OCR, PDF text, and voice utterances.
 *
 * Key guarantees:
 * - Strips trailing bank security disclaimers ("If not you, call 1800... / SMS BLOCK ... to ...")
 *   before extracting merchant names or amounts.
 * - Excludes balance / limit / due amounts (e.g., "Avl Limit: INR 1,05,901.00", "Avl Bal: Rs 45,000")
 *   from the primary transaction amount candidates.
 * - Parses bank SMS dates (30-Dec-26, 30/12/2026, 2026-12-30, Dec 30 2026) and never fabricates
 *   unstated dates (returns dateMillis = null when absent).
 * - Handles stacked "on <date> on <merchant>" phrasing used by ICICI / HDFC / Axis / SBI card alerts.
 */
object TransactionParser {

    private val currencyAmountRegex = Regex(
        """(?i)(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)"""
    )
    private val trailingCurrencyRegex = Regex(
        """(?i)([0-9][0-9,]*(?:\.[0-9]{1,2})?)\s*(?:₹|rs\.?|inr|rupees|bucks|dollars|usd|eur|gbp)\b"""
    )
    private val bareAmountRegex = Regex("""\b([0-9]{1,3}(?:,[0-9]{2,3})+(?:\.[0-9]{1,2})?|[0-9]+(?:\.[0-9]{1,2})?)\b""")

    private val securityFooterRegex = Regex(
        """(?i)(?:\.\s*|\s+)(?:if\s+not\s+(?:you|u)\b|not\s+(?:you|u)\?|to\s+report|to\s+block|sms\s+block|call\s*[-:]?\s*1800|call\s+\+?91|dial\s+1800|for\s+(?:any\s+)?(?:help|queries|dispute|other\s+services)|click\s+https?://).*$"""
    )

    private val ctaNoiseRegex = Regex(
        """(?i)(?:[.\s—–-]+)?\b(?:(?:tap|click)\s+(?:here\s+)?to\s+(?:check|view|open|pay|see|claim|clime|unlock|redeem|collect|know\s+more)|tap\s+for\s+(?:details|more)|check\s+now|view\s+details)\b.*$"""
    )
    private val rewardLeadTeaserRegex = Regex(
        """(?i)^\s*(?:good\s+news[!.:,\s-]*)?(?:you(?:'ve|\s+have)\s+(?:earned|won|unlocked)\s+(?:a\s+)?(?:reward|scratch\s*card|points|coins)[!.:,\s-]*)(?=\s*(?:your\s+)?(?:payment|purchase|order|txn|transaction)\b)"""
    )

    private val bareTxnVerbAmountRegex = Regex(
        """(?i)\b(?:debited|credited)\s+(?:by|for|with)\s+(?:(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2})?)\b"""
    )

    private val bareP2pVerbAmountRegex = Regex(
        """(?i)\b(?:sent|paid|received|transferred)\s+(?:(?:to|from)\s+)?you\s+(?:(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2})?)(?!\s*[-/]\d)\b|\b(?:you\s+)?(?:sent|paid)\s+(?:(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*)?([0-9][0-9,]*(?:\.[0-9]{1,2})?)(?!\s*[-/]\d)\s+(?:to|at|for)\b"""
    )

    private val ownAccountDescriptorRegex = Regex(
        """(?i)\b(?:a/c|acct|account)\b|\bcard\s+(?:no\.?\s*)?[xX*#]*\d{4}\b|[xX*]{2,}\d{3,4}\b"""
    )

    private val nonTxnAmountPrefixRegex = Regex(
        """(?i)(?:avl\.?\s*(?:lmt|limit|bal|balance)|available\s*(?:credit\s*)?(?:lmt|limit|bal|balance)|updated\s*(?:bal|balance)|new\s*(?:bal|balance)|closing\s*bal(?:ance)?|clear\s*bal(?:ance)?|a/c\s*bal(?:ance)?|total\s*(?:bal|balance|due|limit|amt\s*due)|credit\s*limit|min(?:imum)?\s*(?:amt\s*)?due|outstanding\s*(?:bal|balance|amt)?|bal(?:ance)?|lmt|limit)\s*[:=-]?\s*$"""
    )

    private val cardOrAccountLastFourRegex = Regex(
        """(?i)(?:card|a/c|acct|account)\s*(?:no\.?\s*|number\s*|ending\s*(?:with|in)?\s*)?(?:[xX*#]+|ending\s+)?([0-9]{4})\b"""
    )

    private val monthToken = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*"
    private val pureDateLikeRegex = Regex(
        """(?i)^(?:\d{1,2}[-/\s]+$monthToken(?:[-/\s,]+\d{2,4})?|\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|\d{4}[-/]\d{1,2}[-/]\d{1,2}|$monthToken\s+\d{1,2}(?:,?\s+\d{2,4})?|today|yesterday)$"""
    )
    private val receiptLineAmountHintRegex = Regex("(?i)(total|paid|amount|tax|gst|subtotal|due)")
    private val receivedFromPeerRegex = Regex("""\b(?:sent|paid|transferred)\s+(?:to\s+)?you\b""")
    private val rewardTeaserPhraseRegex = Regex("""(?i)\bearned\s+(?:a\s+)?(?:reward|scratch\s*card|points|coins)\b""")
    private val voiceCounterpartyPatterns = listOf(
        Regex("""(?i)\b(?:on|for|at|to|from)\s+([A-Za-z][A-Za-z0-9 &'.-]{1,36}?)(?:\s+(?:today|yesterday|on\s+\d|using|via|with|by)\b|$)"""),
        Regex("""(?i)(?:₹|rs\.?|inr|\$|€|£)?\s*[0-9,]+(?:\.[0-9]{1,2})?\s+([A-Za-z][A-Za-z0-9 &'.-]{1,30})$""")
    )
    private val infoUpiRegex = Regex("""(?i)\binfo\s*[:=-]?\s*UPI/[0-9]+/([A-Za-z0-9 &'.@_* -]{2,40})""")
    private val peerSenderRegex = Regex(
        """(?i)^\s*([A-Za-z][A-Za-z0-9 .'-]{1,38}?)\s+(?:sent|paid|transferred)\s+(?:[A-Za-z₹$€£0-9.,\s]*?\s+)?(?:to\s+)?you\b"""
    )
    private val vpaRegex = Regex("""(?i)\bvpa\s+([A-Za-z0-9.*_-]+@[A-Za-z0-9]+)""")
    private val inlineDateClauseRegex = Regex(
        """(?i)\bon\s+(?:date\s+)?(?:\d{1,2}[-/\s]*$monthToken(?:[-/\s,]*\d{2,4})?|\d{1,2}[-/]\d{1,2}[-/]\d{2,4}|\d{4}[-/]\d{1,2}[-/]\d{1,2}|$monthToken\s+\d{1,2}(?:,?\s+\d{2,4})?|today|yesterday)(?:[:T\s]+\d{1,2}:\d{2}(?::\d{2})?)?\b"""
    )
    private val whitespaceRegex = Regex("""\s+""")
    private val stopLookahead =
        """(?=\s+(?:on\s+\d|on\s+date|on\s+(?:today|yesterday)|was\s+|has\s+been\s+|is\s+(?:successfully|completed|pending|failed|declined)|by\b|via\b|using\b|refno\b|ref\b|upi\s*ref|from\b|to\b|utr\b|txn\b|avl\b|avail\b|available\b|bal\b|updated\b|new\s+bal|credit\s+limit|limit\b|info\b)|\s*\(upi|\s+:\d|[.;\n]|$)"""
    private val neftRtgsRegex = Regex(
        """(?i)\b(?:NEFT|RTGS|IMPS)\s*(?:Cr|Dr|Credit|Debit)?[-/\s]+(?:[A-Z]{4}0[A-Z0-9]{6}[-/])?([^-\n.]{2,60}?)(?:[-/]([^-\n.]+))?(?:[-/]([A-Z0-9]{8,22}))?(?=[.;\n]|$)"""
    )
    private val toAtMerchantRegex = Regex("""(?i)\b(?:to|at|towards)\s+([A-Za-z0-9][A-Za-z0-9 &+'.@*/_-]{1,42}?)$stopLookahead""")
    private val onMerchantRegex = Regex("""(?i)\bon\s+([A-Za-z0-9][A-Za-z0-9 &+'.@*/_-]{1,42}?)$stopLookahead""")
    private val forMerchantRegex = Regex("""(?i)\bfor\s+([A-Za-z0-9][A-Za-z0-9 &+'.@*/_-]{1,42}?)$stopLookahead""")
    private val fromMerchantRegex = Regex("""(?i)\b(?:from|by)\s+([A-Za-z0-9][A-Za-z0-9 &+'.@*/_-]{1,42}?)$stopLookahead""")
    private val inflowPrepPatterns = listOf(fromMerchantRegex, toAtMerchantRegex, onMerchantRegex, forMerchantRegex)
    private val outflowPrepPatterns = listOf(toAtMerchantRegex, onMerchantRegex, forMerchantRegex, fromMerchantRegex)
    private val maskedAccountOnlyRegex = Regex("""^[xX*#0-9\s/-]+$""")
    private val numericLineOnlyRegex = Regex("^[0-9\\s:/.,-]+$")
    private val isoDateRegex = Regex("""\b(\d{4})[-/](\d{1,2})[-/](\d{1,2})\b""")
    private val dmyNamedRegex = Regex("""\b(\d{1,2})[-/\s]*($monthToken)(?:[-/\s,]*(\d{2,4}))?\b""")
    private val mdyNamedRegex = Regex("""\b($monthToken)\s+(\d{1,2})(?:,?\s+(\d{2,4}))?\b""")
    private val numericDateRegex = Regex("""\b(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})\b""")
    private val dayMonthOnlyRegex = Regex("""\bon\s+(\d{1,2})[/-](\d{1,2})(?!\s*[/-]\d)\b""")
    private val namedDateFmt = ThreadLocal.withInitial { SimpleDateFormat("d MMM yyyy", Locale.US) }

    private val investmentRegex = Regex(
        """(?i)\b(?:lic|life\s+insurance\s+corp|mutual\s*funds?|mf|sip|elss|ppf|nps|sgb|demat|zerodha|groww|kuvera|upstox|angel\s*one|indmoney|etmoney|cams|kfintech|hdfc\s*mf|sbi\s*mf|axis\s*mf|icici\s*pru|nippon\s*india\s*mf|parag\s*parikh|mirae\s*asset|motilal\s*oswal|invest(?:ed|ment)?)\b"""
    )

    private val categoryKeywords: List<Pair<String, List<String>>> = listOf(
        "Coffee & Cafes" to listOf("coffee", "cafe", "starbucks", "blue tokai", "chai", "tea", "latte"),
        "Food & Dining" to listOf("swiggy", "zomato", "restaurant", "dinner", "lunch", "breakfast", "pizza", "burger", "burrito", "food", "eat", "biryani", "domino", "kfc", "mcdonald"),
        "Groceries" to listOf("blinkit", "zepto", "instamart", "bigbasket", "grocery", "groceries", "supermarket", "dmart", "mart", "milk", "veggies", "reliance fresh"),
        "Transport" to listOf("uber", "ola", "rapido", "metro", "cab", "auto", "taxi", "ride", "bus", "train", "fastag"),
        "Fuel" to listOf("petrol", "diesel", "fuel", "hpcl", "bpcl", "iocl", "shell", "gas station", "indian oil"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "ajio", "meesho", "nykaa", "mall", "store", "shopping", "shoes", "clothes", "zudio", "uniqlo"),
        "Bills & Utilities" to listOf("electricity", "water bill", "broadband", "wifi", "airtel", "jio", "vi ", "recharge", "bill", "gas bill", "postpaid", "bescom", "tata power"),
        "Rent" to listOf("rent", "landlord", "lease", "nobroker"),
        "Subscriptions" to listOf("netflix", "spotify", "prime", "youtube", "hotstar", "icloud", "subscription", "apple.com/bill", "google play"),
        "Health" to listOf("pharmacy", "apollo", "medplus", "1mg", "doctor", "hospital", "clinic", "medicine", "health", "gym", "cult"),
        "Travel" to listOf("flight", "indigo", "air india", "hotel", "airbnb", "makemytrip", "irctc", "trip", "booking", "agoda", "goibibo", "cleartrip"),
        "Entertainment" to listOf("movie", "bookmyshow", "pvr", "inox", "concert", "game", "steam", "district"),
        "Salary" to listOf("salary", "payroll", "stipend"),
        "Cashback" to listOf("cashback", "reward"),
        "Refund" to listOf("refund", "reversal", "reversed")
    )

    fun parseVoice(transcript: String): ParsedCandidate {
        val raw = transcript.trim()
        val lower = raw.lowercase(Locale.US)

        val amounts = extractVoiceAmounts(raw)
        val primaryAmount = amounts.firstOrNull()

        val status = detectStatus(lower)
        val (kind, direction) = detectKindAndDirection(lower, defaultIsOutflow = true)
        val dateMillis = extractExplicitDate(lower) // NULL unless explicitly stated!

        val counterparty = extractVoiceCounterparty(raw)
        val category = inferCategory("$lower ${counterparty.lowercase(Locale.US)}", direction, kind)
        val finalKind = if (direction == TransactionDirection.OUTFLOW && DefaultCategories.isInvestmentCategory(category)) {
            TransactionKind.INVESTMENT
        } else kind

        val confidence = when {
            primaryAmount == null -> ParseConfidence.LOW
            counterparty.equals("Unlabeled Entry", ignoreCase = true) -> ParseConfidence.LOW
            dateMillis == null -> ParseConfidence.MEDIUM // needs confirmation of missing date
            else -> ParseConfidence.HIGH
        }

        return ParsedCandidate(
            counterparty = counterparty,
            amountMinorUnits = primaryAmount,
            candidateAmountsMinorUnits = amounts,
            direction = direction,
            kind = finalKind,
            status = status,
            category = category,
            dateMillis = dateMillis,
            confidence = confidence,
            rawText = raw,
            source = TransactionSource.VOICE,
            notes = if (dateMillis == null) "Date not stated in speech" else null
        )
    }

    fun parseUpiOrAlertText(
        rawText: String,
        source: TransactionSource = TransactionSource.UPI_NOTIFICATION,
        notificationTimestampMillis: Long? = null
    ): ParsedCandidate {
        val raw = rawText.trim()
        // Remove security disclaimer footer & notification CTA tails ("tap to check", "If not you...")
        val cleaned = raw
            .replace(securityFooterRegex, "")
            .replace(ctaNoiseRegex, "")
            .replace(rewardLeadTeaserRegex, "")
            .trim()
            .ifBlank { raw }
        val lower = cleaned.lowercase(Locale.US)

        val (txnAmounts, balanceLabels) = extractAlertAmounts(cleaned)
        val primaryAmount = txnAmounts.firstOrNull()

        val status = detectStatus(lower)
        val (kind, direction) = detectKindAndDirection(lower, defaultIsOutflow = true)
        val cardLastFour = extractCardLastFour(cleaned)
        val counterparty = extractAlertCounterparty(cleaned, direction)
        val explicitDate = mergeExplicitDateWithNotificationTime(
            explicitDateMillis = extractExplicitDate(lower),
            notificationTimestampMillis = notificationTimestampMillis
        )
        val category = inferCategory("$lower ${counterparty.lowercase(Locale.US)}", direction, kind)
        val finalKind = if (direction == TransactionDirection.OUTFLOW && DefaultCategories.isInvestmentCategory(category)) {
            TransactionKind.INVESTMENT
        } else kind

        val confidence = when {
            primaryAmount == null -> ParseConfidence.LOW
            counterparty == "Unknown Merchant" -> ParseConfidence.LOW
            txnAmounts.size > 1 -> ParseConfidence.MEDIUM
            status == TransactionStatus.FAILED || status == TransactionStatus.PENDING -> ParseConfidence.MEDIUM
            else -> ParseConfidence.HIGH
        }

        val notesParts = mutableListOf<String>()
        if (cardLastFour != null) notesParts.add("Card/Ac XX$cardLastFour")
        if (balanceLabels.isNotEmpty()) notesParts.add(balanceLabels.first())
        val notes = notesParts.joinToString(" • ").ifBlank { null }

        return ParsedCandidate(
            counterparty = counterparty,
            amountMinorUnits = primaryAmount,
            candidateAmountsMinorUnits = txnAmounts,
            direction = direction,
            kind = finalKind,
            status = status,
            category = category,
            dateMillis = explicitDate,
            confidence = confidence,
            rawText = raw, // Always preserve original raw text for provenance!
            source = source,
            notes = notes,
            cardLastFour = cardLastFour
        )
    }

    /** Separates true transaction amounts from Avl Limit / Avl Bal / Min Due / Total Due amounts. */
    private fun extractAlertAmounts(cleaned: String): Pair<List<Long>, List<String>> {
        val txnAmounts = mutableListOf<Long>()
        val skippedBalances = mutableListOf<String>()
        val allMatches = (currencyAmountRegex.findAll(cleaned) + trailingCurrencyRegex.findAll(cleaned))
            .sortedBy { it.range.first }
            .toList()

        for (match in allMatches) {
            val value = MoneyUtils.parseToMinorUnits(match.groupValues[1]) ?: continue
            val beforeStart = (match.range.first - 36).coerceAtLeast(0)
            val prefix = cleaned.substring(beforeStart, match.range.first)
            val isBalanceOrLimit = nonTxnAmountPrefixRegex.containsMatchIn(prefix)
            if (isBalanceOrLimit) {
                val label = prefix.trim().takeLast(20).trimStart('.', ',', ';', ' ')
                skippedBalances.add("${label.ifBlank { "Avl Limit/Bal" }} ${match.value.trim()}")
            } else if (!txnAmounts.contains(value)) {
                txnAmounts.add(value)
            }
        }
        if (txnAmounts.isEmpty()) {
            // Fallback for bank SMS formats without currency symbol (e.g. SBI "debited by 6610.62")
            for (match in bareTxnVerbAmountRegex.findAll(cleaned)) {
                val value = MoneyUtils.parseToMinorUnits(match.groupValues[1]) ?: continue
                if (!txnAmounts.contains(value)) txnAmounts.add(value)
            }
        }
        if (txnAmounts.isEmpty()) {
            // Fallback for UPI push alerts without currency symbol (e.g. "Katta Sirisha sent you 10")
            for (match in bareP2pVerbAmountRegex.findAll(cleaned)) {
                val rawAmt = match.groupValues.drop(1).firstOrNull { it.isNotBlank() } ?: continue
                val value = MoneyUtils.parseToMinorUnits(rawAmt) ?: continue
                if (!txnAmounts.contains(value)) txnAmounts.add(value)
            }
        }
        return txnAmounts to skippedBalances
    }

    private fun extractCardLastFour(text: String): String? =
        cardOrAccountLastFourRegex.find(text)?.groupValues?.getOrNull(1)

    fun parseReceiptOcr(
        rawText: String,
        source: TransactionSource = TransactionSource.OCR_IMAGE
    ): ParsedCandidate {
        val raw = rawText.trim()
        val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
        val lower = raw.lowercase(Locale.US)

        val labeledAmounts = linkedMapOf<Long, String>()
        var grandTotalAmount: Long? = null

        val strongTotalKeywords = listOf("grand total", "net payable", "amount paid", "total payable", "total due", "balance due", "total amount", "paid total", "bill total")
        val genericTotalKeywords = listOf("total")
        val secondaryKeywords = listOf("subtotal", "sub total", "sub-total", "cgst", "sgst", "igst", "gst", "tax", "vat", "discount", "round off", "tip", "delivery")

        for (line in lines) {
            val lLine = line.lowercase(Locale.US)
            val lineAmounts = extractAmountsFromLine(line)
            if (lineAmounts.isEmpty()) continue
            val value = lineAmounts.last()

            val matchedLabel = when {
                strongTotalKeywords.any { lLine.contains(it) } -> {
                    grandTotalAmount = value
                    "Total Payable"
                }
                secondaryKeywords.any { kw -> lLine.contains(kw) } -> {
                    when {
                        lLine.contains("sub") -> "Subtotal"
                        lLine.contains("gst") || lLine.contains("tax") || lLine.contains("vat") -> "Tax / GST"
                        lLine.contains("discount") -> "Discount"
                        lLine.contains("delivery") -> "Delivery"
                        lLine.contains("tip") -> "Tip"
                        else -> "Line Item"
                    }
                }
                genericTotalKeywords.any { lLine.contains(it) } -> {
                    if (grandTotalAmount == null) grandTotalAmount = value
                    "Total"
                }
                else -> "Detected Amount"
            }

            val existing = labeledAmounts[value]
            if (existing == null || matchedLabel == "Total Payable" || (matchedLabel == "Total" && existing == "Detected Amount")) {
                labeledAmounts[value] = matchedLabel
            }
        }

        val allCandidates = labeledAmounts.keys.toList()
        val chosenAmount = grandTotalAmount ?: allCandidates.maxOrNull()

        val status = detectStatus(lower)
        val (kind, direction) = detectKindAndDirection(lower, defaultIsOutflow = true)
        val merchant = extractReceiptMerchant(lines)
        val explicitDate = extractExplicitDate(lower)
        val category = inferCategory("$lower ${merchant.lowercase(Locale.US)}", direction, kind)
        val finalKind = if (direction == TransactionDirection.OUTFLOW && DefaultCategories.isInvestmentCategory(category)) {
            TransactionKind.INVESTMENT
        } else kind

        val confidence = when {
            chosenAmount == null -> ParseConfidence.LOW
            grandTotalAmount != null && merchant != "Receipt Merchant" && explicitDate != null -> ParseConfidence.HIGH
            grandTotalAmount != null -> ParseConfidence.MEDIUM
            else -> ParseConfidence.LOW
        }

        return ParsedCandidate(
            counterparty = merchant,
            amountMinorUnits = chosenAmount,
            candidateAmountsMinorUnits = allCandidates.take(6),
            amountLabels = labeledAmounts,
            direction = direction,
            kind = finalKind,
            status = status,
            category = category,
            dateMillis = explicitDate,
            confidence = confidence,
            rawText = raw,
            source = source,
            notes = if (explicitDate == null) "No confident date detected on receipt" else null
        )
    }

    private fun extractVoiceAmounts(raw: String): List<Long> {
        val tagged = currencyAmountRegex.findAll(raw)
            .mapNotNull { MoneyUtils.parseToMinorUnits(it.groupValues[1]) }
            .toList()
        if (tagged.isNotEmpty()) return tagged.distinct()

        val trailing = trailingCurrencyRegex.findAll(raw)
            .mapNotNull { MoneyUtils.parseToMinorUnits(it.groupValues[1]) }
            .toList()
        if (trailing.isNotEmpty()) return trailing.distinct()

        return bareAmountRegex.findAll(raw)
            .mapNotNull { m ->
                val rawNum = m.groupValues[1]
                if (rawNum.length == 4 && rawNum.startsWith("20")) return@mapNotNull null
                MoneyUtils.parseToMinorUnits(rawNum)
            }
            .distinct()
            .toList()
    }

    private fun extractAmountsFromLine(line: String): List<Long> {
        val tagged = currencyAmountRegex.findAll(line)
            .mapNotNull { MoneyUtils.parseToMinorUnits(it.groupValues[1]) }
            .toList()
        if (tagged.isNotEmpty()) return tagged

        return bareAmountRegex.findAll(line)
            .mapNotNull { m ->
                val token = m.groupValues[1]
                if (token.length >= 9 && !token.contains(".")) return@mapNotNull null
                if (token.length == 4 && (token.startsWith("20") || token.startsWith("19"))) return@mapNotNull null
                if (token.contains(".") || token.contains(",")) {
                    MoneyUtils.parseToMinorUnits(token)
                } else if (line.contains(receiptLineAmountHintRegex)) {
                    MoneyUtils.parseToMinorUnits(token)
                } else {
                    null
                }
            }
            .toList()
    }

    private fun detectStatus(lower: String): TransactionStatus = when {
        listOf("failed", "declined", "unsuccessful", "not completed", "could not process").any { lower.contains(it) } ->
            TransactionStatus.FAILED
        listOf("reversed", "reversal").any { lower.contains(it) } ->
            TransactionStatus.REVERSED
        listOf("pending", "processing", "awaiting").any { lower.contains(it) } ->
            TransactionStatus.PENDING
        listOf("refunded", "refund successful").any { lower.contains(it) } ->
            TransactionStatus.REFUNDED
        listOf(
            "sent", "paid", "debited", "credited", "deposited", "received", "success", "completed",
            "approved", "spent", "charged", "withdrawn", "purchased", "deducted", "transferred"
        ).any { lower.contains(it) } ->
            TransactionStatus.SUCCESS
        else -> TransactionStatus.UNKNOWN
    }

    private fun detectKindAndDirection(
        lower: String,
        defaultIsOutflow: Boolean
    ): Pair<TransactionKind, TransactionDirection> {
        val receivedFromPeer = receivedFromPeerRegex.containsMatchIn(lower)
        val isRewardTeaser = rewardTeaserPhraseRegex.containsMatchIn(lower)
        val hasOutflowPhrase = listOf(
            "debited", "paid from", "sent from", "spent", "purchased",
            "your payment", "payment of", "payment for", "purchase on", "purchase at"
        ).any { lower.contains(it) }
        val hasEarnedIncome = !isRewardTeaser && lower.contains("earned")
        val hasInflowKeyword = hasEarnedIncome ||
            listOf("credited", "received", "got paid", "deposited", "income").any { lower.contains(it) }

        return when {
            lower.contains("cashback") -> TransactionKind.CASHBACK to TransactionDirection.INFLOW
            lower.contains("refund") -> TransactionKind.REFUND to TransactionDirection.INFLOW
            lower.contains("reversal") || lower.contains("reversed") -> TransactionKind.REVERSAL to TransactionDirection.INFLOW
            lower.contains("salary") || lower.contains("payroll") -> TransactionKind.SALARY to TransactionDirection.INFLOW
            listOf("self transfer", "transferred to own", "own account", "card bill payment").any { lower.contains(it) } ->
                TransactionKind.TRANSFER to TransactionDirection.TRANSFER
            receivedFromPeer ->
                TransactionKind.INCOME to TransactionDirection.INFLOW
            hasInflowKeyword && !hasOutflowPhrase ->
                TransactionKind.INCOME to TransactionDirection.INFLOW
            investmentRegex.containsMatchIn(lower) ->
                TransactionKind.INVESTMENT to TransactionDirection.OUTFLOW
            listOf(
                "sent", "paid", "debited", "spent", "bought", "purchased",
                "charged", "withdrawn", "deducted", "payment of", "your payment",
                "purchase on", "purchase at"
            ).any { lower.contains(it) } ->
                TransactionKind.EXPENSE to TransactionDirection.OUTFLOW
            defaultIsOutflow -> TransactionKind.EXPENSE to TransactionDirection.OUTFLOW
            else -> TransactionKind.INCOME to TransactionDirection.INFLOW
        }
    }

    private fun extractVoiceCounterparty(raw: String): String {
        for (pattern in voiceCounterpartyPatterns) {
            val match = pattern.find(raw)
            if (match != null) {
                val cleaned = match.groupValues[1].trim().trimEnd('.', ',', ';')
                if (cleaned.length >= 2 && cleaned.lowercase(Locale.US) !in setOf("rupees", "rs", "inr", "bucks", "dollars")) {
                    return cleaned.split(" ").joinToString(" ") { w ->
                        w.replaceFirstChar { it.titlecase(Locale.getDefault()) }
                    }
                }
            }
        }
        return "Unlabeled Entry"
    }

    private fun extractAlertCounterparty(
        cleaned: String,
        direction: TransactionDirection = TransactionDirection.OUTFLOW
    ): String {
        // 1. Handle HDFC/ICICI Info: UPI/ref/MERCHANT
        val infoUpiMatch = infoUpiRegex.find(cleaned)
        if (infoUpiMatch != null) {
            val candidate = sanitizeMerchant(infoUpiMatch.groupValues[1])
            if (candidate != null) return candidate
        }

        // 1b. Handle NEFT/RTGS/IMPS structured alerts:
        // "NEFT Cr-HSBC0110005-ERNST + YOUNG LLP-TARUNGIRI K R-HSBCN00123986706"
        val neftMatch = neftRtgsRegex.find(cleaned)
        if (neftMatch != null) {
            val candidate = sanitizeMerchant(neftMatch.groupValues[1])
            if (candidate != null) return candidate
        }

        // 2. Handle P2P UPI push notifications: "Katta Sirisha sent you ₹10 — HDFC bank account..."
        val peerSenderMatch = peerSenderRegex.find(cleaned)
        if (peerSenderMatch != null) {
            val candidate = sanitizeMerchant(peerSenderMatch.groupValues[1])
            if (candidate != null) return candidate
        }

        // 3. Handle VPA handles including masked ones like "VPA *ha95@okaxis"
        val vpaMatch = vpaRegex.find(cleaned)
        if (vpaMatch != null) {
            val fullVpa = vpaMatch.groupValues[1].trim()
            val handle = fullVpa.substringBefore("@").trim()
            val candidate = if (handle.contains("*")) fullVpa else handle.replace('.', ' ').trim()
            if (candidate.length >= 2) return candidate.take(38)
        }

        // Remove inline date/time clauses ("on 30-Dec-26", "on date 24Dec26", "on 2024-07-15:22:54:36")
        // so stacked prepositions and inline timestamps never pollute the merchant name.
        val withoutDateClauses = cleaned
            .replace(inlineDateClauseRegex, " ")
            .replace(whitespaceRegex, " ")

        // For INFLOW ("credited to Bank A/c from Sender"), prefer from/by before to/at;
        // for OUTFLOW, prefer to/at, then on (merchant/platform), then for, then from/by.
        val prepPatterns = if (direction == TransactionDirection.INFLOW) {
            inflowPrepPatterns
        } else {
            outflowPrepPatterns
        }
        for (pattern in prepPatterns) {
            for (match in pattern.findAll(withoutDateClauses)) {
                val rawCand = match.groupValues[1].trim()
                val sanitized = sanitizeMerchant(rawCand)
                if (sanitized != null) return sanitized
            }
        }
        return "Unknown Merchant"
    }

    private fun sanitizeMerchant(raw: String): String? {
        val candidate = raw.trim().trimEnd('.', ',', ';', '-', ':', '/')
        val lower = candidate.lowercase(Locale.US)
        if (candidate.length < 2) return null
        if (pureDateLikeRegex.matches(candidate)) return null
        if (lower.startsWith("a/c") || lower.startsWith("acct") || lower.startsWith("card ") || lower.startsWith("xx")) return null
        if (lower.startsWith("your ") || lower.startsWith("my ") || lower.startsWith("this ") || lower.startsWith("that ")) return null
        if (ownAccountDescriptorRegex.containsMatchIn(candidate)) return null
        if (lower in setOf(
                "upi", "neft", "imps", "rtgs", "card", "bank", "account", "your", "you",
                "dear", "customer", "user", "rs", "inr", "check", "view", "details", "balance", "here",
                "purchase", "order", "payment", "reward", "transaction", "txn", "claim", "cashback"
            )
        ) return null
        if (candidate.matches(maskedAccountOnlyRegex)) return null
        return candidate.take(38)
    }

    private fun mergeExplicitDateWithNotificationTime(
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

    private fun extractReceiptMerchant(lines: List<String>): String {
        val skipWords = listOf("tax invoice", "receipt", "bill", "gstin", "invoice", "date", "time", "order", "phone", "tel:", "www.", "http", "thank you")
        for (line in lines.take(5)) {
            val lower = line.lowercase(Locale.US)
            if (skipWords.any { lower.contains(it) }) continue
            if (line.length in 2..40 && line.any { it.isLetter() } && !line.matches(numericLineOnlyRegex)) {
                return line
            }
        }
        return "Receipt Merchant"
    }

    /** Strictly returns null unless a recognizable date word or pattern exists in text. */
    private fun extractExplicitDate(lower: String): Long? {
        if (lower.contains("today")) {
            return System.currentTimeMillis()
        }
        if (lower.contains("yesterday")) {
            return Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }.timeInMillis
        }

        // ISO: 2026-12-30
        val isoDate = isoDateRegex.find(lower)
        if (isoDate != null) {
            val y = isoDate.groupValues[1].toIntOrNull() ?: return null
            val m = isoDate.groupValues[2].toIntOrNull() ?: return null
            val d = isoDate.groupValues[3].toIntOrNull() ?: return null
            if (m in 1..12 && d in 1..31) return buildNoonMillis(y, m - 1, d)
        }

        // Named month with optional hyphen/slash/space & 2- or 4-digit year: "30-dec-26", "24dec26", "30 dec 2026"
        val dmyNamed = dmyNamedRegex.find(lower)
        if (dmyNamed != null) {
            val day = dmyNamed.groupValues[1]
            val mon = dmyNamed.groupValues[2].take(3)
            var yearInt = dmyNamed.groupValues[3].toIntOrNull()
                ?: Calendar.getInstance().get(Calendar.YEAR)
            if (yearInt < 100) yearInt += 2000
            return runCatching {
                val parsed = namedDateFmt.get()!!.parse("$day $mon $yearInt") ?: return null
                Calendar.getInstance().apply {
                    time = parsed
                    set(Calendar.HOUR_OF_DAY, 12)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }.getOrNull()
        }

        // Month-first: "dec 30, 2026"
        val mdyNamed = mdyNamedRegex.find(lower)
        if (mdyNamed != null) {
            val mon = mdyNamed.groupValues[1].take(3)
            val day = mdyNamed.groupValues[2]
            var yearInt = mdyNamed.groupValues[3].toIntOrNull()
                ?: Calendar.getInstance().get(Calendar.YEAR)
            if (yearInt < 100) yearInt += 2000
            return runCatching {
                val parsed = namedDateFmt.get()!!.parse("$day $mon $yearInt") ?: return null
                Calendar.getInstance().apply {
                    time = parsed
                    set(Calendar.HOUR_OF_DAY, 12)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }.timeInMillis
            }.getOrNull()
        }

        // Numeric: "30/12/26", "30-12-2026"
        val numericDate = numericDateRegex.find(lower)
        if (numericDate != null) {
            val day = numericDate.groupValues[1].toIntOrNull() ?: return null
            val month = numericDate.groupValues[2].toIntOrNull() ?: return null
            var year = numericDate.groupValues[3].toIntOrNull() ?: return null
            if (year < 100) year += 2000
            if (month in 1..12 && day in 1..31) return buildNoonMillis(year, month - 1, day)
        }

        // Day-month without year when explicitly prefixed with "on" (e.g. "On 16-07")
        val dayMonthOnly = dayMonthOnlyRegex.find(lower)
        if (dayMonthOnly != null) {
            val day = dayMonthOnly.groupValues[1].toIntOrNull() ?: return null
            val month = dayMonthOnly.groupValues[2].toIntOrNull() ?: return null
            val year = Calendar.getInstance().get(Calendar.YEAR)
            if (month in 1..12 && day in 1..31) return buildNoonMillis(year, month - 1, day)
        }

        return null
    }

    private fun buildNoonMillis(year: Int, zeroBasedMonth: Int, day: Int): Long =
        Calendar.getInstance().apply {
            set(year, zeroBasedMonth, day, 12, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun inferCategory(
        textLower: String,
        direction: TransactionDirection,
        kind: TransactionKind
    ): String {
        if (direction == TransactionDirection.TRANSFER) return "Self Transfer"
        if (kind == TransactionKind.CASHBACK) return "Cashback"
        if (kind == TransactionKind.REFUND || kind == TransactionKind.REVERSAL) return "Refund"
        if (kind == TransactionKind.SALARY) return "Salary"
        if (kind == TransactionKind.INVESTMENT ||
            (direction == TransactionDirection.OUTFLOW && investmentRegex.containsMatchIn(textLower))
        ) return DefaultCategories.INVESTMENTS_CATEGORY
        for ((category, keywords) in categoryKeywords) {
            if (category == "Cashback" && direction != TransactionDirection.INFLOW) continue
            if (keywords.any { textLower.contains(it) }) return category
        }
        return when (direction) {
            TransactionDirection.INFLOW -> "Other Income"
            TransactionDirection.OUTFLOW -> "Other Expense"
            TransactionDirection.TRANSFER -> "Self Transfer"
        }
    }
}
