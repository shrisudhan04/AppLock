@file:OptIn(ExperimentalMaterial3Api::class)

package com.strictfocus

import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/*
 * Onedesk's parts, with its sizes, corners and colors as they are on a phone
 * (src/styles/ui.css, layout.css, motion.css and tasks.css).
 */

/** Onedesk's press: no ripple, what is under the finger fades a little. */
object PressFade : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = PressFadeNode(interactionSource)
    override fun equals(other: Any?) = other === this
    override fun hashCode() = 7
}

private class PressFadeNode(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
    private var presses = 0
    override fun onAttach() {
        coroutineScope.launch {
            source.interactions.collect {
                when (it) {
                    is PressInteraction.Press -> presses++
                    is PressInteraction.Release, is PressInteraction.Cancel -> presses = (presses - 1).coerceAtLeast(0)
                    else -> return@collect
                }
                invalidateDraw()
            }
        }
    }

    override fun ContentDrawScope.draw() {
        if (presses == 0) return drawContent()
        // Room around it for a border or a dot that reaches over the edge.
        val room = 4.dp.toPx()
        drawContext.canvas.saveLayer(Rect(-room, -room, size.width + room, size.height + room), Paint().apply { alpha = 0.7f })
        drawContent()
        drawContext.canvas.restore()
    }
}

/** A surface that can be tapped. */
@Composable
internal fun TapSurface(
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shape: Shape = RoundedCornerShape(6.dp),
    color: Color = Color.Transparent, line: Color? = null, content: @Composable BoxScope.() -> Unit
) = Box(
    modifier.clip(shape).clickable(enabled = enabled, role = Role.Button, onClick = onClick).background(color)
        .then(if (line != null) Modifier.border(1.dp, line, shape) else Modifier),
    propagateMinConstraints = true, content = content
)

internal enum class ButtonKind { Primary, Secondary, Ghost, Danger }

