@file:OptIn(ExperimentalMaterial3Api::class)

package com.strictfocus

import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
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
 * The parts every page is made of: soft pills, round ticks and plain rows, with the sun as the only strong color.
 */

/** A press: no ripple, what is under the finger fades a little. */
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
    onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, shape: Shape = RoundedCornerShape(14.dp),
    color: Color = Color.Transparent, line: Color? = null, content: @Composable BoxScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val size by animateFloatAsState(if (pressed) 0.95f else 1f, tween(if (pressed) 70 else 220, easing = DaybookEase), label = "press")
    Box(
        modifier.graphicsLayer { scaleX = size; scaleY = size }.clip(shape)
            .clickable(source, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick).background(color)
            .then(if (line != null) Modifier.border(1.dp, line, shape) else Modifier),
        propagateMinConstraints = true, content = content
    )
}

/** Every button and choice: a rectangle with slightly round corners. Only the suns are circles. */
internal val ButtonShape = RoundedCornerShape(10.dp)
/** Larger things to tap or fill in, and panels between them. */
internal val TileShape = RoundedCornerShape(12.dp)

internal enum class ButtonKind { Primary, Secondary, Ghost, Danger }

/** 44 high, or 32 when [small]. The one that matters is sun-yellow; the others are quiet, with their words in the color of their [tone]. */
@Composable
internal fun OneButton(
    isDark: Boolean, text: String, kind: ButtonKind, modifier: Modifier = Modifier, icon: ImageVector? = null, small: Boolean = false,
    enabled: Boolean = true, tone: Tone = if (kind == ButtonKind.Danger) Tone.Red else if (kind == ButtonKind.Ghost) Tone.Gray else Tone.Blue,
    onClick: () -> Unit
) {
    val ink = if (kind == ButtonKind.Primary) onSunColor(isDark) else if (kind == ButtonKind.Ghost && tone == Tone.Gray) mutedColor(isDark) else if (tone == Tone.Blue) mainTextColor(isDark) else toneColor(isDark, tone)
    TapSurface(
        onClick, modifier.graphicsLayer { alpha = if (enabled) 1f else 0.5f }.heightIn(min = if (small) 32.dp else 44.dp), enabled, ButtonShape,
        color = if (kind == ButtonKind.Primary) mainButtonColor(isDark) else if (kind == ButtonKind.Ghost) Color.Transparent else fieldColor(isDark)
    ) {
        Row(
            Modifier.padding(horizontal = if (small) 13.dp else 18.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(if (small) 14.dp else 16.dp))
            Text(
                text, color = ink, fontSize = if (small) 13.sp else 15.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** A button of only an icon, 36 by 36. */
@Composable
internal fun OneIconButton(
    isDark: Boolean, icon: ImageVector, label: String, modifier: Modifier = Modifier, size: Dp = 16.dp, tint: Color = faintColor(isDark),
    onClick: () -> Unit
) = TapSurface(onClick, modifier.size(36.dp).semantics { contentDescription = label }, shape = ButtonShape) {
    Box(contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size))
    }
}

/** A choice. */
@Composable
internal fun FilterButton(
    isDark: Boolean, label: String, chosen: Boolean, icon: ImageVector? = null, modifier: Modifier = Modifier,
    side: Dp = 12.dp, onClick: () -> Unit
) {
    val fill by animateColorAsState(if (chosen) mainButtonColor(isDark) else fieldColor(isDark), tween(160, easing = DaybookEase), label = "fill")
    val ink by animateColorAsState(if (chosen) onSunColor(isDark) else mainTextColor(isDark), tween(160, easing = DaybookEase), label = "ink")
    TapSurface(onClick, modifier.heightIn(min = 34.dp), shape = ButtonShape, color = fill) {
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

/** Choices in one soft bar; more than fit scroll sideways. [fill] makes them share the whole width. */
@Composable
internal fun <T> Segmented(
    isDark: Boolean, options: List<Segment<T>>, value: T, modifier: Modifier = Modifier, fill: Boolean = false, small: Boolean = false, onChange: (T) -> Unit
) = Row(
    modifier.clip(TileShape).background(fieldColor(isDark))
        .then(if (fill) Modifier.fillMaxWidth() else Modifier.sideScroll()).padding(3.dp).selectableGroup(),
    horizontalArrangement = Arrangement.spacedBy(2.dp)
) {
    options.forEach { option ->
        val on = option.value == value
        val shape = RoundedCornerShape(9.dp)
        val ground by animateColorAsState(
            if (on) mainButtonColor(isDark) else mainButtonColor(isDark).copy(alpha = 0f), tween(160, easing = DaybookEase), label = "tab"
        )
        Row(
            (if (fill) Modifier.weight(1f) else Modifier).heightIn(min = if (small) 28.dp else 36.dp).clip(shape)
                .selectable(on, role = Role.RadioButton) { onChange(option.value) }.background(ground)
                .padding(horizontal = if (fill) 6.dp else if (small) 10.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
        ) {
            Text(
                option.label, color = if (on) onSunColor(isDark) else mutedColor(isDark), fontSize = if (small) 12.sp else 13.sp,
                fontWeight = LabelWeight, fontFamily = UiFont,
                // Large text goes onto a second line instead of being cut.
                maxLines = if (fill) 2 else 1, textAlign = TextAlign.Center, modifier = if (fill) Modifier.weight(1f, fill = false) else Modifier
            )
            if (option.count != null) Box(
                Modifier.widthIn(min = 18.dp).clip(CircleShape)
                    .background(if (on) onSunColor(isDark).copy(alpha = 0.12f) else faintColor(isDark).copy(alpha = 0.14f)).padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "${option.count}", color = if (on) onSunColor(isDark) else mutedColor(isDark), fontSize = 11.sp,
                    fontWeight = LabelWeight, fontFamily = UiFont
                )
            }
        }
    }
}

@Composable
internal fun OneSwitch(isDark: Boolean, on: Boolean, label: String, onChange: (Boolean) -> Unit) {
    val track by animateColorAsState(if (on) sunColor(isDark) else strongLineColor(isDark), tween(160, easing = DaybookEase), label = "track")
    val place by animateDpAsState(if (on) 21.dp else 3.dp, tween(160, easing = DaybookEase), label = "thumb")
    Box(
        Modifier.size(42.dp, 24.dp).clip(CircleShape).toggleable(on, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = label }.background(track)
    ) {
        Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(place.roundToPx(), 3.dp.roundToPx()) }.size(18.dp).shadow(1.dp, CircleShape).background(Color.White, CircleShape))
    }
}

/** A round tick; it pops when it is set. The row around it takes the tap. */
@Composable
internal fun TickBox(isDark: Boolean, on: Boolean) {
    val shape = CircleShape
    val color = sunColor(isDark)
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
        Modifier.size(22.dp).graphicsLayer { scaleX = size.value; scaleY = size.value }.clip(shape)
            .background(if (on) color else surfaceColor(isDark))
            .border(1.5.dp, if (on) color else strongLineColor(isDark), shape),
        contentAlignment = Alignment.Center
    ) {
        if (on) Icon(Lucide.Check, contentDescription = null, tint = onSunColor(isDark), modifier = Modifier.size(14.dp))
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
    val grow = rememberGrow()
    if (scene != null) {
        scene()
        Spacer(Modifier.height(4.dp))
    } else Box(Modifier.graphicsLayer { scaleX = grow.value; scaleY = grow.value }.size(44.dp).clip(CircleShape).background(fieldColor(isDark)), contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = mutedColor(isDark), modifier = Modifier.size(22.dp))
    }
    Text(title, color = mainTextColor(isDark), fontSize = 17.sp, fontWeight = LabelWeight, fontFamily = UiFont, textAlign = TextAlign.Center)
    Text(text, color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 300.dp))
    action()
}

