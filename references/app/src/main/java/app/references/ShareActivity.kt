package app.references

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.IntentCompat
import app.references.ui.ReferencesTheme
import app.references.ui.SaveSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Share → References: the save sheet over whatever app you're in. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        Store.init(this)
        val link = firstLink(intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty())
        val image = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
        if (link == null && image == null) {
            Toast.makeText(this, "References saves links and pictures", Toast.LENGTH_LONG).show()
            finish()
            return
        }
        val lib0 = Store.library.value
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        val url = link?.let(::cleanUrl).orEmpty()
        val known = lib0.findByUrl(url)
        val first = if (known != null) edit(known) else Draft(url, cleanTitle(subject, lib0.siteFor(url)?.name ?: ""), boards = lib0.lastBoards)
        setContent {
            val lib by Store.library.collectAsState()
            var draft by remember { mutableStateOf(first) }
            var loading by remember { mutableStateOf(true) }
            var busy by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                val shared = image?.let { copy(it) }
                draft = draft.copy(images = listOfNotNull(shared) + draft.images)
                if (link != null && draft.images.isEmpty()) look(link, draft) { draft = it }
                loading = false
            }
            ReferencesTheme {
                SaveSheet(lib, draft, busy, loading, onDismiss = ::finish) { d ->
                    busy = true
                    Store.scope.launch { // wait for the picture: Android may freeze us once this window closes
                        Store.save(d)
                        Toast.makeText(applicationContext, "Saved to References", Toast.LENGTH_SHORT).show()
                        finish()
                    }
                }
            }
        }
    }

    private fun edit(ref: Ref) = Draft(ref.url, ref.title, note = ref.note, images = listOfNotNull(ref.image?.let(Picture::Stored)), boards = ref.boards, editing = ref.id)

    private suspend fun copy(image: Uri): Picture? = withContext(Dispatchers.IO) {
        runCatching {
            val file = Store.newDraftFile()
            requireNotNull(contentResolver.openInputStream(image)).use { i -> file.outputStream().use(i::copyTo) }
            Picture.Local(file)
        }.getOrNull()
    }

    /** The link's preview: quickly from the page's tags, or by really opening the page if those say too little. */
    private suspend fun look(link: String, start: Draft, show: (Draft) -> Unit) {
        val lib = Store.library.value
        val page = Web.preview(this, link)
        // A short link turned out to be something you already have.
        if (start.editing == null) lib.findByUrl(page.url)?.let { show(edit(it)); return }
        val site = lib.siteFor(page.url)?.name ?: ""
        val quick = start.copy(
            url = page.url, title = if (start.editing != null) start.title else cleanTitle(page.title, site).ifEmpty { start.title }, about = page.about, images = page.images,
        )
        show(quick)
        if (quick.images.isNotEmpty() && quick.title.isNotEmpty()) return
        val opened = readPage(this, page.url) ?: return
        val cover = opened.optString("cover")
        val found = opened.optJSONArray("images")?.let { a -> (0 until a.length()).map(a::getString) }.orEmpty()
        show(quick.copy(
            title = quick.title.ifEmpty { cleanTitle(opened.optString("title"), site) },
            about = quick.about.ifEmpty { opened.optString("about") },
            images = quick.images.ifEmpty { (listOf(cover) + found).filter { it.isNotEmpty() }.distinct().map(Picture::Remote) },
        ))
    }
}
