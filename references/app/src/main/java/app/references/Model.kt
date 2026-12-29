package app.references

import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.UUID

/** A permanent tab: one pill in the bottom panel. */
data class Site(val id: String, val name: String, val url: String, val darken: Boolean = true)

/** A user-made collection. (Named Board so it doesn't clash with kotlin.collections.Collection.) */
data class Board(val id: String, val name: String, val createdAt: Long)

/** One saved page or image. [url] is empty for images shared from another app without a link. */
data class Ref(
    val id: String,
    val url: String,
    val title: String,
    val note: String = "",
    val image: String? = null,
    val ratio: Float = 1f,
    val boards: Set<String> = emptySet(),
    val createdAt: Long = 0,
)

data class Library(
    val sites: List<Site> = emptyList(),
    val boards: List<Board> = emptyList(),
    /** Newest first. */
    val refs: List<Ref> = emptyList(),
    val lastSite: String? = null,
    /** Collections used for the previous save; preselected for the next one. */
    val lastBoards: Set<String> = emptySet(),
    val hintSeen: Boolean = false,
) {
    fun findByUrl(url: String): Ref? = urlKey(url).let { k -> if (k.isEmpty()) null else refs.firstOrNull { urlKey(it.url) == k } }

    fun siteFor(url: String): Site? = siteKey(url).let { k -> if (k.isEmpty()) null else sites.firstOrNull { siteKey(it.url) == k } }

    fun sourceOf(ref: Ref): String = when {
        ref.url.isEmpty() -> "Image"
        else -> siteFor(ref.url)?.name ?: hostOf(ref.url)
    }

    fun search(query: String, inBoard: String?): List<Ref> {
        val scope = when (inBoard) {
            null -> refs
            UNSORTED -> refs.filter { it.boards.isEmpty() }
            else -> refs.filter { inBoard in it.boards }
        }
        val words = query.lowercase().split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) return scope
        val names = boards.associate { it.id to it.name }
        return scope.filter { r ->
            val text = (listOf(r.title, r.note, r.url, sourceOf(r)) + r.boards.mapNotNull { names[it] }).joinToString(" ").lowercase()
            words.all { it in text }
        }
    }

    fun toJson(): JSONObject = JSONObject()
        .put("version", 1)
        .put("sites", JSONArray(sites.map { JSONObject().put("id", it.id).put("name", it.name).put("url", it.url).put("darken", it.darken) }))
        .put("boards", JSONArray(boards.map { JSONObject().put("id", it.id).put("name", it.name).put("createdAt", it.createdAt) }))
        .put("refs", JSONArray(refs.map {
            JSONObject().put("id", it.id).put("url", it.url).put("title", it.title).put("note", it.note)
                .put("image", it.image ?: "").put("ratio", it.ratio.toDouble())
                .put("boards", JSONArray(it.boards.toList())).put("createdAt", it.createdAt)
        }))
        .put("lastSite", lastSite ?: "")
        .put("lastBoards", JSONArray(lastBoards.toList()))
        .put("hintSeen", hintSeen)

    companion object {
        /** Pseudo collection: saves that are in no collection. */
        const val UNSORTED = "unsorted"
        private val IMAGE_NAME = Regex("[A-Za-z0-9-]+\\.jpg")

        fun isImageName(s: String) = IMAGE_NAME.matches(s)

        val DEFAULT = Library(
            sites = listOf(
                Site("artstation", "ArtStation", "https://www.artstation.com/"),
                Site("pinterest", "Pinterest", "https://www.pinterest.com/"),
                Site("behance", "Behance", "https://www.behance.net/"),
                Site("dribbble", "Dribbble", "https://dribbble.com/"),
                Site("pexels", "Pexels", "https://www.pexels.com/"),
                Site("pixabay", "Pixabay", "https://pixabay.com/"),
                Site("unsplash", "Unsplash", "https://unsplash.com/"),
            ),
        )

        fun fromJson(o: JSONObject): Library {
            fun <T> list(key: String, f: (JSONObject) -> T): List<T> =
                o.optJSONArray(key)?.let { a -> (0 until a.length()).map { f(a.getJSONObject(it)) } } ?: emptyList()
            fun strings(a: JSONArray?): Set<String> = a?.let { (0 until it.length()).map(it::getString).toSet() } ?: emptySet()
            val boards = list("boards") { Board(it.getString("id"), it.getString("name"), it.optLong("createdAt")) }
            val known = boards.map { it.id }.toSet()
            return Library(
                sites = list("sites") { Site(it.getString("id"), it.getString("name"), it.getString("url"), it.optBoolean("darken", true)) },
                boards = boards,
                refs = list("refs") {
                    Ref(
                        id = it.getString("id"), url = it.optString("url"), title = it.optString("title"), note = it.optString("note"),
                        image = it.optString("image").takeIf(::isImageName),
                        ratio = it.optDouble("ratio", 1.0).toFloat().let { r -> if (r.isFinite() && r > 0f) r else 1f },
                        boards = strings(it.optJSONArray("boards")).intersect(known), createdAt = it.optLong("createdAt"),
                    )
                },
                lastSite = o.optString("lastSite").ifEmpty { null },
                lastBoards = strings(o.optJSONArray("lastBoards")).intersect(known),
                hintSeen = o.optBoolean("hintSeen"),
            )
        }

        /** Restoring a backup only ever adds to what's on the phone. */
        fun merge(mine: Library, backup: Library): Library {
            val haveSites = mine.sites.map { siteKey(it.url) }.toSet()
            val haveIds = mine.sites.map { it.id }.toSet()
            val haveBoards = mine.boards.map { it.id }.toSet()
            val haveRefs = mine.refs.map { it.id }.toSet()
            return mine.copy(
                sites = mine.sites + backup.sites.filter { siteKey(it.url) !in haveSites && it.id !in haveIds },
                boards = mine.boards + backup.boards.filter { it.id !in haveBoards },
                refs = (mine.refs + backup.refs.filter { it.id !in haveRefs }).sortedByDescending { it.createdAt },
            )
        }
    }
}