/** One line of text to fill in. */
@Composable
internal fun OneField(
    isDark: Boolean, value: String, hint: String, label: String, modifier: Modifier = Modifier, icon: ImageVector? = null,
    onChange: (String) -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val used by source.collectIsFocusedAsState()
    val line by animateColorAsState(if (used) sunColor(isDark) else fieldColor(isDark), tween(160, easing = DaybookEase), label = "line")
    val shape = TileShape
    BasicTextField(
        value, onChange, singleLine = true, interactionSource = source, cursorBrush = SolidColor(accentColor(isDark)),
        textStyle = TextStyle(color = mainTextColor(isDark), fontSize = 15.sp, fontFamily = UiFont),
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label }
    ) { field ->
        Row(
            Modifier.clip(shape).background(fieldColor(isDark)).border(1.5.dp, line, shape).heightIn(min = 46.dp).padding(start = 15.dp, end = 3.dp),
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
 * A pop-up: it comes up from the bottom edge, with its name and a cross on top. [body] gets the
 * room between them; the parts at the [footer] stay in sight.
 */
@Composable
internal fun ColumnScope.ModalParts(
    isDark: Boolean, title: String, onDismiss: () -> Unit, footer: (@Composable RowScope.() -> Unit)?, scrolls: Boolean = true,
    error: String? = null, header: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit
) {
    if (header == null) Row(Modifier.padding(start = 24.dp, end = 14.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, color = mainTextColor(isDark), fontSize = 22.sp, lineHeight = 1.2.em, letterSpacing = (-0.01).em, fontWeight = HeadingWeight,
            fontFamily = UiFont, modifier = Modifier.weight(1f).semantics { heading() }
        )
        OneIconButton(isDark, Lucide.X, "Close", onClick = onDismiss)
    }
    Column(
        Modifier.weight(1f, fill = !scrolls)
            .then(if (scrolls) Modifier.animateContentSize(tween(260, easing = DaybookEase)).verticalScroll(rememberScrollState()) else Modifier)
    ) {
        header?.invoke() // it scrolls along
        Column(Modifier.padding(horizontal = 24.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp), content = body)
    }
    if (error != null) Text(
        error, color = dangerColor(isDark), fontSize = 13.sp, fontFamily = UiFont,
        modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp)
    )
    if (footer != null) {
        Row(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), content = footer
        )
    }
}

