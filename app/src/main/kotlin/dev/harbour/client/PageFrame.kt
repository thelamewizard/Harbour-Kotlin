package dev.harbour.client

import android.content.Context
import android.view.ViewGroup
import kotlin.math.roundToInt

/**
 * Measure the same WebView like a desktop window and fit it to the available area.
 * ViewGroup maps input through the inverse transform, including secondary taps.
 */
internal class PageFrame(context: Context) : ViewGroup(context) {
    var fit = false
        set(value) {
            if (value != field) {
                field = value
                requestLayout()
            }
        }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val page = getChildAt(0) ?: return
        val scale = PageScale.factor(w, h, resources.displayMetrics.density, fit)
        page.pivotX = 0f
        page.pivotY = 0f
        page.scaleX = scale
        page.scaleY = scale
        page.measure(
            MeasureSpec.makeMeasureSpec((w / scale).roundToInt(), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h / scale).roundToInt(), MeasureSpec.EXACTLY)
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val page = getChildAt(0) ?: return
        page.layout(0, 0, page.measuredWidth, page.measuredHeight)
    }
}
