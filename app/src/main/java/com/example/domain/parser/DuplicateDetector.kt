package com.example.domain.parser

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs

object DuplicateDetector {
    private const val THREE_MINUTES_MS = 3 * 60 * 1000L
    private const val TEN_MINUTES_MS = 10 * 60 * 1000L
    private const val THIRTY_MINUTES_MS = 30 * 60 * 1000L

    private val messageCountPrefixRegex = Regex(
        """^(?:\d+\s+(?:new\s+)?messages?|messages?)\s*[—–\-:|]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val senderHeaderPrefixRegex = Regex(
        """^(?:[A-Z]{2}-[A-Z0-9]{3,10}(?:-[A-Z])?|[A-Z]{4,12}\s*(?:bank|card|upi|pay)?)\s*[—–\-:|]\s*""",
        RegexOption.IGNORE_CASE
    )
    private val refIdRegex = Regex(
        """(?i)(?:upi\s*ref(?:\s*no\.?)?|utr(?:\s*no\.?)?|ref(?:\s*no\.?|\s*id)?|txn\s*(?:id|ref)|rrn|imps\s*ref)\s*[:#\-]?\s*([A-Z0-9]{8,22})"""
    )
    private val upiSlashRefRegex = Regex(
        """(?i)upi/([0-9]{8,20})/"""
    )
    private val upiParenRefRegex = Regex(
        """(?i)(?:^|[\s(\[])UPI\s+([0-9]{9,18})\b"""
    )
    private val neftRtgsRefRegex = Regex(
        """(?i)\b(?:NEFT|RTGS|IMPS)\s*(?:Cr|Dr|Credit|Debit)?[-/\s]+[A-Z]{4}0[A-Z0-9]{6}[-/][^.\n]+[-/]([A-Z0-9]{10,22})(?=[.;\s]|$)"""
    )
    private val cardLastFourRegex = Regex(
        """(?i)(?:card|a/c|acct|account)\s*(?:no\.?\s*)?(?:[xX*#]+|ending\s*(?:in\s*)?)\s*(\d{4})\b|(?:xx|x{1,6}|\*{1,4})\s*(\d{4})\b"""
    )
    private val whitespaceRegex = Regex("""\s+""")
    private val nonAlnumRegex = Regex("""[^a-z0-9]+""")
    private val hexDigits = "0123456789abcdef".toCharArray()

    private fun toHex(bytes: ByteArray, takeChars: Int): String {
        val sb = StringBuilder(takeChars)
        for (b in bytes) {
            if (sb.length >= takeChars) break
            val v = b.toInt() and 0xFF
            sb.append(hexDigits[v ushr 4])
            if (sb.length >= takeChars) break
            sb.append(hexDigits[v and 0x0F])
        }
        return sb.toString()
    }

    /** Removes volatile messaging-app title wrappers (e.g. "2 new messages —", "VM-ICICIB —"). */
    fun stripCarrierPrefix(raw: String): String {
        var cleaned = raw.trim()
        cleaned = cleaned.replace(messageCountPrefixRegex, "").trim()
        cleaned = cleaned.replace(senderHeaderPrefixRegex, "").trim()
        return cleaned
    }

    fun hashText(raw: String): String {
        val normalized = stripCarrierPrefix(raw)
            .lowercase(Locale.US)
            .replace(whitespaceRegex, " ")
            .trim()
        val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
        return toHex(digest, 24)
    }

    /** Computes a privacy-safe hash for an extracted UTR / UPI Ref / Txn ID. */
    fun hashReferenceId(refId: String): String {
        val normalized = refId.trim().uppercase(Locale.US)
        val digest = MessageDigest.getInstance("SHA-256").digest("ref:$normalized".toByteArray(Charsets.UTF_8))
        return toHex(digest, 16)
    }

    fun extractReferenceId(raw: String): String? {
        val direct = refIdRegex.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!direct.isNullOrBlank() && direct.any { it.isDigit() }) return direct.uppercase(Locale.US)
        val slash = upiSlashRefRegex.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!slash.isNullOrBlank()) return slash.uppercase(Locale.US)
        val upiSpace = upiParenRefRegex.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!upiSpace.isNullOrBlank()) return upiSpace.uppercase(Locale.US)
        val neft = neftRtgsRefRegex.find(raw)?.groupValues?.getOrNull(1)?.trim()
        if (!neft.isNullOrBlank() && neft.any { it.isDigit() }) return neft.uppercase(Locale.US)
        return null
    }

    fun extractCardLastFour(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val match = cardLastFourRegex.find(text) ?: return null
        return match.groupValues.drop(1).firstOrNull { it.isNotBlank() }
    }

    /** Packs body hash and optional hashed reference ID into sourceReference without exposing raw UTR. */
    fun packSourceReference(bodyHash: String, rawRefId: String?): String {
        return if (!rawRefId.isNullOrBlank()) {
            "$bodyHash|r:${hashReferenceId(rawRefId)}"
        } else {
            bodyHash
        }
    }

    fun extractBodyHash(packedRef: String?): String? =
        packedRef?.substringBefore("|r:")?.takeIf { it.isNotBlank() }

    fun extractPackedRefHash(packedRef: String?): String? =
        packedRef?.takeIf { it.contains("|r:") }?.substringAfter("|r:")?.takeIf { it.isNotBlank() }

    fun normalizeCounterparty(name: String): String =
        name.lowercase(Locale.US)
            .replace(nonAlnumRegex, " ")
            .trim()

    fun isLikelyDuplicate(
        existingHash: String?,
        existingAmount: Long,
        existingCounterparty: String,
        existingDateMillis: Long?,
        newHash: String,
        newAmount: Long?,
        newCounterparty: String,
        newDateMillis: Long?,
        existingRefHash: String? = null,
        newRefHash: String? = null,
        existingDirection: String? = null,
        newDirection: String? = null,
        existingCardLastFour: String? = null,
        newCardLastFour: String? = null,
        existingSource: String? = null,
        newSource: String? = null
    ): Boolean {
        val cleanExistingHash = extractBodyHash(existingHash)
        val cleanNewHash = extractBodyHash(newHash)
        if (!cleanExistingHash.isNullOrBlank() && cleanExistingHash == cleanNewHash) return true

        val resolvedExistingRef = existingRefHash ?: extractPackedRefHash(existingHash)
        val resolvedNewRef = newRefHash ?: extractPackedRefHash(newHash)
        if (!resolvedExistingRef.isNullOrBlank() && !resolvedNewRef.isNullOrBlank()) {
            return resolvedExistingRef == resolvedNewRef
        }

        if (newAmount == null || existingAmount != newAmount) return false
        if (existingDirection != null && newDirection != null && existingDirection != newDirection) return false

        val timeDiff = if (existingDateMillis != null && newDateMillis != null) {
            abs(existingDateMillis - newDateMillis)
        } else {
            null
        }

        val isCrossEmailNotification = (existingSource == "EMAIL" && newSource == "UPI_NOTIFICATION") ||
            (existingSource == "UPI_NOTIFICATION" && newSource == "EMAIL")
        val isAutoCapturePair = (existingSource == "UPI_NOTIFICATION" || existingSource == "EMAIL") &&
            (newSource == "UPI_NOTIFICATION" || newSource == "EMAIL")

        // Same card + exact amount catches SMS/push + delayed email echo with different merchant labels
        val cardEchoWindowMs = if (isCrossEmailNotification) THIRTY_MINUTES_MS else TEN_MINUTES_MS
        if (!existingCardLastFour.isNullOrBlank() &&
            !newCardLastFour.isNullOrBlank() &&
            existingCardLastFour == newCardLastFour &&
            timeDiff != null &&
            timeDiff <= cardEchoWindowMs
        ) {
            return true
        }

        // UPI app push (no cardLastFour, human name) + Bank SMS/Email (has cardLastFour, masked VPA)
        val missingCardEchoWindowMs = if (isCrossEmailNotification) TEN_MINUTES_MS else THREE_MINUTES_MS
        if (isAutoCapturePair &&
            (existingCardLastFour.isNullOrBlank() != newCardLastFour.isNullOrBlank()) &&
            timeDiff != null &&
            timeDiff <= missingCardEchoWindowMs
        ) {
            return true
        }

        val normExisting = normalizeCounterparty(existingCounterparty)
        val normNew = normalizeCounterparty(newCounterparty)
        val nameMatches = normExisting.isNotEmpty() && normNew.isNotEmpty() &&
            (normExisting == normNew || normExisting.contains(normNew) || normNew.contains(normExisting))
        if (!nameMatches) return false

        // Same amount + matching counterparty within 30 minutes
        return timeDiff != null && timeDiff <= THIRTY_MINUTES_MS
    }
}
