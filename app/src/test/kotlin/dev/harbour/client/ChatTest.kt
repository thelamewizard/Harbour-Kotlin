package dev.harbour.client

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class ChatTest {
    private fun read(path: String, host: String = "discord.com", method: String = "GET") =
        WebPolicy.isHistory(method, "https", host, path)
    @Test fun classifyOnlyHistoryReads() {
        val list = "/api/v9/channels/123456/messages"
        assertTrue(read(list))
        assertTrue(read("/api/v10/channels/123456/messages/"))
        assertTrue(read("/api/channels/123456/messages"))
        assertFalse(read(list, method = "POST"))
        assertFalse(read(list, "example.com"))
        assertFalse(read("$list/12345"))
        assertFalse(read("/api/v10/users/@me"))
        assertFalse(read("/channels/123/456"))
        assertFalse(WebPolicy.isHistory("GET", null, null, null))
        assertFalse(WebPolicy.isHistory("GET", "http", "discord.com", list))
    }
    @Test fun scriptIssue() {
        assertTrue(WebPolicy.isScript("https", "discord.com", "/assets/test.js"))
        assertFalse(WebPolicy.isScript("https", "discord.com", "/assets/test.jpg"))
        assertFalse(WebPolicy.isScript("https", "example.com", "/assets/test.js"))
        val report = ChatReport()
        report.scriptFailed()
        assertTrue(report.describe(false).contains("script failed"))
    }
    @Test fun noSuccessInferredFromSeeingRequest() {
        val report = ChatReport()
        assertTrue(report.describe(false).contains("No history"))
        report.requested()
        assertTrue(report.describe(true).contains("History requested"))
        assertFalse(report.describe(true).contains("success", true))
    }
    @Test fun statusCodes() {
        for (code in listOf(401, 403, 404, 429, 499, 500, 502, 503)) {
            val report = ChatReport()
            report.failed(code)
            assertTrue(report.describe(true).contains("HTTP $code"))
        }
        for (code in listOf(-1, -2, -6, -8, -11)) {
            val report = ChatReport()
            report.failed(code)
            assertTrue(report.describe(true).contains("network error", true))
        }
    }
    @Test fun layoutAboveKeyboard() {
        for ((w, h, density) in listOf(
            Triple(1080, 2120, 3f), Triple(1080, 980, 3f), Triple(1440, 2540, 3.5f),
            Triple(1440, 1190, 3.5f), Triple(2400, 848, 3f), Triple(800, 1200, 2f)
        )) {
            val scale = PageScale.factor(w, h, density, true)
            assertTrue(scale in 1f/3f..1f)
            assertEquals(1024f, w / scale / density, 1f)
            assertEquals(w.toFloat(), (w / scale).roundToInt() * scale, 1f)
            assertEquals(h.toFloat(), (h / scale).roundToInt() * scale, 1f)
            assertEquals(1f, PageScale.factor(w, h, density, false), 0f)
        }
    }
    @Test fun boundSpecialViews() {
        assertEquals(1f, PageScale.factor(0, 1000, 3f, true), 0f)
        assertEquals(1f, PageScale.factor(1000, 0, 3f, true), 0f)
        assertEquals(1f, PageScale.factor(2000, 1000, 1f, true), 0f)
        assertEquals(1f/3f, PageScale.factor(100, 1100, 3f, true), 0.001f)
        assertTrue(3500 / PageScale.factor(1080, 3500, 4f, true) <= 7901)
    }
}
