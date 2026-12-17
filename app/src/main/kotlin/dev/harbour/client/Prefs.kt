package dev.harbour.client

import android.content.SharedPreferences

/** Typed access to the few settings Harbour keeps. Nothing here identifies the user. */
internal class Prefs(private val store: SharedPreferences) {
    private fun flag(key: String, default: Boolean) = store.getBoolean(key, default)
    private fun set(key: String, value: Boolean) = store.edit().putBoolean(key, value).apply()

    var desktop: Boolean
        get() = flag("desktop", true)
        set(value) = set("desktop", value)
    var fit: Boolean
        get() = flag("fit", true)
        set(value) = set("fit", value)
    var lightImages: Boolean
        get() = flag("light", false)
        set(value) = set("light", value)
    var blockTelemetry: Boolean
        get() = flag("blockTelemetry", true)
        set(value) = set("blockTelemetry", value)
    var autoOpen: Boolean
        get() = flag("autoOpen", true)
        set(value) = set("autoOpen", value)
    var onboarded: Boolean
        get() = flag("onboarded", false)
        set(value) = set("onboarded", value)
    var pause: PauseDelay
        get() = PauseDelay.from(store.getInt("pauseSeconds", PauseDelay.NOW.seconds))
        set(value) = store.edit().putInt("pauseSeconds", value.seconds).apply()
}

/** How long a hidden, idle page keeps running before Harbour freezes it. Immediately is the default: hidden pages deliver nothing useful. */
internal enum class PauseDelay(val seconds: Int, val title: String) {
    NOW(0, "Immediately"),
    MINUTE(60, "After 1 minute"),
    FIVE(300, "After 5 minutes");

    companion object {
        fun from(seconds: Int) = entries.firstOrNull { it.seconds == seconds } ?: NOW
    }
}
