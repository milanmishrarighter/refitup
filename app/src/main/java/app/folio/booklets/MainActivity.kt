package app.folio.booklets

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.ViewGroup
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewClientCompat
import java.io.File

open class MainActivity : ComponentActivity() {

    /** Share window: transparent, shows only the "Save to Folio" sheet. */
    protected open val isShare = false
    /** JSON handed to the page on boot ({"share":{...}} for the share window). */
    @Volatile var bootPayload: String = "{}"

    lateinit var webView: WebView
        private set
    private lateinit var bridge: NativeBridge
    private var fileCallback: ValueCallback<Array<Uri>>? = null

    private val pickFiles = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback ?: return@registerForActivityResult
        fileCallback = null
        val data = res.data
        val uris = mutableListOf<Uri>()
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            val clip = data.clipData
            if (clip != null) for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri
            else data.data?.let { uris += it }
        }
        cb.onReceiveValue(uris.toTypedArray())
    }

    val createDocument = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        bridge.onDocumentCreated(if (res.resultCode == Activity.RESULT_OK) res.data?.data else null)
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false

        val dark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bg = if (isShare) Color.TRANSPARENT else if (dark) 0xFF141416.toInt() else 0xFFFFFFFF.toInt()

        val root = FrameLayout(this).apply { setBackgroundColor(bg) }
        webView = WebView(this).apply {
            setBackgroundColor(bg)
            overScrollMode = WebView.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
        }
        root.addView(webView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(root)

        cleanCache()
        bridge = NativeBridge(this)

        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .addPathHandler("/shared/", WebViewAssetLoader.InternalStoragePathHandler(this, sharedDir()))
            .build()

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mediaPlaybackRequiresUserGesture = true
            textZoom = 100
            setSupportZoom(false)
            builtInZoomControls = false
        }
        webView.addJavascriptInterface(bridge, "FolioNative")
        webView.webViewClient = object : WebViewClientCompat() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val u = request.url
                if (u.host == APP_HOST) return false
                runCatching { startActivity(Intent(Intent.ACTION_VIEW, u)) }
                return true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                pushInsets()
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams,
            ): Boolean {
                fileCallback?.onReceiveValue(null)
                fileCallback = callback
                val accept = params.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                val mimes = accept.mapNotNull { a ->
                    when {
                        a.contains('/') -> a
                        a == ".json" -> "application/json"
                        else -> null // font extensions etc: fall back to any file
                    }
                }.distinct()
                val anyFile = accept.isEmpty() || accept.any { !it.contains('/') && it != ".json" } || mimes.contains("application/json")
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    if (anyFile || mimes.isEmpty()) {
                        type = "*/*"
                    } else {
                        type = if (mimes.size == 1) mimes[0] else "*/*"
                        if (mimes.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, mimes.toTypedArray())
                    }
                    if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
                return try {
                    pickFiles.launch(intent); true
                } catch (e: Exception) {
                    fileCallback = null; false
                }
            }
        }

        // Window insets -> CSS variables, keyboard -> resize
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            v.setPadding(0, 0, 0, ime.bottom)
            lastInsets = intArrayOf(bars.top, bars.right, if (ime.bottom > 0) 0 else bars.bottom, bars.left)
            pushInsets()
            WindowInsetsCompat.CONSUMED
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                webView.evaluateJavascript("(window.folioBack?window.folioBack():false)") { r ->
                    if (r != "true") { if (isShare) finish() else moveTaskToBack(true) }
                }
            }
        })

        if (isShare) {
            // copy shared files first, then show the window
            Thread {
                bootPayload = buildSharePayload(intent)
                runOnUiThread { webView.loadUrl("https://$APP_HOST/assets/index.html?share=1") }
            }.start()
        } else {
            if (savedInstanceState != null) webView.restoreState(savedInstanceState)
            if (webView.url == null) webView.loadUrl("https://$APP_HOST/assets/index.html")
        }
    }

    private var lastInsets = intArrayOf(0, 0, 0, 0)

    private fun pushInsets() {
        if (!::webView.isInitialized) return
        val d = resources.displayMetrics.density
        val (t, r, b, l) = lastInsets.map { it / d }
        webView.evaluateJavascript(
            "(function(s){s.setProperty('--sat','${t}px');s.setProperty('--sar','${r}px');" +
                "s.setProperty('--sab','${b}px');s.setProperty('--sal','${l}px');})(document.documentElement.style)",
            null,
        )
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onDestroy() {
        webView.destroy()
        super.onDestroy()
    }

    private fun buildSharePayload(intent: Intent?): String {
        val sh = org.json.JSONObject()
        if (intent != null) {
            val uris = mutableListOf<Uri>()
            when (intent.action) {
                Intent.ACTION_SEND -> if (intent.type?.startsWith("image/") == true) intent.parcelable<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
                Intent.ACTION_SEND_MULTIPLE -> intent.parcelableList<Uri>(Intent.EXTRA_STREAM)?.let { uris += it }
            }
            sh.put("text", intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString() ?: "")
            sh.put("subject", intent.getStringExtra(Intent.EXTRA_SUBJECT) ?: intent.getStringExtra(Intent.EXTRA_TITLE) ?: "")
            sh.put("images", org.json.JSONArray(uris.mapNotNull { bridge.copyToShared(it) }))
        }
        return org.json.JSONObject().put("share", sh).toString()
    }

    fun sharedDir(): File = File(cacheDir, "shared").apply { mkdirs() }
    fun outDir(): File = File(cacheDir, "out").apply { mkdirs() }

    private fun cleanCache() {
        val cutoff = System.currentTimeMillis() - 24L * 3600 * 1000
        listOf(sharedDir(), outDir()).forEach { dir ->
            dir.walkBottomUp().filter { it != dir && it.lastModified() < cutoff }.forEach { it.delete() }
        }
    }

    companion object {
        const val APP_HOST = "appassets.androidplatform.net"
    }
}

@Suppress("DEPRECATION")
inline fun <reified T : android.os.Parcelable> Intent.parcelable(key: String): T? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableExtra(key, T::class.java) else getParcelableExtra(key) as? T

@Suppress("DEPRECATION")
inline fun <reified T : android.os.Parcelable> Intent.parcelableList(key: String): List<T>? =
    if (Build.VERSION.SDK_INT >= 33) getParcelableArrayListExtra(key, T::class.java) else getParcelableArrayListExtra(key)
