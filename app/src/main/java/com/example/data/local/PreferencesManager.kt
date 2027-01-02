package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.model.CurrencyOption
import com.example.domain.model.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "aboutmoney_prefs")

data class AppPreferences(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val currency: CurrencyOption = CurrencyOption.INR,
    val appIconId: String = "leaf_m",
    val appLockEnabled: Boolean = false,
    val hasPinSet: Boolean = false,
    val biometricUnlockEnabled: Boolean = true,
    val autoLockOnBackground: Boolean = true,
    val upiPrivacyAcknowledged: Boolean = false,
    val autoSaveHighConfidenceUpi: Boolean = true,
    val duplicateDetectionEnabled: Boolean = true,
    val restrictNotificationsToTrustedApps: Boolean = true,
    val redactRawAlertText: Boolean = true,
    val blockScreenshotsWhenLocked: Boolean = true,
    val hideWidgetAmountsWhenLocked: Boolean = true,
    val weeklyReportNotifEnabled: Boolean = true,
    val monthEndReportNotifEnabled: Boolean = true,
    val yearEndReportNotifEnabled: Boolean = true,
    val failedPinAttempts: Int = 0,
    val pinLockoutUntilMillis: Long = 0L,
    val pinHash: String = "",
    val pinSalt: String = "",
    val customTrustedPackages: Set<String> = emptySet(),
    val aiSmsParserEnabled: Boolean = true,
    val gmailSyncEnabled: Boolean = false,
    val gmailLastSyncMillis: Long = 0L,
    val gmailLastCursorMillis: Long = 0L,
    val gmailLastSyncSummary: String = "",
    val gmailSyncDaysBack: Int = 0, // 0 = new mail only (no old mail backfill)
    val gmailAutoSyncOnOpen: Boolean = true,
    val gmailBackgroundIntervalMinutes: Int = 0, // App open only (zero background wakeups)
    val gmailImportedMessageIds: Set<String> = emptySet()
)

