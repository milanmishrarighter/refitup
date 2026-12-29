package app.references

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Everything you've saved: one JSON file plus a folder of preview images, all on this phone. */
object Store {
    private lateinit var app: Context
    private lateinit var dir: File
    private val flow = MutableStateFlow(Library.DEFAULT)
    private val writing = Mutex()

    val library: StateFlow<Library> = flow

    /** Outlives screens, so a save finishes even if you've moved on. */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val imageDir get() = File(dir, "img")
    private val draftDir get() = File(app.cacheDir, "drafts")
    private val jsonFile get() = File(dir, "library.json")

    @Synchronized
    fun init(context: Context) {
        if (::app.isInitialized) return
        app = context.applicationContext
        Sync.init(app)
        dir = File(app.filesDir, "refs")
        imageDir.mkdirs()
        draftDir.deleteRecursively()
        draftDir.mkdirs()
        val file = AtomicFile(jsonFile)
        if (!jsonFile.exists() && !File(dir, "library.json.bak").exists()) return
        runCatching { Library.fromJson(JSONObject(String(file.readFully()))) }
            .onSuccess { lib ->
                flow.value = lib
                // Deleting keeps the picture around so Undo works; leftovers go on the next start.
                val used = lib.refs.mapNotNull { it.image }.toSet()
                imageDir.listFiles()?.filter { it.name !in used }?.forEach { it.delete() }
            }
            .onFailure {
                Log.e("References", "library.json is unreadable; keeping a copy", it)
                runCatching { jsonFile.copyTo(File(dir, "library.unreadable-${System.currentTimeMillis()}.json")) }
            }
    }

    fun edit(change: (Library) -> Library) {
        flow.update(change)
        scope.launch(Dispatchers.IO) { persist() }
    }

    private suspend fun persist() = writing.withLock {
        val file = AtomicFile(jsonFile)
        val out = file.startWrite()
        try {
            out.write(flow.value.toJson().toString().toByteArray())
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Log.e("References", "Couldn't save the library", e)
        }
    }

    fun imageFile(name: String) = File(imageDir, name)

    fun newDraftFile() = File(draftDir, newId())

    fun addBoard(name: String): String {
        flow.value.boards.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) }?.let { return it.id }
        val board = Board(newId(), name.trim(), System.currentTimeMillis())
        edit { it.copy(boards = it.boards + board) }
        return board.id
    }

    fun deleteBoard(id: String) = edit { lib ->
        lib.copy(
            boards = lib.boards.filter { it.id != id },
            refs = lib.refs.map { if (id in it.boards) it.copy(boards = it.boards - id) else it },
            lastBoards = lib.lastBoards - id,
        )
    }

    fun deleteRefs(ids: Set<String>) = edit { lib -> lib.copy(refs = lib.refs.filter { it.id !in ids }) }

    fun restoreRefs(refs: List<Ref>) = edit { lib ->
        val have = lib.refs.map { it.id }.toSet()
        val boards = lib.boards.map { it.id }.toSet()
        lib.copy(refs = (lib.refs + refs.filter { it.id !in have }.map { it.copy(boards = it.boards intersect boards) }).sortedByDescending { it.createdAt })
    }

    /** Adds or updates a save, then fetches its picture. Returns once the picture is stored too. */
    suspend fun save(draft: Draft) {
        val id = draft.editing ?: newId()
        edit { lib ->
            val old = lib.refs.firstOrNull { it.id == id }
            val boards = draft.boards intersect lib.boards.map { it.id }.toSet()
            val ref = (old ?: Ref(id, draft.url, "", createdAt = System.currentTimeMillis()))
                .copy(title = draft.title.trim(), note = draft.note.trim(), boards = boards)
            lib.copy(
                refs = if (old == null) listOf(ref) + lib.refs else lib.refs.map { if (it.id == id) ref else it },
                lastBoards = if (old == null) boards else lib.lastBoards,
            )
        }
        val chosen = draft.images.getOrNull(draft.picked) ?: return
        if (chosen is Picture.Stored) return
        // If the site won't hand over the picture, the snapshot of the screen is better than nothing.
        val tries = listOf(chosen) + draft.images.filter { it is Picture.Local && it != chosen }
        attach(id, tries, draft.url)
    }

    /** Stores the first picture that works. */
    private suspend fun attach(id: String, tries: List<Picture>, page: String): Boolean {
        for (p in tries) {
            val (name, ratio) = runCatching { store(p, page) }.getOrNull() ?: continue
            val from = (p as? Picture.Remote)?.url?.takeIf { it.startsWith("http") }
            edit { lib -> lib.copy(refs = lib.refs.map { if (it.id == id) it.copy(image = name, ratio = ratio, picture = from) else it }) }
            return true
        }
        return false
    }

    /** Saves that arrived by sync are text only; fetch their pictures again. */
    suspend fun findPictures(ids: Set<String>) = ids.forEach { id ->
        val ref = flow.value.refs.firstOrNull { it.id == id && it.image == null && it.url.isNotEmpty() } ?: return@forEach
        if (!attach(id, listOfNotNull(ref.picture?.let(Picture::Remote)), ref.url)) attach(id, Web.preview(app, ref.url).images, ref.url)
    }

    private suspend fun store(p: Picture, page: String): Pair<String, Float> = withContext(Dispatchers.IO) {
        val source = when (p) {
            is Picture.Local -> ImageDecoder.createSource(p.file)
            is Picture.Remote -> ImageDecoder.createSource(java.nio.ByteBuffer.wrap(Web.download(app, p.url, page)))
            is Picture.Stored -> error("already stored")
        }
        val bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = MAX_SIDE.toFloat() / maxOf(info.size.width, info.size.height)
            if (scale < 1f) d.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
        }
        val flat = if (!bitmap.hasAlpha()) bitmap else Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
            android.graphics.Canvas(it).apply { drawColor(0xFF1B1B1E.toInt()); drawBitmap(bitmap, 0f, 0f, null) }
        }
        val name = "${newId()}.jpg"
        imageFile(name).outputStream().use { flat.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        name to flat.width.toFloat() / flat.height
    }

    suspend fun exportTo(uri: Uri) = withContext(Dispatchers.IO) {
        val lib = flow.value
        ZipOutputStream(requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("library.json"))
            zip.write(lib.toJson().toString(1).toByteArray())
            zip.closeEntry()
            lib.refs.mapNotNull { it.image }.map(::imageFile).filter { it.exists() }.forEach { f ->
                zip.putNextEntry(ZipEntry("img/${f.name}"))
                f.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        lib.refs.size
    }

    /** Returns how many saves were added. */
    suspend fun importFrom(uri: Uri): Int = withContext(Dispatchers.IO) {
        var backup: Library? = null
        ZipInputStream(requireNotNull(app.contentResolver.openInputStream(uri)).buffered()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                val image = name.removePrefix("img/")
                if (name == "library.json") backup = Library.fromJson(JSONObject(String(zip.readBytes())))
                else if (name.startsWith("img/") && Library.isImageName(image) && !imageFile(image).exists()) {
                    imageFile(image).outputStream().use { zip.copyTo(it) }
                }
            }
        }
        val from = requireNotNull(backup) { "not a References backup" }
        val before = flow.value.refs.size
        edit { Library.merge(it, from) }
        flow.value.refs.size - before
    }

    private const val MAX_SIDE = 2048
}
