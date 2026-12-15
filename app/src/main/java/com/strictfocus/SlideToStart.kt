package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardDoubleArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val KNOB = 46.dp
private val GAP = 5.dp

/** How far the knob must go; a quick flick needs less. */
private const val ALL_THE_WAY = 0.85f
private const val FLICK = 0.5f

/**
 * Starts something only when the knob is pulled to the other end, so never by accident. The finger can take
 * hold anywhere on the bar. A screen reader can start it with its usual double tap.
 */
@Composable
fun SlideToStart(isDark: Boolean, label: String, modifier: Modifier = Modifier, enabled: Boolean = true, onStart: () -> Unit) {
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    val density = LocalDensity.current
    val rightToLeft = LocalLayoutDirection.current == LayoutDirection.Rtl
    val start by rememberUpdatedState(onStart)
    val place = remember { Animatable(0f) } // 0 = left, 1 = at the other end, after the finger lets go
    var pulled by remember { mutableFloatStateOf(0f) } // where the finger has it, at once
    var holding by remember { mutableStateOf(false) }
    val at = if (holding) pulled else place.value
    val shape = RoundedCornerShape(14.dp)

    BoxWithConstraints(
        modifier.fillMaxWidth().height(KNOB + GAP * 2)
            // The phone's own "back" swipe starts at the same edge.
            .systemGestureExclusion()
            .clip(shape)
            .background(if (enabled) accentSoftColor(isDark) else raisedColor(isDark))
            .semantics(mergeDescendants = true) {
                role = Role.Button
                if (enabled) onClick(label) { start(); true } else disabled()
            }
    ) {
        val way = with(density) { (maxWidth - KNOB - GAP * 2).toPx() }.coerceAtLeast(1f)
        val flickSpeed = with(density) { 900.dp.toPx() } // a second
        val bar = Modifier.fillMaxSize()
            .pointerInput(enabled) {
                // A tap shows what to do instead: the knob moves a little and comes back.
                if (enabled) detectTapGestures {
                    scope.launch {
                        place.animateTo(0.14f, tween(150, easing = DaybookEase))
                        place.animateTo(0f, tween(260, easing = DaybookEase))
                    }
                }
            }
            .draggable(
                rememberDraggableState { moved -> pulled = (pulled + moved / way).coerceIn(0f, 1f) },
                Orientation.Horizontal, enabled = enabled, reverseDirection = rightToLeft,
                onDragStarted = {
                    place.stop()
                    pulled = place.value
                    holding = true
                },
                onDragStopped = { speed ->
                    val done = pulled >= ALL_THE_WAY || (pulled >= FLICK && speed >= flickSpeed)
                    place.snapTo(pulled)
                    holding = false
                    if (done) {
                        place.animateTo(1f, tween(90))
                        touch.performHapticFeedback(HapticFeedbackType.LongPress)
                        start()
                    }
                    place.animateTo(0f, tween(320, easing = DaybookEase))
                }
            )
        // What has been pulled over fills up behind the knob.
        if (enabled) Box(
            Modifier.fillMaxHeight().width(GAP * 2 + KNOB + (maxWidth - KNOB - GAP * 2) * at)
                .graphicsLayer { alpha = (at * 4f).coerceAtMost(1f) }.clip(shape).background(accentColor(isDark))
        )
        Text(
            label, color = if (enabled) accentTextColor(isDark) else mutedColor(isDark), fontSize = 13.sp,
            fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.Center)
                .padding(start = if (enabled) KNOB + GAP * 2 else 12.dp, end = 12.dp)
                .graphicsLayer { alpha = (1f - at * 1.8f).coerceIn(0f, 1f) }
        )
        if (enabled) Box(
            Modifier.padding(GAP).offset { IntOffset((at * way).roundToInt(), 0) }.size(KNOB)
                .testTag("knob").clip(RoundedCornerShape(10.dp)).background(accentColor(isDark)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (at >= ALL_THE_WAY) Icons.Filled.Lock else Icons.Filled.KeyboardDoubleArrowRight, contentDescription = null,
                tint = onAccentColor(isDark), modifier = Modifier.size(22.dp)
            )
        }
        // Over the knob and the text, so a finger anywhere on the bar pulls it.
        Box(bar)
    }
}
