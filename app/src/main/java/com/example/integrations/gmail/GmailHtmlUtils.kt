package com.example.integrations.gmail

import java.util.Locale

/**
 * Pure Kotlin helpers for safely converting Gmail HTML/text alerts into clean plain text,
 * building targeted Gmail search queries, and filtering out non-transaction emails
 * before calling Gemini AI or saving to the ledger.
 */
object GmailHtmlUtils {

    const val GMAIL_READONLY_SCOPE = "https://www.googleapis.com/auth/gmail.readonly"

    private val scriptStyleHeadRegex = Regex(
        """(?is)<(?:script|style|head|noscript|title)\b[^>]*>.*?</(?:script|style|head|noscript|title)>"""
    )
    private val htmlCommentRegex = Regex("""(?s)<!--.*?-->""")
    private val blockBreakRegex = Regex("""(?i)</?(?:br|p|div|tr|li|h[1-6]|table|tbody|thead|section|article)\b[^>]*>""")
    private val cellSepRegex = Regex("""(?i)</?(?:td|th)\b[^>]*>""")
    private val anyTagRegex = Regex("""(?s)<[^>]+>""")
    private val numericEntityDecRegex = Regex("""&#(\d{1,7});""")
    private val numericEntityHexRegex = Regex("""&#[xX]([0-9a-fA-F]{1,6});""")
    private val multiSpaceRegex = Regex("""[ \t\r\u00A0]+""")
    private val multiNewlineRegex = Regex("""\n\s*\n+""")

    private val otpOrAuthRegex = Regex(
        """(?i)\b(?:one[- ]?time\s+password|otp\s+(?:is|for)|verification\s+code|do\s+not\s+share\s+(?:this\s+)?otp|valid\s+till|login\s+alert|new\s+sign[- ]?in|password\s+reset)\b"""
    )
    private val strongPromoRegex = Regex(
        """(?i)\b(?:pre[- ]?approved|lifetime\s+free|free\s+limit\s+increase|instant\s+loan\s+offer|festive\s+treats|unsubscribe|newsletter|webinar|flash\s+sale|flat\s+\d+%\s+off|up\s+to\s+\d+%\s+off|exclusive\s+offer|recharge\s+with\s+rs\.?\s*\d+\s*&\s*get)\b"""
    )
    private val mandateNonTxnRegex = Regex(
        """(?i)\b(?:mandate\s+(?:is\s+)?(?:successfully\s+)?(?:cancelled|canceled|paused|revoked|registered|created|updated|modified)|autopay\s+(?:cancelled|paused|registered|created|setup))\b"""
    )
    private val txnActionRegex = Regex(
        """(?i)\b(?:debited|credited|deposited|spent|paid|sent|received|withdrawn|charged|purchased|deducted|transferred|refund(?:ed)?|reversed|cashback|salary|sip\s+(?:executed|processed|debited|allotted)|premium\s+paid|neft|rtgs|imps|upi\s*(?:ref|txn|payment)|transaction\s+alert|credit\s+alert|debit\s+alert)\b"""
    )
    private val amountRegex = Regex(
        """(?i)(?:₹|rs\.?|inr|\$|usd|€|eur|£|gbp)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?|\b(?:debited|credited|deposited)\s+(?:by|for|with)\s+[0-9][0-9,]*(?:\.[0-9]{1,2})?"""
    )
    private val emailBoilerplateCutRegex = Regex(
        """(?i)(?:\n\s*(?:warm\s+regards|best\s+regards|regards|sincerely|disclaimer\s*:|this\s+is\s+an?\s+(?:auto[- ]?generated|system[- ]?generated)|please\s+do\s+not\s+reply|to\s+unsubscribe|for\s+any\s+queries,\s*please\s+call|manage\s+your\s+notification\s+preferences|confidentiality\s+notice)).*$""",
        setOf(RegexOption.DOT_MATCHES_ALL)
    )

    private val safeMessageIdRegex = Regex("""^[A-Za-z0-9_-]{1,128}$""")

    fun isValidMessageId(id: String): Boolean = safeMessageIdRegex.matches(id)

    private const val BASE_TXN_FILTER =
        "(debited OR credited OR deposited OR spent OR \"Transaction Alert\" OR \"Credit Alert\" " +
            "OR \"Debit Alert\" OR \"UPI\" OR \"NEFT\" OR \"RTGS\" OR \"IMPS\" OR \"Payment\" " +
            "OR \"Mutual Fund\" OR \"SIP\" OR \"LIC\" OR \"Zerodha\" OR \"Groww\" OR \"Refund\" OR \"Cashback\") " +
            "-in:spam -in:trash -category:promotions -category:social"

