package dev.harbour.client

import android.annotation.SuppressLint
import android.content.Context
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import kotlin.math.hypot

/** Only translate a stationary tap after a user explicitly arms the context-menu tool. */
internal class SiteView(context: Context) : WebView(context) {
    var changed: () -> Unit = {}
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var startX = 0f
    private var startY = 0f
    private var tracking = false
    private var moved = false
    var armed = false
        private set

    fun arm(value: Boolean) {
        tracking = false
        if (armed == value) return
        armed = value
        changed()
    }

    // Standard clicks and accessibility remain with WebView. The secondary button
    // requires a pointer location and must never trigger a normal (primary) click.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!armed && !tracking) return super.onTouchEvent(event)
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            tracking = true
            moved = false
            startX = event.x
            startY = event.y
        }
        if (event.pointerCount != 1 || hypot(event.x - startX, event.y - startY) > slop)
            moved = true
        when (action) {
            MotionEvent.ACTION_CANCEL -> arm(false)
            MotionEvent.ACTION_UP -> {
                val tap = tracking && !moved
                arm(false)
                if (tap) {
                    mouse(event, MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_SECONDARY)
                    mouse(event, MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.BUTTON_SECONDARY)
                    mouse(event, MotionEvent.ACTION_BUTTON_RELEASE, 0)
                    mouse(event, MotionEvent.ACTION_UP, 0)
                }
            }
        }
        return true
    }

    private fun mouse(e: MotionEvent, action: Int, buttons: Int) {
        val props = MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        }
        val point = MotionEvent.PointerCoords().apply {
            x = e.x
            y = e.y
            pressure = if (buttons == 0) 0f else 1f
        }
        val mouse = MotionEvent.obtain(
            e.downTime, e.eventTime, action, 1, arrayOf(props), arrayOf(point), 0,
            buttons, 1f, 1f, e.deviceId, 0, InputDevice.SOURCE_MOUSE, 0
        )
        try {
            when (action) {
                MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE ->
                    super.onGenericMotionEvent(mouse)
                else -> super.onTouchEvent(mouse)
            }
        } finally { mouse.recycle() }
    }
}
