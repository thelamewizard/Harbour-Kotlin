package dev.harbour.client

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Insets
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.lang.ref.WeakReference

class MainActivity : Activity() {
    companion object {
        private const val UPLOAD = 92
        private const val CRASH_WINDOW_MS = 30_000L
    }

    internal lateinit var prefs: Prefs
        private set
    private lateinit var shell: FrameLayout
    private lateinit var body: LinearLayout
    private lateinit var frame: PageFrame
    private lateinit var statusLabel: TextView
    private lateinit var fitButton: ImageButton
    private lateinit var pointerButton: ImageButton
    private lateinit var endButton: ImageButton
    private lateinit var progressBar: ProgressBar
    private lateinit var banner: TextView
    private lateinit var client: SiteClient
    private lateinit var network: NetworkWatch
    internal val access = CaptureGate(this)
    internal var site: SiteView? = null
        private set
    internal var visible = false
        private set
    private var paused = false
    private var pausePending = false
    private var inWorkspace = false
    private var online = true
    private var loadError: Int? = null
    private var mainFrameFailed = false
    private var lastUrl: String? = null
    private var restoreUrl: String? = null
    private var lastCrash = 0L
    private var dialog: AlertDialog? = null
    private var uploads: ValueCallback<Array<Uri>>? = null
    private var fullscreen: View? = null
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null
    private val main = Handler(Looper.getMainLooper())
    private val calls = CallWatch(this)
    private val probes = mutableSetOf<WebView>()
    private var sessionDesktop = true
    private var barKey: String? = null
    private val pauseNow = Runnable {
        pausePending = false
        val page = site
        if (page != null && WebPolicy.shouldPause(visible, access.voice, access.asking)) setPaused(page, true)
    }
    private var choiceDialog: AlertDialog? = null

    /** Runs on the main thread after [delay] ms, unless the activity is destroyed first. */
    internal fun later(delay: Long = 0L, block: () -> Unit) { main.postDelayed(block, delay) }

    /** Short-lived helper views for target=_blank links, tracked so none can outlive the activity. */
    internal fun newProbe(): WebView = WebView(this).also { probes += it }

    internal fun dropProbe(probe: WebView) {
        if (!probes.remove(probe)) return
        try {
            probe.stopLoading()
            probe.destroy()
        } catch (_: RuntimeException) { /* renderer already gone */ }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        VoiceService.owner = WeakReference(this)
        WebView.setWebContentsDebuggingEnabled(false)
        prefs = Prefs(getPreferences(MODE_PRIVATE))
        shell = FrameLayout(this).apply { setBackgroundColor(Palette.INK) }
        body = column()
        shell.addView(body, -1, -1)
        if (Build.VERSION.SDK_INT >= 30) {
            @Suppress("DEPRECATION")
            window.setDecorFitsSystemWindows(false)
            val handled = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or
                WindowInsets.Type.ime()
            shell.setOnApplyWindowInsetsListener { view, insets ->
                // The shell shrinks the available space exactly once. The WebView
                // below it must not subtract the keyboard again from that area.
                val pad = if (fullscreen != null) Insets.NONE else insets.getInsets(handled)
                view.setPadding(pad.left, pad.top, pad.right, pad.bottom)
                WindowInsets.Builder(insets).setInsets(handled, Insets.NONE).build()
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, ::back
            )
        }
        setContentView(shell)
        network = NetworkWatch(this, ::connectivity)
        online = network.online()
        network.start()
        if (prefs.onboarded && prefs.autoOpen) openSite() else landing()
    }

    override fun onStart() {
        super.onStart()
        visible = true
        preRaster()
        network.start()
        connectivity(network.online())
        restoreUrl?.let { url ->
            restoreUrl = null
            if (site == null) openSite(url)
        }
        refreshState()
    }

    override fun onStop() {
        visible = false
        preRaster()
        site?.arm(false)
        access.background()
        refreshState()
        // Hidden and not in a call: no need to wake up for network changes.
        if (!access.voice) network.stop()
        super.onStop()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        network.stop()
        calls.stop()
        probes.toList().forEach(::dropProbe)
        uploads?.onReceiveValue(null)
        uploads = null
        if (VoiceService.owner.get() === this) VoiceService.owner.clear()
        close(home = false)
        super.onDestroy()
    }

