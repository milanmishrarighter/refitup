package app.references.ui

import android.text.format.DateUtils
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.references.Board
import app.references.Draft
import app.references.Library
import app.references.Picture
import app.references.Site
import app.references.Store
import app.references.Sync
import app.references.Web
import app.references.hostOf
import app.references.newId
import app.references.typedUrl
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        scrimColor = Color.Black.copy(alpha = 0.6f),
    ) { if (scroll) Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) { content() } else content() }
}

@Composable
fun Field(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    singleLine: Boolean = true, url: Boolean = false, focus: Boolean = false, secret: Boolean = false, onDone: (() -> Unit)? = null,
) {
    val requester = remember { FocusRequester() }
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().focusRequester(requester), textStyle = BodyStyle, singleLine = singleLine, maxLines = if (singleLine) 1 else 5,
        cursorBrush = SolidColor(Ink),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (url) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            keyboardType = if (secret) KeyboardType.Password else if (url) KeyboardType.Uri else KeyboardType.Text,
            imeAction = if (singleLine) ImeAction.Done else ImeAction.Default,
        ),
        keyboardActions = KeyboardActions(onDone = { if (onDone != null) onDone() else defaultKeyboardAction(ImeAction.Done) }),
        decorationBox = { inner ->
            Box(Modifier.clip(RoundedCornerShape(14.dp)).background(Fill).padding(horizontal = 16.dp, vertical = 14.dp)) {
                if (value.isEmpty()) Text(hint, style = BodyStyle.copy(color = Soft))
                inner()
            }
        },
    )
    if (focus) LaunchedEffect(Unit) { runCatching { requester.requestFocus() } }
}

@Composable
fun PictureView(picture: Picture, page: String, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    val context = LocalContext.current
    val request = remember(picture) {
        ImageRequest.Builder(context).crossfade(true).apply {
            when (picture) {
                is Picture.Local -> data(picture.file)
                is Picture.Stored -> data(Store.imageFile(picture.name))
                is Picture.Remote -> data(picture.url).addHeader("User-Agent", Web.userAgent(context)).apply { if (page.isNotEmpty()) addHeader("Referer", page) }
            }
        }.build()
    }
    AsyncImage(request, null, modifier, contentScale = scale)
}

/**
 * Save something new, or change a save. While [loading], the link's preview is still on its way; you can already
 * write a note and pick collections, and Save waits for it a moment.
 */
