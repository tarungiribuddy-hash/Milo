package com.example.integrations.upi

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.AboutMoneyApp
import com.example.data.local.AppPreferences
import com.example.domain.model.TransactionSource
import com.example.domain.parser.DuplicateDetector
import com.example.domain.parser.TransactionParser
import com.example.integrations.ai.AlertMessageClass
import com.example.integrations.ai.GeminiAlertParser
import com.example.integrations.ai.configureAppCheck
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Native UPI / Bank / SMS notification listener.
 * Always requires explicit user opt-in in Android Settings -> Notification Access.
 * - Automatically trusts the phone's currently configured Default SMS app (including custom SMS apps).
 * - Supports MessagingStyle (EXTRA_MESSAGES), InboxStyle (EXTRA_TEXT_LINES), BigTextStyle, and standard notifications.
 * - Ignores group summaries, ongoing banners, and short-term duplicate re-posts.
 * - Optionally restricts processing to known/default/user-approved SMS, UPI, and bank packages (blocking chat spoofing).
 */
class UpiNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var cachedPrefs: AppPreferences? = null
    @Volatile
    private var cachedDefaultSmsPkg: String? = null
    @Volatile
    private var lastDefaultSmsCheckMillis: Long = 0L
    private var prefsObserverStarted = false

    override fun onListenerConnected() {
        super.onListenerConnected()
        val app = application as? AboutMoneyApp ?: return
        cachedDefaultSmsPkg = getDefaultSmsPackage(this)
        lastDefaultSmsCheckMillis = System.currentTimeMillis()
        if (!prefsObserverStarted) {
            prefsObserverStarted = true
            scope.launch {
                app.container.preferencesManager.preferencesFlow.collect { prefs ->
                    cachedPrefs = prefs
                }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val pkg = sbn.packageName.orEmpty()
        if (pkg.isBlank() || pkg == packageName) return
        // Instant synchronous drop for chat/social apps (zero coroutine, DataStore, or IPC wakeup)
        if (pkg in blockedChatPackages) return

        val notification = sbn.notification ?: return
        // Skip ongoing banners & group summary wrappers that duplicate individual alerts
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val (title, bodyText) = extractTitleAndBody(extras) ?: return

        val app = application as? AboutMoneyApp ?: return
        val quickPrefs = cachedPrefs
        val now = System.currentTimeMillis()
        if (now - lastDefaultSmsCheckMillis > DEFAULT_SMS_CACHE_TTL_MS) {
            cachedDefaultSmsPkg = getDefaultSmsPackage(this)
            lastDefaultSmsCheckMillis = now
        }
        val defaultSmsPkg = cachedDefaultSmsPkg

        // Fast synchronous pre-filter before launching any coroutine or hitting DataStore/AI
        val isSmsQuick = isSmsPackage(pkg, defaultSmsPkg, quickPrefs?.customTrustedPackages ?: emptySet())
        val rawCombined = if (title.isNotBlank() && !bodyText.contains(title, ignoreCase = true)) {
            "$title — $bodyText"
        } else {
            bodyText
        }
        val preferredText = if (isSmsQuick && looksLikeFinancialAlert(bodyText)) {
            bodyText
        } else {
            rawCombined
        }
        val cleanedText = DuplicateDetector.stripCarrierPrefix(preferredText)
        val dltHeader = parseDltSenderHeader(title) ?: parseDltSenderHeader(preferredText)
        if (dltHeader?.category == DltCategory.PROMOTIONAL) return

        val ruleAlertMatch = looksLikeFinancialAlert(cleanedText)
        if (dltHeader?.category == DltCategory.GOVERNMENT && !ruleAlertMatch) return
        if (!ruleAlertMatch && isObviousOtpOrMandateNoise(cleanedText)) return

        val aiAllowedQuick = quickPrefs?.aiSmsParserEnabled ?: true
        val aiEligible = aiAllowedQuick && GeminiAlertParser.shouldCheckWithAi(cleanedText)
        if (!ruleAlertMatch && !aiEligible) return

        if (quickPrefs != null &&
            quickPrefs.restrictNotificationsToTrustedApps &&
            !isTrustedSourcePackage(pkg, defaultSmsPkg, quickPrefs.customTrustedPackages)
        ) {
            if (ruleAlertMatch && pkg !in blockedChatPackages) {
                recordBlockedAlertPackage(pkg)
            }
            return
        }

        val bodyHash = DuplicateDetector.hashText(cleanedText)
        val notifKey = "$pkg:$bodyHash"
        if (isRecentlyProcessed(notifKey, sbn.postTime)) return

        scope.launch {
            val prefs = cachedPrefs ?: app.container.preferencesManager.preferencesFlow.first().also {
                cachedPrefs = it
            }
            if (prefs.restrictNotificationsToTrustedApps &&
                !isTrustedSourcePackage(pkg, defaultSmsPkg, prefs.customTrustedPackages)
            ) {
                if (ruleAlertMatch && pkg !in blockedChatPackages) {
                    recordBlockedAlertPackage(pkg)
                }
                return@launch
            }
            if (!ruleAlertMatch && !(prefs.aiSmsParserEnabled && GeminiAlertParser.shouldCheckWithAi(cleanedText))) {
                return@launch
            }

            val appLabel = resolveAppLabel(this@UpiNotificationListenerService, pkg)
            val appDisplay = if (appLabel.isNotBlank() && !appLabel.equals(pkg, ignoreCase = true)) {
                "$appLabel ($pkg)"
            } else {
                pkg
            }
            val aiSourceHint = if (dltHeader != null) {
                "$appDisplay • DLT Sender: ${dltHeader.rawHeader} (${dltHeader.category.label})"
            } else {
                appDisplay
            }
            val highSignalBankAlert = isHighSignalBankAlert(cleanedText, dltHeader)

            if (prefs.aiSmsParserEnabled) {
                if (FirebaseApp.getApps(this@UpiNotificationListenerService).isEmpty()) {
                    configureAppCheck(this@UpiNotificationListenerService, null)
                }
                val aiOutcome = try {
                    GeminiAlertParser.analyzeAlert(
                        rawText = cleanedText,
                        source = TransactionSource.UPI_NOTIFICATION,
                        notificationTimestampMillis = sbn.postTime,
                        sourceAppHint = aiSourceHint
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "AI alert analysis failed; falling back to local rule parser", e)
                    null
                }

                if (aiOutcome != null) {
                    if (!aiOutcome.classification.isTransaction) {
                        val safeFallbackAllowed = highSignalBankAlert && aiOutcome.classification in setOf(
                            AlertMessageClass.NON_FINANCIAL,
                            AlertMessageClass.BALANCE_ONLY,
                            AlertMessageClass.REMINDER
                        )
                        if (!safeFallbackAllowed) {
                            if (aiOutcome.classification != AlertMessageClass.NON_FINANCIAL || ruleAlertMatch) {
                                app.container.repository.recordFilteredAlert(
                                    rawText = cleanedText,
                                    classificationLabel = aiOutcome.classification.label,
                                    reason = aiOutcome.reason,
                                    fileName = appDisplay,
                                    source = TransactionSource.UPI_NOTIFICATION,
                                    redactSensitiveText = prefs.redactRawAlertText
                                )
                            }
                            return@launch
                        }
                        Log.w(
                            TAG,
                            "AI classified high-signal bank alert as ${aiOutcome.classification.name}; falling back to local rules"
                        )
                    } else {
                        val aiCand = aiOutcome.candidate
                        if (aiCand != null && aiCand.amountMinorUnits != null) {
                            val annotated = aiCand.copy(
                                notes = listOfNotNull(aiCand.notes, "App: $appDisplay")
                                    .joinToString(" • ")
                                    .ifBlank { null }
                            )
                            app.container.repository.ingestParsedCandidate(
                                candidate = annotated,
                                currency = prefs.currency.code,
                                fileName = appDisplay,
                                forceDraft = !prefs.autoSaveHighConfidenceUpi,
                                checkDuplicates = prefs.duplicateDetectionEnabled,
                                redactSensitiveText = prefs.redactRawAlertText,
                                overrideRefId = aiOutcome.extractedReferenceId
                            )
                            return@launch
                        }
                    }
                }
            }

            // Offline / fallback rule-based parsing
            if (!ruleAlertMatch) return@launch
            val candidate = TransactionParser.parseUpiOrAlertText(
                rawText = cleanedText,
                source = TransactionSource.UPI_NOTIFICATION,
                notificationTimestampMillis = sbn.postTime
            )
            if (candidate.amountMinorUnits != null) {
                val annotatedCandidate = candidate.copy(
                    notes = listOfNotNull(candidate.notes, "App: $appDisplay")
                        .joinToString(" • ")
                        .ifBlank { null }
                )
                app.container.repository.ingestParsedCandidate(
                    candidate = annotatedCandidate,
                    currency = prefs.currency.code,
                    fileName = appDisplay,
                    forceDraft = !prefs.autoSaveHighConfidenceUpi,
                    checkDuplicates = prefs.duplicateDetectionEnabled,
                    redactSensitiveText = prefs.redactRawAlertText
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    companion object {
        private const val TAG = "UpiNotifListener"
        private const val DEFAULT_SMS_CACHE_TTL_MS = 60_000L
        private val _recentBlockedAlertPackages = MutableStateFlow<List<String>>(emptyList())
        val recentBlockedAlertPackages: StateFlow<List<String>> = _recentBlockedAlertPackages.asStateFlow()

        private fun recordBlockedAlertPackage(pkg: String) {
            val current = _recentBlockedAlertPackages.value
            if (pkg !in current) {
                _recentBlockedAlertPackages.value = (listOf(pkg) + current).take(5)
            }
        }

        fun dismissBlockedAlertPackage(pkg: String) {
            _recentBlockedAlertPackages.value = _recentBlockedAlertPackages.value.filterNot { it == pkg }
        }

        fun extractTitleAndBody(extras: Bundle): Pair<String, String>? {
            val title = (extras.getCharSequence(Notification.EXTRA_TITLE)
                ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE))
                ?.toString().orEmpty()

            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }

            // Handle MessagingStyle notifications used by many custom & modern SMS apps
            val messagingText = runCatching {
                val parcelables = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    extras.getParcelableArray(Notification.EXTRA_MESSAGES, Bundle::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    extras.getParcelableArray(Notification.EXTRA_MESSAGES)
                }
                parcelables?.mapNotNull { item ->
                    val b = item as? Bundle ?: return@mapNotNull null
                    val msgText = b.getCharSequence("text")?.toString()?.trim()?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val sender = b.getCharSequence("sender")?.toString()?.trim()?.takeIf { it.isNotBlank() }
                    if (sender != null && !msgText.contains(sender, ignoreCase = true) && looksLikeFinancialAlert(msgText)) {
                        msgText
                    } else if (sender != null && !msgText.contains(sender, ignoreCase = true)) {
                        "$sender — $msgText"
                    } else {
                        msgText
                    }
                }?.lastOrNull()
            }.getOrNull()

            val inboxLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotBlank() } }
                ?: emptyList()
            val lastFinancialLine = inboxLines.lastOrNull { looksLikeFinancialAlert(it) } ?: inboxLines.lastOrNull()

            val standardText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }

            val candidates = listOfNotNull(bigText, messagingText, lastFinancialLine, standardText)
            if (candidates.isEmpty()) return null

            val body = candidates.firstOrNull { looksLikeFinancialAlert(it) }
                ?: candidates.maxByOrNull { it.length }
                ?: return null
            return title to body
        }

        private val financialKeywords = listOf(
            "upi", "debited", "credited", "deposited", "deposit", "paid", "spent", "charged", "deducted",
            "withdrawn", "purchase", "purchased", "sent rs", "sent ₹", "sent inr",
            "sent you", "paid you",
            "received rs", "received ₹", "received inr", "inr", "rs.", "rs ", "₹",
            "refund", "cashback", "reversal", "reversed", "utr", "txn", "transaction",
            "a/c", "acct", "avl limit", "avl bal", "available limit", "available balance",
            "payment failed", "declined", "auto-debit", "mandate",
            "neft", "neft cr", "neft dr", "imps", "imps cr", "imps dr", "rtgs", "rtgs cr", "rtgs dr"
        )

        private val nonTransactionKeywords = listOf(
            "otp is", "one time password", "verification code", "do not share",
            "valid till", "requested money", "collect request", "has requested", "approve collect",
            "pre-approved", "apply now", "offer valid", "offer for ", "loan up to",
            "insta loan", "loan on credit card", "processing fee",
            "limit increase", "enjoy seamless spending", "celebrate festive", "lifetime free",
            "cashpoints", "benefits +", "recharge with", "get unlimited", "zero convenience fee",
            "up to rs", "up to ₹", "up to inr", "win up to", "win rs", "win ₹",
            "scratch card", "scratchcard", "unlock reward",
            "mandate is successfully cancelled", "mandate cancelled", "mandate canceled",
            "mandate revoked", "mandate paused", "mandate created", "mandate modified",
            "autopay cancelled", "autopay canceled", "autopay paused"
        )

        private val otpWordRegex = Regex("""(?i)\b(?:otp|one[\s-]?time[\s-]?password)\b""")
        private val promoOfferLinkRegex = Regex("""(?i)\b(?:t&c|apply\s+now|tap:|click\s+here)\b.*https?://|https?://.*\b(?:t&c|offer)\b""")
        private val dltHeaderRegex = Regex("""(?i)^([a-z0-9]{2})-([a-z0-9]{3,10})-([tspg])(?:\s*[—–\-:|]|$)""")
        private val highSignalBankRegex = Regex(
            """(?i)(?:\b(?:inr|rs\.?|₹)\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?.*?\b(?:deposited|credited|debited|spent|sent|withdrawn|deducted)\b|\b(?:neft|rtgs|imps)\s*(?:cr|dr|credit|debit)\b|\b(?:debited|credited)\s+by\s+[0-9])"""
        )

        enum class DltCategory(val suffix: String, val label: String) {
            TRANSACTIONAL("T", "Transactional"),
            SERVICE("S", "Service"),
            PROMOTIONAL("P", "Promotional"),
            GOVERNMENT("G", "Government")
        }

        data class DltSenderHeader(
            val rawHeader: String,
            val operatorCircle: String,
            val entityId: String,
            val category: DltCategory,
            val isNumericEntity: Boolean
        )

        fun parseDltSenderHeader(textOrSender: String): DltSenderHeader? {
            val trimmed = textOrSender.trim()
            val match = dltHeaderRegex.find(trimmed) ?: return null
            val prefix = match.groupValues[1].uppercase(Locale.US)
            val entity = match.groupValues[2].uppercase(Locale.US)
            val suffix = match.groupValues[3].uppercase(Locale.US)
            val category = DltCategory.entries.firstOrNull { it.suffix == suffix } ?: return null
            return DltSenderHeader(
                rawHeader = "$prefix-$entity-$suffix",
                operatorCircle = prefix,
                entityId = entity,
                category = category,
                isNumericEntity = entity.all { it.isDigit() }
            )
        }

        fun isPromotionalSenderHeader(textOrSender: String): Boolean =
            parseDltSenderHeader(textOrSender)?.category == DltCategory.PROMOTIONAL

        fun isHighSignalBankAlert(text: String, dltHeader: DltSenderHeader? = null): Boolean {
            if (dltHeader?.category == DltCategory.PROMOTIONAL) return false
            if (dltHeader?.category == DltCategory.GOVERNMENT) return false
            if (!looksLikeFinancialAlert(text)) return false
            return highSignalBankRegex.containsMatchIn(text)
        }

        fun isObviousOtpOrMandateNoise(text: String): Boolean {
            if (otpWordRegex.containsMatchIn(text)) return true
            val lower = text.lowercase(Locale.US)
            return lower.contains("verification code") ||
                lower.contains("do not share otp") ||
                lower.contains("mandate is successfully cancelled") ||
                lower.contains("mandate cancelled") ||
                lower.contains("mandate canceled")
        }

        private val blockedChatPackages = setOf(
            "com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger",
            "com.instagram.android", "com.facebook.orca", "com.discord",
            "com.Slack", "com.snapchat.android", "com.twitter.android"
        )

        private val trustedPackagePrefixes = listOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.oneplus.mms",
            "com.xiaomi.mms",
            "com.coloros.mms",
            "com.microsoft.android.smsorganizer", // Microsoft SMS Organizer
            "org.thoughtcrime.securesms",
            "com.google.android.apps.nbu.paisa.user", // Google Pay
            "com.phonepe.app",
            "net.one97.paytm",
            "in.org.npci.upiapp", // BHIM
            "com.dreamplug.androidapp", // CRED
            "in.amazon.mShop.android.shopping",
            "com.mobikwik_new",
            "com.freecharge.",
            "com.icicibank.",
            "com.csam.icici.",
            "com.snapwork.hdfc",
            "com.sbi.",
            "com.axis.",
            "com.msf.kbank", // Kotak
            "com.idfcfirstbank.",
            "com.yesbank.",
            "com.indusind.",
            "com.rblbank.",
            "com.fedmobile"
        )

        private val smsPackagePrefixes = listOf(
            "com.google.android.apps.messaging",
            "com.samsung.android.messaging",
            "com.android.mms",
            "com.oneplus.mms",
            "com.xiaomi.mms",
            "com.coloros.mms",
            "com.microsoft.android.smsorganizer"
        )

        fun getDefaultSmsPackage(context: Context): String? =
            runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()

        fun queryInstalledSmsPackages(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
            return resolved.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                if (pkg == context.packageName || pkg in blockedChatPackages) return@mapNotNull null
                val label = info.loadLabel(pm).toString().takeIf { it.isNotBlank() } ?: pkg
                pkg to label
            }.distinctBy { it.first }
        }

        fun resolveAppLabel(context: Context, pkg: String): String {
            return runCatching {
                val pm = context.packageManager
                val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getApplicationInfo(pkg, 0)
                }
                pm.getApplicationLabel(appInfo).toString()
            }.getOrDefault(pkg)
        }

        fun isSmsPackage(
            packageName: String,
            defaultSmsPackage: String? = null,
            customTrustedPackages: Set<String> = emptySet()
        ): Boolean {
            if (packageName.isBlank()) return false
            if (!defaultSmsPackage.isNullOrBlank() && packageName == defaultSmsPackage) return true
            if (packageName in customTrustedPackages) return true
            return smsPackagePrefixes.any { prefix -> packageName.startsWith(prefix, ignoreCase = true) }
        }

        fun isTrustedSourcePackage(
            packageName: String,
            defaultSmsPackage: String? = null,
            customTrustedPackages: Set<String> = emptySet()
        ): Boolean {
            if (packageName.isBlank()) return false
            if (packageName in blockedChatPackages) return false
            if (!defaultSmsPackage.isNullOrBlank() && packageName == defaultSmsPackage) return true
            if (packageName in customTrustedPackages) return true
            return trustedPackagePrefixes.any { prefix -> packageName.startsWith(prefix, ignoreCase = true) }
        }

        fun looksLikeFinancialAlert(text: String): Boolean {
            if (isPromotionalSenderHeader(text)) return false
            val lower = text.lowercase()
            if (otpWordRegex.containsMatchIn(lower)) return false
            if (nonTransactionKeywords.any { lower.contains(it) }) return false
            if (promoOfferLinkRegex.containsMatchIn(lower)) return false
            return financialKeywords.any { lower.contains(it) } &&
                lower.any { it.isDigit() }
        }

        fun isEnabledNotificationListener(context: Context): Boolean {
            val flat = Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            val target = ComponentName(context, UpiNotificationListenerService::class.java)
            return flat.split(":").any { componentStr ->
                ComponentName.unflattenFromString(componentStr) == target
            }
        }

        private const val RECENT_TTL_MS = 3 * 60 * 1000L
        private const val MAX_RECENT_CACHE = 100
        private val recentLock = Any()
        private val recentCache = LinkedHashMap<String, Long>(32, 0.75f, true)

        /** Drops identical re-posted notifications from the same package within 3 minutes. */
        internal fun isRecentlyProcessed(key: String, timestampMillis: Long): Boolean {
            synchronized(recentLock) {
                val now = timestampMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
                val iterator = recentCache.entries.iterator()
                while (iterator.hasNext()) {
                    val entry = iterator.next()
                    if (now - entry.value > RECENT_TTL_MS) iterator.remove()
                }
                val previous = recentCache[key]
                if (previous != null && kotlin.math.abs(now - previous) <= RECENT_TTL_MS) {
                    return true
                }
                recentCache[key] = now
                while (recentCache.size > MAX_RECENT_CACHE) {
                    val firstKey = recentCache.entries.firstOrNull()?.key ?: break
                    recentCache.remove(firstKey)
                }
                return false
            }
        }

        fun createSettingsIntent(): Intent =
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
    }
}
