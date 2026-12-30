package com.example.integrations.upi

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.AboutMoneyApp
import com.example.domain.model.TransactionSource
import com.example.domain.parser.DuplicateDetector
import com.example.domain.parser.TransactionParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Native UPI / Bank / SMS notification listener.
 * Always requires explicit user opt-in in Android Settings -> Notification Access.
 * - Ignores group summaries, ongoing banners, and short-term duplicate re-posts.
 * - Strips messaging-app sender/count wrappers before parsing and hashing.
 * - Optionally restricts processing to known SMS, UPI, and bank packages (blocking chat spoofing).
 * - Processes strictly on-device and respects raw-text redaction & duplicate checks.
 */
class UpiNotificationListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return

        val notification = sbn.notification ?: return
        // Skip ongoing banners & group summary wrappers that duplicate individual alerts
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val bodyText = bigText?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            ?: return
        val pkg = sbn.packageName.orEmpty()
        val rawCombined = if (title.isNotBlank() && !bodyText.contains(title, ignoreCase = true)) {
            "$title — $bodyText"
        } else {
            bodyText
        }
        val preferredText = if (isSmsPackage(pkg) && looksLikeFinancialAlert(bodyText)) {
            bodyText
        } else {
            rawCombined
        }
        val cleanedText = DuplicateDetector.stripCarrierPrefix(preferredText)
        if (!looksLikeFinancialAlert(cleanedText)) return

        val bodyHash = DuplicateDetector.hashText(cleanedText)
        val notifKey = "$pkg:$bodyHash"
        if (isRecentlyProcessed(notifKey, sbn.postTime)) return

        val app = application as? AboutMoneyApp ?: return
        scope.launch {
            val prefs = app.container.preferencesManager.preferencesFlow.first()
            if (prefs.restrictNotificationsToTrustedApps && !isTrustedSourcePackage(pkg)) {
                return@launch
            }
            val candidate = TransactionParser.parseUpiOrAlertText(
                rawText = cleanedText,
                source = TransactionSource.UPI_NOTIFICATION,
                notificationTimestampMillis = sbn.postTime
            )
            if (candidate.amountMinorUnits != null) {
                app.container.repository.ingestParsedCandidate(
                    candidate = candidate,
                    currency = prefs.currency.code,
                    fileName = pkg,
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
        private val financialKeywords = listOf(
            "upi", "debited", "credited", "paid", "spent", "charged", "deducted",
            "withdrawn", "purchase", "purchased", "sent rs", "sent ₹", "sent inr",
            "sent you", "paid you",
            "received rs", "received ₹", "received inr", "inr", "rs.", "rs ", "₹",
            "refund", "cashback", "reversal", "reversed", "utr", "txn", "transaction",
            "a/c", "acct", "avl limit", "avl bal", "available limit", "available balance",
            "payment failed", "declined", "auto-debit", "mandate", "neft", "imps", "rtgs"
        )

        private val nonTransactionKeywords = listOf(
            "otp is", "one time password", "verification code", "do not share",
            "requested money", "collect request", "has requested", "approve collect",
            "pre-approved", "apply now", "offer valid", "loan up to",
            "mandate is successfully cancelled", "mandate cancelled", "mandate canceled",
            "mandate revoked", "mandate paused", "mandate created", "mandate modified",
            "autopay cancelled", "autopay canceled", "autopay paused"
        )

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
            "com.coloros.mms"
        )

        fun isSmsPackage(packageName: String): Boolean =
            smsPackagePrefixes.any { prefix -> packageName.startsWith(prefix, ignoreCase = true) }

        fun isTrustedSourcePackage(packageName: String): Boolean {
            if (packageName.isBlank()) return false
            if (packageName in blockedChatPackages) return false
            return trustedPackagePrefixes.any { prefix -> packageName.startsWith(prefix, ignoreCase = true) }
        }

        fun looksLikeFinancialAlert(text: String): Boolean {
            val lower = text.lowercase()
            if (nonTransactionKeywords.any { lower.contains(it) }) return false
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