    // Fallback through API 32. API 33+ uses the platform dispatcher above.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Older devices only")
    override fun onBackPressed() = back()

    private fun back() {
        if (fullscreen != null) return hideFullscreen()
        val page = site ?: return finish()
        when {
            page.armed -> page.arm(false)
            page.canGoBack() -> page.goBack()
            // Keep the session: leaving is cheap because hidden, idle pages pause.
            else -> moveTaskToBack(true)
        }
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == CaptureGate.REQUEST) access.androidResult(results.isNotEmpty())
    }

    // ---------------------------------------------------------------- lifecycle of the page

    internal fun refreshState() {
        val page = site ?: return
        // Camera can't run in the background anyway, so only voice keeps a hidden page alive.
        if (WebPolicy.shouldPause(visible, access.voice, access.asking)) {
            if (!paused && !pausePending) {
                val delay = prefs.pause.seconds * 1000L
                if (delay == 0L) setPaused(page, true)
                else {
                    pausePending = true
                    main.postDelayed(pauseNow, delay)
                }
            }
        } else {
            cancelPause()
            if (paused) setPaused(page, false)
        }
        val inCall = access.inUse
        val gesture = !WebPolicy.allowAutoplay(inCall)
        if (page.settings.mediaPlaybackRequiresUserGesture != gesture) {
            page.settings.mediaPlaybackRequiresUserGesture = gesture
        }
        // During a call keep the renderer as important as the app, even in the background.
        page.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, !inCall)
        volumeControlStream = if (access.voice) AudioManager.STREAM_VOICE_CALL
            else AudioManager.USE_DEFAULT_STREAM_TYPE
        calls.sync()
        if (!visible && !access.voice) network.stop()
        updateBar()
    }

    private fun cancelPause() {
        if (pausePending) main.removeCallbacks(pauseNow)
        pausePending = false
    }

    private fun setPaused(page: WebView, value: Boolean) {
        if (value == paused) return
        paused = value
        if (value) {
            page.onPause()
            page.pauseTimers()
        } else {
            page.resumeTimers()
            page.onResume()
            if (mainFrameFailed && online && access.canNavigate) reloadNow(fresh = false)
        }
    }

    // ---------------------------------------------------------------- home & settings

    private fun landing(message: String? = null) {
        body.removeAllViews()
        val scroll = ScrollView(this).apply { isFillViewport = true }
        body.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val content = column().apply { setPadding(dp(20), dp(28), dp(20), dp(28)) }
        scroll.addView(content)

        val mark = row()
        mark.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_harbour)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, dp(48), dp(48))
        mark.addView(column().apply {
            setPadding(dp(14), 0, 0, 0)
            add(label("Harbour", 26, Palette.TEXT, true))
            add(label("Discord, light on battery · v${versionName()}", 13, Palette.MUTED))
        })
        content.add(mark)

        message?.let {
            content.add(label(it, 15, Palette.WARN).apply {
                background = rounded(0x22ffc891, 12, 0x55ffc891)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }, 20)
        }
        content.add(label("Your servers, chats and voice calls in a lean client that pauses itself when you're not using it.", 16, Palette.MUTED), 20)
        content.add(primaryButton(if (prefs.onboarded) "Open Discord" else "Sign in to Discord") { openSite() }, 20)
        if (!prefs.onboarded) {
            content.add(label("You sign in on discord.com. Harbour never sees your password or token.", 13, Palette.MUTED).apply {
                gravity = Gravity.CENTER
            }, 10)
        }
        content.add(settingsPanel(), 28)
        content.add(section("Good to know"), 28)
        content.add(card().apply {
            add(label(
                "• Screen sharing isn't available on Android. Camera video and watching others' streams work.\n" +
                    "• Harbour doesn't show Discord notifications.\n" +
                    "• End the call with End call to release the microphone and camera.",
                14, Palette.MUTED
            ), 8)
        }, 8)
        content.add(secondaryButton("Battery tips") { batteryTips() }, 16)
        content.add(label("Independent client. Not affiliated with Discord Inc. Harbour itself sends nothing: no analytics, no tracking.", 12, Palette.MUTED).apply {
            gravity = Gravity.CENTER
        }, 24)
    }

    private fun settingsPanel(): LinearLayout {
        val panel = column()
        panel.add(section("Layout"))
        val layout = card()
        layout.add(toggle("Desktop layout", "Discord's full desktop client. Takes effect when Discord next opens.", prefs.desktop) {
            prefs.desktop = it
        })
        layout.addDivider()
        layout.add(toggle("Fit desktop to screen", "Shows the whole desktop at once. Actual size draws less and saves some power.", prefs.fit) {
            prefs.fit = it
            if (site != null) applyFit()
        })
        panel.add(layout, 8)

        panel.add(section("Battery & data"), 24)
        val battery = card()
        battery.add(choice("Pause in background", prefs.pause.title + " · calls never pause") { choosePause() })
        battery.addDivider()
        battery.add(toggle("Block Discord telemetry", "Stops analytics and crash-report uploads. Saves data and radio wake-ups.", prefs.blockTelemetry) {
            prefs.blockTelemetry = it
            if (::client.isInitialized) client.blockTelemetry = it
        })
        battery.addDivider()
        battery.add(toggle("Reduce image loading", "Skips images until you turn this off. Keep off while signing in.", prefs.lightImages) {
            prefs.lightImages = it
            site?.settings?.loadsImagesAutomatically = !it
        })
        panel.add(battery, 8)

        panel.add(section("Startup"), 24)
        val startup = card()
        startup.add(toggle("Open Discord on launch", "Skip this screen and go straight to your servers.", prefs.autoOpen) {
            prefs.autoOpen = it
        })
        panel.add(startup, 8)
        return panel
    }

    private fun choosePause() {
        val options = PauseDelay.entries
        choiceDialog = AlertDialog.Builder(this).setTitle("Pause in background")
            .setSingleChoiceItems(options.map { it.title }.toTypedArray(), options.indexOf(prefs.pause)) { d, i ->
                prefs.pause = options[i]
                d.dismiss()
                if (site == null) landing()
                else {
                    refreshState()
                    if (dialog?.isShowing == true) openSettings() // refresh the open Settings sheet
                }
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun openSettings() {
        dialog?.dismiss()
        val content = ScrollView(this).apply {
            addView(column().apply {
                setPadding(dp(16), dp(8), dp(16), dp(8))
                add(settingsPanel())
            })
        }
        dialog = AlertDialog.Builder(this).setTitle("Settings").setView(content)
            .setPositiveButton("Done", null).show()
    }

    private fun batteryTips() {
        val text = "In Harbour\n" +
            "• Pause in background: Immediately (default) saves the most.\n" +
            "• End calls with the End call button.\n" +
            "• Keep \"Block Discord telemetry\" on.\n\n" +
            "In Discord's own settings (names may vary)\n" +
            "• Accessibility → Reduced motion on.\n" +
            "• Turn off automatic GIF playback and animated emoji.\n" +
            "• Voice & Video → leave video preview off unless needed.\n\n" +
            "Camera video costs far more than voice. Turn video off in Discord when you don't need it."
        dialog = AlertDialog.Builder(this).setTitle("Battery tips").setMessage(text)
            .setPositiveButton("Close", null).show()
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) { "" }

    // ---------------------------------------------------------------- the Discord session

    @SuppressLint("SetJavaScriptEnabled")
    private fun openSite(target: String = WebPolicy.HOME) {
        if (site != null) return
        body.removeAllViews()
        inWorkspace = false
        loadError = null
        mainFrameFailed = false
        prefs.onboarded = true
        sessionDesktop = prefs.desktop
        barKey = null

        val bar = row().apply {
            setBackgroundColor(Palette.BAR)
            setPadding(dp(12), 0, dp(4), 0)
        }
        statusLabel = label("Discord", 14, Palette.MUTED, true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            compoundDrawablePadding = dp(8)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        bar.addView(statusLabel, LinearLayout.LayoutParams(0, -2, 1f))
        fitButton = iconButton(R.drawable.ic_fit, "Fit desktop to screen", Palette.TEXT) { toggleFit() }
        pointerButton = iconButton(R.drawable.ic_pointer, "Right-click tool", Palette.TEXT) {
            if (site?.armed == true) site?.arm(false) else moderation()
        }
        endButton = iconButton(R.drawable.ic_call_end, "End call", 0xffffffff.toInt()) { askClose() }.apply {
            background = rounded(Palette.DANGER_FILL, 24)
        }
        val more = iconButton(R.drawable.ic_more, "More options", Palette.TEXT) {}
        more.setOnClickListener { options(more) }
        for (b in listOf(fitButton, pointerButton, endButton, more)) {
            bar.addView(b, LinearLayout.LayoutParams(dp(48), dp(48)).apply { marginStart = dp(2) })
        }
        body.addView(bar, -1, dp(56))

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(Palette.ACCENT)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Palette.BAR)
            visibility = View.INVISIBLE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        body.addView(progressBar, -1, dp(3))

        banner = label("", 14, Palette.INK, true).apply {
            setBackgroundColor(Palette.WARN)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            setOnClickListener { if (online) retryNow() }
        }
        // The banner floats over the page: showing or hiding it must never resize
        // the page, which would make Discord lay out again and visibly jump.
        val stage = FrameLayout(this)
        body.addView(stage, LinearLayout.LayoutParams(-1, 0, 1f))
        frame = PageFrame(this)
        stage.addView(frame, -1, -1)
        stage.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
        val page = SiteView(this)
        site = page
        page.changed = ::updateBar
        page.setBackgroundColor(Palette.INK)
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
            loadsImagesAutomatically = !prefs.lightImages
            offscreenPreRaster = false
            textZoom = 100
            if (sessionDesktop) userAgentString = WebPolicy.siteAgent(userAgentString, true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(page, false)
        client = SiteClient(this).apply { blockTelemetry = prefs.blockTelemetry }
        page.webViewClient = client
        page.webChromeClient = SiteChrome(this, page)
        page.setDownloadListener { url, _, disposition, mime, _ -> download(url, disposition, mime) }
        paused = false
        pausePending = false
        page.resumeTimers()
        frame.addView(page, -1, -1)
        val start = if (WebPolicy.discord(target)) target else WebPolicy.HOME
        // Size the page for its destination before the first paint, not after it.
        route(start)
        page.loadUrl(start)
    }

    internal fun route(url: String?) {
        inWorkspace = WebPolicy.inWorkspace(url)
        if (WebPolicy.discord(url)) lastUrl = url
        applyFit()
    }

    internal fun progress(view: WebView, value: Int) {
        if (view !== site) return
        progressBar.removeCallbacks(hideProgress)
        progressBar.progress = value
        // Discord chains several short loads at start-up: hide only once things settle,
        // so the bar does not blink on and off between them.
        if (value in 1..99) progressBar.visibility = View.VISIBLE
        else progressBar.postDelayed(hideProgress, 400)
    }

    private val hideProgress = Runnable {
        if (progressBar.progress !in 1..99) progressBar.visibility = View.INVISIBLE
    }

    internal fun loadStarted() {
        loadError = null
        mainFrameFailed = false
        updateBanner()
    }

    internal fun loadFailed(code: Int?) {
        mainFrameFailed = true
        loadError = code
        updateBanner()
    }

    private fun connectivity(value: Boolean) {
        if (online == value) return
        online = value
        if (site == null) return
        updateBanner()
        updateBar()
        if (value && mainFrameFailed && !paused && access.canNavigate) reloadNow(fresh = false)
    }

    private fun updateBanner() {
        if (site == null) return
        val text = when {
            !online -> "You're offline. Harbour reconnects automatically."
            mainFrameFailed && loadError != null -> "Discord returned an error (HTTP $loadError). Tap to retry."
            mainFrameFailed -> "Discord couldn't load. Tap to retry."
            else -> null
        }
        banner.text = text ?: ""
        banner.visibility = if (text == null) View.GONE else View.VISIBLE
    }

    private fun toggleFit() {
        prefs.fit = !frame.fit
        applyFit()
    }

    /**
     * The fitted page is scaled down, so the screen area the renderer is told about
     * covers only its top-left part and the rest stayed black while scrolling.
     * Pre-raster makes it draw the page's whole area: only while fitted and on screen,
     * so a call in the background never pays for drawing.
     */
    private fun preRaster() {
        val page = site ?: return
        val want = frame.fit && visible
        if (page.settings.offscreenPreRaster != want) page.settings.offscreenPreRaster = want
    }

    private fun applyFit() {
        val page = site ?: return
        val fit = WebPolicy.shouldFit(prefs.fit, sessionDesktop, inWorkspace)
        if (frame.fit != fit) {
            page.arm(false)
            // A measured width makes device-width pages fit without injecting scripts.
            page.settings.useWideViewPort = !fit
            page.settings.loadWithOverviewMode = !fit
            frame.fit = fit
        }
        preRaster()
        updateBar()
    }

    private fun updateBar() {
        val page = site ?: return
        val (text, colour) = when {
            page.armed -> "Tap a member or message" to Palette.ACCENT
            access.cameraGiven && access.voice -> "Voice + camera" to Palette.LIVE
            access.cameraGiven -> "Camera on" to Palette.LIVE
            access.voice -> "Voice active" to Palette.LIVE
            !online -> "Offline" to Palette.WARN
            else -> "Discord" to Palette.MUTED
        }
        // Called on every channel switch: skip the work when nothing visible changed.
        val key = "$text|${page.armed}|${frame.fit}|$inWorkspace|${access.inUse}"
        if (key == barKey) return
        barKey = key
        statusLabel.text = text
        statusLabel.setTextColor(colour)
        statusLabel.setCompoundDrawablesRelativeWithIntrinsicBounds(
            android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(colour)
                setSize(dp(8), dp(8))
            }, null, null, null
        )
        pointerButton.setImageResource(if (page.armed) R.drawable.ic_close else R.drawable.ic_pointer)
        pointerButton.contentDescription = if (page.armed) "Cancel right-click" else "Right-click tool"
        fitButton.visibility = if (sessionDesktop && inWorkspace) View.VISIBLE else View.GONE
        fitButton.setImageResource(if (frame.fit) R.drawable.ic_actual else R.drawable.ic_fit)
        fitButton.contentDescription = if (frame.fit) "Show at actual size" else "Fit desktop to screen"
        endButton.visibility = if (access.inUse) View.VISIBLE else View.GONE
    }

    private fun options(anchor: View) {
        val page = site ?: return
        page.arm(false)
        val actions = listOf(
            "Reload" to ::retry,
            "Open Discord link…" to ::openLink,
            "Connection status" to ::status,
            (if (prefs.lightImages) "Load images" else "Reduce image loading") to {
                prefs.lightImages = !prefs.lightImages
                site?.settings?.loadsImagesAutomatically = !prefs.lightImages
            },
            "Settings" to ::openSettings,
            "Battery tips" to ::batteryTips,
            "Close Discord" to ::askClose
        )
        PopupMenu(this, anchor).apply {
            actions.forEachIndexed { i, (title, _) -> menu.add(0, i, i, title) }
            setOnMenuItemClickListener { item ->
                if (site === page) actions[item.itemId].second()
                true
            }
        }.show()
    }

    private fun status() {
        val page = site ?: return
        val observation = client.report.describe(WebPolicy.isChannel(page.url))
        val layout = when {
            !sessionDesktop -> "Mobile layout"
            frame.fit -> "Desktop, fitted to screen"
            else -> "Desktop at actual size"
        }
        val session = when {
            access.cameraGiven && access.voice -> "Microphone and camera granted"
            access.cameraGiven -> "Camera granted"
            access.voice -> "Microphone granted"
            else -> "No microphone or camera access"
        }
        val content = column().apply {
            setPadding(dp(24), dp(8), dp(24), dp(8))
            add(label(if (online) "Network connected" else "No network", 16, if (online) Palette.LIVE else Palette.WARN, true))
            add(label(observation, 15, Palette.TEXT), 10)
            add(label("$layout\n$session", 15, Palette.ACCENT), 12)
            if (prefs.blockTelemetry) {
                add(label("Telemetry requests blocked: ${client.blocked.get()}", 15, Palette.MUTED), 12)
            }
            add(label("These signals cover this page since it opened or was reset. They can't confirm which messages appeared. No messages, addresses or names are recorded.", 13, Palette.MUTED), 12)
        }
        dialog = AlertDialog.Builder(this).setTitle("Connection status")
            .setView(ScrollView(this).apply { addView(content) })
            .setNeutralButton("Reset") { _, _ -> if (site === page) client.reset() }
            .setPositiveButton("Close", null).show()
    }

    private fun canNavigate(): Boolean {
        if (access.canNavigate) return true
        toast("You're in a call. Use Discord's channel list, or end the call before reloading.")
        return false
    }

    private fun retry() {
        val page = site ?: return
        if (!canNavigate()) return
        dialog = AlertDialog.Builder(this).setTitle("Reload Discord?")
            .setMessage("Fetches a fresh copy of the page. You stay signed in. Unsent drafts may be lost.")
            .setPositiveButton("Reload") { _, _ -> if (site === page && canNavigate()) reloadNow() }
            .setNegativeButton("Cancel", null).show()
    }

    private fun retryNow() {
        if (site != null && canNavigate()) reloadNow()
    }

    /** [fresh] bypasses the cache (manual Reload). Automatic retries reuse it to save data. */
    private fun reloadNow(fresh: Boolean = true) {
        val page = site ?: return
        client.reset()
        page.settings.cacheMode = if (fresh) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
        if (WebPolicy.discord(page.url)) page.reload() else page.loadUrl(lastUrl ?: WebPolicy.HOME)
    }

    private fun openLink() {
        val page = site ?: return
        if (!canNavigate()) return
        val input = EditText(this).apply {
            hint = "https://discord.com/channels/…"
            setSingleLine(true)
            isSaveEnabled = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
        }
        val box = column().apply {
            setPadding(dp(20), dp(8), dp(20), dp(4))
            addView(input)
        }
        val sheet = AlertDialog.Builder(this).setTitle("Open Discord link")
            .setMessage("Paste a server channel or message link, or an invite (discord.gg). The page reloads.")
            .setView(box).setPositiveButton("Open", null).setNegativeButton("Cancel", null).show()
        dialog = sheet
        sheet.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val raw = input.text.toString()
            val target = WebPolicy.destination(raw) ?: WebPolicy.invite(raw)
            if (target == null) {
                input.error = "Use a link like https://discord.com/channels/… or https://discord.gg/…"
            } else if (site === page && canNavigate()) {
                sheet.dismiss()
                client.reset()
                page.loadUrl(target)
            }
        }
    }

    /** A link the user tapped in Discord: invites and discord.com stay here, the rest go to the browser. */
    internal fun handleLink(url: String) {
        val page = site ?: return
        val inside = if (WebPolicy.discord(url)) url else WebPolicy.invite(url)
        if (inside == null) return Outside.open(this, url)
        if (canNavigate()) page.loadUrl(inside)
    }

    private fun moderation() {
        val guide = column().apply {
            setPadding(dp(24), dp(8), dp(24), dp(12))
            add(label("Choose Right-click, then tap a member or message once. Discord shows its context menu. Check the server and target before acting.", 15, Palette.TEXT))
            for (entry in WebPolicy.Guide.entries) {
                add(label(entry.title + " · " + entry.permission, 14, Palette.ACCENT, true), 16)
                add(label(entry.help, 14, Palette.MUTED), 4)
            }
        }
        dialog = AlertDialog.Builder(this).setTitle("Right-click tool")
            .setView(ScrollView(this).apply { addView(guide) })
            .setPositiveButton("Right-click") { _, _ -> site?.arm(true) }
            .setNegativeButton("Close", null).show()
    }

    private fun askClose() {
        val call = access.inUse
        dialog = AlertDialog.Builder(this)
            .setTitle(if (call) "End call and close Discord?" else "Close Discord?")
            .setMessage(
                if (call) "Leaves the call, releases the microphone and camera, and closes the page. You stay signed in."
                else "Closes the page and frees its memory. You stay signed in. Unsent drafts may be lost."
            )
            .setPositiveButton(if (call) "End call" else "Close") { _, _ -> close() }
            .setNegativeButton("Cancel", null).show()
    }

    internal fun endVoice(id: Long) {
        if (id != 0L && access.voiceId == id) close(message = "Call ended. Open Discord to continue.")
    }

    internal fun rendererGone(view: WebView) {
        if (view !== site) {
            view.destroy()
            return
        }
        val call = access.inUse
        val url = view.url.takeIf { WebPolicy.discord(it) } ?: lastUrl
        val now = SystemClock.elapsedRealtime()
        val looping = lastCrash != 0L && now - lastCrash < CRASH_WINDOW_MS
        lastCrash = now
        close(rendererGone = true, home = false)
        when {
            call -> landing("Discord stopped unexpectedly, so the call ended. Open Discord to rejoin.")
            looping -> landing("Discord stopped twice in a short time. Open it again when ready.")
            visible -> openSite(url ?: WebPolicy.HOME)
            else -> {
                // Android reclaimed the hidden page. Restore it when the user comes back.
                restoreUrl = url ?: WebPolicy.HOME
                landing()
            }
        }
    }

    internal fun close(home: Boolean = true, rendererGone: Boolean = false, message: String? = null) {
        choiceDialog?.dismiss()
        choiceDialog = null
        dialog?.dismiss()
        dialog = null
        if (fullscreen != null) hideFullscreen()
        uploads?.onReceiveValue(null)
        uploads = null
        cancelPause()
        val old = site
        site = null
        access.shutdown(rendererGone)
        calls.stop()
        if (old != null) {
            (old.parent as? ViewGroup)?.removeView(old)
            if (!rendererGone) {
                if (paused) old.resumeTimers()
                old.stopLoading()
                old.webChromeClient = null
                old.webViewClient = WebViewClient()
            }
            old.destroy()
        }
        paused = false
        volumeControlStream = AudioManager.USE_DEFAULT_STREAM_TYPE
        if (home && !isFinishing && !isDestroyed) landing(message)
    }

    // ---------------------------------------------------------------- uploads, downloads, fullscreen

    internal fun chooseFiles(
        view: WebView, callback: ValueCallback<Array<Uri>>, params: WebChromeClient.FileChooserParams
    ): Boolean {
        if (view !== site) return false
        uploads?.onReceiveValue(null)
        uploads = callback
        val pick = try { params.createIntent() } catch (_: RuntimeException) { null }
            ?: Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
        pick.addCategory(Intent.CATEGORY_OPENABLE)
        if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            pick.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        try {
            startActivityForResult(Intent.createChooser(pick, "Attach files"), UPLOAD)
        } catch (_: ActivityNotFoundException) {
            uploads = null
            callback.onReceiveValue(null)
            toast("No file picker is available on this device.")
        }
        return true
    }

    @Deprecated("Activity results without AndroidX")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != UPLOAD) return
        val callback = uploads ?: return
        uploads = null
        val picked = if (resultCode != RESULT_OK || data == null) null else {
            val clip = data.clipData
            when {
                clip != null && clip.itemCount > 0 -> Array(clip.itemCount) { clip.getItemAt(it).uri }
                data.data != null -> arrayOf(data.data!!)
                else -> null
            }
        }
        callback.onReceiveValue(picked)
    }

    private fun download(url: String, disposition: String?, mime: String?) {
        if (!WebPolicy.downloadable(url)) {
            toast("Only Discord attachments can be downloaded.")
            return
        }
        val name = URLUtil.guessFileName(url, disposition, mime)
        try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            if (!mime.isNullOrBlank()) request.setMimeType(mime)
            if (Build.VERSION.SDK_INT >= 29) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Harbour/$name")
            } else {
                request.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, name)
            }
            getSystemService(DownloadManager::class.java)!!.enqueue(request)
            toast("Downloading $name")
        } catch (_: RuntimeException) {
            toast("The download couldn't start.")
        }
    }

    internal fun showFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreen != null) {
            callback.onCustomViewHidden()
            return
        }
        fullscreen = view
        fullscreenDone = callback
        view.setBackgroundColor(0xff000000.toInt())
        shell.addView(view, FrameLayout.LayoutParams(-1, -1))
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.let {
                it.systemBarsBehavior = android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                it.hide(WindowInsets.Type.systemBars())
            }
            shell.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        }
    }

    internal fun hideFullscreen() {
        val view = fullscreen ?: return
        val callback = fullscreenDone
        fullscreen = null
        fullscreenDone = null
        shell.removeView(view)
        if (Build.VERSION.SDK_INT >= 30) {
            window.insetsController?.show(WindowInsets.Type.systemBars())
            shell.requestApplyInsets()
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
        try { callback?.onCustomViewHidden() } catch (_: RuntimeException) { /* page gone */ }
    }

    internal fun toast(value: String) = Toast.makeText(this, value, Toast.LENGTH_LONG).show()
}
