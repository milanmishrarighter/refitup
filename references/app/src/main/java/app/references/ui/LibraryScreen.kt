package app.references.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.references.Library
import app.references.Picture
import app.references.Ref
import app.references.Store

/** Your saves and collections. [board] is the open collection, or null for everything. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LibraryScreen(
    lib: Library,
    board: String?,
    onBoard: (String?) -> Unit,
    onOpen: (ids: List<String>, start: Int) -> Unit,
    onDelete: (Set<String>) -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onSync: () -> Unit,
    onSyncSettings: () -> Unit,
    syncing: Boolean,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by remember { mutableStateOf<String?>(null) }
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var sheet by remember { mutableStateOf<String?>(null) }
    val name = if (board == Library.UNSORTED) "Unsorted" else lib.boards.firstOrNull { it.id == board }?.name
    val shown = remember(lib, board, query) { lib.search(query ?: "", board) }
    val grid = remember(board) { LazyStaggeredGridState() }

    BackHandler {
        when {
            picked.isNotEmpty() -> picked = emptySet()
            query != null -> query = null
            board != null -> onBoard(null)
            else -> onBack()
        }
    }

    Column(modifier.fillMaxSize().background(Bg)) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = if (board == null && query == null || picked.isNotEmpty()) 20.dp else 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (picked.isNotEmpty()) {
                Text("${picked.size} selected", Modifier.weight(1f), style = HeadStyle)
                IconButton(Icons.Folder, "Add to collection", { sheet = "move" })
                IconButton(Icons.Trash, "Delete", { onDelete(picked); picked = emptySet() }, tint = Danger)
                IconButton(Icons.Close, "Clear selection", { picked = emptySet() })
            } else if (query != null) {
                IconButton(Icons.Back, "Close search", { query = null })
                Field(query!!, if (name == null) "Search your saves" else "Search $name", { query = it }, Modifier.weight(1f).padding(end = 12.dp), focus = true)
            } else {
                if (board != null) IconButton(Icons.Back, "All saves", { onBoard(null) })
                Text(name ?: "Saved", Modifier.weight(1f), style = if (board == null) TitleStyle else HeadStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (lib.refs.isNotEmpty()) IconButton(Icons.Search, "Search", { query = "" })
                if (shown.size > 1) IconButton(Icons.Shuffle, "Scroll through, shuffled", { onOpen(shown.map { it.id }.shuffled(), 0) })
                if (board == null) IconButton(Icons.Sync, "Sync to GitHub", onSync, Modifier.spinning(syncing))
                if (board != Library.UNSORTED) IconButton(Icons.More, "More", { sheet = "more" })
            }
        }
        LazyVerticalStaggeredGrid(
            StaggeredGridCells.Adaptive(140.dp),
            Modifier.fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalItemSpacing = 16.dp,
        ) {
            if (board == null && query.isNullOrBlank() && lib.refs.isNotEmpty()) {
                item(key = "boards", span = StaggeredGridItemSpan.FullLine) {
                    LazyRow(Modifier.bleed(16.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(lib.boards, key = { it.id }) { b -> BoardCard(b.name, lib.refs.filter { b.id in it.boards }) { onBoard(b.id) } }
                        val loose = lib.refs.filter { it.boards.isEmpty() }
                        if (lib.boards.isNotEmpty() && loose.isNotEmpty()) item(key = "unsorted") { BoardCard("Unsorted", loose) { onBoard(Library.UNSORTED) } }
                        item(key = "new") {
                            Column(Modifier.width(132.dp).clip(cardTop(18.dp)).clickable(role = Role.Button) { sheet = "new" }) {
                                Box(Modifier.fillMaxWidth().height(108.dp).border(1.dp, Line, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                                    Icon(Icons.Plus, null, tint = Soft)
                                }
                                Text("New collection", Modifier.padding(top = 8.dp), style = BodyStyle.copy(color = Soft))
                            }
                        }
                    }
                }
            }
            items(shown, key = { it.id }) { ref ->
                RefCard(
                    ref, lib.sourceOf(ref), selecting = picked.isNotEmpty(), selected = ref.id in picked,
                    onClick = {
                        if (picked.isEmpty()) onOpen(shown.map { it.id }, shown.indexOfFirst { it.id == ref.id })
                        else picked = if (ref.id in picked) picked - ref.id else picked + ref.id
                    },
                    onLongClick = { picked = picked + ref.id },
                )
            }
            if (shown.isEmpty()) item(key = "empty", span = StaggeredGridItemSpan.FullLine) {
                Column(Modifier.fillMaxWidth().padding(top = 120.dp, start = 24.dp, end = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    val (head, body) = when {
                        !query.isNullOrBlank() -> "No matches" to "Try a title, a note, a site or a collection."
                        board != null -> "Nothing here yet" to "Pick this collection when you save, or hold a save to add it."
                        else -> "Nothing saved yet" to "Tap the bookmark while you browse, or press and hold any picture."
                    }
                    Text(head, style = HeadStyle)
                    Text(body, Modifier.padding(top = 6.dp), style = BodyStyle.copy(color = Soft, textAlign = TextAlign.Center))
                }
            }
        }
    }

    val close = { sheet = null }
    when (sheet) {
        "new" -> NameSheet("New collection", "", "Create", close) { Store.addBoard(it); close() }
        "rename" -> NameSheet("Rename collection", name ?: "", "Done", close) { n ->
            Store.edit { l -> l.copy(boards = l.boards.map { if (it.id == board) it.copy(name = n) else it }) }; close()
        }
        "delete" -> ConfirmSheet("Delete $name?", "The saves in it stay in your library.", "Delete", close) { board?.let(Store::deleteBoard); close(); onBoard(null) }
        "move" -> BoardsSheet(lib, picked.size, close) { boards ->
            val ids = picked
            Store.edit { l -> l.copy(refs = l.refs.map { if (it.id in ids) it.copy(boards = it.boards + boards) else it }) }
            picked = emptySet(); close()
        }
        "more" -> Sheet(close) {
            if (board != null) {
                MenuRow(Icons.Edit, "Rename collection", { sheet = "rename" })
                MenuRow(Icons.Trash, "Delete collection", { sheet = "delete" }, color = Danger)
            } else {
                MenuRow(Icons.Plus, "New collection", { sheet = "new" })
                MenuRow(Icons.Sync, "GitHub sync settings", { close(); onSyncSettings() })
                MenuRow(Icons.Up, "Back up to a file", { close(); onBackup() })
                MenuRow(Icons.Down, "Restore from a backup", { close(); onRestore() })
            }
        }
    }
}

/** Rounded only where the picture is, so the text underneath isn't clipped. */
private fun cardTop(r: Dp) = RoundedCornerShape(topStart = r, topEnd = r)

