package dev.harbour.client

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.graphics.Insets
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference
import kotlin.math.roundToInt

class MainActivity : Activity() {
    private val ink = 0xff0b171e.toInt()
    private val paper = 0xffeef6f5.toInt()
    private val panel = 0xff162e39.toInt()
    private val blue = 0xff84d2ff.toInt()
    private val soft = 0xffb6cbd2.toInt()
    private val warn = 0xffffc891.toInt()
    private val prefs by lazy { getPreferences(MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private lateinit var frame: PageFrame
    private lateinit var origin: TextView
    private lateinit var contextButton: Button
    private lateinit var endButton: Button
    private lateinit var fitButton: Button
    private lateinit var client: SiteClient
    internal val access = CaptureGate(this)
    internal var site: SiteView? = null
        private set
    internal var visible = false
        private set
    private var paused = false
    private var desktop = true
    private var light = false
    private var preferFit = true
    private var inWorkspace = false
    private var dialog: AlertDialog? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        VoiceService.owner = WeakReference(this)
        WebView.setWebContentsDebuggingEnabled(false)
        desktop = prefs.getBoolean("desktop", true)
        light = prefs.getBoolean("light", false)
        preferFit = prefs.getBoolean("fit", true)
        root = column().apply { setBackgroundColor(ink) }
        if (Build.VERSION.SDK_INT >= 30) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            val handled = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime()
            root.setOnApplyWindowInsetsListener { view, insets ->
                // The parent shrinks the available space exactly once. The WebView
                // below it must not subtract the keyboard again from that area.
                val pad = insets.getInsets(handled)
                view.setPadding(pad.left, pad.top, pad.right, pad.bottom)
                WindowInsets.Builder(insets).setInsets(handled, Insets.NONE).build()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::back
            )
        }
        setContentView(root)
        landing()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        refreshState()
    }
    override fun onStop() {
        visible = false
        site?.arm(false)
        access.background()
        refreshState()
        super.onStop()
    }
    override fun onDestroy() {
        if (VoiceService.owner.get() === this) VoiceService.owner.clear()
        close(home = false)
        super.onDestroy()
    }

    // Fallback through API 32. API 33+ uses the platform dispatcher above.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Older devices only")
    override fun onBackPressed() = back()
    private fun back() {
        val page = site ?: return finish()
        when {
            page.armed -> page.arm(false)
            access.inUse -> moveTaskToBack(true)
            page.canGoBack() -> page.goBack()
            else -> askClose()
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == CaptureGate.REQUEST) access.androidResult(results.isNotEmpty())
    }

    internal fun refreshState() {
        val page = site ?: return
        val next = WebPolicy.shouldPause(visible, access.voice, access.asking)
        if (next != paused) {
            paused = next
            if (next) {
                page.onPause()
                page.pauseTimers()
            } else {
                page.resumeTimers()
                page.onResume()
            }
        }
        updateBar()
    }

    private fun landing(message: String? = null) {
        root.removeAllViews()
        val scroll = ScrollView(this)
        root.addView(scroll, -1, -1)
        val content = column().apply { setPadding(dp(22), dp(28), dp(22), dp(24)) }
        scroll.addView(content)
        val mark = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        mark.addView(ImageView(this).apply { setImageResource(R.drawable.ic_harbour) }, dp(42), dp(42))
        mark.addView(label("  Harbour Test", 25, paper, true))
        content.add(mark)
        content.add(label("VERSION 0.4   /   ANDROID", 12, blue, true), 26)
        content.add(label("Open your Discord servers", 26, paper, true), 8)
        content.add(label("Sign in on discord.com inside this app. The test build has its own sign-in and leaves Harbour 0.3 installed.", 16, soft), 10)
        message?.let { content.add(label(it, 15, warn), 14) }
        val settings = column().apply {
            background = shape(panel)
            setPadding(dp(14), dp(10), dp(14), dp(16))
        }
        content.add(settings, 18)
        val fit = check("Fit desktop chat to the screen", preferFit) {
            preferFit = it
            save("fit", it)
        }.apply { isEnabled = desktop }
        settings.add(check("Request desktop site", desktop) {
            desktop = it
            fit.isEnabled = it
            save("desktop", it)
        })
        settings.add(fit)
        settings.add(label("Fit shows the whole page. Use 1:1 to enlarge it. Both controls keep the current page open.", 14, soft))
        settings.add(check("Reduce image loading", light, ::images), 8)
        settings.add(label("Keep images enabled for sign-in and verification.", 14, soft))
        content.add(button("Open discord.com", true) { openSite() }, 16)
        content.add(label("Use Discord’s video button for the camera. Review each access request. Use End after a call to close the page and release microphone and camera access.", 14, soft), 16)
        content.add(label("Independent test client. Discord’s mobile web features can fail. Check Menu → Chat status if the message area is empty.", 14, warn), 10)
    }

