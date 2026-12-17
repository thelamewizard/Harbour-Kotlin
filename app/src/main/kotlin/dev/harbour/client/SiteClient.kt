package dev.harbour.client

import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.ByteArrayInputStream

internal class SiteChrome(private val host: MainActivity, private val page: SiteView) : WebChromeClient() {
    override fun onPermissionRequest(request: PermissionRequest) = host.access.request(page, request)
    override fun onPermissionRequestCanceled(request: PermissionRequest) = host.access.cancelled(request)
    override fun onConsoleMessage(message: ConsoleMessage) = true
}

internal class SiteClient(private val host: MainActivity) : WebViewClient() {
    @Volatile var report = ChatReport()
        private set
    fun reset() { report = ChatReport() }

    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
        if (!request.isForMainFrame) return request.url.scheme !in listOf("https", "about", "blob")
        if (WebPolicy.discord(request.url.toString())) return false
        host.toast("Harbour keeps navigation on discord.com.")
        return true
    }

    private fun isRead(r: WebResourceRequest): Boolean {
        if (r.method != "GET") return false
        val uri = r.url
        return WebPolicy.isHistory(r.method, uri.scheme, uri.encodedAuthority, uri.encodedPath)
    }

    /** This callback runs off the UI thread. Do not touch the view or read request data. */
    override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
        if (request.isForMainFrame && !WebPolicy.discord(request.url.toString()))
            return WebResourceResponse("text/plain", "UTF-8", ByteArrayInputStream(byteArrayOf()))
        if (isRead(request)) report.requested()
        return null
    }

    override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
        if (view !== host.site) return
        host.site?.arm(false)
        if (!WebPolicy.discord(url)) {
            view.stopLoading()
            host.close(message = "This page left discord.com. The view was closed.")
            return
        }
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
            host.toast("Discord could not load. Check your connection and choose Retry page.")
        }
    }

    override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (view !== host.site) return
        failed(request, response.statusCode)
        if (request.isForMainFrame) host.toast("Discord returned HTTP " + response.statusCode)
    }

    override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
        if (view === host.site) host.close(rendererGone = true, message = "The web session closed. Reopen Discord to reconnect.")
        return true
    }
}
