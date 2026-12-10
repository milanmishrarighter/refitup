package app.folio.booklets

import android.net.Uri
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Builds a link card: title / description / site / image.
 * Uses the same crawler identity that chat apps use, so Instagram, Pinterest and most sites
 * return their OpenGraph tags; X/Twitter posts go through X's public oEmbed endpoint.
 * The preview image is copied into cache/shared/ so the page can fetch it same-origin.
 */
object LinkPreview {
    private const val UA = "facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)"

    fun fetch(url: String, act: MainActivity): JSONObject? {
        val out = JSONObject()
        val host = Uri.parse(url).host?.removePrefix("www.")?.removePrefix("mobile.") ?: return null
        out.put("site", siteName(host))

        if (host == "x.com" || host == "twitter.com") {
            runCatching {
                val j = JSONObject(get("https://publish.twitter.com/oembed?omit_script=1&dnt=true&url=" + URLEncoder.encode(url, "UTF-8"), 200_000).first)
                val html = j.optString("html")
                val p = Regex("<p[^>]*>(.*?)</p>", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1) ?: ""
                out.put("desc", decode(p.replace(Regex("<br\\s*/?>"), "\n").replace(Regex("<[^>]+>"), "")).trim())
                out.put("title", j.optString("author_name").let { if (it.isNotEmpty()) "$it on X" else "Post on X" })
                out.put("site", "X")
            }
        }

        val (html, finalUrl) = runCatching { get(url, 1_500_000) }.getOrNull() ?: ("" to url)
        val meta = HashMap<String, String>()
        Regex("<meta\\s[^>]*>", RegexOption.IGNORE_CASE).findAll(html).forEach { m ->
            val tag = m.value
            val key = attr(tag, "property") ?: attr(tag, "name") ?: return@forEach
            val content = attr(tag, "content") ?: return@forEach
            meta.putIfAbsent(key.lowercase(), decode(content).trim())
        }
        fun pick(vararg k: String) = k.firstNotNullOfOrNull { meta[it]?.takeIf { v -> v.isNotBlank() } }
        if (!out.has("title")) (pick("og:title", "twitter:title")
            ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)).find(html)?.groupValues?.get(1)?.let { decode(it).trim() })
            ?.let { out.put("title", it) }
        if (!out.has("desc")) pick("og:description", "twitter:description", "description")?.let { out.put("desc", it) }
        pick("og:site_name")?.let { if (out.optString("site") != "X") out.put("site", it) }

        val img = pick("og:image:secure_url", "og:image", "twitter:image", "twitter:image:src")
        if (img != null) {
            val abs = runCatching { URL(URL(finalUrl), img).toString() }.getOrDefault(img)
            out.put("imageUrl", abs)
            runCatching { download(abs, act) }.getOrNull()?.let { out.put("local", it) }
        }
        return if (out.has("title") || out.has("desc") || out.has("imageUrl")) out else null
    }

    private fun siteName(h: String) = when {
        h.endsWith("instagram.com") -> "Instagram"
        h.endsWith("pinterest.com") || h == "pin.it" -> "Pinterest"
        h == "x.com" || h == "twitter.com" -> "X"
        h.endsWith("youtube.com") || h == "youtu.be" -> "YouTube"
        else -> h
    }

    private fun open(url: String): HttpURLConnection {
        var u = URL(url)
        repeat(6) {
            val c = u.openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 10_000; c.readTimeout = 12_000
            c.setRequestProperty("User-Agent", UA)
            c.setRequestProperty("Accept-Language", "en")
            val code = c.responseCode
            if (code in 300..399) {
                val loc = c.getHeaderField("Location") ?: return c
                c.disconnect(); u = URL(u, loc); return@repeat
            }
            return c
        }
        throw IllegalStateException("too many redirects")
    }

    private fun get(url: String, limit: Int): Pair<String, String> {
        val c = open(url)
        try {
            val bytes = c.inputStream.use { s -> s.readNBytesCompat(limit) }
            val cs = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(c.contentType ?: "")?.groupValues?.get(1) ?: "UTF-8"
            return String(bytes, runCatching { charset(cs) }.getOrDefault(Charsets.UTF_8)) to c.url.toString()
        } finally { c.disconnect() }
    }

    private fun download(url: String, act: MainActivity): String? {
        val c = open(url)
        try {
            val type = c.contentType ?: ""
            if (!type.startsWith("image/")) return null
            val ext = when { "png" in type -> "png"; "webp" in type -> "webp"; "gif" in type -> "gif"; else -> "jpg" }
            val bytes = c.inputStream.use { it.readNBytesCompat(10_000_000) }
            val name = UUID.randomUUID().toString().take(12) + "." + ext
            File(act.sharedDir(), name).writeBytes(bytes)
            return "https://${MainActivity.APP_HOST}/shared/$name"
        } finally { c.disconnect() }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(16 * 1024); var total = 0
        while (total < limit) { val n = read(buf, 0, minOf(buf.size, limit - total)); if (n < 0) break; out.write(buf, 0, n); total += n }
        return out.toByteArray()
    }

    private fun attr(tag: String, name: String): String? =
        Regex("\\b$name\\s*=\\s*(\"([^\"]*)\"|'([^']*)')", RegexOption.IGNORE_CASE).find(tag)?.let { it.groupValues[2].ifEmpty { it.groupValues[3] } }

    private fun decode(s: String): String = s
        .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: m.value }
        .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: m.value }
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&amp;", "&")
}