    private fun save(key: String, value: Boolean) { prefs.edit().putBoolean(key, value).apply() }
    private fun images(reduce: Boolean) {
        light = reduce
        save("light", reduce)
        site?.settings?.loadsImagesAutomatically = !reduce
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun openSite() {
        root.removeAllViews()
        inWorkspace = false
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(3), dp(4), dp(3))
        }
        origin = label("discord.com", 13, blue, true).apply {
            setPadding(dp(6), 0, dp(2), 0)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        bar.addView(origin, LinearLayout.LayoutParams(0, -2, 1f))
        fitButton = button("Fit") { toggleFit() }
        contextButton = button("Mod") {
            if (site?.armed == true) site?.arm(false) else moderation()
        }
        endButton = button("End") { askClose() }.apply { setTextColor(warn) }
        listOf(fitButton, contextButton, endButton, button("Menu") { options() }).forEach {
            bar.addView(it, LinearLayout.LayoutParams(-2, dp(48)).apply { marginStart = dp(3) })
        }
        root.addView(bar, -1, -2)
        frame = PageFrame(this)
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        val page = SiteView(this)
        site = page
        page.changed = ::updateBar
        page.setBackgroundColor(ink)
        page.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setGeolocationEnabled(false)
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(true)
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = true
            loadsImagesAutomatically = !light
            if (desktop) userAgentString = WebPolicy.siteAgent(userAgentString, true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, false)
        client = SiteClient(this)
        page.webViewClient = client
        page.webChromeClient = SiteChrome(this, page)
        page.setDownloadListener { _, _, _, _, _ -> toast("Downloads are unavailable in this build.") }
        page.resumeTimers()
        frame.addView(page, -1, -1)
        updateBar()
        page.loadUrl(WebPolicy.HOME)
    }

    internal fun route(url: String?) {
        inWorkspace = WebPolicy.inWorkspace(url)
        applyFit()
    }

    private fun toggleFit() {
        preferFit = !frame.fit
        save("fit", preferFit)
        applyFit()
    }

    private fun applyFit() {
        val page = site ?: return
        val fit = WebPolicy.shouldFit(preferFit, desktop, inWorkspace)
        if (frame.fit != fit) {
            page.arm(false)
            // A measured width makes device-width pages fit without injecting scripts.
            page.settings.useWideViewPort = !fit
            page.settings.loadWithOverviewMode = !fit
            frame.fit = fit
        }
        updateBar()
    }

    private fun updateBar() {
        val page = site ?: return
        origin.text = when {
            page.armed -> "Tap a target"
            access.cameraGiven && access.voice -> "Mic + cam"
            access.cameraGiven -> "Camera"
            access.voice -> "Voice"
            else -> "discord.com"
        }
        contextButton.text = if (page.armed) "Cancel" else "Mod"
        fitButton.visibility = if (desktop && inWorkspace) View.VISIBLE else View.GONE
        fitButton.text = if (frame.fit) "1:1" else "Fit"
        fitButton.contentDescription = if (frame.fit) "Use normal page width" else "Fit the desktop chat"
        endButton.visibility = if (access.inUse) View.VISIBLE else View.GONE
    }

    private fun options() {
        val page = site ?: return
        page.arm(false)
        val actions = listOf(
            "Chat status" to ::status,
            "Open channel or message link" to ::openLink,
            (if (light) "Load images" else "Reduce image loading") to { images(!light) },
            "Retry page" to ::retry,
            "Close web session" to ::askClose
        )
        dialog = AlertDialog.Builder(this).setTitle("Harbour Test")
            .setItems(actions.map { it.first }.toTypedArray()) { _, index ->
                if (site === page) actions[index].second()
            }.setNegativeButton("Cancel", null).show()
    }

    private fun status() {
        val page = site ?: return
        val observation = client.report.describe(WebPolicy.isChannel(page.url))
        val layout = when {
            !desktop -> "Mobile layout"
            frame.fit -> "Desktop fitted"
            else -> "Desktop at normal width"
        }
        val content = column().apply {
            setPadding(dp(20), dp(8), dp(20), dp(8))
            add(label(observation, 16, paper, true))
            add(label(layout, 15, blue), 12)
            add(label("These clues cover this page since opening or resetting it. WebView may omit requests and cannot confirm which messages appeared.", 14, soft), 12)
            add(label("For a fresh check, reset here, select a different text channel and return. No messages, addresses or names appear in the report.", 14, soft), 10)
        }
        dialog = AlertDialog.Builder(this).setTitle("Chat status")
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton("Reset") { _, _ -> if (site === page) client.reset() }
            .setPositiveButton("Close", null).show()
    }