/** 36 high, or 30 when [small]. The finger may land a little outside it. In the color of the card it is on, or its own [tone]. */
@Composable
internal fun OneButton(
    isDark: Boolean, text: String, kind: ButtonKind, modifier: Modifier = Modifier, icon: ImageVector? = null, small: Boolean = false,
    enabled: Boolean = true, tone: Tone = if (kind == ButtonKind.Danger) Tone.Red else if (kind == ButtonKind.Ghost) Tone.Gray else LocalTone.current,
    onClick: () -> Unit
) {
    val ink = if (kind == ButtonKind.Primary) onAccentColor(isDark) else toneColor(isDark, tone)
    TapSurface(
        onClick, modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }.heightIn(min = if (small) 30.dp else 36.dp), enabled,
        color = if (kind == ButtonKind.Primary) toneColor(isDark, tone) else toneSoft(isDark, tone),
        line = if (kind == ButtonKind.Secondary) toneLine(isDark, tone) else null
    ) {
        Row(
            Modifier.padding(horizontal = if (small) 10.dp else 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (small) 14.dp else 16.dp))
            Text(
                text, color = ink, fontSize = 13.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** A button of only an icon, 32 by 32. */
@Composable
internal fun OneIconButton(
    isDark: Boolean, icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 16.dp, tint: Color = faintColor(isDark),
    onClick: () -> Unit
) = TapSurface(onClick, modifier.size(32.dp).semantics { contentDescription = label }) {
    Box(contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

/** A round choice, as in Onedesk's reminders and filters. */
@Composable
internal fun FilterButton(
    isDark: Boolean, label: String, chosen: Boolean, icon: ImageVector? = null, tone: Tone = LocalTone.current, modifier: Modifier = Modifier,
    side: Dp = 12.dp, onClick: () -> Unit
) {
    val fill by animateColorAsState(if (chosen) toneColor(isDark, tone) else toneSoft(isDark, tone), tween(160, easing = DaybookEase), label = "fill")
    val line by animateColorAsState(if (chosen) toneColor(isDark, tone) else toneLine(isDark, tone), tween(160, easing = DaybookEase), label = "line")
    val ink by animateColorAsState(if (chosen) onAccentColor(isDark) else toneColor(isDark, tone), tween(160, easing = DaybookEase), label = "ink")
    TapSurface(onClick, modifier.heightIn(min = 28.dp), shape = CircleShape, color = fill, line = line) {
        Row(
            Modifier.padding(horizontal = side), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
            Text(label, color = ink, fontSize = 13.sp, fontFamily = UiFont, maxLines = 1)
        }
    }
}

/** One choice of a [Segmented] control. */
internal class Segment<T>(val value: T, val label: String, val count: Int? = null)

/** Onedesk's tabs in one sunken bar; more than fit scroll sideways. [fill] makes them share the whole width. */
@Composable
internal fun <T> Segmented(
    isDark: Boolean, options: List<Segment<T>>, value: T, modifier: Modifier = Modifier, fill: Boolean = false, small: Boolean = false,
    tone: Tone = LocalTone.current, onChange: (T) -> Unit
) = Row(
    modifier.clip(RoundedCornerShape(10.dp)).background(raisedColor(isDark))
        .then(if (fill) Modifier.fillMaxWidth() else Modifier.sideScroll()).padding(3.dp).selectableGroup(),
    horizontalArrangement = Arrangement.spacedBy(2.dp)
) {
    options.forEach { option ->
        val on = option.value == value
        val shape = RoundedCornerShape(7.dp)
        val ground by animateColorAsState(
            if (on) toneColor(isDark, tone) else toneColor(isDark, tone).copy(alpha = 0f), tween(160, easing = DaybookEase), label = "tab"
        )
        Row(
            (if (fill) Modifier.weight(1f) else Modifier).heightIn(min = if (small) 26.dp else 30.dp)
                .then(if (on) Modifier.shadow(1.dp, shape) else Modifier).clip(shape)
                .selectable(on, role = Role.RadioButton) { onChange(option.value) }.background(ground)
                .padding(horizontal = if (fill) 6.dp else if (small) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Text(
                option.label, color = if (on) onAccentColor(isDark) else mutedColor(isDark), fontSize = if (small) 12.sp else 13.sp,
                fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1
            )
            if (option.count != null) Box(
                Modifier.widthIn(min = 18.dp).clip(CircleShape)
                    .background(if (on) onAccentColor(isDark).copy(alpha = 0.22f) else faintColor(isDark).copy(alpha = 0.16f)).padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${option.count}", color = if (on) onAccentColor(isDark) else mutedColor(isDark), fontSize = 11.sp,
                    fontWeight = LabelWeight, fontFamily = UiFont
                )
            }
        }
    }
}

@Composable
internal fun OneSwitch(isDark: Boolean, on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (on) toneColor(isDark, LocalTone.current) else strongLineColor(isDark), tween(160, easing = DaybookEase), label = "track")
    val place by animateDpAsState(if (on) 21.dp else 3.dp, tween(160, easing = DaybookEase), label = "thumb")
    Box(
        Modifier.size(42.dp, 24.dp).clip(CircleShape).toggleable(on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label }.background(track)
    ) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(place.roundToPx(), 3.dp.roundToPx()) }.size(18.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** Onedesk's tick; it pops when it is set. The row around it takes the tap. */
@Composable
internal fun TickBox(isDark: Boolean, on: Boolean) {
    val shape = RoundedCornerShape(5.dp)
    val color = toneColor(isDark, LocalTone.current)
    val size = remember { Animatable(1f) }
    var before by remember { mutableStateOf(on) }
    val touch = LocalHapticFeedback.current
    LaunchedEffect(on) {
        if (on != before) touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (on && !before) {
            size.snapTo(0.7f)
            size.animateTo(1.12f, tween(156, easing = DaybookEase))
            size.animateTo(1f, tween(104, easing = DaybookEase))
        }
        before = on
    }
    Box(
        Modifier.size(20.dp).graphicsLayer { scaleX = size.value; scaleY = size.value }.clip(shape)
            .background(if (on) color else surfaceColor(isDark))
            .border(1.75.dp, if (on) color else strongLineColor(isDark), shape),
        contentAlignment = Alignment.Center
    ) {
        if (on) Icon(Lucide.Check, contentDescription = null, tint = onAccentColor(isDark), modifier = Modifier.size(14.dp))
    }
}

/** The icon of a section in its own color. */
@Composable
internal fun SectionBadge(isDark: Boolean, icon: ImageVector, tone: Int, small: Boolean = false) = Box(
    Modifier.size(if (small) 22.dp else 30.dp).clip(RoundedCornerShape(if (small) 6.dp else 9.dp)).background(sectionColor(isDark, tone)),
    contentAlignment = Alignment.Center
) {
    Icon(icon, contentDescription = null, tint = onAccentColor(isDark), modifier = Modifier.size(if (small) 13.dp else 17.dp))
}

/** The top of a page: its name, and what is on it. */
@Composable
internal fun PageHeader(isDark: Boolean, title: String, text: String) = Column {
    Text(
        title, color = mainTextColor(isDark), fontSize = 30.sp, lineHeight = 1.1.em, letterSpacing = (-0.02).em, fontWeight = HeadingWeight,
        fontFamily = DisplayFont, modifier = Modifier.semantics { heading() }
    )
    Spacer(Modifier.height(8.dp))
    Text(text, color = mutedColor(isDark), fontSize = 13.sp, lineHeight = 1.5.em, fontFamily = UiFont)
}

/** Draws one part of a tall panel, so its rows can come and go in a list. */
internal fun Modifier.panelPart(isDark: Boolean, first: Boolean, last: Boolean) = drawBehind {
    val corner = 16.dp.toPx()
    val line = 1.dp.toPx()
    val top = if (first) 0f else -2 * corner
    val bottom = if (last) size.height else size.height + 2 * corner
    clipRect {
        drawRoundRect(surfaceColor(isDark), Offset(0f, top), Size(size.width, bottom - top), CornerRadius(corner))
        drawRoundRect(
            lineColor(isDark), Offset(line / 2, top + line / 2), Size(size.width - line, bottom - top - line),
            CornerRadius(corner - line / 2), style = Stroke(line)
        )
    }
}

/** Nothing here yet. */
@Composable
internal fun EmptyState(
    isDark: Boolean, icon: ImageVector, title: String, text: String, scene: (@Composable () -> Unit)? = null, action: @Composable () -> Unit = {}
) = Column(
    Modifier.fillMaxWidth().padding(horizontal = if (scene == null) 16.dp else 0.dp, vertical = if (scene == null) 40.dp else 16.dp), horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(8.dp)
) {
    if (scene != null) {
        scene()
        Spacer(Modifier.height(4.dp))
    } else Box(Modifier.size(44.dp).clip(CircleShape).background(toneSoft(isDark, LocalTone.current)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = toneColor(isDark, LocalTone.current), modifier = Modifier.size(22.dp))
    }
    Text(title, color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = FontWeight(600), fontFamily = UiFont)
    Text(text, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp))
    action()
}

/** One line of text to fill in, with Onedesk's soft ring while it is used. */
@Composable
internal fun OneField(
    isDark: Boolean, value: String, hint: String, label: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    onChange: (String) -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val used by source.collectIsFocusedAsState()
    val line by animateColorAsState(if (used) accentColor(isDark) else strongLineColor(isDark), tween(160, easing = DaybookEase), label = "line")
    val shape = RoundedCornerShape(6.dp)
    BasicTextField(
        value, onChange, singleLine = true, interactionSource = source, cursorBrush = SolidColor(accentColor(isDark)),
        textStyle = TextStyle(color = mainTextColor(isDark), fontSize = 15.sp, fontFamily = UiFont),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label }
    ) { field ->
        Row(
            Modifier.drawBehind {
                if (!used) return@drawBehind
                val ring = 3.dp.toPx()
                drawRoundRect(
                    accentSoftColor(isDark), Offset(-ring, -ring), Size(size.width + 2 * ring, size.height + 2 * ring), CornerRadius(9.dp.toPx())
                )
            }.clip(shape).background(surfaceColor(isDark)).border(1.dp, line, shape).heightIn(min = 38.dp).padding(start = 11.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = faintColor(isDark), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(9.dp))
            }
            Box(Modifier.weight(1f)) {
                if (value.isEmpty()) Text(hint, color = faintColor(isDark), fontSize = 15.sp, fontFamily = UiFont, maxLines = 1)
                field()
            }
            if (icon != null && value.isNotEmpty()) OneIconButton(isDark, Lucide.X, "Clear search") { onChange("") }
        }
    }
}

/**
 * Onedesk's pop-up on a phone: it comes up from the bottom edge, with its name and a cross on top. [body] gets the
 * room between them; the parts at the [footer] stay in sight.
 */
@Composable
internal fun ColumnScope.ModalParts(
    isDark: Boolean, title: String, onDismiss: () -> Unit, footer: (@Composable RowScope.() -> Unit)?, scrolls: Boolean = true,
    error: String? = null, body: @Composable ColumnScope.() -> Unit
) {
    Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight,
            fontFamily = DisplayFont, modifier = Modifier.weight(1f).semantics { heading() }
        )
        OneIconButton(isDark, Lucide.X, "Close", onClick = onDismiss)
    }
    Column(
        Modifier.weight(1f, fill = !scrolls)
            .then(if (scrolls) Modifier.animateContentSize(tween(260, easing = DaybookEase)).verticalScroll(rememberScrollState()) else Modifier)
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp), content = body
    )
    if (error != null) Text(
        error, color = dangerColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
    )
    if (footer != null) {
        HorizontalDivider(color = lineColor(isDark))
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = footer
        )
    }
}

