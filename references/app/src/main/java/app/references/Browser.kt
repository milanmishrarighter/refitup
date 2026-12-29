package app.references

import android.annotation.SuppressLint
import android.app.Activity
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup.LayoutParams
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/** One pill's browsing session. Pages that open "in a new tab" stack on top, so Back returns to your exact spot. */
class Tab(site: Site) {
    var site by mutableStateOf(site)
    var url by mutableStateOf(site.url)
    var title by mutableStateOf("")
    var progress by mutableFloatStateOf(1f)
    var problem by mutableStateOf<String?>(null)
    internal val stack = ArrayList<WebView>()
    internal var parked: Bundle? = null
    internal val top get() = stack.lastOrNull()
}

/** Owns the web views. The sites run as themselves; nothing is read from a page until you save something. */
class Browser(private val activity: Activity, private val say: (String) -> Unit) {
    val container = FrameLayout(activity).apply { setBackgroundColor(BACKGROUND) }
    private val tabs = mutableStateMapOf<String, Tab>()
    private val recent = ArrayList<String>()

    var current by mutableStateOf<Tab?>(null)
        private set
    /** A full-screen video, while one is playing. */
    var fullscreen by mutableStateOf<View?>(null)
        private set
    private var fullscreenDone: WebChromeClient.CustomViewCallback? = null
    /** Press and hold on a picture or link: position as a fraction of the page. */
    var onHold: (Float, Float) -> Unit = { _, _ -> }

    private var paused = false

    fun show(site: Site, url: String? = null) {
        val tab = tabs.getOrPut(site.id) { Tab(site) }
        tab.site = site
        recent.remove(site.id); recent.add(site.id)
        if (current !== tab) current?.top?.onPause()
        current = tab
        if (url != null) {
            tab.parked = null
            tab.stack.drop(1).forEach(::discard)
            while (tab.stack.size > 1) tab.stack.removeAt(tab.stack.size - 1)
        }
        if (tab.stack.isEmpty()) {
            val web = create(tab)
            tab.stack += web
            val parked = tab.parked
            tab.parked = null
            when {
                url != null -> web.loadUrl(url)
                parked != null && web.restoreState(parked) != null -> Unit
                else -> web.loadUrl(tab.url)
            }
        } else if (url != null) tab.top?.loadUrl(url)
        attach()
        recent.filter { it != site.id && tabs[it]?.stack?.isNotEmpty() == true }.dropLast(MAX_LIVE - 1).forEach(::park)
    }