    private fun canNavigate(): Boolean {
        if (access.canNavigate) return true
        toast("Use Discord’s own channel list during a call. End the session before a full page load.")
        return false
    }

    private fun retry() {
        val page = site ?: return
        if (!canNavigate()) return
        dialog = AlertDialog.Builder(this).setTitle("Reload this page?")
            .setMessage("This requests a fresh copy of the page without clearing your sign-in. Unsent work may be lost.")
            .setPositiveButton("Reload") { _, _ ->
                if (site === page && canNavigate()) {
                    client.reset()
                    page.settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    page.reload()
                }
            }.setNegativeButton("Cancel", null).show()
    }

    private fun openLink() {
        val page = site ?: return
        if (!canNavigate()) return
        val input = EditText(this).apply {
            hint = "Discord channel or message link"
            setSingleLine(true)
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val box = column().apply {
            setPadding(dp(18), dp(8), dp(18), dp(4))
            addView(input)
        }
        val sheet = AlertDialog.Builder(this).setTitle("Open in Harbour")
            .setMessage("Use a server channel or message link on discord.com. Opening a link reloads the page.")
            .setView(box).setPositiveButton("Open", null).setNegativeButton("Cancel", null).show()
        dialog = sheet
        sheet.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val target = WebPolicy.destination(input.text.toString())
            if (target == null) {
                input.error = "Paste a link beginning with https://discord.com/channels/ from a server."
            } else if (site === page && canNavigate()) {
                sheet.dismiss()
                client.reset()
                page.loadUrl(target)
            }
        }
    }

    private fun moderation() {
        val body = column().apply {
            setPadding(dp(20), dp(8), dp(20), dp(12))
            add(label("Choose Right-click, then tap a member or message once. Confirm the server and target before choosing an action in Discord.", 15, paper))
            for (guide in WebPolicy.Guide.entries) {
                add(label(guide.title + " · " + guide.permission, 14, blue, true), 16)
                add(label(guide.help, 14, paper), 4)
            }
        }
        dialog = AlertDialog.Builder(this).setTitle("Moderation")
            .setView(ScrollView(this).apply { addView(body) })
            .setPositiveButton("Right-click") { _, _ -> site?.arm(true) }
            .setNegativeButton("Close", null).show()
    }

    private fun askClose() {
        dialog = AlertDialog.Builder(this)
            .setTitle(if (access.inUse) "End the call and close Discord?" else "Close the site?")
            .setMessage("This releases the page and stops any call. Unsent work may be lost. You may stay signed in.")
            .setPositiveButton("Close session") { _, _ -> close() }
            .setNegativeButton("Cancel", null).show()
    }

    internal fun endVoice(id: Long) {
        if (id != 0L && access.voiceId == id) close(message = "Session ended. Reopen Discord to continue.")
    }

    internal fun close(home: Boolean = true, rendererGone: Boolean = false, message: String? = null) {
        dialog?.dismiss()
        dialog = null
        val old = site
        site = null
        access.shutdown(rendererGone)
        if (old != null) {
            frame.removeView(old)
            if (!rendererGone) {
                if (paused) old.resumeTimers()
                old.stopLoading()
                old.webChromeClient = null
                old.webViewClient = WebViewClient()
            }
            old.destroy()
        }
        paused = false
        if (home && !isFinishing && !isDestroyed) landing(message)
    }

    private fun check(value: String, on: Boolean, change: (Boolean) -> Unit) = CheckBox(this).apply {
        text = value
        isChecked = on
        setTextColor(paper)
        textSize = 16f
        minHeight = dp(48)
        setOnCheckedChangeListener { _, enabled -> change(enabled) }
    }
    internal fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
    private fun dp(value: Int) = (resources.displayMetrics.density * value).roundToInt()
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.add(child: View, top: Int = 0) {
        addView(child, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(top) })
    }
    private fun label(value: String, size: Int, colour: Int, strong: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(colour)
            if (strong) setTypeface(Typeface.DEFAULT_BOLD)
            setLineSpacing(0f, 1.09f)
        }
    private fun shape(colour: Int) = GradientDrawable().apply {
        setColor(colour)
        cornerRadius = dp(14).toFloat()
    }
    private fun button(value: String, primary: Boolean = false, action: () -> Unit) =
        Button(this).apply {
            text = value
            isAllCaps = false
            textSize = if (primary) 16f else 14f
            setTextColor(if (primary) ink else blue)
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(9), dp(7), dp(9), dp(7))
            minHeight = dp(48)
            minWidth = dp(48)
            minimumWidth = dp(48)
            backgroundTintList = null
            background = shape(if (primary) blue else panel)
            setOnClickListener { action() }
        }
}
