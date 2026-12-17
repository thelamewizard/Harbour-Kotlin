package dev.harbour.client

/** A request is all-or-nothing. Reject unknown permissions even if paired with a known one. */
internal enum class Capture(val mic: Boolean, val video: Boolean) {
    VOICE(true, false), CAMERA(false, true), BOTH(true, true);

    val title: String get() = when (this) {
        VOICE -> "Allow the microphone?"
        CAMERA -> "Allow the camera?"
        BOTH -> "Allow the microphone and camera?"
    }

    fun allowed(micGranted: Boolean, cameraGranted: Boolean) =
        (!mic || micGranted) && (!video || cameraGranted)

    companion object {
        fun parse(resources: List<String>, audio: String, video: String): Capture? = when {
            resources == listOf(audio) -> VOICE
            resources == listOf(video) -> CAMERA
            resources.size == 2 && audio in resources && video in resources -> BOTH
            else -> null
        }
    }
}