/** The card of a pop-up: round only at the top, and sliding the last bit into place. */
@Composable
internal fun ModalCard(isDark: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(180, easing = DaybookEase)) }
    val shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    Column(
        modifier.widthIn(max = 600.dp).fillMaxWidth().graphicsLayer {
            alpha = shown.value
            translationY = (1f - shown.value) * 10.dp.toPx()
            scaleX = 0.985f + 0.015f * shown.value
            scaleY = scaleX
        }.clip(shape).background(surfaceColor(isDark))
            .pointerInput(Unit) { detectTapGestures { } } // a tap on the card stays there
            .navigationBarsPadding(),
        content = content
    )
}

@Composable
internal fun OneDialog(
    isDark: Boolean, title: String, onDismiss: () -> Unit, footer: (@Composable RowScope.() -> Unit)? = null, canDismiss: Boolean = true,
    scrolls: Boolean = true, error: String? = null, header: (@Composable () -> Unit)? = null, body: @Composable ColumnScope.() -> Unit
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
            ModalParts(isDark, title, { if (canDismiss) onDismiss() }, footer, scrolls, error, header, body)
        }
        // The page's own messages would be behind the dialog.
        ToastHost(isDark, Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
    }
}

/** Short messages in a dark pill, above the menu. */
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
    val ink = backgroundColor(isDark)
    Row(
        modifier.padding(horizontal = 12.dp).widthIn(max = 520.dp).graphicsLayer {
            alpha = move.value
            translationY = (1f - move.value) * 8.dp.toPx()
        }.shadow(6.dp, RoundedCornerShape(22.dp)).background(if (toast.second) dangerColor(isDark) else mainTextColor(isDark))
            .padding(start = 18.dp, end = 10.dp, top = 9.dp, bottom = 9.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(toast.first, color = ink, fontSize = 13.sp, fontFamily = UiFont, modifier = Modifier.weight(1f, fill = false))
        OneIconButton(isDark, Lucide.X, "Close message", Modifier.size(24.dp), size = 14.dp, tint = ink.copy(alpha = 0.7f)) { Toasts.clear() }
    }
}