/** The card of a pop-up: round only at the top, and sliding the last bit into place. */
@Composable
internal fun ModalCard(isDark: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(180, easing = DaybookEase)) }
    val shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp)
    Column(
        modifier.widthIn(max = 600.dp).fillMaxWidth().graphicsLayer {
            alpha = shown.value
            translationY = (1f - shown.value) * 10.dp.toPx()
            scaleX = 0.985f + 0.015f * shown.value
            scaleY = scaleX
        }.clip(shape).background(surfaceColor(isDark)).border(1.dp, lineColor(isDark), shape)
            .pointerInput(Unit) { detectTapGestures { } } // a tap on the card stays there
            .navigationBarsPadding(),
        content = content
    )
}

@Composable
internal fun OneDialog(
    isDark: Boolean, title: String, onDismiss: () -> Unit, footer: (@Composable RowScope.() -> Unit)? = null, canDismiss: Boolean = true,
    scrolls: Boolean = true, error: String? = null, body: @Composable ColumnScope.() -> Unit
) = Dialog(
    onDismissRequest = { if (canDismiss) onDismiss() },
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
) {
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window
    SideEffect { window?.setDimAmount(if (isDark) 0.62f else 0.42f) }
    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(canDismiss) { detectTapGestures { if (canDismiss) onDismiss() } }.statusBarsPadding().imePadding(),
        contentAlignment = Alignment.BottomCenter
    ) {
        ModalCard(isDark, Modifier.heightIn(max = maxHeight * 0.94f)) {
            ModalParts(isDark, title, { if (canDismiss) onDismiss() }, footer, scrolls, error, body)
        }
    }
}