    /**
     * Builds an incremental Gmail query so only new mail is fetched after initial setup.
     * - When `afterCursorMillis > 0`, queries `after:<epochSec - 120>` (2-minute overlap buffer for delivery skew).
     * - Otherwise when `daysBack > 0`, performs a bounded backfill using `newer_than:<days>d`.
     * - When both are 0, returns an empty string so the caller records a baseline watermark without fetching old mail.
     */
    fun buildIncrementalQuery(afterCursorMillis: Long, daysBack: Int): String {
        return when {
            afterCursorMillis > 0L -> {
                val afterSec = ((afterCursorMillis / 1000L) - 120L).coerceAtLeast(0L)
                "after:$afterSec $BASE_TXN_FILTER"
            }
            daysBack > 0 -> {
                val safeDays = daysBack.coerceIn(1, 365)
                "newer_than:${safeDays}d $BASE_TXN_FILTER"
            }
            else -> ""
        }
    }

    fun buildSearchQuery(daysBack: Int): String = buildIncrementalQuery(0L, daysBack)

    /**
     * Converts raw HTML email content into clean plain text without using WebView.
     * Strips scripts, styles, comments, and all markup tags safely.
     */
    fun htmlToPlainText(html: String): String {
        if (html.isBlank()) return ""
        val withoutNoise = html
            .replace(htmlCommentRegex, " ")
            .replace(scriptStyleHeadRegex, " ")
            .replace(blockBreakRegex, "\n")
            .replace(cellSepRegex, " ")
            .replace(anyTagRegex, " ")
        val decoded = decodeHtmlEntities(withoutNoise)
        return decoded
            .replace(multiSpaceRegex, " ")
            .replace(Regex(""" *\n *"""), "\n")
            .replace(multiNewlineRegex, "\n")
            .trim()
    }

    private fun decodeHtmlEntities(input: String): String {
        var text = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&rupee;", "₹")
            .replace("&mdash;", "—")
            .replace("&ndash;", "–")
        text = numericEntityDecRegex.replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull()
            if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else " "
        }
        text = numericEntityHexRegex.replace(text) { m ->
            val code = m.groupValues[1].toIntOrNull(16)
            if (code != null && code in 32..0x10FFFF) String(Character.toChars(code)) else " "
        }
        return text
    }

    /**
     * Fast pre-filter before sending an email body to Gemini AI or the local parser.
     * Rejects OTPs, login notices, cancelled mandates, newsletters, and promotional offers.
     */
    fun looksLikeTransactionEmail(sender: String, subject: String, body: String): Boolean {
        val headerText = "$sender $subject"
        val combined = "$headerText\n$body"
        if (combined.length < 15) return false

        val hasAmount = amountRegex.containsMatchIn(combined)
        val hasTxnAction = txnActionRegex.containsMatchIn(combined)
        if (!hasAmount || !hasTxnAction) return false

        // Reject pure OTP / login / 2FA alerts even when merchant and amount appear in subject/body
        if (otpOrAuthRegex.containsMatchIn(combined) &&
            !combined.lowercase(Locale.US).let { it.contains("has been debited") || it.contains("has been credited") || it.contains("deposited in") }
        ) {
            return false
        }

        // Reject mandate setup/cancel notices without an actual charge
        if (mandateNonTxnRegex.containsMatchIn(combined) &&
            !combined.lowercase(Locale.US).let { it.contains("has been debited") || it.contains("was debited") || it.contains("spent on") }
        ) {
            return false
        }

        // Reject promotional / marketing blasts
        if (strongPromoRegex.containsMatchIn(headerText) ||
            (strongPromoRegex.containsMatchIn(body) &&
                !Regex("""(?i)\b(?:debited|credited|deposited|spent\s+(?:on|using)|ref\s*(?:no)?[:.\s]*\d{8,}|neft\s*cr)\b""").containsMatchIn(combined))
        ) {
            return false
        }

        return true
    }

    /**
     * Produces a compact plain-text representation focused on the alert itself,
     * stripping email signatures/disclaimers so parsing is accurate and token-light.
     */
    fun compactForParsing(subject: String, sender: String, plainBody: String, maxChars: Int = 1500): String {
        val cleanedBody = plainBody
            .replace(emailBoilerplateCutRegex, "")
            .replace(multiSpaceRegex, " ")
            .replace(multiNewlineRegex, "\n")
            .trim()
        val parts = buildList {
            if (subject.isNotBlank()) add(subject.trim())
            if (cleanedBody.isNotBlank()) add(cleanedBody)
            else if (sender.isNotBlank()) add("From: ${sender.trim()}")
        }
        return parts.joinToString("\n").take(maxChars).trim()
    }
}
