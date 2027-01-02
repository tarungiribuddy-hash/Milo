package com.example.integrations.gmail

import android.app.PendingIntent
import android.content.Context
import android.util.Base64
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface GmailAuthOutcome {
    data class Authorized(val accessToken: String) : GmailAuthOutcome
    data class NeedsResolution(val pendingIntent: PendingIntent) : GmailAuthOutcome
}

data class GmailAlertMessage(
    val id: String,
    val from: String,
    val subject: String,
    val bodyPlainText: String,
    val internalDateMillis: Long?
)

class GmailApiException(
    val statusCode: Int,
    override val message: String
) : Exception(message)

/**
 * Lightweight Gmail API v1 client using Google Identity Services AuthorizationClient
 * and standard HTTPS HttpURLConnection (no Retrofit/OkHttp overhead).
 *
 * Security guarantees:
 * - Requests ONLY the read-only Gmail scope (`gmail.readonly`).
 * - Access tokens are kept strictly in memory and never persisted to disk or logged.
 * - Message IDs are validated against `[A-Za-z0-9_-]{1,128}` before URL interpolation.
 * - All network calls use HTTPS directly to `gmail.googleapis.com`.
 */
object GmailApiClient {

    private const val GMAIL_BASE_URL = "https://gmail.googleapis.com/gmail/v1/users/me"
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000

    private val gmailScope = Scope(GmailHtmlUtils.GMAIL_READONLY_SCOPE)

    suspend fun authorizeReadOnly(context: Context): GmailAuthOutcome =
        suspendCancellableCoroutine { cont ->
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(gmailScope))
                .build()
            Identity.getAuthorizationClient(context)
                .authorize(request)
                .addOnSuccessListener { result ->
                    if (!cont.isActive) return@addOnSuccessListener
                    val pendingIntent = result.pendingIntent
                    val token = result.accessToken
                    when {
                        result.hasResolution() && pendingIntent != null -> {
                            cont.resume(GmailAuthOutcome.NeedsResolution(pendingIntent))
                        }
                        !token.isNullOrBlank() -> {
                            cont.resume(GmailAuthOutcome.Authorized(token))
                        }
                        else -> {
                            cont.resumeWithException(
                                IllegalStateException("Google did not return an access token for Gmail.")
                            )
                        }
                    }
                }
                .addOnFailureListener { e ->
                    if (cont.isActive) cont.resumeWithException(e)
                }
        }

    suspend fun clearToken(context: Context, token: String?) {
        if (token.isNullOrBlank()) return
        runCatching {
            suspendCancellableCoroutine<Unit> { cont ->
                Identity.getAuthorizationClient(context)
                    .clearToken(ClearTokenRequest.builder().setToken(token).build())
                    .addOnSuccessListener { if (cont.isActive) cont.resume(Unit) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(Unit) }
            }
        }
    }

    /**
     * Attempts to fetch an access token without showing any interactive UI.
     * Returns null when user interaction is required or authorization fails.
     */
    suspend fun trySilentAuthorize(context: Context): String? =
        runCatching {
            when (val outcome = authorizeReadOnly(context)) {
                is GmailAuthOutcome.Authorized -> outcome.accessToken
                is GmailAuthOutcome.NeedsResolution -> null
            }
        }.getOrNull()

    suspend fun listTransactionMessageIds(
        accessToken: String,
        afterCursorMillis: Long = 0L,
        daysBack: Int = 0,
        maxResults: Int = 20
    ): List<String> = withContext(Dispatchers.IO) {
        val query = GmailHtmlUtils.buildIncrementalQuery(afterCursorMillis, daysBack)
        if (query.isBlank()) return@withContext emptyList()
        val encodedQuery = URLEncoder.encode(query, Charsets.UTF_8.name())
        val limit = maxResults.coerceIn(1, 50)
        val url = "$GMAIL_BASE_URL/messages?q=$encodedQuery&maxResults=$limit"
        val body = httpGetJson(url, accessToken)
        val json = JSONObject(body)
        val messages = json.optJSONArray("messages") ?: return@withContext emptyList()
        buildList {
            for (i in 0 until messages.length()) {
                val id = messages.optJSONObject(i)?.optString("id").orEmpty()
                if (GmailHtmlUtils.isValidMessageId(id)) {
                    add(id)
                }
            }
        }
    }

    suspend fun fetchMessage(
        accessToken: String,
        messageId: String
    ): GmailAlertMessage = withContext(Dispatchers.IO) {
        require(GmailHtmlUtils.isValidMessageId(messageId)) { "Invalid Gmail message ID." }
        val url = "$GMAIL_BASE_URL/messages/$messageId?format=full"
        val body = httpGetJson(url, accessToken)
        val json = JSONObject(body)
        val internalDateMillis = json.optString("internalDate").toLongOrNull()
        val snippet = json.optString("snippet").orEmpty()
        val payload = json.optJSONObject("payload")

        var from = ""
        var subject = ""
        val headers = payload?.optJSONArray("headers")
        if (headers != null) {
            for (i in 0 until headers.length()) {
                val h = headers.optJSONObject(i) ?: continue
                when (h.optString("name").lowercase()) {
                    "from" -> from = h.optString("value").orEmpty()
                    "subject" -> subject = h.optString("value").orEmpty()
                }
            }
        }

        val extractedPlain = extractBodyText(payload, preferPlain = true)
            ?: extractBodyText(payload, preferPlain = false)?.let(GmailHtmlUtils::htmlToPlainText)
            ?: GmailHtmlUtils.htmlToPlainText(snippet)

        GmailAlertMessage(
            id = messageId,
            from = from,
            subject = subject,
            bodyPlainText = extractedPlain.ifBlank { snippet },
            internalDateMillis = internalDateMillis
        )
    }

    private fun extractBodyText(part: JSONObject?, preferPlain: Boolean): String? {
        if (part == null) return null
        val mime = part.optString("mimeType").lowercase()
        val targetMime = if (preferPlain) "text/plain" else "text/html"
        if (mime == targetMime) {
            val encoded = part.optJSONObject("body")?.optString("data").orEmpty()
            if (encoded.isNotBlank()) {
                val decoded = decodeBase64Url(encoded)
                if (decoded.isNotBlank()) return decoded
            }
        }
        val subParts = part.optJSONArray("parts") ?: return null
        for (i in 0 until subParts.length()) {
            val found = extractBodyText(subParts.optJSONObject(i), preferPlain)
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    private fun decodeBase64Url(encoded: String): String {
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            String(bytes, Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun httpGetJson(urlString: String, accessToken: String): String {
        val conn = (URL(urlString).openConnection() as HttpURLConnection)
        try {
            conn.requestMethod = "GET"
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.setRequestProperty("Accept", "application/json")

            val status = conn.responseCode
            val stream = if (status in 200..299) conn.inputStream else conn.errorStream
            val responseText = stream?.use {
                BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText()
            }.orEmpty()

            if (status !in 200..299) {
                val apiError = runCatching {
                    JSONObject(responseText).optJSONObject("error")?.optString("message")
                }.getOrNull().orEmpty().ifBlank { "HTTP $status from Gmail API" }
                throw GmailApiException(status, apiError)
            }
            return responseText
        } finally {
            conn.disconnect()
        }
    }
}
