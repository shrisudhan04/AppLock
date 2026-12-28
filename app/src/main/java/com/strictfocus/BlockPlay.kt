package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

private const val RISE_MILLIS = 9_000

/**
 * On the way out of the block screen the app rises as a bubble. Flicked away it counts as an urge beaten ([onBeaten]),
 * "Back to the card" returns ([onStay]), and left alone it just goes ([onAlone]).
 */
@Composable
internal fun UrgeBubble(isDark: Boolean, packageName: String, onBeaten: () -> Unit, onStay: () -> Unit, onAlone: () -> Unit = onStay) {
    val context = LocalContext.current
    val label = remember(packageName) { appName(context, packageName) }
    val sky = skyOf(isDark, Hour.Calm)
    val rise = remember { Animatable(0f) }
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var held by remember { mutableStateOf(false) }
    var gone by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current

    LaunchedEffect(held, gone) {
        if (held || gone) return@LaunchedEffect
        val left = (RISE_MILLIS * (1f - rise.value)).toInt()
        launch { rise.animateTo(1f, tween(left, easing = LinearEasing)) }
        // Its own wait: with the phone's animations off, the rise is over at once.
        delay(RISE_MILLIS.toLong())
        onAlone()
    }

    Surface(Modifier.fillMaxSize(), color = backgroundColor(isDark)) {
        BoxWithConstraints(Modifier.fillMaxSize().drawBehind { air(sky) }) {
            val density = LocalDensity.current
            val tall = with(density) { maxHeight.toPx() }
            val wide = with(density) { maxWidth.toPx() }
            val away = with(density) { 90.dp.toPx() }
            fun letGo(to: Offset) {
                if (gone) return
                gone = true
                touch.performHapticFeedback(HapticFeedbackType.LongPress)
                scope.launch {
                    drag.animateTo(to, tween(280))
                    onBeaten()
                }
            }
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = statusHeight() + 22.dp)) {
                LockText("An urge for $label", mainTextColor(isDark), 26, NumberWeight, align = androidx.compose.ui.text.style.TextAlign.Start)
                LockText("Flick the bubble away to let it go.", mutedColor(isDark), 15, align = androidx.compose.ui.text.style.TextAlign.Start)
            }
            Box(
                Modifier.align(Alignment.TopCenter).offset {
                    val sway = sin(rise.value * 5 * PI.toFloat()) * 24.dp.toPx()
                    IntOffset((sway + drag.value.x).roundToInt(), (tall * (0.66f - 0.44f * rise.value) + drag.value.y).roundToInt())
                }.size(128.dp).semantics { contentDescription = "Bubble with $label" }.pointerInput(Unit) {
                    val speed = VelocityTracker()
                    detectDragGestures(
                        onDragStart = { held = true; speed.resetTracking() },
                        onDragEnd = {
                            val v = speed.calculateVelocity()
                            val flick = Offset(v.x, v.y)
                            val at = drag.value
                            if (at.getDistance() > away || flick.getDistance() > 900.dp.toPx()) {
                                val way = if (flick.getDistance() > 200f) flick else at
                                letGo(at + way * ((wide + tall) / way.getDistance().coerceAtLeast(1f)))
                            } else scope.launch {
                                drag.animateTo(Offset.Zero, spring(Spring.DampingRatioMediumBouncy))
                                held = false
                            }
                        },
                        onDragCancel = { held = false }
                    ) { change, by ->
                        change.consume()
                        speed.addPosition(change.uptimeMillis, change.position + drag.value)
                        scope.launch { drag.snapTo(drag.value + by) }
                    }
                }.drawBehind {
                    drawCircle(sky.sun, alpha = 0.35f)
                    drawCircle(sky.way, style = Stroke(2.dp.toPx()))
                    drawCircle(Color.White, size.width * 0.09f, Offset(size.width * 0.3f, size.height * 0.24f), alpha = 0.8f)
                },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.graphicsLayer { scaleX = 1.6f; scaleY = 1.6f }) { IconTile(isDark, label, packageName) }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(start = 22.dp, end = 22.dp, bottom = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OneButton(isDark, "Let it go", ButtonKind.Primary, Modifier.fillMaxWidth().height(56.dp)) { letGo(Offset(0f, -tall)) }
                OneButton(isDark, "Back to the card", ButtonKind.Ghost, Modifier.fillMaxWidth()) { if (!gone) onStay() }
            }
        }
    }
}

/** Shaking the phone drops a card with something to do instead. Swiped aside, or tapped, when it is done. */
@Composable
internal fun ShakeTask(isDark: Boolean) {
    val context = LocalContext.current
    val on = remember { Play.isOn(context, Play.Part.Shake) }
    var task by remember { mutableStateOf<String?>(null) }
    val drop = remember { Animatable(0f) }
    val side = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    OnShake(on) {
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        task = INSTEAD.filter { it != task }.random()
    }
    LaunchedEffect(task) {
        if (task == null) return@LaunchedEffect
        side.snapTo(0f)
        drop.snapTo(0f)
        drop.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
    }
    val shown = task ?: return
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).pointerInput(Unit) { detectDragGestures { change, _ -> change.consume() } }, Alignment.Center) {
        Surface(
            Modifier.padding(32.dp).fillMaxWidth().graphicsLayer {
                translationY = (drop.value - 1f) * 700.dp.toPx()
                translationX = side.value
                rotationZ = (1f - drop.value) * -18f + side.value / 40f
            }.pointerInput(shown) {
                detectHorizontalDragGestures(onDragEnd = {
                    scope.launch {
                        if (kotlin.math.abs(side.value) > 90.dp.toPx()) {
                            side.animateTo(side.value * 6, tween(220))
                            task = null
                        } else side.animateTo(0f)
                    }
                }) { change, by -> change.consume(); scope.launch { side.snapTo(side.value + by) } }
            },
            shape = TileShape, color = surfaceColor(isDark)
        ) {
            Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(44.dp).background(sunColor(isDark), CircleShape))
                LockText(shown, mainTextColor(isDark), 22, HeadingWeight)
                LockText("Swipe it away when it's done.", mutedColor(isDark), 13)
                OneButton(isDark, "Done", ButtonKind.Primary, Modifier.fillMaxWidth()) { task = null }
            }
        }
    }
}
