package app.references

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.references.ui.Bg
import app.references.ui.BigButton
import app.references.ui.BodyStyle
import app.references.ui.Fill
import app.references.ui.HeadStyle
import app.references.ui.IconButton
import app.references.ui.Icons
import app.references.ui.Ink
import app.references.ui.LibraryScreen
import app.references.ui.Line
import app.references.ui.Pill
import app.references.ui.ReferencesTheme
import app.references.ui.SaveSheet
import app.references.ui.SearchSheet
import app.references.ui.SiteActions
import app.references.ui.SiteMenu
import app.references.ui.SiteSheet
import app.references.ui.Soft
import app.references.ui.SyncSheet
import app.references.ui.Viewer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private data class Toast(val text: String, val action: String? = null, val run: () -> Unit = {})
    private data class Viewing(val ids: List<String>, val start: Int)

    private lateinit var browser: Browser
    private var libraryOpen by mutableStateOf(false)
    private var board by mutableStateOf<String?>(null)
    private var viewing by mutableStateOf<Viewing?>(null)
    private var draft by mutableStateOf<Draft?>(null)
    private var menuFor by mutableStateOf<Site?>(null)
    private var editing by mutableStateOf<Site?>(null)
    private var adding by mutableStateOf(false)
    private var toast by mutableStateOf<Toast?>(null)
    private var searching by mutableStateOf<Site?>(null)
    /** Kept between sites, so you can look for the same thing on the next one. */
    private var lastSearch = ""
    private var syncing by mutableStateOf(false)
    private var syncSettings by mutableStateOf(false)
    /** A page from outside your panel, open in a temporary pill. */
    private var guest by mutableStateOf<Site?>(null)

    private val backupTo = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) Store.scope.launch {
            toast = runCatching { Store.exportTo(uri) }.fold({ Toast("Backed up $it saves") }, { Toast("Couldn't write the backup") })
        }
    }
    private val restoreFrom = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) Store.scope.launch {
            toast = runCatching { Store.importFrom(uri) }.fold({ Toast(if (it == 0) "Everything was already here" else "Restored $it saves") }, { Toast("That file isn't a References backup") })
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        Store.init(this)
        window.isNavigationBarContrastEnforced = false
        browser = Browser(this) { toast = Toast(it) }
        browser.onHold = ::hold
        val lib = Store.library.value
        (lib.sites.firstOrNull { it.id == lib.lastSite } ?: lib.sites.firstOrNull())?.let { browser.show(it) }
        setContent { ReferencesTheme { App() } }
    }

    override fun onResume() { super.onResume(); browser.resume(); if (libraryOpen) browser.setCovered(true) }
    override fun onPause() { browser.pause(); super.onPause() }
    override fun onDestroy() { browser.destroy(); super.onDestroy() }
    override fun onTrimMemory(level: Int) { super.onTrimMemory(level); if (level >= TRIM_MEMORY_BACKGROUND) browser.trim() }

    // ---- actions ----

    private fun openSite(site: Site, url: String? = null) {
        val here = browser.current?.site?.id == site.id
        if (here && url == null && !libraryOpen) browser.topOrHome() else browser.show(site, url)
        libraryOpen = false
        viewing = null
        if (site.id != GUEST) Store.edit { it.copy(lastSite = site.id) }
    }

    private fun visit(ref: Ref) {
        val site = Store.library.value.siteFor(ref.url)
            ?: Site(GUEST, hostOf(ref.url), rootOf(ref.url)).also { guest = it }
        openSite(site, ref.url)
    }

    private fun closeGuest() {
        val showing = browser.current?.site?.id == GUEST
        browser.close(GUEST)
        guest = null
        if (showing) Store.library.value.let { l -> l.sites.firstOrNull { it.id == l.lastSite } ?: l.sites.firstOrNull() }?.let { browser.show(it) }
        if (libraryOpen) browser.setCovered(true)
    }

    private fun openPopular(site: Site) = site.popularPage?.let { browser.show(site, it) } ?: explainShortcut()

    private fun openSearch(site: Site) {
        val page = site.searchPage
        when {
            page == null -> explainShortcut()
            "%s" in page -> searching = site
            else -> browser.show(site, page)
        }
    }

    private fun explainShortcut() { toast = Toast("Open the page you want, then hold this icon") }

    /** Holding one of the page icons points it at the page you're on. */
    private fun setShortcut(site: Site, label: String, change: (String) -> Site) {
        val page = cleanUrl(browser.current?.url ?: return)
        if (siteKey(page) != siteKey(site.url)) { toast = Toast("This page isn't on ${site.name}"); return }
        changeSite(change(page))
        toast = Toast("$label now opens this page", "Undo") { changeSite(site) }
    }

    /** The bookmark button: save the page you're on, or open what you saved from it. */
    private fun savePage() {
        val tab = browser.current ?: return
        val url = cleanUrl(tab.url)
        val lib = Store.library.value
        val old = lib.findByUrl(url)
        val shot = browser.snapshot()
        browser.run(Web.READ_PAGE) { result ->
            val page = Web.parse(result)
            val found = page?.optJSONArray("images")?.let { a -> (0 until a.length()).map { Picture.Remote(a.getString(it)) } } ?: emptyList()
            val pictures = listOfNotNull(old?.image?.let(Picture::Stored)) + found + listOfNotNull(shot)
            draft = if (old != null) editDraft(old).copy(images = pictures)
            else Draft(url, cleanTitle(page?.optString("title").orEmpty().ifBlank { tab.title }, lib.siteFor(url)?.name ?: ""), images = pictures, boards = lib.lastBoards)
        }
    }

    /** Press and hold: save just that picture or link, without opening it. */
    private fun hold(fx: Float, fy: Float) {
        val tab = browser.current ?: return
        browser.run(Web.peek(fx, fy)) { result ->
            val hit = Web.parse(result) ?: return@run
            val image = hit.optString("image")
            val link = hit.optString("link")
            if (image.isEmpty() && link.isEmpty()) return@run
            val lib = Store.library.value
            val url = cleanUrl(link.ifEmpty { tab.url })
            // A picture on a page is its own save, even if the page itself is saved already.
            val old = if (link.isEmpty()) null else lib.findByUrl(url)
            val title = cleanTitle(hit.optString("title").ifBlank { if (link.isEmpty()) tab.title else "" }, lib.siteFor(url)?.name ?: "")
            val picture = listOfNotNull(image.ifEmpty { null }?.let(Picture::Remote))
            draft = if (old != null) editDraft(old).let { it.copy(images = it.images + picture) } else Draft(url, title, images = picture, boards = lib.lastBoards)
        }
    }

    private fun editDraft(ref: Ref) = Draft(ref.url, ref.title, note = ref.note, images = listOfNotNull(ref.image?.let(Picture::Stored)), boards = ref.boards, editing = ref.id)

    private fun commit(d: Draft) {
        draft = null
        Store.scope.launch { Store.save(d) }
        val names = Store.library.value.boards.filter { it.id in d.boards }.joinToString(", ") { it.name }
        if (d.editing == null) toast = Toast(if (names.isEmpty()) "Saved" else "Saved to $names", "View") { board = null; openLibrary() }
    }

    private fun delete(ids: Set<String>) {
        val gone = Store.library.value.refs.filter { it.id in ids }
        Store.deleteRefs(ids)
        toast = Toast(if (gone.size == 1) "Deleted" else "Deleted ${gone.size} saves", "Undo") { Store.restoreRefs(gone) }
    }

    private fun openLibrary() { libraryOpen = true; browser.setCovered(true) }
    private fun closeLibrary() { libraryOpen = false; browser.setCovered(false) }

    private fun shareText(text: String) =
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))

    private fun pickFile(open: () -> Unit) { runCatching(open).onFailure { toast = Toast("This phone has no file picker") } }

    private fun sync() {
        if (!Sync.ready) { syncSettings = true; return }
        if (syncing) return
        syncing = true
        Store.scope.launch {
            runCatching { Sync.now() }.onSuccess(::synced).onFailure { toast = Toast(Sync.explain(it), "Settings") { syncSettings = true } }
            syncing = false
        }
    }

    private fun synced(o: Sync.Outcome) {
        toast = Toast(if (o.added.isNotEmpty()) "Synced, ${o.added.size} new here" else if (o.sent) "Synced to GitHub" else "Already up to date")
        if (o.added.isNotEmpty()) Store.scope.launch { Store.findPictures(o.added) }
    }

    private fun openOutside(url: String) = runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { toast = Toast("No browser found") }

    private fun changeSite(site: Site) {
        if (site.id == GUEST) guest = site else Store.edit { l -> l.copy(sites = l.sites.map { if (it.id == site.id) site else it }) }
        browser.update(site)
    }

    // ---- screens ----

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun App() {
        val lib by Store.library.collectAsState()
        val tab = browser.current
        val video = browser.fullscreen
        BackHandler(enabled = !libraryOpen && viewing == null) { if (!browser.back()) moveTaskToBack(true) }

        Box(Modifier.fillMaxSize().background(Bg)) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView({ browser.container }, Modifier.fillMaxSize())
                    if (tab == null) Message("Your panel is empty", "Add the sites you like to browse.", "Add a site") { adding = true }
                    tab?.problem?.let { p -> Message(p, hostOf(tab.url), "Try again", "Open in your browser", { openOutside(tab.url) }) { browser.reload() } }
                    if (libraryOpen) LibraryScreen(
                        lib, board, { board = it }, { ids, start -> viewing = Viewing(ids, start) }, ::delete,
                        onBackup = { pickFile { backupTo.launch("References ${LocalDate.now()}.zip") } },
                        onRestore = { pickFile { restoreFrom.launch(arrayOf("application/zip", "application/octet-stream")) } },
                        onSync = ::sync, onSyncSettings = { syncSettings = true }, syncing = syncing, onBack = ::closeLibrary,
                    )
                    ToastView(Modifier.align(Alignment.BottomCenter))
                }
                if (!WindowInsets.isImeVisible) Panel(lib, tab)
            }
            viewing?.let { v ->
                Viewer(
                    lib, v.ids, v.start, onVisit = ::visit, onEdit = { draft = editDraft(it) },
                    onShare = { shareRef(it) }, onDelete = { delete(setOf(it.id)) }, onClose = { viewing = null },
                )
                ToastView(Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 140.dp))
            }
            if (video != null) AndroidView({ android.widget.FrameLayout(it).apply { (video.parent as? ViewGroup)?.removeView(video); addView(video) } }, Modifier.fillMaxSize().background(Color.Black))
        }
        LaunchedEffect(video != null) {
            WindowCompat.getInsetsController(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (video != null) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
            }
        }
        LaunchedEffect(Unit) {
            if (!lib.hintSeen) {
                delay(2500)
                toast = Toast("Hold a picture to save it. Hold a pill for options.")
                Store.edit { it.copy(hintSeen = true) }
            }
        }
        Sheets(lib)
    }

    private fun shareRef(ref: Ref) { if (ref.url.isNotEmpty()) shareText(ref.url) else toast = Toast("This save has no link to share") }

    @Composable
    private fun Sheets(lib: Library) {
        draft?.let { d ->
            SaveSheet(lib, d, onDismiss = { draft = null }, onDelete = d.editing?.let { id -> { draft = null; delete(setOf(id)) } }, onSave = ::commit)
        }
        if (adding) SiteSheet(null, { adding = false }) { s ->
            adding = false
            Store.edit { it.copy(sites = it.sites + s) }
            openSite(s)
        }
        editing?.let { e -> SiteSheet(e, { editing = null }) { editing = null; changeSite(it) } }
        if (syncSettings) SyncSheet(
            onDismiss = { syncSettings = false }, onOpen = ::openOutside,
            onDisconnect = { Sync.disconnect(); syncSettings = false; toast = Toast("Disconnected. Your file on GitHub stays") },
        ) { synced(it); syncSettings = false }
        searching?.let { s ->
            SearchSheet(s.name, lastSearch, { searching = null }) { words ->
                searching = null
                lastSearch = words
                s.searchPage?.let { browser.show(s, fillSearch(it, words)) }
            }
        }
        menuFor?.let { asked ->
            val site = lib.sites.firstOrNull { it.id == asked.id } ?: guest?.takeIf { it.id == asked.id } ?: return@let
            val at = lib.sites.indexOf(site)
            val open = browser.current?.takeIf { it.site.id == site.id }
            val close = { menuFor = null }
            SiteMenu(site, pinned = at >= 0, open = open != null, first = at == 0, last = at == lib.sites.lastIndex, close, SiteActions(
                home = { close(); browser.show(site, site.url); openSiteQuietly(site) },
                reload = { close(); closeLibrary(); browser.reload() },
                copy = {
                    close()
                    (getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("Link", cleanUrl(open!!.url)))
                    toast = Toast("Link copied")
                },
                share = { close(); shareText(cleanUrl(open!!.url)) },
                external = { close(); openOutside(open!!.url) },
                darken = { changeSite(site.copy(darken = it)) },
                resetPages = { close(); changeSite(site.copy(popular = null, search = null)); toast = Toast("Back to the original pages") },
                move = { by ->
                    Store.edit { l ->
                        val from = l.sites.indexOfFirst { it.id == site.id }
                        val to = from + by
                        if (from < 0 || to !in l.sites.indices) l else l.copy(sites = l.sites.toMutableList().apply { add(to, removeAt(from)) })
                    }
                },
                edit = { close(); editing = site },
                remove = {
                    close()
                    Store.edit { l -> l.copy(sites = l.sites.filter { it.id != site.id }) }
                    val showing = browser.current?.site?.id == site.id
                    browser.close(site.id)
                    if (showing) Store.library.value.sites.firstOrNull()?.let { browser.show(it) }
                    if (libraryOpen) browser.setCovered(true)
                    toast = Toast("Removed ${site.name}", "Undo") { Store.edit { l -> l.copy(sites = l.sites.toMutableList().apply { add(at.coerceIn(0, size), site) }) } }
                },
                pin = {
                    close()
                    val url = open?.url ?: site.url
                    closeGuest()
                    val kept = site.copy(id = newId())
                    Store.edit { it.copy(sites = it.sites + kept) }
                    browser.show(kept, url)
                    openSiteQuietly(kept)
                },
            ))
        }
    }

    private fun openSiteQuietly(site: Site) {
        libraryOpen = false
        if (site.id != GUEST) Store.edit { it.copy(lastSite = site.id) }
    }

    @Composable
    private fun Panel(lib: Library, tab: Tab?) {
        val list = rememberLazyListState()
        val sites = lib.sites + listOfNotNull(guest)
        val active = sites.indexOfFirst { it.id == tab?.site?.id }
        LaunchedEffect(active, sites.size) { if (active >= 0) list.animateScrollToItem(active, -80) }
        Column(Modifier.fillMaxWidth().background(Bg).navigationBarsPadding()) {
            Box(Modifier.fillMaxWidth().height(2.dp)) {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                if (tab != null && tab.problem == null && tab.progress < 1f && !libraryOpen) Box(Modifier.fillMaxWidth(tab.progress.coerceAtLeast(0.05f)).height(2.dp).background(Ink))
            }
            if (tab != null && !libraryOpen) PageIcons(tab)
            Row(Modifier.fillMaxWidth().height(62.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Grid, "Saved", { if (libraryOpen) { if (board != null) board = null else closeLibrary() } else openLibrary() }, tint = if (libraryOpen) Bg else Ink, fill = if (libraryOpen) Ink else Color.Transparent)
                LazyRow(
                    Modifier.weight(1f), state = list, verticalAlignment = Alignment.CenterVertically,
                    contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(sites, key = { it.id }) { s ->
                        Pill(s.name, !libraryOpen && s.id == tab?.site?.id, { openSite(s) }, onLongClick = { menuFor = s }, trailing = if (s.id != GUEST) null else ({
                            val on = !libraryOpen && tab?.site?.id == GUEST
                            Icon(Icons.Close, "Close ${s.name}", Modifier.size(24.dp).clip(CircleShape).clickable { closeGuest() }.padding(4.dp), tint = if (on) Bg else Soft)
                        }))
                    }
                    item(key = "add") { IconButton(Icons.Plus, "Add a site", { adding = true }, Modifier.size(40.dp), tint = Soft, fill = Fill) }
                }
                val saved = tab != null && lib.findByUrl(tab.url) != null
                IconButton(if (saved) Icons.Bookmarked else Icons.Bookmark, if (saved) "Saved: edit" else "Save this page", ::savePage, enabled = tab != null && !libraryOpen)
            }
        }
    }

    /** The pages of the site you're on. */
    @Composable
    private fun PageIcons(tab: Tab) {
        val site = tab.site
        val here = urlKey(tab.url)
        val search = site.searchPage
        fun shade(on: Boolean, set: Boolean = true) = if (on) Ink else if (set) Soft else Soft.copy(alpha = 0.4f)
        Row(Modifier.fillMaxWidth().height(46.dp).padding(horizontal = 10.dp), Arrangement.SpaceEvenly, Alignment.CenterVertically) {
            IconButton(Icons.Home, "Home page", { browser.home() }, tint = shade(here == urlKey(site.url)), onLongClick = { setShortcut(site, "Home") { site.copy(url = it) } })
            IconButton(Icons.Popular, "Popular", { openPopular(site) }, tint = shade(here == site.popularPage?.let(::urlKey), site.popularPage != null), onLongClick = { setShortcut(site, "Popular") { site.copy(popular = it) } })
            IconButton(Icons.Search, "Search ${site.name}", { openSearch(site) }, tint = shade(search != null && here.startsWith(urlKey(search.substringBefore("%s"))), search != null), onLongClick = { setShortcut(site, "Search") { site.copy(search = searchPattern(it)) } })
            IconButton(Icons.Top, "Back to top", { browser.top() }, tint = Soft)
            IconButton(Icons.Reload, "Reload", { browser.reload() }, tint = Soft)
        }
    }

    @Composable
    private fun Message(title: String, body: String, button: String, second: String? = null, onSecond: () -> Unit = {}, onClick: () -> Unit) {
        Column(Modifier.fillMaxSize().background(Bg).padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Text(title, style = HeadStyle)
            Text(body, Modifier.padding(top = 6.dp, bottom = 24.dp), style = BodyStyle.copy(color = Soft))
            BigButton(button, onClick)
            if (second != null) { Spacer(Modifier.height(8.dp)); BigButton(second, onSecond, quiet = true) }
        }
    }

    @Composable
    private fun ToastView(modifier: Modifier) {
        val t = toast
        LaunchedEffect(t) { if (t != null) { delay(if (t.action != null) 5000 else 3500); if (toast === t) toast = null } }
        AnimatedVisibility(t != null, modifier.padding(12.dp), enter = fadeIn(), exit = fadeOut()) {
            if (t != null) Row(
                Modifier.clip(CircleShape).background(Ink).padding(start = 18.dp, end = if (t.action == null) 18.dp else 6.dp).height(44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(t.text, Modifier.weight(1f, fill = false), style = BodyStyle.copy(color = Bg, fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp)), maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (t.action != null) Box(Modifier.clip(CircleShape).clickable { toast = null; t.run() }.height(44.dp).padding(horizontal = 14.dp), Alignment.Center) {
                    Text(t.action, style = BodyStyle.copy(color = Bg, fontWeight = FontWeight.Bold))
                }
            }
        }
    }

    private companion object { const val GUEST = "guest" }
}
