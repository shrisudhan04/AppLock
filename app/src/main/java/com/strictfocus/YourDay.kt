package com.strictfocus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** One ring of the day: how much of its aim is there. */
internal class DayRing(val name: String, val value: String, val part: Float, val tone: Tone, val note: String)

/** Focus, screen time and words as three rings, one inside the other. A tap on a ring or its name shows it in the middle. */
@Composable
internal fun YourDayCard(isDark: Boolean, rings: List<DayRing>) = TimerCard(isDark) {
    var chosen by remember { mutableIntStateOf(0) }
    val ring = rings[chosen.coerceIn(0, rings.lastIndex)]
    val grown = rememberGrow()
    val track = raisedColor(isDark)
    val colors = rings.map { toneColor(isDark, it.tone) }
    val parts = rings.map { animateFloatAsState(it.part.coerceIn(0f, 1f), tween(700), label = it.name).value }
    CardTitle(isDark, "Your day", Lucide.TrendingUp, Tone.Orange)
    Box(Modifier.fillMaxWidth().padding(vertical = 14.dp), Alignment.Center) {
        Canvas(
            Modifier.size(230.dp).semantics { contentDescription = rings.joinToString { "${it.name} ${it.value}" } }.pointerInput(rings.size) {
                detectTapGestures { at ->
                    val far = hypot(at.x - size.width / 2f, at.y - size.height / 2f)
                    val i = ((size.width / 2f - far) / 22.dp.toPx()).toInt()
                    if (i in rings.indices) chosen = i
                }
            }
        ) {
            val thick = 16.dp.toPx()
            rings.indices.forEach { i ->
                val inset = thick / 2 + i * 22.dp.toPx()
                val area = Size(size.width - 2 * inset, size.height - 2 * inset)
                val wide = if (i == chosen) thick * 1.15f else thick * 0.85f
                drawArc(track, 0f, 360f, false, Offset(inset, inset), area, style = Stroke(wide))
                if (parts[i] > 0f) drawArc(colors[i], -90f, 360f * parts[i] * grown.value, false, Offset(inset, inset), area, style = Stroke(wide, cap = StrokeCap.Round))
            }
        }
        Column(Modifier.width(92.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            LockText(ring.value, mainTextColor(isDark), 17, NumberWeight)
            LockText(ring.note, mutedColor(isDark), 12)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        rings.forEachIndexed { i, one ->
            TapSurface({ chosen = i }, Modifier.weight(1f).heightIn(min = 40.dp), shape = ButtonShape, color = if (i == chosen) fieldColor(isDark) else Color.Transparent) {
                Row(Modifier.padding(horizontal = 8.dp), Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(TileShape).background(colors[i]))
                    Text(one.name, color = mainTextColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1)
                }
            }
        }
    }
}

private enum class Animal(val label: String) { Rabbit("Rabbit"), Bird("Bird") }

/** The plant and two animals on their own hill. They sleep while a block runs and are lively once one is done. */
@Composable
internal fun HillCard(isDark: Boolean, asleep: Boolean, lively: Boolean, minutes: Int, goal: Int, seen: Int = 0) = TimerCard(isDark) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var fed by remember { mutableIntStateOf(0) }
    val found = remember(seen) { Rewards.opened(context) }
    val eaten = remember(seen, fed) { Rewards.eaten(context) }
    val carrots = remember(seen, fed) { Rewards.earned(context).minutes / 60 - eaten }
    CardTitle(isDark, "Your hill", Lucide.Leaf, Tone.Green)
    Note(isDark, if (asleep) "Everyone sleeps while your block runs." else if (lively) "They are up and happy: you saw a block through today." else "Quiet so far. Finish a block to wake them up properly.")
    val sky = skyOf(isDark, if (asleep) Hour.Night else Hour.Morning)
    Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(170.dp).clip(TileShape).background(sky.air)) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(sky.sun, 16.dp.toPx(), Offset(size.width - 34.dp.toPx(), 32.dp.toPx()))
            drawOval(sky.hill, Offset(-size.width * 0.2f, size.height * 0.55f), Size(size.width * 1.4f, size.height))
            // What the scratch cards gave, along the hill.
            found.takeLast(FINDS.size).forEachIndexed { i, item ->
                val s = 26.dp.toPx()
                find(item, Offset(size.width * (0.05f + 0.125f * ((i * 3) % FINDS.size)), size.height - s * if (i % 2 == 0) 1.15f else 2.1f), s)
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 30.dp)) { TapPlant(isDark, minutes, goal, 96) }
        // It grows with every carrot, up to half as big again.
        val big = 1f + eaten.coerceAtMost(25) * 0.02f
        AnimalView(isDark, Animal.Rabbit, asleep, lively, Modifier.align(Alignment.BottomStart).padding(start = 26.dp, bottom = 22.dp).graphicsLayer { scaleX = big; scaleY = big; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f) })
        if (!asleep) Carrot(isDark, carrots, onFed = { Rewards.eat(context); fed++ }, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 96.dp, bottom = 10.dp))
        AnimalView(isDark, Animal.Bird, asleep, lively, Modifier.align(Alignment.BottomEnd).padding(end = 26.dp, bottom = 46.dp))
    }
}

