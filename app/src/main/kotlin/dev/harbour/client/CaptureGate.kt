package dev.harbour.client

import android.Manifest.permission.CAMERA
import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.Build
import android.webkit.PermissionRequest
import android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE
import android.webkit.PermissionRequest.RESOURCE_VIDEO_CAPTURE
import android.webkit.WebView

/** Only the live, visible Discord document may ask. Never grant additional web resources. */
internal class CaptureGate(private val host: MainActivity) {
    companion object {
        const val REQUEST = 91
        private var serial = 0L
    }

    private data class Ask(val page: WebView, val request: PermissionRequest, val capture: Capture)
    private var pending: Ask? = null
    private var queued: Ask? = null
    private var dialog: AlertDialog? = null
    private var waitingAndroid = false
    private var starting = 0L
    private var voiceConsented = false
    var voiceId = 0L
        private set
    var cameraGiven = false
        private set
    val voice get() = voiceId != 0L
    val inUse get() = voice || cameraGiven
    val asking get() = pending != null || waitingAndroid || queued != null
    val canNavigate get() = WebPolicy.canNavigate(inUse, pending != null || queued != null, waitingAndroid)

    private fun has(name: String) = host.checkSelfPermission(name) == PERMISSION_GRANTED
    private fun valid(a: Ask): Boolean =
        a.page === host.site && WebPolicy.trustedCapture(a.request.origin.toString(), a.page.url, host.visible)

    private fun deny(request: PermissionRequest) {
        try { request.deny() } catch (_: IllegalStateException) { /* cancelled by WebView */ }
    }

    fun request(page: WebView, request: PermissionRequest) {
        val type = Capture.parse(request.resources.toList(), RESOURCE_AUDIO_CAPTURE, RESOURCE_VIDEO_CAPTURE)
            ?: return deny(request)
        val a = Ask(page, request, type)
        // Mid-call microphone re-requests (e.g. a headset connects) may arrive with the screen off.
        if (type == Capture.VOICE && voice && has(RECORD_AUDIO) && page === host.site &&
            WebPolicy.trustedCapture(request.origin.toString(), page.url, true)
        ) {
            try { request.grant(arrayOf(RESOURCE_AUDIO_CAPTURE)) } catch (_: IllegalStateException) { /* cancelled */ }
            return
        }
        if (!valid(a)) return deny(request)
        // Discord may send separate audio and video requests while a system dialog is up.
        if (pending != null || waitingAndroid) {
            if (queued == null && pending?.capture != type) queued = a else deny(request)
            return
        }
        show(a)
    }

    private fun show(a: Ask) {
        if (!valid(a)) return deny(a.request)
        pending = a
        if (a.capture == Capture.VOICE && voice && has(RECORD_AUDIO)) {
            grant(a)
            return
        }
        // Already allowed once in this session: rejoining voice needs no second prompt.
        if (a.capture == Capture.VOICE && voiceConsented && has(RECORD_AUDIO)) return askAndroid(a)
        val text = buildString {
            append("Discord wants to use ")
            append(when (a.capture) {
                Capture.VOICE -> "your microphone for voice."
                Capture.CAMERA -> "your camera for video."
                Capture.BOTH -> "your microphone and camera."
            })
            if (a.capture.video) append("\n\nPeople in the call will see your camera. Video uses much more battery than voice. Turn it off in Discord when you're done.")
            if (a.capture.mic) append("\n\nVoice keeps working with the screen off. A notification lets you end the call at any time.")
        }
        dialog = AlertDialog.Builder(host).setTitle(a.capture.title).setMessage(text)
            .setPositiveButton("Allow") { _, _ ->
                if (pending === a) {
                    if (a.capture.mic) voiceConsented = true
                    askAndroid(a)
                }
            }
            .setNegativeButton("Deny") { _, _ -> if (pending === a) finish(true) }
            .setOnCancelListener { if (pending === a) finish(true) }.show()
    }

