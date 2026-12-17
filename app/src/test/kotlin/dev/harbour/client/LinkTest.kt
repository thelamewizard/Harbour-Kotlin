package dev.harbour.client

import org.junit.Assert.*
import org.junit.Test

class LinkTest {
    @Test fun invitesStayInside() {
        assertEquals("https://discord.com/invite/abc-123", WebPolicy.invite("https://discord.gg/abc-123"))
        assertEquals("https://discord.com/invite/abc", WebPolicy.invite("https://discord.gg/invite/abc/"))
        assertEquals("https://discord.com/invite/abc", WebPolicy.invite("https://www.discord.gg/abc"))
        for (bad in listOf(
            "http://discord.gg/abc", "https://discord.gg:8443/abc", "https://discord.gg/", "https://discord.gg/a",
            "https://discord.gg/abc/def", "https://evil.example/abc", "https://discord.gg.evil.example/abc",
            "https://user@discord.gg/abc", "https://discord.gg/ab%2Fc", null, "javascript:alert(1)"
        )) assertNull(bad, WebPolicy.invite(bad))
    }

    @Test fun externalLinksAreWebOnly() {
        assertEquals("https://example.org/a?b=c#d", WebPolicy.external("https://example.org/a?b=c#d"))
        assertEquals("http://example.org/", WebPolicy.external("http://example.org/"))
        assertNotNull(WebPolicy.external("https://support.discord.com/hc"))
        for (bad in listOf(
            "https://discord.com/channels/@me", "intent://scan/#Intent;scheme=zxing;end", "javascript:alert(1)",
            "file:///sdcard/x", "content://media/1", "data:text/html,hi", "mailto:a@b.c", "https://", "https:///x",
            "https://user:pw@example.org/", "https://example.org\\@evil", null, "https://x.org/" + "a".repeat(5000)
        )) assertNull(bad, WebPolicy.external(bad))
    }

    @Test fun telemetryIsNarrow() {
        for (path in listOf("/api/v9/science", "/api/v10/metrics", "/api/v9/metrics/v2", "/api/track", "/error-reporting-proxy/web"))
            assertTrue(path, WebPolicy.isTelemetry("https", "discord.com", path))
        for (path in listOf("/api/v9/channels/1/messages", "/api/v9/users/@me", "/api/v9/science-fiction", "/assets/science.js"))
            assertFalse(path, WebPolicy.isTelemetry("https", "discord.com", path))
        assertFalse(WebPolicy.isTelemetry("https", "example.org", "/api/v9/science"))
        assertFalse(WebPolicy.isTelemetry("http", "discord.com", "/api/v9/science"))
        assertFalse(WebPolicy.isTelemetry("https", "discord.com", null))
    }

    @Test fun downloadsOnlyFromDiscordMedia() {
        assertTrue(WebPolicy.downloadable("https://cdn.discordapp.com/attachments/1/2/file.png?ex=1"))
        assertTrue(WebPolicy.downloadable("https://media.discordapp.net/attachments/1/2/file.mp4"))
        for (bad in listOf(
            "http://cdn.discordapp.com/a.png", "https://cdn.discordapp.com:444/a.png", "https://evil.example/a.png",
            "https://cdn.discordapp.com.evil.example/a.png", "blob:https://discord.com/1", "https://u@cdn.discordapp.com/a", null
        )) assertFalse(bad.toString(), WebPolicy.downloadable(bad))
    }

    @Test fun autoplayOnlyInCalls() {
        assertTrue(WebPolicy.allowAutoplay(true))
        assertFalse(WebPolicy.allowAutoplay(false))
    }

    @Test fun pauseDelayFallsBack() {
        assertEquals(PauseDelay.NOW, PauseDelay.from(0))
        assertEquals(PauseDelay.FIVE, PauseDelay.from(300))
        assertEquals(PauseDelay.NOW, PauseDelay.from(42))
    }
}
