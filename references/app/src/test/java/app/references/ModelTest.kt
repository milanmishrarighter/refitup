package app.references

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTest {
    @Test fun `country and mobile addresses belong to the same site`() {
        listOf("https://www.pinterest.com/", "https://in.pinterest.com/pin/1", "https://pinterest.co.uk/x?y=http://z.com", "https://www.pinterest.com.au")
            .forEach { assertEquals(it, "pinterest", siteKey(it)) }
        assertEquals("are", siteKey("https://www.are.na/"))
        assertEquals("", siteKey("not a url"))
    }

    @Test fun `tracking is removed but real parameters stay`() {
        assertEquals("https://a.com/p?id=4", cleanUrl("https://a.com/p?utm_source=x&id=4&fbclid=q"))
        assertEquals("https://a.com/p#top", cleanUrl("https://a.com/p?utm_source=x#top"))
        assertEquals("https://a.com/p?a=1&b=2", cleanUrl("https://a.com/p?a=1&b=2"))
    }

    @Test fun `the same page is recognised however it was opened`() {
        val lib = Library.DEFAULT.copy(refs = listOf(Ref("1", "https://www.artstation.com/artwork/abc", "Forest")))
        assertEquals("1", lib.findByUrl("https://artstation.com/artwork/abc/?utm_medium=share")?.id)
        assertNull(lib.findByUrl("https://artstation.com/artwork/abd"))
        assertNull(lib.copy(refs = listOf(Ref("2", "", "Screenshot"))).findByUrl(""))
    }

    @Test fun `typed addresses`() {
        assertEquals("https://are.na", typedUrl(" are.na "))
        assertEquals("http://old.site/x", typedUrl("http://old.site/x"))
        listOf("", "cats", "two words.com", "javascript:alert(1)", "ftp://a.com", "file:///etc/hosts", ".com").forEach { assertNull(it, typedUrl(it)) }
    }

    @Test fun `titles lose the site's name`() {
        assertEquals("Forest study", cleanTitle("(3) Forest study | Behance", "Behance"))
        assertEquals("Forest study", cleanTitle("ArtStation - Forest study", "ArtStation"))
        assertEquals("Poster by Ana", cleanTitle("Poster by Ana on Dribbble", "Dribbble"))
        assertEquals("Pinterest", cleanTitle("Pinterest", "Pinterest"))
    }

    @Test fun `links are found in shared text`() {
        assertEquals("https://pin.it/abc", firstLink("Look at this! https://pin.it/abc."))
        assertNull(firstLink("no link"))
    }

    private val sample = Library(
        sites = listOf(Site("s", "Are.na", "https://are.na/", darken = false)),
        boards = listOf(Board("b", "Lighting", 5)),
        refs = listOf(Ref("r1", "https://are.na/x", "Lamp \"one\"", "warm", "a-1.jpg", 0.75f, setOf("b"), 9), Ref("r2", "", "Shot", createdAt = 3)),
        lastSite = "s", lastBoards = setOf("b"), hintSeen = true,
    )

    @Test fun `library survives saving and loading`() = assertEquals(sample, Library.fromJson(JSONObject(sample.toJson().toString())))

    @Test fun `a backup can't point outside the image folder`() {
        val o = sample.toJson()
        o.getJSONArray("refs").getJSONObject(0).put("image", "../../library.json")
        assertNull(Library.fromJson(o).refs[0].image)
        assertTrue(!Library.isImageName("../a.jpg") && !Library.isImageName("a/b.jpg") && Library.isImageName("a-1.jpg"))
    }

    @Test fun `search looks at everything and stays in its collection`() {
        assertEquals(listOf("r1"), sample.search("lighting LAMP", null).map { it.id })
        assertEquals(listOf("r1"), sample.search("are.na", null).map { it.id })
        assertEquals(emptyList<String>(), sample.search("shot", "b").map { it.id })
        assertEquals(listOf("r2"), sample.search("", Library.UNSORTED).map { it.id })
    }

    @Test fun `restoring adds without overwriting or duplicating`() {
        assertEquals(sample, Library.merge(sample, sample))
        val mine = sample.copy(refs = listOf(sample.refs[0].copy(title = "Edited")), boards = emptyList())
        val merged = Library.merge(mine, sample)
        assertEquals(listOf("Edited", "Shot"), merged.refs.map { it.title })
        assertEquals(listOf("Lighting"), merged.boards.map { it.name })
    }

    @Test fun `preview tags are read in any order and quoting`() {
        val tags = Web.metaTags("""<meta content="A &amp; B &#39;x&#39;" property="og:title"><META name='og:image' content='https://i.com/a.jpg?x=1&amp;y=2'/>""")
        assertEquals("A & B 'x'", tags["og:title"])
        assertEquals("https://i.com/a.jpg?x=1&y=2", tags["og:image"])
    }

    @Test fun `preview tags are read from minified pages`() {
        val tags = Web.metaTags("<meta property=og:title content='Study 9'><meta property=og:image content=/9.jpg><meta data-content=no name=description content=Yes>")
        assertEquals(mapOf("og:title" to "Study 9", "og:image" to "/9.jpg", "description" to "Yes"), tags)
    }

    @Test fun `every starting site has its page icons`() = Library.DEFAULT.sites.forEach {
        assertEquals(it.name, siteKey(it.url), siteKey(it.popularPage!!))
        assertEquals(it.name, siteKey(it.url), siteKey(fillSearch(it.searchPage!!, "red & blue café")))
    }

    @Test fun `search words are safe in an address`() =
        assertEquals("https://dribbble.com/search/red%20%26%20blue%2Fcaf%C3%A9", fillSearch("https://dribbble.com/search/%s", " red & blue/café "))

    @Test fun `a results page teaches the search icon`() {
        assertEquals("https://a.com/find?type=x&q=%s&page=1", searchPattern("https://a.com/find?type=x&q=cats&page=1"))
        assertEquals("https://a.com/search/%s", searchPattern("https://a.com/search/big%20cats"))
        assertEquals("https://a.com/search/%s/", searchPattern("https://a.com/search/cats/"))
        assertEquals("https://a.com/explore", searchPattern("https://a.com/explore"))
    }

    @Test fun `your own pages survive, and win over the built-in ones`() {
        val site = Site("x", "ArtStation", "https://www.artstation.com/", darken = true, popular = "https://www.artstation.com/channels/fantasy")
        val back = Library.fromJson(JSONObject(Library(listOf(site)).toJson().toString())).sites[0]
        assertEquals(site, back)
        assertEquals("https://www.artstation.com/channels/fantasy", back.popularPage)
        assertNull(Site("y", "Are.na", "https://are.na/").popularPage)
    }

    @Test fun `the old everywhere-dark setting is dropped once`() {
        val old = JSONObject("""{"version":1,"sites":[{"id":"a","name":"A","url":"https://a.com/","darken":true}]}""")
        assertEquals(false, Library.fromJson(old).sites[0].darken)
    }

    @Test fun `the front page of a saved link`() {
        assertEquals("https://www.a.com/", rootOf("https://www.a.com/x/y?z=1"))
        assertEquals("https://a.com/", rootOf("https://a.com?z=/1"))
        assertEquals("https://a.com/", rootOf("https://a.com"))
    }
}
