package dev.harbour.client

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

private const val HOST = "https://discord.com"
private const val CHANNEL = "$HOST/channels/100000000000241234/200000012345678910"
private const val MESSAGE = "$CHANNEL/3001234567891234567"

@RunWith(Parameterized::class)
class OriginTest(private val other: String) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "untrusted origin {index}")
        fun origins() = listOf(
            "http://discord.com", "https://discord.com:444", "https://discord.com.evil.example/",
            "https://discord.com@evil.example", "https://evil.example@discord.com",
            "https://sub.discord.com", "https://discord.com.", "https://dis%63ord.com",
            "https://discord.com\\@invalid", "https:discord.com", "https://discord.com# invalid",
            "discord://channels/1/2", "javascript:alert(1)", "data:text/plain,abc",
            "file:///private", "content://discord.com", "intent://discord.com", "",
            "https://discord.com:443", "https://discord.com%2eexample/"
        )
    }
    @Test fun cannotNavigate() = assertFalse(WebPolicy.discord(other))
    @Test fun cannotRequestMicOrVideo() = assertFalse(WebPolicy.trustedCapture(other, CHANNEL, true))
    @Test fun cannotHostPermissionPrompt() = assertFalse(WebPolicy.trustedCapture(HOST, other, true))
}

class PolicyTest {
    @Test fun site() {
        assertTrue(WebPolicy.discord(WebPolicy.HOME))
        assertTrue(WebPolicy.discord("$HOST/login?redirect_to=%2Fchannels%2F%40me"))
        assertFalse(WebPolicy.discord(null))
        assertFalse(WebPolicy.discord(HOST + "/a".repeat(8500)))
    }
    @Test fun allowedOrigin() {
        assertTrue(WebPolicy.trustedCapture(HOST, CHANNEL, true))
        assertTrue(WebPolicy.trustedCapture("$HOST/", WebPolicy.HOME, true))
        assertFalse(WebPolicy.trustedCapture(HOST, CHANNEL, false))
        assertFalse(WebPolicy.trustedCapture("$HOST/user", CHANNEL, true))
        assertFalse(WebPolicy.trustedCapture("$HOST?query", CHANNEL, true))
        assertFalse(WebPolicy.trustedCapture("$HOST/#fragment", CHANNEL, true))
        assertFalse(WebPolicy.trustedCapture(null, CHANNEL, true))
    }
    @Test fun link() {
        assertEquals(CHANNEL, WebPolicy.destination(CHANNEL))
        assertEquals(MESSAGE, WebPolicy.destination(" $MESSAGE/?x=a#part "))
        assertEquals(CHANNEL, WebPolicy.destination("$CHANNEL?q=example"))
        for (bad in listOf(
            "$CHANNEL/../42", "$CHANNEL/4/100", CHANNEL.replace("/channels/", "/channels/%2F"),
            CHANNEL.replace("discord.com", "discord.com:80"), "$HOST/channels/@me/89",
            "$HOST/login", "$HOST/invite/xxxxx", CHANNEL.replace("discord.com", "discord.com.example"),
            null, "$HOST/channels/0/100", "$HOST/channels/1/-2", "$HOST/channels/1/2?abc bad"
        )) assertNull(WebPolicy.destination(bad))
    }
    @Test fun userAgent() {
        val ua = "Test Chrome/148.0.0.0 Mobile"
        assertEquals(ua, WebPolicy.siteAgent(ua, false))
        assertTrue(WebPolicy.siteAgent(ua, true).contains("Chrome/148."))
        assertEquals("other", WebPolicy.siteAgent("other", true))
    }
    @Test fun moderation() {
        val roles = setOf("Mute Members", "Deafen Members", "Move Members", "Time Out Members", "Manage Messages")
        assertEquals(roles, WebPolicy.Guide.entries.map { it.permission }.toSet())
        assertTrue(WebPolicy.Guide.entries.all { it.help.isNotEmpty() })
    }
    @Test fun layoutRoute() {
        assertTrue(WebPolicy.isChannel(CHANNEL))
        assertTrue(WebPolicy.isChannel("$MESSAGE?foo=bar"))
        assertTrue(WebPolicy.isChannel("$HOST/channels/@me/123456"))
        assertFalse(WebPolicy.isChannel("$HOST/channels/@me"))
        assertFalse(WebPolicy.isChannel(null))
        assertFalse(WebPolicy.isChannel("https://test.invalid/channels/2/3"))
        assertTrue(WebPolicy.inWorkspace(WebPolicy.HOME))
        assertFalse(WebPolicy.inWorkspace("$HOST/login?redirect_to=/channels/1/2"))
        assertFalse(WebPolicy.inWorkspace(null))
    }
}

@RunWith(Parameterized::class)
class StateTest(private val flags: Int) {
    companion object {
        @JvmStatic @Parameterized.Parameters(name = "states {0}") fun flags() = (0..7).toList()
    }
    private val a = (flags and 1) != 0
    private val b = (flags and 2) != 0
    private val c = (flags and 4) != 0
    @Test fun pauseOnlyWhenHiddenAndIdle() = assertEquals(flags == 0, WebPolicy.shouldPause(a,b,c))
    @Test fun noReloadInCallOrDuringPrompt() = assertEquals(flags == 0, WebPolicy.canNavigate(a,b,c))
    @Test fun fitOnlyIfEnabledOnDesktopWorkspace() = assertEquals(flags == 7, WebPolicy.shouldFit(a,b,c))
}
