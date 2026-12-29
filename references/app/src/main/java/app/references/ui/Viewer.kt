package app.references.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.references.Library
import app.references.Picture
import app.references.Ref

/** Full-screen, swipe up for the next one: a feed made only of things you chose. */
@Composable
fun Viewer(
    lib: Library, ids: List<String>, start: Int,
    onVisit: (Ref) -> Unit, onEdit: (Ref) -> Unit, onShare: (Ref) -> Unit, onDelete: (Ref) -> Unit, onClose: () -> Unit,
) {
    val byId = remember(lib.refs) { lib.refs.associateBy { it.id } }
    val refs = remember(ids, byId) { ids.mapNotNull(byId::get) }
    LaunchedEffect(refs.isEmpty()) { if (refs.isEmpty()) onClose() }
    if (refs.isEmpty()) return
    val pager = rememberPagerState(start.coerceIn(0, refs.lastIndex)) { refs.size }
    var bars by remember { mutableStateOf(true) }
    var zoomed by remember { mutableStateOf(false) }
    val names = remember(lib.boards) { lib.boards.associate { it.id to it.name } }
    BackHandler(onBack = onClose)

    Box(Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } }) {
        VerticalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !zoomed, key = { refs[it].id }) { page ->
            val ref = refs[page]
            val current = page == pager.currentPage
            if (ref.image != null) Zoomable(current, { if (current) zoomed = it }, { bars = !bars }) { PictureView(Picture.Stored(ref.image), "", Modifier.fillMaxSize(), ContentScale.Fit) }
            else Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { bars = !bars } }, contentAlignment = Alignment.Center) { Icon(Icons.Link, null, Modifier.size(40.dp), tint = Soft) }
        }
        val ref = refs[pager.currentPage.coerceIn(0, refs.lastIndex)]
        AnimatedVisibility(bars && !zoomed, Modifier.align(Alignment.TopStart), enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent))).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(Icons.Close, "Close", onClose)
                Spacer(Modifier.weight(1f))
                Text("${pager.currentPage + 1} of ${refs.size}", Modifier.padding(end = 16.dp), style = SmallStyle)
            }
        }
        AnimatedVisibility(bars && !zoomed, Modifier.align(Alignment.BottomStart), enter = fadeIn(), exit = fadeOut()) {
            Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f)))).navigationBarsPadding().padding(top = 48.dp)) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    if (ref.title.isNotBlank()) Text(ref.title, style = HeadStyle, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text((listOf(lib.sourceOf(ref)) + ref.boards.mapNotNull(names::get)).joinToString("  ·  "), Modifier.padding(top = 4.dp), style = SmallStyle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (ref.note.isNotBlank()) Text(ref.note, Modifier.padding(top = 8.dp), style = BodyStyle, maxLines = 4, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (ref.url.isNotEmpty()) BigButton("Open page", { onVisit(ref) }, quiet = true)
                    Spacer(Modifier.weight(1f))
                    IconButton(Icons.Edit, "Edit", { onEdit(ref) })
                    IconButton(Icons.Share, "Share", { onShare(ref) })
                    IconButton(Icons.Trash, "Delete", { onDelete(ref) })
                }
            }
        }
    }
}

/** Pinch or double-tap to look closer. Panning only takes over once zoomed, so swiping still turns the page. */
@Composable
private fun Zoomable(active: Boolean, onZoom: (Boolean) -> Unit, onTap: () -> Unit, content: @Composable () -> Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    fun set(s: Float, o: Offset) {
        scale = s.coerceIn(1f, 6f)
        val x = size.width * (scale - 1) / 2
        val y = size.height * (scale - 1) / 2
        offset = Offset(o.x.coerceIn(-x, x), o.y.coerceIn(-y, y))
        onZoom(scale > 1.01f)
    }
    LaunchedEffect(active) { if (!active) { scale = 1f; offset = Offset.Zero } }
    val state = rememberTransformableState { zoom, pan, _ -> set(scale * zoom, offset + pan) }
    Box(
        Modifier.fillMaxSize().onSizeChanged { size = it }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = { p -> if (scale > 1.01f) set(1f, Offset.Zero) else set(2.5f, Offset(size.width / 2f - p.x, size.height / 2f - p.y) * 1.5f) },
                )
            }
            .transformable(state, canPan = { scale > 1.01f })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
    ) { content() }
}
