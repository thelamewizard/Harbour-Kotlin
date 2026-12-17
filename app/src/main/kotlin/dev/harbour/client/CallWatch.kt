package dev.harbour.client

import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.media.AudioRecordingConfiguration
import android.os.Handler
import android.os.Looper

/**
 * Notices when a call has really ended inside Discord, so the microphone service stops and the
 * page can pause again. Only this app's own audio and camera use is visible here.
 *
 * Deliberately conservative: state is released only after audio (or the camera) was seen in use
 * and then stayed idle for a while. If a device never reports use, nothing is released early.
 */
internal class CallWatch(private val host: MainActivity) {
    companion object {
        private const val AUDIO_IDLE_MS = 15_000L
        private const val CAMERA_IDLE_MS = 5_000L
    }

    // Looked up on first use: the activity has no context yet while it is being constructed.
    private val audio: AudioManager? by lazy { host.getSystemService(AudioManager::class.java) }
    private val cameras: CameraManager? by lazy { host.getSystemService(CameraManager::class.java) }
    private val main = Handler(Looper.getMainLooper())
    private var audioOn = false
    private var cameraOn = false
    private var watchedVoice = 0L
    private var audioSeen = false
    private var watchedCamera = false
    private var cameraSeen = false
    private val busyCameras = mutableSetOf<String>()

    private val audioIdle = Runnable { if (host.access.voice && !audioActive()) host.access.releaseVoice() }
    private val cameraIdle = Runnable { if (host.access.cameraGiven && busyCameras.isEmpty()) host.access.releaseCamera() }

    private val recording = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) = checkAudio()
    }
    private val playback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>?) = checkAudio()
    }
    private val camera = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            busyCameras += cameraId
            checkCamera()
        }
        override fun onCameraAvailable(cameraId: String) {
            busyCameras -= cameraId
            checkCamera()
        }
    }

    private fun audioActive(): Boolean = try {
        val a = audio
        a == null || a.activeRecordingConfigurations.isNotEmpty() || a.activePlaybackConfigurations.isNotEmpty()
    } catch (_: RuntimeException) { true }

    /** Called whenever call state may have changed. Cheap when nothing changed. */
    fun sync() {
        val access = host.access
        if (access.voice) {
            if (watchedVoice != access.voiceId) {
                watchedVoice = access.voiceId
                audioSeen = false
                main.removeCallbacks(audioIdle)
            }
            val a = audio
            if (!audioOn && a != null) {
                audioOn = try {
                    a.registerAudioRecordingCallback(recording, main)
                    a.registerAudioPlaybackCallback(playback, main)
                    true
                } catch (_: RuntimeException) { false }
            }
            checkAudio()
        } else stopAudio()

        if (access.cameraGiven) {
            if (!watchedCamera) {
                watchedCamera = true
                cameraSeen = false
            }
            val c = cameras
            if (!cameraOn && c != null) {
                cameraOn = try {
                    c.registerAvailabilityCallback(camera, main)
                    true
                } catch (_: RuntimeException) { false }
            }
        } else stopCamera()
    }

    private fun checkAudio() {
        if (!host.access.voice) return
        if (audioActive()) {
            audioSeen = true
            main.removeCallbacks(audioIdle)
        } else if (audioSeen) {
            main.removeCallbacks(audioIdle)
            main.postDelayed(audioIdle, AUDIO_IDLE_MS)
        }
    }

    private fun checkCamera() {
        if (!host.access.cameraGiven) return
        if (busyCameras.isNotEmpty()) {
            cameraSeen = true
            main.removeCallbacks(cameraIdle)
        } else if (cameraSeen) {
            main.removeCallbacks(cameraIdle)
            main.postDelayed(cameraIdle, CAMERA_IDLE_MS)
        }
    }

    private fun stopAudio() {
        main.removeCallbacks(audioIdle)
        watchedVoice = 0L
        audioSeen = false
        if (!audioOn) return
        audioOn = false
        try {
            audio?.unregisterAudioRecordingCallback(recording)
            audio?.unregisterAudioPlaybackCallback(playback)
        } catch (_: RuntimeException) { /* already gone */ }
    }

    private fun stopCamera() {
        main.removeCallbacks(cameraIdle)
        watchedCamera = false
        cameraSeen = false
        busyCameras.clear()
        if (!cameraOn) return
        cameraOn = false
        try { cameras?.unregisterAvailabilityCallback(camera) } catch (_: RuntimeException) { /* already gone */ }
    }

    fun stop() {
        stopAudio()
        stopCamera()
    }
}
