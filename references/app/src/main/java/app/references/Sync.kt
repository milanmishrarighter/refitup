package app.references

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Base64

/** One repo on GitHub, through its "contents" API: whole files in, whole files out. */
class GitHub(private val repo: String, private val token: String, private val api: String = "https://api.github.com") {
    class Failed(val status: Int, message: String) : IOException(message)
    class TextFile(val text: String, val sha: String)

    fun isPrivate(): Boolean = JSONObject(call("GET", "")).getBoolean("private")

    fun read(path: String): TextFile? = try {
        val o = JSONObject(call("GET", "/contents/$path"))
        val small = o.optString("encoding") == "base64"
        TextFile(if (small) String(Base64.getMimeDecoder().decode(o.getString("content"))) else call("GET", "/contents/$path", raw = true), o.getString("sha"))
    } catch (e: Failed) { if (e.status == 404) null else throw e }

    /** [sha] is the version being replaced; GitHub refuses with 409 if the file has changed since. */
    fun write(path: String, text: String, sha: String?, message: String) {
        val body = JSONObject().put("message", message).put("content", Base64.getEncoder().encodeToString(text.toByteArray()))
        if (sha != null) body.put("sha", sha)
        call("PUT", "/contents/$path", body.toString())
    }

    private fun call(method: String, path: String, body: String? = null, raw: Boolean = false): String {
        val c = URL("$api/repos/$repo$path").openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.instanceFollowRedirects = false // the token goes to GitHub and nowhere else
            c.useCaches = false
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("Accept", if (raw) "application/vnd.github.raw+json" else "application/vnd.github+json")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            c.setRequestProperty("User-Agent", "References")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toByteArray()) }
            }
            val code = c.responseCode
            if (code !in 200..299) throw Failed(code, "GitHub $code")
            return c.inputStream.use { String(it.readBytes()) }
        } finally { c.disconnect() }
    }
}

/**
 * Keeps your links and collections as text in a private GitHub repo. Pictures stay on the phone, apart from their addresses.
 * saves.json is what the app reads back; saves.md is the same list for reading on GitHub.
 */
object Sync {
    class Refused(message: String) : Exception(message)
    data class Outcome(val sent: Boolean, val added: Set<String>)

    const val DATA = "references/saves.json"
    const val READABLE = "references/saves.md"

    private lateinit var prefs: SharedPreferences
    private lateinit var baseFile: File
    private val one = Mutex()

    // Outside refs/, so Android's backup never includes the token.
    fun init(app: Context) {
        prefs = app.getSharedPreferences("sync", Context.MODE_PRIVATE)
        baseFile = File(app.filesDir, "sync-base.json")
    }

    val repo get() = prefs.getString("repo", "").orEmpty()
    val last get() = prefs.getLong("last", 0)
    private val token get() = prefs.getString("token", "").orEmpty()
    val ready get() = repo.isNotEmpty() && token.isNotEmpty()

    /** Blank [newToken] keeps the one already saved. */
    fun connect(newRepo: String, newToken: String) {
        if (newRepo != repo) { baseFile.delete(); prefs.edit().remove("last").apply() }
        prefs.edit().putString("repo", newRepo).apply { if (newToken.isNotEmpty()) putString("token", newToken) }.apply()
    }

    fun disconnect() { prefs.edit().clear().apply(); baseFile.delete() }

    suspend fun now(): Outcome = one.withLock {
        withContext(Dispatchers.IO) {
            val base = runCatching { Library.fromJson(JSONObject(baseFile.readText())) }.getOrDefault(Library.DEFAULT)
            val before = Store.library.value.refs.map { it.id }.toSet()
            val (text, sent) = exchange(GitHub(repo, token), base) { change -> Store.edit(change); Store.library.value }
            baseFile.writeText(text)
            prefs.edit().putLong("last", System.currentTimeMillis()).apply()
            Outcome(sent, Store.library.value.refs.map { it.id }.toSet() - before)
        }
    }

    /** Brings in what changed on GitHub since [base], then sends the result. Returns the text now on both sides, and whether it was sent. */
    fun exchange(hub: GitHub, base: Library, edit: ((Library) -> Library) -> Library): Pair<String, Boolean> {
        if (!hub.isPrivate()) throw Refused("That repo is public. Use a private one.")
        repeat(4) {
            val there = hub.read(DATA)
            val theirs = there?.let {
                try { Library.fromJson(JSONObject(it.text)) } catch (e: JSONException) { throw Refused("The file on GitHub is damaged") }
            }
            val now = edit { mine -> if (theirs == null) mine else merge(base, mine, theirs) }
            val text = toText(now)
            val changed = there?.text != text
            try {
                if (changed) hub.write(DATA, text, there?.sha, "Sync from References")
            } catch (e: GitHub.Failed) {
                if (e.status == 409 || e.status == 422) return@repeat // another phone got there first: take its changes and try again
                throw e
            }
            val page = toPage(now)
            // Only a copy for reading, so a failure here isn't a failed sync.
            runCatching { hub.read(READABLE).let { old -> if (old?.text != page) hub.write(READABLE, page, old?.sha, "Update the readable list") } }
            return text to changed
        }
        throw GitHub.Failed(409, "GitHub is busy")
    }

