package app.palmwright.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Text(text: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = colors.text, lines: Int = Int.MAX_VALUE, align: TextAlign = TextAlign.Unspecified) =
    BasicText(text, modifier, style.copy(color = color, textAlign = align), maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Text(text: AnnotatedString, modifier: Modifier = Modifier, style: TextStyle = Type.body, color: Color = colors.text, lines: Int = Int.MAX_VALUE) =
    BasicText(text, modifier, style.copy(color = color), maxLines = lines, overflow = TextOverflow.Ellipsis)

@Composable
fun Icon(icon: ImageVector, size: Dp = 20.dp, color: Color = colors.text, modifier: Modifier = Modifier) {
    val painter = rememberVectorPainter(icon)
    Canvas(modifier.size(size)) { with(painter) { draw(this@Canvas.size, colorFilter = ColorFilter.tint(color)) } }
}

/** A touch that answers at once: the thing gets a little smaller and a little darker. */
fun Modifier.tap(shape: Shape = RoundedCornerShape(12.dp), enabled: Boolean = true, back: Color = Color.Transparent, scale: Float = 0.985f, role: Role = Role.Button, label: String? = null, onLong: (() -> Unit)? = null, onTap: () -> Unit) = composed {
    val touch = remember { MutableInteractionSource() }
    val pressed by touch.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) scale else 1f, spring(stiffness = Spring.StiffnessMediumLow), label = "tap")
    val c = colors
    val fill by animateColorAsState(if (pressed) (if (back == Color.Transparent) c.pressed.copy(alpha = 0.7f) else back.copy(alpha = back.alpha * 0.82f)) else back, tween(if (pressed) 40 else 220), label = "fill")
    val haptic = LocalHapticFeedback.current
    graphicsLayer { scaleX = size; scaleY = size }.clip(shape).background(fill).then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier).combinedClickable(
        touch, null, enabled, role = role, onLongClick = onLong?.let { { haptic.performHapticFeedback(HapticFeedbackType.LongPress); it() } }, onClick = onTap,
    )
}

@Composable
fun IconButton(icon: ImageVector, label: String, modifier: Modifier = Modifier, color: Color = colors.text, size: Dp = 21.dp, box: Dp = 42.dp, enabled: Boolean = true, onTap: () -> Unit) =
    Box(modifier.size(box).tap(CircleShape, enabled, scale = 0.9f, label = label, onTap = onTap).graphicsLayer { alpha = if (enabled) 1f else 0.35f }, Alignment.Center) { Icon(icon, size, color) }

enum class Tone { Main, Plain, Bad }

@Composable
fun Button(text: String, modifier: Modifier = Modifier, tone: Tone = Tone.Main, icon: ImageVector? = null, enabled: Boolean = true, small: Boolean = false, onTap: () -> Unit) {
    val c = colors
    val (back, front) = when (tone) { Tone.Main -> c.action to c.onAction; Tone.Plain -> c.raised to c.text; Tone.Bad -> c.badBack to c.bad }
    Row(
        modifier.height(if (small) 36.dp else 46.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f }.tap(RoundedCornerShape(if (small) 11.dp else 14.dp), enabled, back, 0.97f, onTap = onTap).padding(horizontal = if (small) 13.dp else 18.dp),
        Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Icon(icon, if (small) 15.dp else 17.dp, front)
        Text(text, style = if (small) Type.label else Type.item, color = front, lines = 1)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, back: Color = colors.card, edge: Color = colors.line, shape: Shape = RoundedCornerShape(18.dp), content: @Composable ColumnScope.() -> Unit) =
    Column(modifier.clip(shape).background(back).border(1.dp, edge, shape), content = content)

@Composable
fun Line(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(colors.line))

@Composable
fun Toggle(on: Boolean, modifier: Modifier = Modifier) {
    val c = colors
    val at by animateFloatAsState(if (on) 1f else 0f, spring(0.75f, Spring.StiffnessMedium), label = "toggle")
    val back by animateColorAsState(if (on) c.accent else c.edge, label = "track")
    Box(modifier.size(46.dp, 28.dp).clip(CircleShape).background(back).padding(3.dp)) { Box(Modifier.offset(x = 18.dp * at).size(22.dp).clip(CircleShape).background(Color.White)) }
}

@Composable
fun Dot(color: Color, size: Dp = 7.dp, beats: Boolean = false, modifier: Modifier = Modifier) {
    if (!beats) return Box(modifier.size(size).clip(CircleShape).background(color))
    val turn = rememberInfiniteTransition(label = "dot")
    val beat by turn.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "beat")
    Canvas(modifier.size(size)) {
        drawCircle(color.copy(alpha = 0.45f * (1 - beat)), this.size.minDimension / 2 * (1 + 1.3f * beat))
        drawCircle(color)
    }
}

@Composable
fun Spinner(size: Dp = 15.dp, color: Color = colors.soft) {
    val turn = rememberInfiniteTransition(label = "spinner")
    val angle by turn.animateFloat(0f, 360f, infiniteRepeatable(tween(850, easing = LinearEasing)), label = "angle")
    Canvas(Modifier.size(size).graphicsLayer { rotationZ = angle }) {
        val w = 1.9.dp.toPx()
        drawCircle(color.copy(alpha = 0.2f), (this.size.minDimension - w) / 2, style = Stroke(w))
        drawArc(color, 0f, 95f, false, Offset(w / 2, w / 2), androidx.compose.ui.geometry.Size(this.size.width - w, this.size.height - w), style = Stroke(w, cap = StrokeCap.Round))
    }
}