@Composable
fun SaveSheet(
    lib: Library, draft: Draft, busy: Boolean = false, loading: Boolean = false,
    onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (Draft) -> Unit,
) = Sheet(onDismiss, scroll = false) {
    // Null until you change it, so a preview that arrives late fills in only what you haven't touched.
    var title by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf<Int?>(null) }
    var chosen by remember { mutableStateOf<Set<String>?>(null) }
    var find by remember { mutableStateOf("") }
    var waiting by remember { mutableStateOf(false) }
    val boards = chosen ?: draft.boards
    val cover = picked ?: draft.picked

    LaunchedEffect(waiting, loading) {
        if (!waiting) return@LaunchedEffect
        if (loading) delay(8000)
        // A new name typed but not confirmed still counts.
        val typed = find.takeIf { it.isNotBlank() && boardsLike(lib, it).isEmpty() }?.let(Store::addBoard)
        onSave(draft.copy(title = title ?: draft.title, note = note ?: draft.note, picked = cover, boards = boards + setOfNotNull(typed)))
    }

    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        Text(if (draft.editing == null) "Save to References" else "Edit save", style = HeadStyle)
        Spacer(Modifier.height(14.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Fill)) {
            draft.images.getOrNull(cover)?.let { PictureView(it, draft.url, Modifier.fillMaxWidth().height(180.dp).background(Line)) }
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (draft.url.isEmpty()) "Picture" else if (loading) "${hostOf(draft.url)}  ·  getting the preview…" else hostOf(draft.url), style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                BasicTextField(
                    title ?: draft.title, { title = it }, Modifier.fillMaxWidth(), textStyle = BodyStyle.copy(fontWeight = FontWeight.SemiBold), maxLines = 3, cursorBrush = SolidColor(Ink),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    decorationBox = { inner -> Box { if ((title ?: draft.title).isEmpty()) Text("Title", style = BodyStyle.copy(color = Soft)); inner() } },
                )
                val under = draft.about.ifBlank { if (draft.title.isBlank()) draft.url else "" }
                if (under.isNotBlank()) Text(under, style = SmallStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (draft.images.size > 1) {
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(draft.images) { i, p ->
                    PictureView(
                        p, draft.url,
                        Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(Fill)
                            .then(if (i == cover) Modifier.border(2.dp, Ink, RoundedCornerShape(12.dp)) else Modifier)
                            .clickable(onClickLabel = "Use this picture", role = Role.RadioButton) { picked = i },
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Field(note ?: draft.note, "Note (optional)", { note = it }, singleLine = false)
        Spacer(Modifier.height(18.dp))
        BoardPicker(lib, boards, { chosen = it }, find) { find = it }
        Spacer(Modifier.height(16.dp))
    }
    Row(Modifier.padding(horizontal = 20.dp).padding(top = 4.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onDelete != null) BigButton("Delete", onDelete, quiet = true, color = Danger) else BigButton("Cancel", onDismiss, quiet = true)
        val saving = busy || waiting
        BigButton(if (saving) "Saving…" else if (draft.editing == null) "Save" else "Done", { waiting = true }, Modifier.weight(1f), enabled = !saving)
    }
}

/** Collections whose name contains [text]; the ones you used last come first. */
private fun boardsLike(lib: Library, text: String): List<Board> {
    val lastUsed = lib.boards.associate { b -> b.id to lib.refs.indexOfFirst { b.id in it.boards }.let { if (it < 0) Int.MAX_VALUE else it } }
    return lib.boards.filter { it.name.contains(text.trim(), ignoreCase = true) }.sortedBy { lastUsed[it.id] }
}

/** One box to search your collections or make a new one. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun BoardPicker(lib: Library, chosen: Set<String>, onChange: (Set<String>) -> Unit, find: String, onFind: (String) -> Unit) {
    val name = find.trim()
    val matches = boardsLike(lib, name)
    val exact = matches.firstOrNull { it.name.equals(name, ignoreCase = true) }
    val shown = if (name.isEmpty()) matches.filter { it.id in chosen } + matches.filter { it.id !in chosen }.take(12) else matches
    fun add(id: String) { onChange(chosen + id); onFind("") }
    // Keep pills where they are while you tap them.
    val order = remember(name, lib.boards) { shown }
    // With the keyboard open there's little room: keep the results in sight, not only the box.
    val inView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(focused, name) { if (focused) { delay(300); inView.bringIntoView() } }
    Column(Modifier.bringIntoViewRequester(inView)) {
        Text("Collections", style = SmallStyle)
        Spacer(Modifier.height(8.dp))
        Field(find, if (lib.boards.isEmpty()) "Name a collection" else "Search or make a new one", onFind, Modifier.onFocusChanged { focused = it.isFocused }, onDone = {
            if (name.isNotEmpty()) add((exact ?: matches.singleOrNull())?.id ?: Store.addBoard(name))
        })
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            order.forEach { b -> Pill(b.name, b.id in chosen, { if (b.id in chosen) onChange(chosen - b.id) else if (name.isEmpty()) onChange(chosen + b.id) else add(b.id) }) }
            if (name.isNotEmpty() && exact == null) Pill("+ Make “$name”", false, { add(Store.addBoard(name)) })
            if (matches.size > shown.size) Text("${matches.size - shown.size} more, search to find them", Modifier.padding(vertical = 11.dp), style = SmallStyle)
        }
    }
}

@Composable
fun MenuRow(icon: ImageVector, text: String, onClick: () -> Unit, color: Color = Ink, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp), tint = color)
        Spacer(Modifier.width(16.dp))
        Text(text, Modifier.weight(1f), style = BodyStyle.copy(color = color))
        trailing()
    }
}

/** Add a site, or change one's name and address. */
@Composable
fun SiteSheet(site: Site?, onDismiss: () -> Unit, onSave: (Site) -> Unit) = Sheet(onDismiss) {
    var url by remember { mutableStateOf(site?.url ?: "") }
    var name by remember { mutableStateOf(site?.name ?: "") }
    val address = typedUrl(url)
    val guess = address?.let { hostOf(it).substringBeforeLast('.').substringAfterLast('.').replaceFirstChar(Char::uppercase) } ?: ""
    val save = { if (address != null) onSave((site ?: Site(newId(), "", "")).copy(name = name.trim().ifEmpty { guess }, url = address)) }
    Text(if (site == null) "Add a site" else "Edit site", style = HeadStyle)
    Spacer(Modifier.height(14.dp))
    Field(url, "Address, like are.na", { url = it }, url = true, focus = site == null, onDone = save)
    Spacer(Modifier.height(8.dp))
    Field(name, guess.ifEmpty { "Name" }, { name = it }, onDone = save)
    Spacer(Modifier.height(20.dp))
    BigButton(if (site == null) "Add to panel" else "Done", save, Modifier.fillMaxWidth(), enabled = address != null)
}

data class SiteActions(
    val home: () -> Unit, val reload: () -> Unit, val copy: () -> Unit, val share: () -> Unit, val external: () -> Unit,
    val darken: (Boolean) -> Unit, val resetPages: () -> Unit, val move: (Int) -> Unit, val edit: () -> Unit, val remove: () -> Unit, val pin: () -> Unit,
)

@Composable
fun SiteMenu(site: Site, pinned: Boolean, open: Boolean, first: Boolean, last: Boolean, onDismiss: () -> Unit, a: SiteActions) = Sheet(onDismiss) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(site.name, Modifier.weight(1f), style = HeadStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (pinned) {
            IconButton(Icons.Left, "Move left", { a.move(-1) }, enabled = !first)
            IconButton(Icons.Right, "Move right", { a.move(1) }, enabled = !last)
        }
    }
    Spacer(Modifier.height(6.dp))
    if (!pinned) MenuRow(Icons.Pin, "Keep in the panel", a.pin)
    MenuRow(Icons.Home, "Home page", a.home)
    if (open) {
        MenuRow(Icons.Reload, "Reload", a.reload)
        MenuRow(Icons.Link, "Copy link", a.copy)
        MenuRow(Icons.Share, "Share", a.share)
        MenuRow(Icons.Open, "Open in your browser", a.external)
    }
    MenuRow(Icons.Moon, "Darken this site", { a.darken(!site.darken) }) { Switch(site.darken, a.darken) }
    if (site.popular != null || site.search != null) MenuRow(Icons.Popular, "Reset popular and search pages", a.resetPages)
    if (pinned) {
        MenuRow(Icons.Edit, "Edit name and address", a.edit)
        MenuRow(Icons.Trash, "Remove from panel", a.remove, color = Danger)
    }
}

@Composable
fun SearchSheet(site: String, last: String, onDismiss: () -> Unit, onSearch: (String) -> Unit) = Sheet(onDismiss) {
    var words by remember { mutableStateOf(last) }
    val go = { if (words.isNotBlank()) onSearch(words.trim()) }
    Text("Search $site", style = HeadStyle)
    Spacer(Modifier.height(14.dp))
    Field(words, "Castles, neon, serif type…", { words = it }, focus = true, onDone = go)
    Spacer(Modifier.height(20.dp))
    BigButton("Search", go, Modifier.fillMaxWidth(), enabled = words.isNotBlank())
}

@Composable
fun NameSheet(title: String, initial: String, button: String, onDismiss: () -> Unit, onSave: (String) -> Unit) = Sheet(onDismiss) {
    var name by remember { mutableStateOf(initial) }
    val save = { if (name.isNotBlank()) onSave(name.trim()) }
    Text(title, style = HeadStyle)
    Spacer(Modifier.height(14.dp))
    Field(name, "Name", { name = it }, focus = true, onDone = save)
    Spacer(Modifier.height(20.dp))
    BigButton(button, save, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
}

@Composable
fun ConfirmSheet(title: String, body: String, button: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = Sheet(onDismiss) {
    Text(title, style = HeadStyle)
    Spacer(Modifier.height(8.dp))
    Text(body, style = BodyStyle.copy(color = Soft))
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("Cancel", onDismiss, Modifier.weight(1f), quiet = true)
        BigButton(button, onConfirm, Modifier.weight(1f), quiet = true, color = Danger)
    }
}

/** Put several saves into collections at once. */
@Composable
fun BoardsSheet(lib: Library, count: Int, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) = Sheet(onDismiss) {
    var boards by remember { mutableStateOf(emptySet<String>()) }
    var find by remember { mutableStateOf("") }
    Text("Add $count to…", style = HeadStyle)
    Spacer(Modifier.height(14.dp))
    BoardPicker(lib, boards, { boards = it }, find) { find = it }
    Spacer(Modifier.height(20.dp))
    val typed = find.isNotBlank() && boardsLike(lib, find).isEmpty()
    BigButton("Add", { onSave(boards + setOfNotNull(if (typed) Store.addBoard(find) else null)) }, Modifier.fillMaxWidth(), enabled = boards.isNotEmpty() || typed)
}

/** Connect a private GitHub repo, once. */
@Composable
fun SyncSheet(onDismiss: () -> Unit, onOpen: (String) -> Unit, onDisconnect: () -> Unit, onSynced: (Sync.Outcome) -> Unit) = Sheet(onDismiss) {
    val connected = remember { Sync.ready }
    var repo by remember { mutableStateOf(Sync.repo) }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val address = repo.trim().removePrefix("https://").removePrefix("github.com/").removeSuffix("/").removeSuffix(".git")

    Text("Sync to GitHub", style = HeadStyle)
    Spacer(Modifier.height(8.dp))
    Text("Keeps your links, notes and collection names in a text file in a private repo you own. Pictures stay on this phone.", style = BodyStyle.copy(color = Soft))
    if (connected && Sync.last > 0) Text("Last synced " + DateUtils.getRelativeTimeSpanString(Sync.last, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS), Modifier.padding(top = 8.dp), style = SmallStyle)
    Spacer(Modifier.height(12.dp))
    if (!connected) {
        MenuRow(Icons.Open, "1. Make a private repo", { onOpen("https://github.com/new?name=references-data&visibility=private") })
        MenuRow(Icons.Open, "2. Make a token", { onOpen("https://github.com/settings/personal-access-tokens/new?name=References+app&contents=write") })
        Text("On the token page choose “Only select repositories” and pick that repo. Contents needs “Read and write”.", Modifier.padding(start = 36.dp, bottom = 14.dp), style = SmallStyle)
    }
    Field(repo, "Repo, like you/references-data", { repo = it }, url = true)
    Spacer(Modifier.height(8.dp))
    Field(token, if (connected) "Token saved. Paste a new one to replace it" else "Token, starts with github_pat_", { token = it }, url = true, secret = true)
    problem?.let { Text(it, Modifier.padding(top = 12.dp), style = BodyStyle.copy(color = Danger)) }
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (connected) BigButton("Disconnect", onDisconnect, quiet = true, color = Danger, enabled = !busy)
        BigButton(if (busy) "Syncing…" else if (connected) "Save and sync" else "Connect", {
            if (!Regex("[\\w.-]+/[\\w.-]+").matches(address)) { problem = "The repo should look like you/references-data"; return@BigButton }
            busy = true
            problem = null
            scope.launch {
                Sync.connect(address, token.trim())
                runCatching { Sync.now() }.onSuccess(onSynced).onFailure {
                    if (it is CancellationException) throw it
                    if (!connected) Sync.disconnect() // a first try that failed isn't a connection
                    problem = Sync.explain(it)
                }
                busy = false
            }
        }, Modifier.weight(1f), enabled = !busy && address.isNotEmpty() && (connected || token.isNotBlank()))
    }
}