    private fun askAndroid(a: Ask) {
        if (!valid(a)) return finish(true)
        val permissions = buildList {
            if (a.capture.mic && !has(RECORD_AUDIO)) add(RECORD_AUDIO)
            if (a.capture.video && !has(CAMERA)) add(CAMERA)
            if (a.capture.mic && !voice && Build.VERSION.SDK_INT >= 33 && !has(POST_NOTIFICATIONS)) {
                add(POST_NOTIFICATIONS)
            }
        }
        if (permissions.isEmpty()) return approve(a)
        waitingAndroid = true
        try {
            host.requestPermissions(permissions.toTypedArray(), REQUEST)
        } catch (_: RuntimeException) {
            waitingAndroid = false
            finish(true)
        }
    }

    fun androidResult(anyResults: Boolean) {
        if (!waitingAndroid) return
        waitingAndroid = false
        val a = pending
        if (a == null) {
            advance()
        } else if (!anyResults || !valid(a) || !a.capture.allowed(has(RECORD_AUDIO), has(CAMERA))) {
            val micMissing = a.capture.mic && !has(RECORD_AUDIO)
            finish(true)
            host.toast(
                if (micMissing) "Microphone not allowed. Enable it in Android Settings → Apps → Harbour → Permissions."
                else "Camera not allowed. You can still join voice with the camera off."
            )
        } else approve(a)
    }

    private fun approve(a: Ask) {
        if (!valid(a) || !a.capture.allowed(has(RECORD_AUDIO), has(CAMERA))) return finish(true)
        if (!a.capture.mic || voice) {
            grant(a)
            return
        }
        starting = ++serial
        try {
            host.startForegroundService(Intent(host, VoiceService::class.java)
                .setAction(VoiceService.START).putExtra(VoiceService.SESSION, starting))
        } catch (_: RuntimeException) { failed(starting) }
    }

    fun awaitingVoice(id: Long): Boolean = id != 0L && starting == id && pending?.capture?.mic == true

    fun voiceReady(id: Long): Boolean {
        if (!awaitingVoice(id)) return false
        val a = pending ?: return false
        return grant(a, id)
    }

    private fun grant(a: Ask, id: Long = voiceId): Boolean {
        if (pending !== a || !valid(a) || !a.capture.allowed(has(RECORD_AUDIO), has(CAMERA))) {
            finish(true)
            return false
        }
        val resources = when (a.capture) {
            Capture.VOICE -> arrayOf(RESOURCE_AUDIO_CAPTURE)
            Capture.CAMERA -> arrayOf(RESOURCE_VIDEO_CAPTURE)
            Capture.BOTH -> arrayOf(RESOURCE_AUDIO_CAPTURE, RESOURCE_VIDEO_CAPTURE)
        }
        val granted = try {
            a.request.grant(resources)
            if (a.capture.mic) voiceId = id
            if (a.capture.video) cameraGiven = true
            true
        } catch (_: IllegalStateException) { false }
        finish(false)
        return granted
    }

    fun failed(id: Long) {
        if (id == 0L) return
        when (id) {
            voiceId -> host.endVoice(id)
            starting -> finish(true)
            else -> return
        }
        host.toast("Android couldn't start the voice session. Try joining again.")
    }

    fun cancelled(request: PermissionRequest) {
        if (queued?.request === request) queued = null
        if (pending?.request === request) finish(false)
    }

    private fun finish(reject: Boolean) {
        val old = pending
        pending = null
        starting = 0L
        dialog?.dismiss()
        dialog = null
        if (reject && old != null) deny(old.request)
        advance()
    }

    private fun advance() {
        if (!waitingAndroid && pending == null) {
            val next = queued
            queued = null
            if (next != null) show(next)
        }
        host.refreshState()
    }

    fun background() {
        val old = queued
        queued = null
        if (old != null) deny(old.request)
        if (!waitingAndroid && pending != null) finish(true)
    }

    /** The call ended inside Discord: stop the microphone service but keep the page. */
    fun releaseVoice() {
        if (!voice) return
        voiceId = 0L // clear first, so the service's onDestroy doesn't close the page
        host.stopService(Intent(host, VoiceService::class.java))
        host.refreshState()
    }

    fun releaseCamera() {
        if (!cameraGiven) return
        cameraGiven = false
        host.refreshState()
    }

    fun shutdown(rendererGone: Boolean) {
        val old = queued
        queued = null
        if (old != null && !rendererGone) deny(old.request)
        voiceId = 0L
        cameraGiven = false
        finish(!rendererGone)
        host.stopService(Intent(host, VoiceService::class.java))
    }
}
