package app.carlauncher

import android.graphics.Typeface
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// One dp is one pixel of the 2000 px wide design: MainActivity sets the density that way.
val Ink = Color(0xFFF3F3F5)
val Dim = Color(0xFFB4B7C0)
val Night = Color(0xFF08090B)
val CardFill = Color(0xFF15161A)
val Tile = Color(0xFF212329)
val Digits = FontFamily(Typeface.create("sans-serif-condensed", Typeface.BOLD))

@Composable
fun Txt(text: String, size: Int, color: Color = Ink, modifier: Modifier = Modifier, bold: Boolean = false) =
    BasicText(
        text, modifier,
        style = TextStyle(color = color, fontSize = size.sp, lineHeight = (size * 1.4f).sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal),
        maxLines = 1, overflow = TextOverflow.Ellipsis,
    )

@Composable
fun Glyph(icon: ImageVector, label: String?, size: Int, tint: Color = Ink) =
    Image(icon, label, Modifier.size(size.dp), colorFilter = ColorFilter.tint(tint))

fun Modifier.card(radius: Int = 40, fill: Color = CardFill) = clip(RoundedCornerShape(radius.dp)).background(fill)

/** Tap with a visible pressed state; glances need the feedback more than an animation. */
@Composable
fun Modifier.tap(radius: Int = 24, label: String? = null, onLong: (() -> Unit)? = null, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    return this.clip(RoundedCornerShape(radius.dp))
        .background(if (pressed) Color(0x24FFFFFF) else Color.Transparent)
        .combinedClickable(source, null, onClickLabel = label, role = Role.Button, onLongClick = onLong, onClick = onClick)
}

/** Something here waits for the user. */
@Composable
fun Dot(modifier: Modifier = Modifier) = Box(modifier.size(18.dp).background(Color(0xFFFFB03A), CircleShape))

@Composable
fun Pill(text: String, fill: Color = Tile, ink: Color = Ink, onClick: () -> Unit) =
    Box(Modifier.height(96.dp).clip(RoundedCornerShape(24.dp)).background(fill).tap(onClick = onClick).padding(horizontal = 36.dp), Alignment.Center) {
        Txt(text, 30, ink, bold = true)
    }

/** The app's own icon, or a plus when there is no app behind the button. */
@Composable
private fun AppIcon(app: AppEntry?, size: Int) {
    val shape = Modifier.size(size.dp).clip(RoundedCornerShape((size * .27f).dp))
    if (app?.icon != null) Image(app.icon, null, shape)
    else Box(shape.background(Tile), Alignment.Center) { Glyph(Icons.Add, null, size * 9 / 16) }
}

@Composable
private fun Tile(label: String, modifier: Modifier, onLong: (() -> Unit)?, onClick: () -> Unit, picture: @Composable () -> Unit) =
    Column(modifier.tap(32, label, onLong, onClick), Arrangement.spacedBy(12.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
        picture()
        Txt(label, 32)
    }

@Composable
fun AppTile(app: AppEntry, onClick: () -> Unit) = Tile(app.label, Modifier.height(230.dp), null, onClick) { AppIcon(app, 128) }

/** A button in the bottom bar: one family of line icons, except for an [app] the user put there. */
@Composable
fun BarTile(label: String, glyph: ImageVector, app: AppEntry?, modifier: Modifier, fill: Color = CardFill, onLong: (() -> Unit)? = null, onClick: () -> Unit) =
    Tile(label, modifier.card(32, fill), onLong, onClick) { if (app != null) AppIcon(app, 72) else Glyph(glyph, null, 72) }

/** A line with round ends, in the accent as far as [part] of its length says, from 0 to 1. */
@Composable
fun Line(part: () -> Float, accent: Accent, modifier: Modifier) = Canvas(modifier) {
    val round = CornerRadius(size.height / 2)
    drawRoundRect(Color(0xFF2C2F37), cornerRadius = round)
    if (part() > 0) drawRoundRect(accent.color, size = size.copy(width = (size.width * part()).coerceAtLeast(size.height)), cornerRadius = round)
}
