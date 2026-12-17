package dev.harbour.client

import java.util.concurrent.atomic.AtomicInteger

/**
 * Per-WebView observations. A request is not evidence of a successful response.
 * Do not store identifiers, paths, headers, response bodies or console messages.
 */
internal class ChatReport {
    private val reads = AtomicInteger()
    @Volatile private var lastError: Int? = null
    @Volatile private var scriptIssue = false

    fun requested() { reads.incrementAndGet() }
    fun failed(code: Int) { lastError = code }
    fun scriptFailed() { scriptIssue = true }

    fun describe(channel: Boolean): String {
        val result = when (val code = lastError) {
            null -> if (reads.get() == 0) "No history request seen"
                else "History requested. No error reported"
            401 -> "HTTP 401 · sign-in required"
            403 -> "HTTP 403 · access denied"
            404 -> "HTTP 404 · channel unavailable"
            429 -> "HTTP 429 · wait before retrying"
            in 500..599 -> "HTTP $code · server error"
            in 400..499 -> "HTTP $code · request rejected"
            -2 -> "Network error · address lookup"
            -6 -> "Network error · connection failed"
            -8 -> "Network error · connection timed out"
            -11 -> "Network error · secure connection failed"
            else -> "WebView network error"
        }
        return listOf(
            if (channel) "Channel link selected" else "No channel link detected",
            result,
            if (scriptIssue) "A site script failed to load" else "No site script error reported"
        ).joinToString("\n")
    }
}
