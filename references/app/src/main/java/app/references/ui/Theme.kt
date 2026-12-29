package app.references.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0E0E10)
val Raised = Color(0xFF17171A)
val Fill = Color(0xFF232327)
val Line = Color(0xFF2A2A2F)
val Ink = Color(0xFFF4F4F5)
val Soft = Color(0xFFA1A1AA)
val Danger = Color(0xFFFF7A7A)

val TitleStyle = TextStyle(color = Ink, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp)
val HeadStyle = TextStyle(color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
val BodyStyle = TextStyle(color = Ink, fontSize = 15.sp, lineHeight = 21.sp)
val SmallStyle = TextStyle(color = Soft, fontSize = 13.sp, lineHeight = 17.sp)

@Composable
fun ReferencesTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(
        primary = Ink, onPrimary = Bg, background = Bg, onBackground = Ink, surface = Raised, onSurface = Ink,
        surfaceVariant = Fill, onSurfaceVariant = Soft, surfaceContainer = Raised, surfaceContainerLow = Raised,
        surfaceContainerHigh = Raised, surfaceContainerHighest = Fill, outline = Line, outlineVariant = Line,
        secondaryContainer = Fill, onSecondaryContainer = Ink, error = Danger,
    ),
    content = content,
)

@Composable
fun Pill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
) {
    Row(
        modifier
            .clip(CircleShape)
            .background(if (selected) Ink else Fill)
            .combinedClickable(role = Role.Tab, onClick = onClick, onLongClick = onLongClick)
            .heightIn(min = 40.dp)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = if (selected) Bg else Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        trailing?.invoke(this)
    }
}

@Composable
fun IconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink, fill: Color = Color.Transparent, enabled: Boolean = true, onLongClick: (() -> Unit)? = null) {
    Box(
        modifier.size(48.dp).clip(CircleShape).background(fill).combinedClickable(enabled = enabled, role = Role.Button, onClickLabel = label, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp), tint = if (enabled) tint else tint.copy(alpha = 0.35f)) }
}

@Composable
fun BigButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, quiet: Boolean = false, color: Color = if (quiet) Ink else Bg) {
    Box(
        modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (quiet) Fill else if (enabled) Ink else Ink.copy(alpha = 0.3f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 52.dp)
            .padding(PaddingValues(horizontal = 20.dp)),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
}

/** Line icons on a 24-unit grid. */
object Icons {
    private fun icon(vararg paths: String, filled: Boolean = false): ImageVector =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f).apply {
            paths.forEach {
                addPath(
                    addPathNodes(it), fill = if (filled) SolidColor(Color.White) else null, stroke = SolidColor(Color.White),
                    strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    private const val BOOKMARK = "M19 21l-7-4-7 4V5a2 2 0 0 1 2-2h10a2 2 0 0 1 2 2z"
    val Bookmark = icon(BOOKMARK)
    val Bookmarked = icon(BOOKMARK, filled = true)
    val Grid = icon("M4 3h5a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M15 3h5a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1z", "M4 17h5a1 1 0 0 1 1 1v2a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-2a1 1 0 0 1 1-1z", "M15 12h5a1 1 0 0 1 1 1v7a1 1 0 0 1-1 1h-5a1 1 0 0 1-1-1v-7a1 1 0 0 1 1-1z")
    val Plus = icon("M5 12h14", "M12 5v14")
    val Search = icon("M21 21l-4.3-4.3", "M19 11a8 8 0 1 1-16 0a8 8 0 0 1 16 0z")
    val More = icon("M5 11.4a.6 .6 0 1 0 .01 0z", "M12 11.4a.6 .6 0 1 0 .01 0z", "M19 11.4a.6 .6 0 1 0 .01 0z", filled = true)
    val Shuffle = icon("M2 18h1.4c1.3 0 2.5-.6 3.3-1.7l6.1-8.6c.7-1.1 2-1.7 3.3-1.7H22", "M18 2l4 4-4 4", "M2 6h1.9c1.5 0 2.9.9 3.6 2.2", "M22 18h-5.9c-1.3 0-2.6-.7-3.3-1.8l-.5-.8", "M18 14l4 4-4 4")
    val Close = icon("M18 6L6 18", "M6 6l12 12")
    val Back = icon("M19 12H5", "M12 19l-7-7 7-7")
    val Left = icon("M15 18l-6-6 6-6")
    val Right = icon("M9 18l6-6-6-6")
    val Share = icon("M4 12v8a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-8", "M16 6l-4-4-4 4", "M12 2v13")
    val Trash = icon("M3 6h18", "M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6", "M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2")
    val Edit = icon("M17 3a2.83 2.83 0 1 1 4 4L7.5 20.5 2 22l1.5-5.5z")
    val Open = icon("M15 3h6v6", "M10 14L21 3", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6")
    val Folder = icon("M20 20a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.7-.9L9.6 3.9A2 2 0 0 0 7.9 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2z")
    val Check = icon("M20 6L9 17l-5-5")
    val Home = icon("M3 10.5L12 3l9 7.5V20a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z", "M9 21v-8h6v8")
    val Sync = icon("M20 12a8 8 0 0 1-14.3 4.9", "M4 12a8 8 0 0 1 14.3-4.9", "M18.5 3v4.2h-4.2", "M5.5 21v-4.2h4.2")
    val Popular = icon("M8.5 14.5A2.5 2.5 0 0 0 11 12c0-1.38-.5-2-1-3-1.07-2.14-.22-4.05 2-6 .5 2.5 2 4.9 4 6.5 2 1.6 3 3.5 3 5.5a7 7 0 1 1-14 0c0-1.15.43-2.29 1-3a2.5 2.5 0 0 0 2.5 2.5z")
    val Top = icon("M5 3h14", "M18 13l-6-6-6 6", "M12 7v14")
    val Reload = icon("M21 12a9 9 0 1 1-2.6-6.4L21 8", "M21 3v5h-5")
    val Link = icon("M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7.1-7.1l-1.7 1.7", "M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7.1 7.1l1.7-1.7")
    val Moon = icon("M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z")
    val Pin = icon("M12 17v5", "M9 3h6l-1 7 4 4v2H6v-2l4-4z")
    val Down = icon("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M7 10l5 5 5-5", "M12 15V3")
    val Up = icon("M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4", "M17 8l-5-5-5 5", "M12 3v12")
}
