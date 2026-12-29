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
        setContent {
            val lib by Store.library.collectAsState()
            var draft by remember { mutableStateOf<Draft?>(null) }
            var busy by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) { draft = read(link, image) }
            ReferencesTheme {
                SaveSheet(lib, draft, busy, onDismiss = ::finish) { d ->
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

    private suspend fun read(link: String?, image: Uri?): Draft {
        val lib = Store.library.value
        val shared = image?.let {
            withContext(Dispatchers.IO) {
                runCatching {
                    val file = Store.newDraftFile()
                    requireNotNull(contentResolver.openInputStream(it)).use { i -> file.outputStream().use(i::copyTo) }
                    Picture.Local(file)
                }.getOrNull()
            }
        }
        val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty()
        if (link == null) return Draft("", subject, images = listOfNotNull(shared), boards = lib.lastBoards)
        val page = Web.preview(this, link)
        lib.findByUrl(page.url)?.let { old ->
            return Draft(old.url, old.title, old.note, listOfNotNull(old.image?.let(Picture::Stored), shared) + page.images, 0, old.boards, old.id)
        }
        return page.copy(
            title = cleanTitle(page.title.ifBlank { subject }, lib.siteFor(page.url)?.name ?: ""),
            images = listOfNotNull(shared) + page.images, boards = lib.lastBoards,
        )
    }
}