    fun explain(e: Throwable): String = when {
        e is Refused -> e.message!!
        e is GitHub.Failed -> when (e.status) {
            401 -> "GitHub didn't accept the token"
            403 -> "The token can't write to this repo"
            404 -> "Repo not found with this token"
            else -> "GitHub had a problem. Try again later"
        }
        e is IOException -> "Couldn't reach GitHub"
        else -> "Sync failed"
    }

    // ---- what goes in the files ----

    /** Only what makes sense as text: saves with a link. */
    private fun textual(lib: Library) = Library(lib.sites, lib.boards, lib.refs.filter { it.url.isNotEmpty() }.map { it.copy(image = null, ratio = 1f) })

    fun toText(lib: Library): String = textual(lib).toJson().toString(1)

    fun toPage(lib: Library): String = buildString {
        fun plain(s: String) = s.replace(Regex("\\s+"), " ").trim().replace(Regex("([\\\\\\[\\]<>*_`])"), "\\\\$1")
        fun section(name: String, refs: List<Ref>) {
            append("\n## ").append(plain(name)).append(" (").append(refs.size).append(")\n\n")
            refs.forEach { r ->
                append("- [").append(plain(r.title.ifBlank { hostOf(r.url) })).append("](<").append(r.url.replace("<", "%3C").replace(">", "%3E")).append(">)")
                if (r.note.isNotBlank()) append(" · ").append(plain(r.note))
                append('\n')
            }
        }
        val refs = lib.refs.filter { it.url.isNotEmpty() }
        append("# References\n\nWritten by the References app each time you sync. Changes made to this file are overwritten.\n")
        lib.boards.forEach { b -> section(b.name, refs.filter { b.id in it.boards }) }
        refs.filter { it.boards.isEmpty() }.let { if (it.isNotEmpty()) section("Not in a collection", it) }
    }

    // ---- merging ----

    /** [base] is how both sides looked after the last sync, which tells "deleted here" apart from "new there". */
    fun merge(base: Library, mine: Library, theirs: Library): Library {
        val here = textual(mine)
        val boards = three(base.boards, here.boards, theirs.boards) { it.id }
        val known = boards.map { it.id }.toSet()
        val images = mine.refs.associateBy { it.id }
        val refs = three(textual(base).refs, here.refs, textual(theirs).refs) { it.id }
            .map { r -> r.copy(boards = r.boards intersect known, image = images[r.id]?.image, ratio = images[r.id]?.ratio ?: 1f) }
            .groupBy { urlKey(it.url) }.values.map(::single)
        return mine.copy(
            sites = three(base.sites, here.sites, theirs.sites) { it.id },
            boards = boards,
            refs = (refs + mine.refs.filter { it.url.isEmpty() }.map { it.copy(boards = it.boards intersect known) }).sortedByDescending { it.createdAt },
            lastBoards = mine.lastBoards intersect known,
        )
    }

    /** The same link saved on two phones before they synced becomes one save. Both phones pick the same one: the oldest. */
    private fun single(same: List<Ref>): Ref {
        if (same.size == 1) return same[0]
        val first = same.minWith(compareBy({ it.createdAt }, { it.id }))
        val shown = first.takeIf { it.image != null } ?: same.firstOrNull { it.image != null } ?: first
        return first.copy(
            note = same.map { it.note }.filter { it.isNotBlank() }.distinct().sorted().joinToString("\n"),
            boards = same.flatMap { it.boards }.toSet(), image = shown.image, ratio = shown.ratio,
        )
    }

    private fun <T> three(base: List<T>, mine: List<T>, theirs: List<T>, id: (T) -> String): List<T> {
        val was = base.associateBy(id)
        val there = theirs.associateBy(id)
        val here = mine.map(id).toSet()
        val kept = mine.mapNotNull { x ->
            val other = there[id(x)]
            when {
                x != was[id(x)] -> x // new or changed here
                else -> other // untouched here, so whatever happened there, deletion included
            }
        }
        // Not here: new there, or deleted here. If it was changed there after that, keeping it is the safer guess.
        return kept + theirs.filter { id(it) !in here && it != was[id(it)] }
    }
}