fun newId(): String = UUID.randomUUID().toString()

fun hostOf(url: String): String =
    runCatching { URI(url.substringBefore('?').substringBefore('#')).host }.getOrNull()?.lowercase()?.removePrefix("www.") ?: ""

private val SECOND_LEVEL = setOf("co", "com", "net", "org", "gov", "edu", "ac")

/** The brand part of a host, so in.pinterest.com, pinterest.co.uk and www.pinterest.com are all "pinterest". */
fun siteKey(url: String): String {
    val parts = hostOf(url).split('.').filter { it.isNotEmpty() }
    if (parts.size < 2) return parts.firstOrNull() ?: ""
    val twoPart = parts.size >= 3 && parts.last().length == 2 && parts[parts.size - 2] in SECOND_LEVEL
    return parts[parts.size - if (twoPart) 3 else 2]
}

private val TRACKING = Regex("^(utm_.*|fbclid|gclid|igshid|igsh|mc_eid|mc_cid|ref_src|invite_code|sender|sfo|_branch_match_id|_branch_referrer)$")

/** The link without tracking parameters. */
fun cleanUrl(url: String): String {
    val hash = url.substringAfter('#', "")
    val base = url.substringBefore('#')
    val query = base.substringAfter('?', "").split('&').filter { it.isNotEmpty() && !TRACKING.matches(it.substringBefore('=')) }
    return base.substringBefore('?') + (if (query.isEmpty()) "" else "?" + query.joinToString("&")) + (if (hash.isEmpty()) "" else "#$hash")
}

/** Key for "have I saved this already?". */
fun urlKey(url: String): String =
    if (url.isBlank()) "" else cleanUrl(url).substringAfter("://").removePrefix("www.").trimEnd('/')

/** Turns what someone types ("artstation.com") into an address, or null if it isn't one. */
fun typedUrl(input: String): String? {
    val s = input.trim()
    if (s.isEmpty() || s.any { it.isWhitespace() }) return null
    val url = when {
        s.startsWith("https://", true) || s.startsWith("http://", true) -> s
        "://" in s -> return null
        else -> "https://$s"
    }
    val host = hostOf(url)
    return url.takeIf { '.' in host && !host.startsWith('.') && !host.endsWith('.') }
}

fun firstLink(text: String): String? =
    Regex("https?://\\S+", RegexOption.IGNORE_CASE).find(text)?.value?.trimEnd('.', ',', ')', ']', '>', '"', '\'', '!', '?')

/** "(3) Forest study by A. Artist | Behance" → "Forest study by A. Artist" */
fun cleanTitle(title: String, site: String): String {
    var t = title.replace(Regex("\\s+"), " ").trim().replace(Regex("^\\(\\d+\\+?\\)\\s*"), "")
    if (site.isNotBlank()) {
        val s = Regex.escape(site)
        val cut = t.replace(Regex("\\s*(?:[-–—|•·:]|\\bon)\\s*$s$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("^$s\\s*[-–—|•·:]\\s*", RegexOption.IGNORE_CASE), "").trim()
        if (cut.isNotEmpty()) t = cut
    }
    return t.take(300)
}