/** A light that runs over a text while something happens. */
fun Modifier.shimmer(on: Boolean = true) = if (!on) this else composed {
    val turn = rememberInfiniteTransition(label = "shimmer")
    val at by turn.animateFloat(-0.4f, 1.4f, infiniteRepeatable(tween(1700, easing = LinearEasing), RepeatMode.Restart), label = "at")
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val x = size.width.coerceAtLeast(260f) * at
        drawRect(Brush.horizontalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.5f to Color.Black, 1f to Color.Black.copy(alpha = 0.45f), startX = x - 150f, endX = x + 150f), blendMode = BlendMode.DstIn)
    }
}

@Composable
fun Input(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, single: Boolean = true, back: Color = colors.raised, icon: ImageVector? = null, keyboard: KeyboardOptions = KeyboardOptions.Default) {
    val c = colors
    BasicTextField(value, onChange, modifier.fillMaxWidth(), textStyle = style.copy(color = c.text), singleLine = single, cursorBrush = SolidColor(c.accent), keyboardOptions = keyboard) { field ->
        Row(Modifier.clip(RoundedCornerShape(14.dp)).background(back).padding(horizontal = 14.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            if (icon != null) Icon(icon, 18.dp, c.faint)
            Box(Modifier.weight(1f)) { if (value.isEmpty()) Text(hint, style = style, color = c.faint, lines = 1); field() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Sheet(onClose: () -> Unit, title: String? = null, full: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val c = colors
    ModalBottomSheet(
        onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = full), containerColor = if (c.dark) Color(0xFF121213) else c.screen, contentColor = c.text,
        shape = RoundedCornerShape(topStart = 26.dp, topEnd = 26.dp), scrimColor = Color.Black.copy(alpha = 0.5f), sheetMaxWidth = 640.dp,
        dragHandle = { Box(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp), Alignment.Center) { Box(Modifier.size(34.dp, 4.dp).clip(CircleShape).background(c.edge)) } },
    ) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 10.dp)) {
            if (title != null) Text(title, Modifier.padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 10.dp), Type.title)
            content()
        }
    }
}

@Composable
fun Menu(open: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val c = colors
    DropdownMenu(open, onClose, shape = RoundedCornerShape(18.dp), containerColor = if (c.dark) Color(0xFF1B1C1D) else c.card, shadowElevation = 14.dp, border = androidx.compose.foundation.BorderStroke(1.dp, c.edge)) {
        Column(Modifier.widthIn(min = 210.dp).padding(horizontal = 6.dp), content = content)
    }
}

@Composable
fun MenuItem(icon: ImageVector, text: String, color: Color = colors.text, on: Boolean? = null, detail: String? = null, onTap: () -> Unit) =
    Row(Modifier.fillMaxWidth().tap(RoundedCornerShape(12.dp), onTap = onTap).padding(horizontal = 12.dp, vertical = 11.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(icon, 18.dp, if (color == colors.text) colors.soft else color)
        Column(Modifier.weight(1f, false)) {
            Text(text, style = Type.item, color = color, lines = 1)
            if (detail != null) Text(detail, style = Type.tiny, color = colors.faint, lines = 2)
        }
        if (on == true) { Spacer(Modifier.width(4.dp)); Icon(Icons.Check, 17.dp, colors.accent) }
    }

/** One line of a list with an icon, as in the settings. */
@Composable
fun Item(title: String, modifier: Modifier = Modifier, icon: ImageVector? = null, detail: String? = null, detailColor: Color = colors.faint, onTap: (() -> Unit)? = null, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().then(if (onTap != null) Modifier.tap(RoundedCornerShape(0.dp), scale = 1f, onTap = onTap) else Modifier).padding(horizontal = 16.dp, vertical = 13.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        if (icon != null) Icon(icon, 20.dp, colors.soft)
        Column(Modifier.weight(1f)) {
            Text(title, style = Type.item, lines = 1)
            if (detail != null) Text(detail, style = Type.label.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Normal), color = detailColor)
        }
        end()
    }

/** A bar at the top with room for the status bar. */
@Composable
fun Bar(modifier: Modifier = Modifier, start: @Composable RowScope.() -> Unit = {}, middle: @Composable ColumnScope.() -> Unit, end: @Composable RowScope.() -> Unit = {}) =
    Row(modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        start(); Column(Modifier.weight(1f).padding(horizontal = 6.dp), Arrangement.Center, content = middle); end()
    }

/** The first letter of a project in a colour of its own. */
@Composable
fun Tile(name: String, size: Dp = 18.dp) {
    val hues = listOf(0xFF5C8BFF, 0xFFF472B6, 0xFF34D399, 0xFFFBBF24, 0xFFA78BFA, 0xFFFB7185, 0xFF22D3EE, 0xFFF97316)
    val hue = Color(hues[(name.hashCode() and 0x7fffffff) % hues.size])
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(hue.copy(alpha = if (colors.dark) 0.2f else 0.16f)), Alignment.Center) {
        Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", style = Type.tiny.copy(fontSize = androidx.compose.ui.unit.TextUnit(size.value * 0.56f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(size.value * 0.8f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), color = if (colors.dark) hue else androidx.compose.ui.graphics.lerp(hue, Color.Black, 0.3f))
    }
}

val Screen = PaddingValues(horizontal = 16.dp)
