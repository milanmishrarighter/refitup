package app.folio.booklets

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Exposed to the page as `window.FolioNative`.
 * Files leave the WebView in base64 chunks, are staged in cache/out/, then handed to
 * the system "Save to…" picker or the share sheet.
 */
class NativeBridge(private val act: MainActivity) {

    private data class Out(val file: File, val mime: String, val name: String)

    private val outs = ConcurrentHashMap<String, Out>()
    private val streams = ConcurrentHashMap<String, FileOutputStream>()
    private var pendingSaveId: String? = null
    private val pendingShared = mutableListOf<String>()
    @Volatile private var pageReady = false

    // ---------- saving ----------

    @JavascriptInterface
    fun beginFile(name: String, mime: String): String {
        val id = UUID.randomUUID().toString().take(12)
        val safe = name.replace(Regex("[^\\w.\\- ]+"), "").ifBlank { "file" }
        val dir = File(act.outDir(), id).apply { mkdirs() }
        val f = File(dir, safe)
        outs[id] = Out(f, mime.ifBlank { "application/octet-stream" }, safe)
        streams[id] = FileOutputStream(f)
        return id
    }

    @JavascriptInterface
    fun appendFile(id: String, b64: String): Boolean {
        val s = streams[id] ?: return false
        return try {
            s.write(Base64.decode(b64, Base64.DEFAULT)); true
        } catch (e: Exception) {
            false
        }
    }

    @JavascriptInterface
    fun saveFile(id: String) {
        closeStream(id)
        val o = outs[id] ?: return done(id, false)
        act.runOnUiThread {
            pendingSaveId = id
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = o.mime
                putExtra(Intent.EXTRA_TITLE, o.name)
            }
            try {
                act.createDocument.launch(i)
            } catch (e: Exception) {
                pendingSaveId = null; done(id, false)
            }
        }
    }

    @JavascriptInterface
    fun shareFile(id: String) {
        closeStream(id)
        val o = outs[id] ?: return
        act.runOnUiThread {
            val uri = FileProvider.getUriForFile(act, act.packageName + ".files", o.file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = o.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TITLE, o.name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            act.startActivity(Intent.createChooser(send, o.name))
        }
    }

    fun onDocumentCreated(uri: Uri?) {
        val id = pendingSaveId ?: return
        pendingSaveId = null
        val o = outs[id]
        if (uri == null || o == null) return done(id, false)
        Thread {
            val ok = try {
                act.contentResolver.openOutputStream(uri, "wt")!!.use { out -> o.file.inputStream().use { it.copyTo(out) } }
                true
            } catch (e: Exception) {
                false
            }
            done(id, ok)
        }.start()
    }

    private fun closeStream(id: String) {
        streams.remove(id)?.let { runCatching { it.flush(); it.close() } }
    }

    private fun done(id: String, ok: Boolean) {
        js("window.__folioFileDone&&window.__folioFileDone(${JSONObject.quote(id)},$ok)")
    }

    // ---------- clipboard ----------

    /** Returns JSON: {"type":"image","url":...} | {"type":"text","text":...} | {"type":"none"} */
    @JavascriptInterface
    fun readClipboard(): String {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip ?: return """{"type":"none"}"""
        for (i in 0 until clip.itemCount) {
            val item = clip.getItemAt(i)
            val uri = item.uri
            if (uri != null) {
                val mime = act.contentResolver.getType(uri) ?: ""
                if (mime.startsWith("image/")) {
                    copyToShared(uri)?.let { return JSONObject().put("type", "image").put("url", it).toString() }
                }
            }
        }
        val text = clip.getItemAt(0)?.coerceToText(act)?.toString()
        return if (!text.isNullOrEmpty()) JSONObject().put("type", "text").put("text", text).toString()
        else """{"type":"none"}"""
    }

    // ---------- share-to-app ----------

    /** Copies a content:// image into cache/shared and returns the same-origin URL the page can fetch. */
    fun copyToShared(uri: Uri): String? = try {
        val mime = act.contentResolver.getType(uri) ?: "image/jpeg"
        val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime) ?: "jpg"
        val name = UUID.randomUUID().toString().take(12) + "." + ext
        val f = File(act.sharedDir(), name)
        act.contentResolver.openInputStream(uri)!!.use { inp -> f.outputStream().use { inp.copyTo(it) } }
        "https://${MainActivity.APP_HOST}/shared/$name"
    } catch (e: Exception) {
        null
    }

    fun deliverShared(urls: List<String>) {
        synchronized(pendingShared) {
            if (!pageReady) {
                pendingShared += urls; return
            }
        }
        js("window.folioReceive&&window.folioReceive(${JSONArray(urls)})")
    }

    /** Called by the page once it's booted; returns any images shared before it was ready. */
    @JavascriptInterface
    fun ready(): String = synchronized(pendingShared) {
        pageReady = true
        val a = JSONArray(pendingShared)
        pendingShared.clear()
        a.toString()
    }

    @JavascriptInterface
    fun isNative(): Boolean = true

    private fun js(code: String) {
        act.runOnUiThread { act.webView.evaluateJavascript(code, null) }
    }
}