class PreferencesManager(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CURRENCY = stringPreferencesKey("currency")
        val APP_ICON_ID = stringPreferencesKey("app_icon_id")
        val APP_LOCK_ENABLED = booleanPreferencesKey("app_lock_enabled")
        val BIOMETRIC_UNLOCK = booleanPreferencesKey("biometric_unlock_enabled")
        val AUTO_LOCK_BG = booleanPreferencesKey("auto_lock_bg")
        val UPI_PRIVACY_ACK = booleanPreferencesKey("upi_privacy_ack")
        val AUTO_SAVE_ALERTS_DIRECT = booleanPreferencesKey("auto_save_alerts_direct")
        val DUPLICATE_DETECTION = booleanPreferencesKey("duplicate_detection")
        val RESTRICT_TRUSTED_APPS = booleanPreferencesKey("restrict_trusted_apps")
        val REDACT_RAW_ALERT = booleanPreferencesKey("redact_raw_alert")
        val BLOCK_SCREENSHOTS = booleanPreferencesKey("block_screenshots")
        val HIDE_WIDGET_AMOUNTS = booleanPreferencesKey("hide_widget_amounts")
        val WEEKLY_REPORT_NOTIF = booleanPreferencesKey("weekly_report_notif")
        val MONTH_END_REPORT_NOTIF = booleanPreferencesKey("month_end_report_notif")
        val YEAR_END_REPORT_NOTIF = booleanPreferencesKey("year_end_report_notif")
        val FAILED_PIN_ATTEMPTS = intPreferencesKey("failed_pin_attempts")
        val PIN_LOCKOUT_UNTIL = longPreferencesKey("pin_lockout_until")
        val PIN_HASH = stringPreferencesKey("pin_hash")
        val PIN_SALT = stringPreferencesKey("pin_salt")
        val CUSTOM_TRUSTED_PACKAGES = stringSetPreferencesKey("custom_trusted_packages")
        val AI_SMS_PARSER_ENABLED = booleanPreferencesKey("ai_sms_parser_enabled")
        val GMAIL_SYNC_ENABLED = booleanPreferencesKey("gmail_sync_enabled")
        val GMAIL_LAST_SYNC_MILLIS = longPreferencesKey("gmail_last_sync_millis")
        val GMAIL_LAST_CURSOR_MILLIS = longPreferencesKey("gmail_last_cursor_millis")
        val GMAIL_LAST_SYNC_SUMMARY = stringPreferencesKey("gmail_last_sync_summary")
        val GMAIL_SYNC_DAYS_BACK = intPreferencesKey("gmail_sync_days_back")
        val GMAIL_AUTO_SYNC_ON_OPEN = booleanPreferencesKey("gmail_auto_sync_on_open")
        val GMAIL_BG_INTERVAL_MINUTES = intPreferencesKey("gmail_bg_interval_minutes")
        val GMAIL_IMPORTED_IDS = stringSetPreferencesKey("gmail_imported_ids")
    }

    val preferencesFlow: Flow<AppPreferences> = context.dataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { name ->
            ThemeMode.entries.firstOrNull { it.name == name }
        } ?: ThemeMode.SYSTEM
        val currency = CurrencyOption.fromCode(prefs[Keys.CURRENCY] ?: "INR")
        val hash = prefs[Keys.PIN_HASH].orEmpty()
        AppPreferences(
            themeMode = theme,
            currency = currency,
            appIconId = prefs[Keys.APP_ICON_ID] ?: "leaf_m",
            appLockEnabled = (prefs[Keys.APP_LOCK_ENABLED] ?: false) && hash.isNotEmpty(),
            hasPinSet = hash.isNotEmpty(),
            biometricUnlockEnabled = prefs[Keys.BIOMETRIC_UNLOCK] ?: true,
            autoLockOnBackground = prefs[Keys.AUTO_LOCK_BG] ?: true,
            upiPrivacyAcknowledged = prefs[Keys.UPI_PRIVACY_ACK] ?: false,
            autoSaveHighConfidenceUpi = prefs[Keys.AUTO_SAVE_ALERTS_DIRECT] ?: true,
            duplicateDetectionEnabled = prefs[Keys.DUPLICATE_DETECTION] ?: true,
            restrictNotificationsToTrustedApps = prefs[Keys.RESTRICT_TRUSTED_APPS] ?: true,
            redactRawAlertText = prefs[Keys.REDACT_RAW_ALERT] ?: true,
            blockScreenshotsWhenLocked = prefs[Keys.BLOCK_SCREENSHOTS] ?: true,
            hideWidgetAmountsWhenLocked = prefs[Keys.HIDE_WIDGET_AMOUNTS] ?: true,
            weeklyReportNotifEnabled = prefs[Keys.WEEKLY_REPORT_NOTIF] ?: true,
            monthEndReportNotifEnabled = prefs[Keys.MONTH_END_REPORT_NOTIF] ?: true,
            yearEndReportNotifEnabled = prefs[Keys.YEAR_END_REPORT_NOTIF] ?: true,
            failedPinAttempts = prefs[Keys.FAILED_PIN_ATTEMPTS] ?: 0,
            pinLockoutUntilMillis = prefs[Keys.PIN_LOCKOUT_UNTIL] ?: 0L,
            pinHash = hash,
            pinSalt = prefs[Keys.PIN_SALT].orEmpty(),
            customTrustedPackages = prefs[Keys.CUSTOM_TRUSTED_PACKAGES] ?: emptySet(),
            aiSmsParserEnabled = prefs[Keys.AI_SMS_PARSER_ENABLED] ?: true,
            gmailSyncEnabled = prefs[Keys.GMAIL_SYNC_ENABLED] ?: false,
            gmailLastSyncMillis = prefs[Keys.GMAIL_LAST_SYNC_MILLIS] ?: 0L,
            gmailLastCursorMillis = prefs[Keys.GMAIL_LAST_CURSOR_MILLIS] ?: 0L,
            gmailLastSyncSummary = prefs[Keys.GMAIL_LAST_SYNC_SUMMARY].orEmpty(),
            gmailSyncDaysBack = prefs[Keys.GMAIL_SYNC_DAYS_BACK] ?: 0,
            gmailAutoSyncOnOpen = prefs[Keys.GMAIL_AUTO_SYNC_ON_OPEN] ?: true,
            gmailBackgroundIntervalMinutes = 0,
            gmailImportedMessageIds = prefs[Keys.GMAIL_IMPORTED_IDS] ?: emptySet()
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setCurrency(currency: CurrencyOption) {
        context.dataStore.edit { it[Keys.CURRENCY] = currency.code }
    }

    suspend fun setAppIconId(iconId: String) {
        context.dataStore.edit { it[Keys.APP_ICON_ID] = iconId }
    }

    suspend fun setUpiPrivacyAcknowledged(ack: Boolean) {
        context.dataStore.edit { it[Keys.UPI_PRIVACY_ACK] = ack }
    }

    suspend fun setAutoSaveHighConfidenceUpi(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SAVE_ALERTS_DIRECT] = enabled }
    }

    suspend fun setDuplicateDetectionEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.DUPLICATE_DETECTION] = enabled }
    }

    suspend fun setRestrictNotificationsToTrustedApps(enabled: Boolean) {
        context.dataStore.edit { it[Keys.RESTRICT_TRUSTED_APPS] = enabled }
    }

    suspend fun addCustomTrustedPackage(pkg: String) {
        val cleaned = pkg.trim()
        if (cleaned.isEmpty()) return
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_TRUSTED_PACKAGES] ?: emptySet()
            prefs[Keys.CUSTOM_TRUSTED_PACKAGES] = current + cleaned
        }
    }

    suspend fun removeCustomTrustedPackage(pkg: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.CUSTOM_TRUSTED_PACKAGES] ?: emptySet()
            prefs[Keys.CUSTOM_TRUSTED_PACKAGES] = current - pkg
        }
    }

    suspend fun setRedactRawAlertText(enabled: Boolean) {
        context.dataStore.edit { it[Keys.REDACT_RAW_ALERT] = enabled }
    }

    suspend fun setAiSmsParserEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AI_SMS_PARSER_ENABLED] = enabled }
    }

    suspend fun setGmailSyncDaysBack(days: Int) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GMAIL_SYNC_DAYS_BACK] = days.coerceIn(0, 30)
            // Reset cursor when the user explicitly selects a new backfill window (or New only)
            prefs[Keys.GMAIL_LAST_CURSOR_MILLIS] = 0L
        }
    }

    suspend fun setGmailAutoSyncOnOpen(enabled: Boolean) {
        context.dataStore.edit { it[Keys.GMAIL_AUTO_SYNC_ON_OPEN] = enabled }
    }

    suspend fun setGmailBackgroundIntervalMinutes(minutes: Int) {
        val allowed = if (minutes in setOf(0, 15, 30, 60)) minutes else 15
        context.dataStore.edit { it[Keys.GMAIL_BG_INTERVAL_MINUTES] = allowed }
    }

    suspend fun recordGmailSyncSuccess(
        newScannedIds: Set<String>,
        summaryText: String,
        nextCursorMillis: Long,
        syncTimeMillis: Long = System.currentTimeMillis()
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.GMAIL_SYNC_ENABLED] = true
            prefs[Keys.GMAIL_LAST_SYNC_MILLIS] = syncTimeMillis
            val existingCursor = prefs[Keys.GMAIL_LAST_CURSOR_MILLIS] ?: 0L
            prefs[Keys.GMAIL_LAST_CURSOR_MILLIS] = maxOf(existingCursor, nextCursorMillis)
            prefs[Keys.GMAIL_LAST_SYNC_SUMMARY] = summaryText
            val merged = (prefs[Keys.GMAIL_IMPORTED_IDS] ?: emptySet()) + newScannedIds
            // Cap stored message IDs so DataStore stays tiny
            prefs[Keys.GMAIL_IMPORTED_IDS] = if (merged.size > 300) {
                merged.toList().takeLast(300).toSet()
            } else {
                merged
            }
        }
    }

    suspend fun clearGmailSyncState() {
        context.dataStore.edit { prefs ->
            prefs[Keys.GMAIL_SYNC_ENABLED] = false
            prefs[Keys.GMAIL_LAST_SYNC_MILLIS] = 0L
            prefs[Keys.GMAIL_LAST_CURSOR_MILLIS] = 0L
            prefs[Keys.GMAIL_LAST_SYNC_SUMMARY] = ""
        }
    }

    suspend fun setBlockScreenshotsWhenLocked(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BLOCK_SCREENSHOTS] = enabled }
    }

    suspend fun setHideWidgetAmountsWhenLocked(enabled: Boolean) {
        context.dataStore.edit { it[Keys.HIDE_WIDGET_AMOUNTS] = enabled }
    }

    suspend fun setWeeklyReportNotifEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.WEEKLY_REPORT_NOTIF] = enabled }
    }

    suspend fun setMonthEndReportNotifEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.MONTH_END_REPORT_NOTIF] = enabled }
    }

    suspend fun setYearEndReportNotifEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.YEAR_END_REPORT_NOTIF] = enabled }
    }

    suspend fun setBiometricUnlockEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.BIOMETRIC_UNLOCK] = enabled }
    }

    suspend fun setAutoLockOnBackground(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_LOCK_BG] = enabled }
    }

    suspend fun setPin(pin: String) {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltHex = saltBytes.joinToString("") { "%02x".format(it) }
        val hash = PBKDF2_PREFIX + hashPinPbkdf2(pin, saltBytes)
        context.dataStore.edit {
            it[Keys.PIN_SALT] = saltHex
            it[Keys.PIN_HASH] = hash
            it[Keys.APP_LOCK_ENABLED] = true
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun recordFailedPinAttempt(currentAttempts: Int): Long {
        val next = currentAttempts + 1
        val lockoutMs = when {
            next < 5 -> 0L
            next < 8 -> 30_000L
            next < 10 -> 120_000L
            else -> 300_000L
        }
        val until = if (lockoutMs > 0L) System.currentTimeMillis() + lockoutMs else 0L
        context.dataStore.edit {
            it[Keys.FAILED_PIN_ATTEMPTS] = next
            it[Keys.PIN_LOCKOUT_UNTIL] = until
        }
        return until
    }

    suspend fun resetFailedPinAttempts() {
        context.dataStore.edit {
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun disableAppLock() {
        context.dataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = false
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    suspend fun clearPin() {
        context.dataStore.edit {
            it[Keys.APP_LOCK_ENABLED] = false
            it.remove(Keys.PIN_HASH)
            it.remove(Keys.PIN_SALT)
            it[Keys.FAILED_PIN_ATTEMPTS] = 0
            it[Keys.PIN_LOCKOUT_UNTIL] = 0L
        }
    }

    fun isPinLockedOut(prefs: AppPreferences, nowMillis: Long = System.currentTimeMillis()): Boolean =
        prefs.pinLockoutUntilMillis > nowMillis

    fun verifyPin(enteredPin: String, prefs: AppPreferences): Boolean {
        if (prefs.pinHash.isEmpty() || prefs.pinSalt.isEmpty()) return true
        return if (prefs.pinHash.startsWith(PBKDF2_PREFIX)) {
            val expectedHex = prefs.pinHash.removePrefix(PBKDF2_PREFIX)
            val saltBytes = hexToBytes(prefs.pinSalt) ?: return false
            constantTimeEquals(hashPinPbkdf2(enteredPin, saltBytes), expectedHex)
        } else {
            // Backward compatibility for legacy single-pass SHA-256 PINs
            constantTimeEquals(hashPinLegacySha256(enteredPin, prefs.pinSalt), prefs.pinHash)
        }
    }

    private fun hashPinPbkdf2(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        spec.clearPassword()
        return derived.joinToString("") { "%02x".format(it) }
    }

    private fun hashPinLegacySha256(pin: String, salt: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$salt:$pin".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        return MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8), b.toByteArray(Charsets.UTF_8))
    }

    private fun hexToBytes(hex: String): ByteArray? {
        if (hex.length % 2 != 0) return null
        return runCatching {
            ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    companion object {
        private const val PBKDF2_PREFIX = "v2:"
        private const val PBKDF2_ITERATIONS = 100_000
    }
}
