package dev.harbour.client

import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.ConsoleMessage
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

internal class SiteChrome(private val host: MainActivity, private val page: SiteView) : WebChromeClient() {
    private val poster: Bitmap by lazy { Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888) }

    override fun onPermissionRequest(request: PermissionRequest) = host.access.request(page, request)
    override fun onPermissionRequestCanceled(request: PermissionRequest) = host.access.cancelled(request)
    override fun onConsoleMessage(message: ConsoleMessage) = true
    override fun onProgressChanged(view: WebView, newProgress: Int) = host.progress(view, newProgress)

    // WebView paints a grey play button on posterless <video> tiles; keep call tiles clean.
    override fun getDefaultVideoPoster(): Bitmap = poster

    override fun onShowFileChooser(
        view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
    ): Boolean = host.chooseFiles(view, callback, params)

    override fun onShowCustomView(view: View, callback: CustomViewCallback) = host.showFullscreen(view, callback)
    override fun onHideCustomView() = host.hideFullscreen()

    /**
     * Links with target=_blank arrive here. A throw-away view captures the first address,
     * which then opens in Discord (discord.com) or in the user's browser (anything else).
     */
    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
        if (view !== host.site || !isUserGesture) return false
        val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
        val probe = host.newProbe()
        probe.settings.javaScriptEnabled = false
        var done = false
        fun take(url: String?): Boolean {
            if (done || url.isNullOrEmpty() || url == "about:blank") return true
            done = true
            host.handleLink(url)
            host.later { host.dropProbe(probe) }
            return true
        }
        probe.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) = take(request.url.toString())
            override fun onPageStarted(v: WebView, url: String?, favicon: Bitmap?) { take(url) }
            // All views share one renderer: never let this helper take the app down with it.
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (!done) { done = true; host.later { host.dropProbe(probe) } }
                return true
            }
        }
        // Nothing arrived (script-opened blank window): clean up quietly.
        host.later(10_000) { if (!done) { done = true; host.dropProbe(probe) } }
        transport.webView = probe
        resultMsg.sendToTarget()
        return true
    }
}

internal class SiteClient(private val host: MainActivity) : WebViewClient() {
    @Volatile var report = ChatReport()
        private set
    @Volatile var blockTelemetry = true
    val blocked = AtomicInteger()
    fun reset() { report = ChatReport() }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        val url = request.url.toString()
        if (!request.isForMainFrame) return request.url.scheme !in listOf("https", "about", "blob")
        if (WebPolicy.discord(url)) return false
        if (view === host.site && request.hasGesture()) host.handleLink(url)
        else if (view === host.site && WebPolicy.invite(url) != null) host.handleLink(url)
        return true
    }

    private fun isRead(r: WebResourceRequest): Boolean {
        if (r.method != "GET") return false
        val uri = r.url
        return WebPolicy.isHistory(r.method, uri.scheme, uri.encodedAuthority, uri.encodedPath)
    }

    /** This callback runs off the UI thread. Do not touch the view or read request data. */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame && !WebPolicy.discord(request.url.toString())) return empty(200, "OK")
        val uri = request.url
        if (blockTelemetry && WebPolicy.isTelemetry(uri.scheme, uri.encodedAuthority, uri.encodedPath)) {
            blocked.incrementAndGet()
            return empty(204, "No Content")
        }
        if (isRead(request)) report.requested()
        return null
    }

    private fun empty(code: Int, reason: String) = WebResourceResponse(
        "text/plain", "UTF-8", code, reason, mapOf("Cache-Control" to "no-store"),
        ByteArrayInputStream(byteArrayOf())
    )

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        if (view !== host.site) return
        host.site?.arm(false)
        if (!WebPolicy.discord(url)) {
            view.stopLoading()
            // Never destroy a WebView from inside its own callback.
            host.later { if (view === host.site) host.close(message = "That page is outside discord.com, so Harbour closed it.") }
            return
        }
        host.loadStarted()
        host.route(url)
    }

    override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
        if (view === host.site && WebPolicy.discord(url)) host.route(url)
    }

    override fun onPageFinished(view: WebView, url: String?) {
        if (view !== host.site) return
        view.settings.cacheMode = WebSettings.LOAD_DEFAULT
        if (WebPolicy.discord(view.url)) host.route(view.url)
    }

    private fun failed(request: WebResourceRequest, code: Int) {
        val uri = request.url
        if (isRead(request)) report.failed(code)
        else if (WebPolicy.isScript(uri.scheme, uri.encodedAuthority, uri.encodedPath)) report.scriptFailed()
    }

    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (view !== host.site) return
        failed(request, error.errorCode)
        if (request.isForMainFrame) {
            view.settings.cacheMode = WebSettings.LOAD_DEFAULT
            host.loadFailed(null)
        }
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (view !== host.site) return
        failed(request, response.statusCode)
        if (request.isForMainFrame) host.loadFailed(response.statusCode)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        host.rendererGone(view)
        return true
    }
}
