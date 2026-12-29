package app.references.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.references.Draft
import app.references.Library
import app.references.Picture
import app.references.Site
import app.references.Store
import app.references.Web
import app.references.hostOf
import app.references.newId
import app.references.typedUrl
import coil.compose.AsyncImage
import coil.request.ImageRequest

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Raised,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        scrimColor = Color.Black.copy(alpha = 0.6f),
    ) { Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 20.dp)) { content() } }
}

@Composable
fun Field(
    value: String, hint: String, onChange: (String) -> Unit, modifier: Modifier = Modifier,
    singleLine: Boolean = true, url: Boolean = false, focus: Boolean = false, onDone: (() -> Unit)? = null,
) {
    val requester = remember { FocusRequester() }
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().focusRequester(requester), textStyle = BodyStyle, singleLine = singleLine, maxLines = if (singleLine) 1 else 5,
        cursorBrush = SolidColor(Ink),
        keyboardOptions = KeyboardOptions(
            capitalization = if (url) KeyboardCapitalization.None else KeyboardCapitalization.Sentences,
            keyboardType = if (url) KeyboardType.Uri else KeyboardType.Text,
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

/** Save something new, or change a save. [draft] null means its details are still loading. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SaveSheet(lib: Library, draft: Draft?, busy: Boolean = false, onDismiss: () -> Unit, onDelete: (() -> Unit)? = null, onSave: (Draft) -> Unit) = Sheet(onDismiss) {
    if (draft == null) {
        Text("Getting the page…", Modifier.padding(vertical = 40.dp), style = BodyStyle.copy(color = Soft))
        return@Sheet
    }
    var title by remember(draft) { mutableStateOf(draft.title) }
    var note by remember(draft) { mutableStateOf(draft.note) }
    var picked by remember(draft) { mutableStateOf(draft.picked) }
    var boards by remember(draft) { mutableStateOf(draft.boards) }
    var naming by remember { mutableStateOf<String?>(null) }
    fun addBoard() {
        naming?.takeIf { it.isNotBlank() }?.let { boards = boards + Store.addBoard(it) }
        naming = null
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (draft.editing == null) "Save" else "Edit save", Modifier.weight(1f), style = HeadStyle)
        if (draft.url.isNotEmpty()) Text(hostOf(draft.url), style = SmallStyle, maxLines = 1)
    }
    if (draft.images.isNotEmpty()) {
        Spacer(Modifier.height(14.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(draft.images) { i, p ->
                val on = i == picked
                PictureView(
                    p, draft.url,
                    Modifier.size(104.dp, 128.dp).clip(RoundedCornerShape(14.dp)).background(Fill)
                        .then(if (on) Modifier.border(2.dp, Ink, RoundedCornerShape(14.dp)) else Modifier)
                        .clickable(onClickLabel = "Use this picture", role = Role.RadioButton) { picked = i },
                )
            }
        }
    }
    Spacer(Modifier.height(14.dp))
    Field(title, "Title", { title = it })
    Spacer(Modifier.height(8.dp))
    Field(note, "Note (optional)", { note = it }, singleLine = false)
    Spacer(Modifier.height(18.dp))
    Text("Collections", style = SmallStyle)
    Spacer(Modifier.height(8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lib.boards.forEach { b -> Pill(b.name, b.id in boards, { boards = if (b.id in boards) boards - b.id else boards + b.id }) }
        if (naming == null) Pill("+ New", false, { naming = "" })
    }
    naming?.let { n ->
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Field(n, "Collection name", { naming = it }, Modifier.weight(1f), focus = true, onDone = ::addBoard)
            IconButton(Icons.Check, "Add collection", ::addBoard)
        }
    }
    Spacer(Modifier.height(20.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (onDelete != null) BigButton("Delete", onDelete, quiet = true, color = Danger)
        BigButton(if (busy) "Saving…" else if (draft.editing == null) "Save" else "Done", {
            val typed = naming?.takeIf { it.isNotBlank() }?.let(Store::addBoard) // a name typed but not confirmed still counts
            onSave(draft.copy(title = title, note = note, picked = picked, boards = if (typed != null) boards + typed else boards))
        }, Modifier.weight(1f), enabled = !busy)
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
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BoardsSheet(lib: Library, count: Int, onDismiss: () -> Unit, onSave: (Set<String>) -> Unit) = Sheet(onDismiss) {
    var boards by remember { mutableStateOf(emptySet<String>()) }
    var naming by remember { mutableStateOf("") }
    Text("Add $count to…", style = HeadStyle)
    Spacer(Modifier.height(14.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        lib.boards.forEach { b -> Pill(b.name, b.id in boards, { boards = if (b.id in boards) boards - b.id else boards + b.id }) }
    }
    Spacer(Modifier.height(if (lib.boards.isEmpty()) 0.dp else 12.dp))
    Field(naming, "New collection", { naming = it })
    Spacer(Modifier.height(20.dp))
    BigButton("Add", {
        onSave(if (naming.isBlank()) boards else boards + Store.addBoard(naming))
    }, Modifier.fillMaxWidth(), enabled = boards.isNotEmpty() || naming.isNotBlank())
}
