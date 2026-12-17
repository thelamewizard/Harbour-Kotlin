package dev.harbour.client

import org.junit.Assert.*
import org.junit.Test

class CaptureTest {
    private val audio = "android.webkit.resource.AUDIO_CAPTURE"
    private val camera = "android.webkit.resource.VIDEO_CAPTURE"
    private fun request(vararg names: String) = Capture.parse(names.toList(), audio, camera)
    @Test fun micAlone() {
        assertEquals(Capture.VOICE, request(audio))
        assertTrue(Capture.VOICE.allowed(true, false))
        assertFalse(Capture.VOICE.allowed(false, true))
    }
    @Test fun cameraAlone() {
        assertEquals(Capture.CAMERA, request(camera))
        assertTrue(Capture.CAMERA.allowed(false, true))
        assertFalse(Capture.CAMERA.allowed(true, false))
    }
    @Test fun bothOrdersRequireBothPermissions() {
        assertEquals(Capture.BOTH, request(camera, audio))
        assertEquals(Capture.BOTH, request(audio, camera))
        assertTrue(Capture.BOTH.allowed(true, true))
        assertFalse(Capture.BOTH.allowed(true, false))
        assertFalse(Capture.BOTH.allowed(false, true))
        assertFalse(Capture.BOTH.allowed(false, false))
    }
    @Test fun unknownWebResourcesNeverPass() {
        assertNull(request())
        assertNull(request("access"))
        assertNull(request(audio, "access"))
        assertNull(request(camera, "access"))
        assertNull(request(audio, camera, "access"))
        assertNull(request(audio, audio))
        assertNull(request(camera, camera))
    }
}
