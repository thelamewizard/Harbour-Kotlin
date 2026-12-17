package dev.harbour.client

import java.net.URI

/** Pure decisions shared by the site, permissions gate and offline tests. */
internal object WebPolicy {
    const val HOME = "https://discord.com/channels/@me"
    private const val ID = "[1-9][0-9]{0,19}"
    private val link = Regex("/channels/$ID/$ID(?:/$ID)?/?")
    private val chat = Regex("/channels/(?:$ID|@me)/$ID(?:/$ID)?/?")
    private val engine = Regex("""Chrome/([0-9]{2,3})\.""")
    private val history = Regex("/api/(?:v[0-9]{1,3}/)?channels/$ID/messages/?")

    private fun site(url: String?): URI? {
        if (url == null || url.length > 16384 || '\\' in url) return null
        val parsed = try { URI.create(url) } catch (_: IllegalArgumentException) { return null }
        return parsed.takeIf {
            !it.isOpaque && it.scheme.equals("https", true) &&
                it.rawAuthority.equals("discord.com", true) && it.host.equals("discord.com", true)
        }
    }

    fun discord(url: String?) = site(url) != null

    fun trustedCapture(origin: String?, page: String?, visible: Boolean): Boolean {
        if (!visible || !discord(page)) return false
        val source = site(origin) ?: return false
        return source.rawPath in setOf("", "/") && source.rawQuery == null && source.rawFragment == null
    }

    fun destination(input: String?): String? {
        val path = site(input?.trim())?.rawPath ?: return null
        return if (link.matches(path)) "https://discord.com" + path.trimEnd('/') else null
    }

    fun isChannel(url: String?) = site(url)?.rawPath?.matches(chat) == true
    fun isHistory(method: String, scheme: String?, authority: String?, path: String?): Boolean =
        method == "GET" && scheme == "https" && authority.equals("discord.com", true) &&
            path != null && path.startsWith("/api/") && history.matches(path)

    fun isScript(scheme: String?, authority: String?, path: String?): Boolean =
        scheme == "https" && (authority == "discord.com" || authority == "cdn.discordapp.com") &&
            path != null && path.startsWith("/assets/") && (path.endsWith(".js") || path.endsWith(".mjs"))

    fun siteAgent(normal: String, desktop: Boolean): String {
        if (!desktop) return normal
        val major = engine.find(normal)?.groupValues?.get(1) ?: return normal
        return "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/$major.0.0.0 Safari/537.36 Harbour/0.4"
    }

    fun shouldPause(visible: Boolean, voice: Boolean, requesting: Boolean) =
        !visible && !voice && !requesting

    fun canNavigate(voice: Boolean, pending: Boolean, awaitingAndroid: Boolean) =
        !voice && !pending && !awaitingAndroid

    fun shouldFit(preferFit: Boolean, desktop: Boolean, inChannels: Boolean) =
        preferFit && desktop && inChannels

    fun inWorkspace(url: String?): Boolean {
        val path = site(url)?.rawPath ?: return false
        return path == "/channels" || path.startsWith("/channels/")
    }

    enum class Guide(val title: String, val permission: String, val help: String) {
        MUTE("Server mute", "Mute Members", "Select Server Mute on a connected member."),
        DEAFEN("Server deafen", "Deafen Members", "Select Server Deafen on a connected member."),
        DISCONNECT("Disconnect", "Move Members", "Disconnect removes a member from voice. They can rejoin."),
        TIMEOUT("Time out", "Time Out Members", "Select Time Out, choose the duration and confirm."),
        DELETE("Delete a message", "Manage Messages", "Choose the exact message. Deletion is permanent.")
    }
}
