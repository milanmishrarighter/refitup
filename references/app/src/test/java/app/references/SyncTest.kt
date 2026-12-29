package app.references

import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class SyncTest {
    private val files = HashMap<String, String>()
    private val writes = ArrayList<String>()
    private var private = true
    private var beforeWrite: (() -> Unit)? = null
    private fun sha(s: String) = "sha" + s.hashCode()

    /** Behaves like GitHub's contents API for one repo. */
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = synchronized(files) {
                val (code, body) = answer(request)
                MockResponse().setResponseCode(code).setBody(body)
            }
        }
    }
    private fun answer(x: RecordedRequest): Pair<Int, String> {
        val whole = x.path!!
        val file = whole.removePrefix("/repos/me/data/contents/")
        if (x.getHeader("Authorization") != "Bearer good") return 401 to "{}"
        if (!whole.startsWith("/repos/me/data")) return 404 to "{}"
        if (whole == "/repos/me/data") return 200 to """{"private":$private}"""
        if (x.method == "GET") {
            val it = files[file] ?: return 404 to "{}"
            if ("raw" in x.getHeader("Accept")!!) return 200 to it
            val o = JSONObject().put("sha", sha(it))
            // Above a certain size GitHub leaves the content out.
            if (it.length > 20_000) o.put("encoding", "none").put("content", "")
            else o.put("encoding", "base64").put("content", Base64.getMimeEncoder().encodeToString(it.toByteArray()))
            return 200 to o.toString()
        }
        val o = JSONObject(x.body.readUtf8())
        beforeWrite?.let { beforeWrite = null; it() }
        val old = files[file]
        if (old != null && !o.has("sha")) return 422 to "{}"
        if (old != null && o.getString("sha") != sha(old)) return 409 to "{}"
        files[file] = String(Base64.getDecoder().decode(o.getString("content")))
        writes += file
        return 200 to "{}"
    }
    @After fun stop() = server.shutdown()
    private fun hub(repo: String = "me/data", token: String = "good") = GitHub(repo, token, server.url("/").toString().trimEnd('/'))

    /** One phone: its library, and what it remembers of the last sync. */
    private inner class Phone(var lib: Library = Library.DEFAULT) {
        private var base = Library.DEFAULT
        fun sync(): Boolean {
            val (text, sent) = Sync.exchange(hub(), base) { change -> lib = change(lib); lib }
            base = Library.fromJson(JSONObject(text))
            return sent
        }
    }
    private fun ref(id: String, at: Long, title: String = "T$id", boards: Set<String> = emptySet()) =
        Ref(id, "https://a.com/$id", title, image = "$id.jpg", ratio = 0.7f, boards = boards, createdAt = at, picture = "https://a.com/$id.png")
    private fun Phone.ids() = lib.refs.map { it.id }

    @Test fun `first sync makes both files, the second has nothing to do`() {
        val a = Phone(Library.DEFAULT.copy(boards = listOf(Board("b", "Lighting", 1)), refs = listOf(ref("1", 9, boards = setOf("b")), Ref("shot", "", "Screenshot", image = "s.jpg", createdAt = 3))))
        assertTrue(a.sync())
        assertEquals(setOf(Sync.DATA, Sync.READABLE), files.keys)
        assertTrue(files[Sync.READABLE]!!.contains("## Lighting (1)\n\n- [T1](<https://a.com/1>)"))
        assertFalse("shot" in files[Sync.DATA]!!)
        assertEquals("1.jpg", a.lib.refs[0].image)
        assertEquals(listOf("1", "shot"), a.ids())
        writes.clear()
        assertFalse(a.sync())
        assertEquals(emptyList<String>(), writes)
    }

    @Test fun `a new phone gets everything back`() {
        val sites = Library.DEFAULT.sites.drop(1) + Site("mine", "Are.na", "https://are.na/")
        Phone(Library(sites, listOf(Board("b", "Lighting", 1)), listOf(ref("1", 9, boards = setOf("b"))))).sync()
        val fresh = Phone().apply { sync() }
        assertEquals(sites, fresh.lib.sites)
        assertEquals("Lighting", fresh.lib.boards[0].name)
        assertEquals(ref("1", 9, boards = setOf("b")).copy(image = null, ratio = 1f), fresh.lib.refs[0])
    }

    @Test fun `deleting stays deleted, on both phones`() {
        val a = Phone(Library.DEFAULT.copy(refs = listOf(ref("2", 5), ref("1", 4)))).apply { sync() }
        val b = Phone().apply { sync() }
        a.lib = a.lib.copy(refs = a.lib.refs.filter { it.id != "1" })
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("2"), a.ids())
        assertEquals(listOf("2"), b.ids())
    }

    @Test fun `changes on two phones are combined`() {
        val a = Phone(Library.DEFAULT.copy(boards = listOf(Board("b", "Old", 1)), refs = listOf(ref("2", 5), ref("1", 4)))).apply { sync() }
        val b = Phone().apply { sync() }
        a.lib = a.lib.copy(boards = listOf(Board("b", "New name", 1)), refs = listOf(ref("3", 7)) + a.lib.refs)
        b.lib = b.lib.copy(refs = listOf(ref("4", 8)) + b.lib.refs.map { if (it.id == "1") it.copy(note = "from b", boards = setOf("b")) else it })
        a.sync(); b.sync(); a.sync()
        assertEquals(listOf("4", "3", "2", "1"), a.ids())
        assertEquals(a.ids(), b.ids())
        assertEquals("New name", b.lib.boards[0].name)
        assertEquals("from b", a.lib.refs.last().note)
        assertEquals("1.jpg", a.lib.refs.last().image)
    }

    @Test fun `another phone syncing at the same moment loses nothing`() {
        val a = Phone(Library.DEFAULT.copy(refs = listOf(ref("1", 4)))).apply { sync() }
        val b = Phone().apply { sync(); lib = lib.copy(refs = listOf(ref("2", 5)) + lib.refs) }
        a.lib = a.lib.copy(refs = listOf(ref("3", 6)) + a.lib.refs)
        beforeWrite = { files[Sync.DATA] = Sync.toText(Library.DEFAULT.copy(refs = listOf(ref("2", 5), ref("1", 4)))) }
        a.sync(); b.sync()
        assertEquals(listOf("3", "2", "1"), a.ids())
        assertEquals(a.ids(), b.ids())
    }

    @Test fun `the same link saved on two phones becomes one save`() {
        val a = Phone(Library.DEFAULT.copy(boards = listOf(Board("b", "Light", 1)), refs = listOf(ref("1", 4, boards = setOf("b")).copy(note = "from a", url = "https://www.a.com/same/")))).apply { sync() }
        val b = Phone(Library.DEFAULT.copy(refs = listOf(ref("2", 7).copy(note = "from b", url = "https://a.com/same?utm_source=x")))).apply { sync() }
        a.sync(); b.sync()
        for (p in listOf(a, b)) {
            assertEquals(listOf("1"), p.ids())
            assertEquals("from a\nfrom b", p.lib.refs[0].note)
            assertEquals(setOf("b"), p.lib.refs[0].boards)
        }
        assertEquals("1.jpg", a.lib.refs[0].image)
        assertEquals("2.jpg", b.lib.refs[0].image)
        assertFalse(a.sync()); assertFalse(b.sync())
    }

    @Test fun `a big library works`() {
        val a = Phone(Library.DEFAULT.copy(refs = (1..300L).map { ref("$it", 1000 - it, title = "Büro ☕ $it") })).apply { sync() }
        assertEquals(300, Phone().apply { sync() }.lib.refs.size)
        assertFalse(a.sync())
    }

    @Test fun `nothing is ever sent to a public repo`() {
        private = false
        val e = assertThrows(Sync.Refused::class.java) { Phone().sync() }
        assertTrue(files.isEmpty())
        assertEquals("That repo is public. Use a private one.", Sync.explain(e))
    }

    @Test fun `a damaged file is left alone`() {
        files[Sync.DATA] = "oops"
        assertThrows(Sync.Refused::class.java) { Phone(Library.DEFAULT.copy(refs = listOf(ref("1", 1)))).sync() }
        assertEquals("oops", files[Sync.DATA])
    }

    @Test fun `problems are explained`() {
        val none = { _: (Library) -> Library -> Library.DEFAULT }
        assertEquals("GitHub didn't accept the token", Sync.explain(assertThrows(Exception::class.java) { Sync.exchange(hub(token = "bad"), Library.DEFAULT, none) }))
        assertEquals("Repo not found with this token", Sync.explain(assertThrows(Exception::class.java) { Sync.exchange(hub("me/other"), Library.DEFAULT, none) }))
        assertEquals("Couldn't reach GitHub", Sync.explain(java.net.UnknownHostException()))
    }

    @Test fun `titles can't break the readable list`() {
        val page = Sync.toPage(Library(refs = listOf(Ref("1", "https://a.com/x_(y)?q=<z>", "A [b]\n*c*", note = "one\ntwo"))))
        assertTrue(page, page.contains("- [A \\[b\\] \\*c\\*](<https://a.com/x_(y)?q=%3Cz%3E>) · one two"))
    }
}