@Composable
private fun AnimalView(isDark: Boolean, animal: Animal, asleep: Boolean, lively: Boolean, modifier: Modifier) {
    val jump = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val touch = LocalHapticFeedback.current
    fun hop(high: Float) = scope.launch {
        jump.animateTo(0f, keyframes { durationMillis = 520; 0f at 0; high at 180; 0f at 360; high * 0.35f at 440 })
    }
    LaunchedEffect(asleep, lively) {
        if (asleep || !lively) return@LaunchedEffect
        delay(if (animal == Animal.Bird) 1_400L else 600L)
        while (true) {
            hop(1f).join()
            delay(if (animal == Animal.Bird) 4_200L else 3_100L)
        }
    }
    val coat = if (animal == Animal.Rabbit) if (isDark) Color(0xFFE8E4F4) else Color.White else toneColor(isDark, Tone.Blue)
    val ink = Color(0xFF2B2745)
    Column(modifier.offset(y = (-28 * jump.value).dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (asleep) "z z" else "", color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, textAlign = TextAlign.Center)
        Canvas(
            Modifier.size(54.dp).semantics { contentDescription = animal.label + if (asleep) ", asleep" else "" }.clickable(interactionSource = null, indication = null) {
                touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                if (asleep) {
                    Toasts.show("Shh, the ${animal.label.lowercase()} is asleep until your block ends.")
                    hop(0.12f)
                } else hop(1f)
            }
        ) { if (animal == Animal.Rabbit) rabbit(coat, ink, asleep, jump.value) else bird(coat, ink, asleep, jump.value) }
    }
}

private fun DrawScope.eye(at: Offset, ink: Color, shut: Boolean) {
    val r = size.width * 0.04f
    if (shut) drawLine(ink, at - Offset(r * 1.4f, 0f), at + Offset(r * 1.4f, 0f), r * 0.8f, StrokeCap.Round) else drawCircle(ink, r, at)
}

internal fun DrawScope.rabbit(coat: Color, ink: Color, asleep: Boolean, jump: Float) {
    val w = size.width
    val droop = if (asleep) w * 0.14f else -w * 0.06f * jump
    listOf(0.36f, 0.56f).forEach { x -> drawOval(coat, Offset(w * x, w * 0.02f + droop), Size(w * 0.13f, w * 0.4f)) }
    drawOval(coat, Offset(w * 0.14f, w * 0.52f), Size(w * 0.72f, w * 0.46f))
    drawCircle(coat, w * 0.23f, Offset(w * 0.52f, w * 0.48f))
    drawCircle(coat, w * 0.11f, Offset(w * 0.14f, w * 0.78f))
    eye(Offset(w * 0.44f, w * 0.45f), ink, asleep)
    eye(Offset(w * 0.61f, w * 0.45f), ink, asleep)
    drawCircle(Color(0xFFF2A0B5), w * 0.035f, Offset(w * 0.525f, w * 0.55f))
}

private fun DrawScope.bird(coat: Color, ink: Color, asleep: Boolean, jump: Float) {
    val w = size.width
    drawPath(Path().apply { moveTo(w * 0.24f, w * 0.6f); lineTo(w * 0.02f, w * 0.48f); lineTo(w * 0.1f, w * 0.74f); close() }, coat)
    drawCircle(coat, w * 0.32f, Offset(w * 0.5f, w * 0.6f))
    drawOval(Color.White, Offset(w * 0.28f, w * (0.56f - 0.24f * jump)), Size(w * 0.3f, w * 0.18f), alpha = 0.55f)
    drawPath(Path().apply { moveTo(w * 0.8f, w * 0.54f); lineTo(w * 0.98f, w * 0.6f); lineTo(w * 0.8f, w * 0.68f); close() }, Color(0xFFFFB347))
    eye(Offset(w * 0.64f, w * 0.5f), ink, asleep)
    listOf(0.42f, 0.58f).forEach { x -> drawLine(ink, Offset(w * x, w * 0.91f), Offset(w * x, w * 0.99f), w * 0.04f, StrokeCap.Round) }
}