/** Short messages in Onedesk's dark strip, above the menu. */
object Toasts {
    internal var shown by mutableStateOf<Pair<String, Boolean>?>(null)
        private set

    fun show(text: String, isError: Boolean = false) {
        shown = Pair(text, isError)
    }

    fun clear() {
        shown = null
    }
}

@Composable
internal fun ToastHost(isDark: Boolean, modifier: Modifier = Modifier) {
    val toast = Toasts.shown ?: return
    val move = remember(toast) { Animatable(0f) }
    LaunchedEffect(toast) { move.animateTo(1f, tween(200, easing = DaybookEase)) }
    LaunchedEffect(toast) {
        delay(5_000)
        Toasts.clear()
    }
    val ink = if (toast.second) onAccentColor(isDark) else backgroundColor(isDark)
    Row(
        modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).graphicsLayer {
            alpha = move.value
            translationY = (1f - move.value) * 8.dp.toPx()
        }.shadow(8.dp, RoundedCornerShape(10.dp)).background(if (toast.second) dangerColor(isDark) else mainTextColor(isDark))
            .padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(toast.first, color = ink, fontSize = 13.sp, fontFamily = UiFont, modifier = Modifier.weight(1f, fill = false))
        OneIconButton(isDark, Lucide.X, "Close message", Modifier.size(24.dp), size = 14.dp, tint = ink.copy(alpha = 0.7f)) { Toasts.clear() }
    }
}