/** Lets a scrolling row run to the edges of a padded list. */
private fun Modifier.bleed(side: Dp) = layout { measurable, constraints ->
    val extra = side.roundToPx() * 2
    val placed = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra))
    layout(constraints.maxWidth, placed.height) { placed.place(-side.roundToPx(), 0) }
}

@Composable
private fun Modifier.spinning(on: Boolean): Modifier {
    if (!on) return this
    val turn by rememberInfiniteTransition(label = "sync").animateFloat(0f, 360f, infiniteRepeatable(tween(1000, easing = LinearEasing)), label = "sync")
    return graphicsLayer { rotationZ = turn }
}

@Composable
private fun BoardCard(name: String, refs: List<Ref>, onClick: () -> Unit) {
    val covers = refs.mapNotNull { it.image }.take(3)
    Column(Modifier.width(132.dp).clip(cardTop(18.dp)).clickable(role = Role.Button, onClick = onClick)) {
        Row(Modifier.fillMaxWidth().height(108.dp).clip(RoundedCornerShape(18.dp)).background(Fill), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            covers.firstOrNull()?.let { PictureView(Picture.Stored(it), "", Modifier.weight(2f).fillMaxHeight()) }
            if (covers.size > 1) Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                covers.drop(1).forEach { PictureView(Picture.Stored(it), "", Modifier.weight(1f).fillMaxWidth()) }
            }
        }
        Text(name, Modifier.padding(top = 8.dp), style = BodyStyle.copy(fontWeight = FontWeight.Medium), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("${refs.size}", style = SmallStyle)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RefCard(ref: Ref, source: String, selecting: Boolean, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(cardTop(16.dp)).semantics { this.selected = selected }
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select"),
    ) {
        Box {
            val shape = RoundedCornerShape(16.dp)
            val edge = if (selected) Modifier.border(2.dp, Ink, shape) else Modifier
            if (ref.image != null) {
                PictureView(Picture.Stored(ref.image), "", Modifier.fillMaxWidth().aspectRatio(ref.ratio.coerceIn(0.5f, 2f)).clip(shape).background(Fill).then(edge))
            } else {
                Box(Modifier.fillMaxWidth().aspectRatio(1.4f).clip(shape).background(Fill).then(edge), contentAlignment = Alignment.Center) { Icon(Icons.Link, null, tint = Soft) }
            }
            if (selecting) Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).size(24.dp).clip(CircleShape).background(if (selected) Ink else Bg.copy(alpha = 0.6f)).border(1.5.dp, Ink, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (selected) Icon(Icons.Check, null, Modifier.size(14.dp), tint = Bg) }
        }
        Text(ref.title.ifBlank { source }, Modifier.padding(top = 8.dp), style = BodyStyle.copy(fontSize = SmallStyle.fontSize), maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (ref.title.isNotBlank()) Text(source, style = SmallStyle.copy(fontSize = SmallStyle.fontSize * 0.92f), maxLines = 1)
        Spacer(Modifier.height(2.dp))
    }
}
