package app.references

import android.annotation.SuppressLint
import android.app.Activity
import android.view.ViewGroup
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.coroutines.resume

/** Answers that "checking your browser" pages give before they let you through. */
private val RETRYING = setOf(403, 429, 503)

/**
 * Opens a shared link out of sight, the way tapping it would, for sites that only build their page in a browser
 * or only show it when you're logged in. Reads the title and pictures once they appear, then closes it.
 */
@SuppressLint("SetJavaScriptEnabled")
suspend fun readPage(activity: Activity, url: String): JSONObject? {
    var failed = false
    val web = WebView(activity).apply {
        alpha = 0f
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https" && request.url.scheme != "http"
            // The browser's own error page isn't the page you shared.
            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) { if (request.isForMainFrame) failed = true }
            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) { if (request.isForMainFrame && response.statusCode !in RETRYING) failed = true }
            override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail) = true
        }
    }
    var best: JSONObject? = null
    try {
        activity.findViewById<ViewGroup>(android.R.id.content).addView(web, 0)
        web.loadUrl(url)
        withTimeoutOrNull(20_000) {
            while (!failed) {
                delay(700)
                val page = suspendCancellableCoroutine<JSONObject?> { c -> web.evaluateJavascript(Web.READ_PAGE) { if (c.isActive) c.resume(Web.parse(it)) } } ?: continue
                if (failed) break
                if (page.optString("title").isBlank() || page.optString("title").startsWith("Just a moment")) continue
                best = page
                if ((page.optJSONArray("images")?.length() ?: 0) > 0) break
            }
        }
    } finally {
        (web.parent as? ViewGroup)?.removeView(web)
        web.destroy()
    }
    return best
}