    private fun attach() {
        val web = current?.top
        if (container.childCount == 1 && container.getChildAt(0) === web) { if (!paused) web?.onResume(); return }
        container.removeAllViews()
        if (web != null) {
            container.addView(web, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            if (!paused) web.onResume()
            sync(web)
        }
    }

    private fun sync(web: WebView) {
        val tab = current ?: return
        tab.url = web.url ?: tab.url
        tab.title = web.title ?: ""
        tab.progress = web.progress / 100f
    }

    /** Frees a background tab's memory but remembers where it was. */
    private fun park(id: String) {
        val tab = tabs[id] ?: return
        tab.parked = Bundle().also { b -> tab.top?.saveState(b) }
        tab.stack.forEach(::discard)
        tab.stack.clear()
    }

    fun trim() = tabs.keys.filter { it != current?.site?.id && tabs[it]!!.stack.isNotEmpty() }.forEach(::park)

    fun close(id: String) {
        val tab = tabs.remove(id) ?: return
        recent.remove(id)
        if (current === tab) { container.removeAllViews(); current = null }
        tab.stack.forEach(::discard)
        tab.stack.clear()
    }

    fun update(site: Site) {
        val tab = tabs[site.id] ?: return
        tab.site = site
        tab.stack.forEach { darken(it, site.darken) }
    }

    fun home() = current?.let { show(it.site, it.site.url) }

    /** First tap on the active pill returns to the top; at the top already, it goes to the home page. */
    fun topOrHome() {
        val web = current?.top
        if (web == null) { home(); return }
        web.evaluateJavascript(Web.TO_TOP) { if (it != "1") home() }
    }

    fun top() { current?.top?.evaluateJavascript(Web.TO_TOP, null) }

    fun reload() {
        val tab = current ?: return
        tab.problem = null
        if (tab.stack.isEmpty()) show(tab.site, tab.url) else tab.top?.reload()
    }

    fun back(): Boolean {
        if (fullscreen != null) { leaveFullscreen(); return true }
        val tab = current ?: return false
        val web = tab.top ?: return false
        if (web.canGoBack()) { tab.problem = null; web.goBack(); return true }
        if (tab.stack.size > 1) { pop(tab, web); return true }
        return false
    }

    private fun pop(tab: Tab, web: WebView) {
        tab.stack.remove(web)
        tab.problem = null
        if (tab === current) attach()
        discard(web)
    }

    fun pause() { paused = true; current?.top?.onPause(); CookieManager.getInstance().flush() }
    fun resume() { paused = false; current?.top?.onResume() }
    fun setCovered(covered: Boolean) { if (covered) current?.top?.onPause() else if (!paused) current?.top?.onResume() }
    fun destroy() { container.removeAllViews(); tabs.values.forEach { t -> t.stack.forEach(::discard) }; tabs.clear() }

    fun run(js: String, done: (String?) -> Unit) { current?.top?.evaluateJavascript(js, done) ?: done(null) }

    /** A picture of what's on screen: the fallback cover for pages without a usable image. */
    fun snapshot(): Picture.Local? = runCatching {
        val web = current?.top ?: return null
        val bmp = Bitmap.createBitmap(web.width, web.height, Bitmap.Config.ARGB_8888)
        Canvas(bmp).apply { drawColor(BACKGROUND); translate(-web.scrollX.toFloat(), -web.scrollY.toFloat()) }.also(web::draw)
        val file = Store.newDraftFile()
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        Picture.Local(file)
    }.getOrNull()

    private fun leaveFullscreen() {
        fullscreen = null
        fullscreenDone?.onCustomViewHidden()
        fullscreenDone = null
    }

    private fun discard(web: WebView) {
        (web.parent as? android.view.ViewGroup)?.removeView(web)
        web.stopLoading()
        web.destroy()
    }

    private fun darken(web: WebView, on: Boolean) {
        // A site's own dark theme is always asked for (see themes.xml). This recolours sites that don't have one.
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(web.settings, on)
        }
        // Pages that set no background expect white behind their dark text.
        web.setBackgroundColor(if (on || web.url == null) BACKGROUND else Color.WHITE)
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun create(tab: Tab): WebView = WebView(activity).apply {
        layoutParams = LayoutParams(MATCH_PARENT, MATCH_PARENT)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)
        }
        darken(this, tab.site.darken)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(this, Web.FREE_SCROLL, STICKY_SITES)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) // some logins need it

        var x = 0f
        var y = 0f
        setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) { x = e.x; y = e.y }; false }
        setOnLongClickListener {
            val type = hitTestResult.type
            if (type == WebView.HitTestResult.EDIT_TEXT_TYPE || width == 0 || height == 0) return@setOnLongClickListener false
            onHold(x / width, y / height)
            type != WebView.HitTestResult.UNKNOWN_TYPE // plain text can still be selected
        }
        setDownloadListener { url, agent, disposition, mime, _ -> download(url, agent, disposition, mime) }
        webViewClient = Client(tab)
        webChromeClient = Chrome(tab)
    }

    private inner class Client(private val tab: Tab) : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val uri = request.url
            return when (uri.scheme?.lowercase()) {
                "http", "https", "about", "data", "blob", "javascript" -> false
                "mailto", "tel" -> { if (request.hasGesture()) runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, uri)) }; true }
                "intent" -> { // "Open in our app" buttons: stay here if the site offers a web version
                    val web = runCatching { Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME).getStringExtra("browser_fallback_url") }.getOrNull()
                    if (web != null && web.startsWith("https://")) view.loadUrl(web)
                    true
                }
                else -> true // pinterest:// and friends
            }
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (view === tab.top) { tab.url = url; tab.problem = null }
        }

        // Also fires when a site changes page without loading, as Pinterest and ArtStation do.
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view === tab.top) tab.url = url
        }

        override fun onPageCommitVisible(view: WebView, url: String) = darken(view, tab.site.darken)

        override fun onPageFinished(view: WebView, url: String) {
            if (view === tab.top) tab.title = view.title ?: ""
            CookieManager.getInstance().flush()
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && view === tab.top) {
                tab.url = request.url.toString()
                tab.problem = when (error.errorCode) {
                    ERROR_HOST_LOOKUP, ERROR_CONNECT, ERROR_TIMEOUT, ERROR_IO -> "Can't reach this page"
                    else -> "This page didn't load"
                }
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            val wasTop = view === tab.top
            tab.stack.remove(view)
            discard(view)
            if (wasTop) {
                tab.stack.toList().forEach(::discard)
                tab.stack.clear()
                tab.problem = if (detail.didCrash()) "This page crashed" else "This page was closed to free memory"
            }
            return true
        }
    }

    private inner class Chrome(private val tab: Tab) : WebChromeClient() {
        override fun onProgressChanged(view: WebView, progress: Int) { if (view === tab.top) tab.progress = progress / 100f }
        override fun onReceivedTitle(view: WebView, title: String?) { if (view === tab.top) tab.title = title ?: "" }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
            if (!isUserGesture || tab !== current) return false
            val web = create(tab)
            view.onPause()
            tab.stack += web
            attach()
            (resultMsg.obj as WebView.WebViewTransport).webView = web
            resultMsg.sendToTarget()
            return true
        }

        override fun onCloseWindow(window: WebView) { if (tab.stack.size > 1 && window in tab.stack) pop(tab, window) }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (fullscreen != null) { callback.onCustomViewHidden(); return }
            fullscreen = view
            fullscreenDone = callback
        }

        override fun onHideCustomView() { fullscreen = null; fullscreenDone = null }
        override fun getDefaultVideoPoster(): Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    }

    private fun download(url: String, agent: String?, disposition: String?, mime: String?) {
        if (!URLUtil.isNetworkUrl(url)) { say("This site's download button doesn't work here"); return }
        runCatching {
            val name = URLUtil.guessFileName(url, disposition, mime)
            val request = DownloadManager.Request(Uri.parse(url))
                .setMimeType(mime)
                .addRequestHeader("User-Agent", agent)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            CookieManager.getInstance().getCookie(url)?.let { request.addRequestHeader("Cookie", it) }
            (activity.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
            say("Downloading to your Downloads folder")
        }.onFailure { say("Couldn't start the download") }
    }

    private companion object {
        const val BACKGROUND = 0xFF0E0E10.toInt()
        /** Tabs kept fully loaded; older ones are parked and come back where they were. */
        const val MAX_LIVE = 4
        /** Sites where dragging can get stuck; see [Web.FREE_SCROLL]. */
        val STICKY_SITES = setOf("https://artstation.com", "https://*.artstation.com")
    }
}
