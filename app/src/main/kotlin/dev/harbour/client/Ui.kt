package dev.harbour.client

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

/** One small, dependency-free design system. Dark surfaces keep OLED power draw low. */
internal object Palette {
    const val INK = 0xff0b171e.toInt()
    const val BAR = 0xff10212a.toInt()
    const val PANEL = 0xff162e39.toInt()
    const val LINE = 0xff23414e.toInt()
    const val TEXT = 0xffeef6f5.toInt()
    const val MUTED = 0xffb6cbd2.toInt()
    const val ACCENT = 0xff84d2ff.toInt()
    const val LIVE = 0xff7ee2a8.toInt()
    const val WARN = 0xffffc891.toInt()
    const val DANGER = 0xffff8a80.toInt()
    const val DANGER_FILL = 0xffd93a3a.toInt()
}

internal fun Context.dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()

internal fun Context.column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

internal fun Context.row() = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }

internal fun LinearLayout.add(child: View, top: Int = 0) {
    addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = context.dp(top) })
}

internal fun Context.label(value: CharSequence, size: Int, colour: Int, strong: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(colour)
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setLineSpacing(0f, 1.12f)
    }

internal fun Context.rounded(colour: Int, radius: Int = 14, stroke: Int? = null) = GradientDrawable().apply {
    setColor(colour)
    cornerRadius = dp(radius).toFloat()
    stroke?.let { setStroke(dp(1), it) }
}

private fun Context.ripple(content: GradientDrawable?, mask: GradientDrawable? = content) =
    RippleDrawable(ColorStateList.valueOf(0x33ffffff), content, mask)

internal fun Context.card() = column().apply {
    background = rounded(Palette.PANEL, stroke = Palette.LINE)
    setPadding(dp(16), dp(6), dp(16), dp(10))
}

internal fun Context.section(title: String) = label(title.uppercase(), 12, Palette.ACCENT, true).apply {
    letterSpacing = 0.08f
    setPadding(dp(4), 0, dp(4), 0)
}

internal fun Context.primaryButton(value: String, action: () -> Unit) = Button(this).apply {
    text = value
    isAllCaps = false
    textSize = 16f
    setTextColor(Palette.INK)
    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    minHeight = dp(52)
    stateListAnimator = null
    background = ripple(rounded(Palette.ACCENT, 12))
    setOnClickListener { action() }
}

internal fun Context.secondaryButton(value: String, colour: Int = Palette.ACCENT, action: () -> Unit) =
    Button(this).apply {
        text = value
        isAllCaps = false
        textSize = 15f
        setTextColor(colour)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        minHeight = dp(48)
        stateListAnimator = null
        background = ripple(rounded(Palette.PANEL, 12, Palette.LINE))
        setOnClickListener { action() }
    }

/** 48 dp touch target, explicit description for TalkBack. */
internal fun Context.iconButton(icon: Int, description: String, tint: Int, action: () -> Unit) =
    ImageButton(this).apply {
        setImageResource(icon)
        contentDescription = description
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = android.widget.ImageView.ScaleType.CENTER
        background = ripple(null, rounded(0xffffffff.toInt(), 24))
        minimumWidth = dp(48)
        minimumHeight = dp(48)
        setOnClickListener { action() }
    }

/** A titled switch with an explanatory line. The whole row is one accessible control. */
internal fun Context.toggle(title: String, summary: String, on: Boolean, change: (Boolean) -> Unit): View {
    val box = column().apply { setPadding(0, dp(8), 0, dp(8)) }
    val switch = Switch(this).apply {
        text = title
        textSize = 16f
        setTextColor(Palette.TEXT)
        isChecked = on
        minHeight = dp(48)
        thumbTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(Palette.ACCENT, Palette.MUTED)
        )
        trackTintList = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(0x8084d2ff.toInt(), Palette.LINE)
        )
        setOnCheckedChangeListener { _, value -> change(value) }
    }
    box.add(switch)
    box.add(label(summary, 14, Palette.MUTED).apply { setPadding(0, 0, dp(56), 0) })
    return box
}

/** A row that opens a choice, showing the current value. */
internal fun Context.choice(title: String, value: String, action: () -> Unit): View {
    val box = column().apply {
        setPadding(0, dp(12), 0, dp(12))
        background = ripple(null, rounded(0xffffffff.toInt(), 8))
        isClickable = true
        isFocusable = true
        contentDescription = "$title: $value"
        setOnClickListener { action() }
    }
    box.add(label(title, 16, Palette.TEXT))
    box.add(label(value, 14, Palette.ACCENT), 2)
    return box
}

internal fun Context.divider() = View(this).apply { setBackgroundColor(Palette.LINE) }

internal fun LinearLayout.addDivider() {
    addView(context.divider(), LinearLayout.LayoutParams(-1, 1).apply { topMargin = context.dp(2) })
}
