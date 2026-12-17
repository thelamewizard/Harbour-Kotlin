package dev.harbour.client

import android.Manifest
import android.app.AlertDialog
import android.graphics.Insets
import android.net.Uri
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.PermissionRequest
import android.widget.Button
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w360dp-h800dp-xxhdpi")
class ScreenTest {
    private lateinit var activity: MainActivity
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var root: ViewGroup
    private val voice = PermissionRequest.RESOURCE_AUDIO_CAPTURE
    private val camera = PermissionRequest.RESOURCE_VIDEO_CAPTURE

    private class Ask(private val names: Array<String>, private val url: String = "https://discord.com/") :
        PermissionRequest() {
        var passed = emptySet<String>()
        var blocked = false
        override fun getOrigin(): Uri = Uri.parse(url)
        override fun getResources(): Array<String> = names
        override fun grant(permissions: Array<out String>) { passed = permissions.toSet() }
        override fun deny() { blocked = true }
    }

    private fun button(view: View, text: String): Button? {
        if (view is Button && view.text.toString() == text) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            button(view.getChildAt(i), text)?.let { return it }
        }
        return null
    }
    private fun described(view: View, text: String): View? {
        if (view.contentDescription?.toString() == text && view.visibility == View.VISIBLE) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) {
            described(view.getChildAt(i), text)?.let { return it }
        }
        return null
    }
    private fun choose(which: Int) {
        val dlg = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(dlg.isShowing)
        dlg.getButton(which).performClick()
        shadowOf(android.os.Looper.getMainLooper()).idle()
    }

    @Before fun start() {
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        root = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
        checkNotNull(button(root, "Sign in to Discord")).performClick()
        assertNotNull(activity.site)
        assertEquals(WebPolicy.HOME, activity.site!!.url)
        activity.route("https://discord.com/channels/123/456")
    }

    @After fun stop() { controller.pause().stop().destroy() }

    private fun resize(keyboard: Int) {
        val m = WindowInsets.Type.ime()
        val inset = WindowInsets.Builder().setInsets(m, Insets.of(0,0,0,keyboard))
            .setVisible(m, keyboard > 0).build()
        val remaining = root.dispatchApplyWindowInsets(inset)
        assertEquals(0, remaining.getInsets(m).bottom)
        root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2250, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, 1080, 2250)
    }

    @Test fun fitKeyboardAndRestore() {
        val page = activity.site!!
        val frame = page.parent as PageFrame
        resize(0)
        val original = frame.height
        assertTrue(frame.fit)
        // Robolectric stubs WebViewProvider.setFrame. Verify the exact measures
        // passed to the page view here, and exercise frame placement with a real View below.
        assertEquals(1024f, page.measuredWidth / page.resources.displayMetrics.density, 1f)
        resize(970)
        assertEquals(original - 970, frame.height)
        assertEquals(frame.height.toFloat(), page.measuredHeight * page.scaleY, 1f)
        assertEquals(frame.width.toFloat(), page.measuredWidth * page.scaleX, 1f)
        checkNotNull(described(root, "Show at actual size")).performClick()
        resize(970)
        assertEquals(1f, page.scaleX, 0f)
        checkNotNull(described(root, "Fit desktop to screen")).performClick()
        resize(0)
        assertEquals(original, frame.height)
        assertSame(page, activity.site)
        assertEquals(WebPolicy.HOME, page.url)
    }

    @Test fun scaledFrameAndPointerBounds() {
        val frame = PageFrame(activity)
        val child = View(activity)
        frame.addView(child, -1, -1)
        frame.fit = true
        for (h in listOf(2088, 1118, 2088)) {
            frame.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
            frame.layout(0,0,1080,h)
            assertEquals(0, child.left)
            assertEquals(0, child.top)
            assertEquals(3072, child.width)
            assertEquals(1080f, child.right * child.scaleX, 1f)
            assertEquals(h.toFloat(), child.bottom * child.scaleY, 1f)
            val coords = floatArrayOf(child.width.toFloat(), child.height.toFloat())
            child.matrix.mapPoints(coords)
            assertEquals(1080f, coords[0], 1f)
            assertEquals(h.toFloat(), coords[1], 1f)
        }
    }

    @Test fun cameraOnlyExplicitConsentAndEnd() {
        val site = activity.site!!
        shadowOf(activity.application).grantPermissions(Manifest.permission.CAMERA)
        val ask = Ask(arrayOf(camera))
        activity.access.request(site, ask)
        assertTrue(activity.access.asking)
        assertTrue(ask.passed.isEmpty())
        choose(AlertDialog.BUTTON_POSITIVE)
        assertEquals(setOf(camera), ask.passed)
        assertFalse(activity.access.voice)
        assertTrue(activity.access.cameraGiven)
        assertFalse(activity.access.canNavigate)
        checkNotNull(described(root, "End call")).performClick()
        choose(AlertDialog.BUTTON_POSITIVE)
        assertNull(activity.site)
        assertFalse(activity.access.inUse)
    }

    @Test fun microphoneThenDenyCamera() {
        val page = activity.site!!
        val app = shadowOf(activity.application)
        app.grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        val mic = Ask(arrayOf(voice))
        activity.access.request(page, mic)
        choose(AlertDialog.BUTTON_POSITIVE)
        val intent = checkNotNull(app.nextStartedService)
        val controller = Robolectric.buildService(VoiceService::class.java).create()
        controller.get().onStartCommand(intent,0,1)
        assertEquals(setOf(voice), mic.passed)
        // Others' camera tiles and streams need autoplay while in a call.
        assertFalse(page.settings.mediaPlaybackRequiresUserGesture)
        val id = activity.access.voiceId
        assertTrue(id != 0L)
        val video = Ask(arrayOf(camera))
        activity.access.request(page, video)
        choose(AlertDialog.BUTTON_NEGATIVE)
        assertTrue(video.blocked)
        assertEquals(id, activity.access.voiceId)
        assertTrue(activity.access.voice)
        assertFalse(activity.access.cameraGiven)
        assertFalse(activity.access.canNavigate)
        activity.endVoice(id)
        assertNull(activity.site)
        controller.destroy()
    }

    @Test fun combinedUsesExactSet() {
        val app = shadowOf(activity.application)
        app.grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA,
            Manifest.permission.POST_NOTIFICATIONS)
        val both = Ask(arrayOf(camera,voice))
        activity.access.request(activity.site!!, both)
        choose(AlertDialog.BUTTON_POSITIVE)
        val intent = checkNotNull(app.nextStartedService)
        val service = Robolectric.buildService(VoiceService::class.java).create()
        service.get().onStartCommand(intent,0,1)
        assertEquals(setOf(camera, voice), both.passed)
        assertTrue(activity.access.voice && activity.access.cameraGiven)
        val id = activity.access.voiceId
        activity.endVoice(id + 2)
        assertNotNull(activity.site)
        activity.endVoice(id)
        assertNull(activity.site)
        service.destroy()
    }

    @Test fun rejectUnexpectedOriginOrScope() {
        val page = activity.site!!
        val other = Ask(arrayOf(camera), "https://example.org/")
        activity.access.request(page, other)
        assertTrue(other.blocked)
        val extra = Ask(arrayOf(camera,voice,"unknown"))
        activity.access.request(page, extra)
        assertTrue(extra.blocked)
        assertFalse(activity.access.asking)
    }

    @Test fun autoplayBlockedOutsideCalls() {
        assertTrue(activity.site!!.settings.mediaPlaybackRequiresUserGesture)
        assertNull(described(root, "End call"))
    }

    @Test fun reopensStraightIntoDiscordAfterOnboarding() {
        val next = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            assertNotNull(next.get().site)
        } finally {
            next.pause().stop().destroy()
        }
    }

    @Test fun backKeepsTheSession() {
        val page = activity.site!!
        @Suppress("DEPRECATION")
        activity.onBackPressed()
        assertSame(page, activity.site)
    }

    @Test fun leavingVoiceInDiscordReleasesServiceButKeepsPage() {
        val page = activity.site!!
        val app = shadowOf(activity.application)
        app.grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        val mic = Ask(arrayOf(voice))
        activity.access.request(page, mic)
        choose(AlertDialog.BUTTON_POSITIVE)
        val service = Robolectric.buildService(VoiceService::class.java).create()
        service.get().onStartCommand(checkNotNull(app.nextStartedService), 0, 1)
        assertTrue(activity.access.voice)
        activity.access.releaseVoice()
        assertFalse(activity.access.voice)
        assertSame(page, activity.site)
        assertTrue(page.settings.mediaPlaybackRequiresUserGesture)
        assertNull(described(root, "End call"))
        service.destroy()
        assertSame(page, activity.site)
        // Rejoining needs Android's service again but no second in-app prompt.
        val again = Ask(arrayOf(voice))
        val before = ShadowAlertDialog.getLatestAlertDialog()
        activity.access.request(page, again)
        assertSame(before, ShadowAlertDialog.getLatestAlertDialog())
        assertNotNull(app.nextStartedService)
    }
}
