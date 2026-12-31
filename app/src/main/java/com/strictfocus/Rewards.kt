package com.strictfocus

import android.content.Context
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/** What finished blocks earn: scratch cards, carrots and stones. A block can't be ended early, so its planned end is its end. */
object Rewards {
    /** A block, in the phone's time. [isNew] is false for minutes added to one. */
    data class Block(val from: Long, val to: Long, val isNew: Boolean)

    class Earned(val blocks: Int, val minutes: Int, val today: Int)

    private fun prefs(context: Context) = context.getSharedPreferences("strictfocus_rewards", Context.MODE_PRIVATE)

    private fun log(context: Context): List<Block> = prefs(context).getString("log", null).orEmpty().split(',').mapNotNull {
        val p = it.split(':')
        if (p.size != 3) null else Block(p[0].toLong(), p[1].toLong(), p[2] == "1")
    }

    private fun midnight(now: Long) = Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    private fun write(list: List<Block>) = list.joinToString(",") { "${it.from}:${it.to}:${if (it.isNew) 1 else 0}" }

    fun record(context: Context, from: Long, minutes: Int, isNew: Boolean, now: Long = System.currentTimeMillis()) {
        Habits.syncFocus(now) // before the days before today leave the list
        val prefs = prefs(context)
        // What ended before today is only counted from here on.
        val (old, kept) = log(context).partition { it.to <= midnight(now) }
        prefs.edit()
            .putInt("old_blocks", prefs.getInt("old_blocks", 0) + old.count { it.isNew })
            .putInt("old_minutes", prefs.getInt("old_minutes", 0) + old.sumOf { ((it.to - it.from) / 60_000L).toInt() })
            .putString("log", write(kept + Block(from, from + minutes * 60_000L, isNew)))
            .apply()
    }

    /** Takes back blocks that were to start at [froms] and were stopped before. */
    fun forget(context: Context, froms: Set<Long>) {
        prefs(context).edit().putString("log", write(log(context).filterNot { it.from in froms })).apply()
    }

    /** Blocks and minutes that are over, and today's minutes so far, a running block included. */
    fun earned(context: Context, now: Long = System.currentTimeMillis()): Earned {
        val prefs = prefs(context)
        val list = log(context)
        val over = list.filter { it.to <= now }
        return Earned(
            prefs.getInt("old_blocks", 0) + over.count { it.isNew },
            prefs.getInt("old_minutes", 0) + over.sumOf { ((it.to - it.from) / 60_000L).toInt() },
            minutes(list, midnight(now), now)
        )
    }

    /** Minutes between two times. Blocks that run beside each other count their time once. */
    private fun minutes(list: List<Block>, start: Long, end: Long): Int {
        var sum = 0L
        var reached = start
        list.sortedBy { it.from }.forEach {
            val from = maxOf(it.from, reached)
            val to = minOf(it.to, end)
            if (to > from) { sum += to - from; reached = to }
        }
        return (sum / 60_000L).toInt()
    }

    /** The minutes blocks ran so far, for each day that is still in the list. */
    internal fun minutesByDay(context: Context, now: Long = System.currentTimeMillis()): Map<String, Int> {
        val list = log(context).filter { it.from < now }
        var day = midnight(list.minOfOrNull { it.from } ?: return emptyMap())
        val days = mutableMapOf<String, Int>()
        while (day <= now) {
            val next = nextMidnight(day)
            minutes(list, day, minOf(next, now)).let { if (it > 0) days[dayKey(day)] = it }
            day = next
        }
        return days
    }

    fun opened(context: Context): List<Int> = prefs(context).getString("found", null).orEmpty().split(',').mapNotNull { it.toIntOrNull() }
    fun open(context: Context, item: Int) = prefs(context).edit().putString("found", (opened(context) + item).joinToString(",")).apply()

    fun eaten(context: Context): Int = prefs(context).getInt("eaten", 0)
    fun eat(context: Context) = prefs(context).edit().putInt("eaten", eaten(context) + 1).apply()

    /** Today's tower: where each stone was put, -1 to 1 from the middle. */
    fun tower(context: Context, now: Long = System.currentTimeMillis()): List<Float> =
        prefs(context).getString("tower_${dayKey(now)}", null).orEmpty().split(',').mapNotNull { it.toFloatOrNull() }

    fun place(context: Context, at: Float, now: Long = System.currentTimeMillis()) {
        val prefs = prefs(context)
        val key = "tower_${dayKey(now)}"
        val next = (tower(context, now) + at.coerceIn(-1f, 1f)).joinToString(",")
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith("tower_") }.forEach { remove(it) } }.putString(key, next).apply()
    }
}

/** What can be under a scratch card, in the order it is found. */
internal val FINDS = listOf("Red flower", "Butterfly", "Yellow flower", "Mushroom", "Blue flower", "Snail", "Balloon", "Rainbow")

/** One found thing, drawn in a square of [s] at [at]. */
internal fun DrawScope.find(item: Int, at: Offset, s: Float) {
    fun p(x: Float, y: Float) = at + Offset(x * s, y * s)
    val green = Color(0xFF7FBF8F)
    fun flower(color: Color) {
        drawLine(green, p(0.5f, 0.55f), p(0.5f, 1f), s * 0.07f, StrokeCap.Round)
        listOf(0.5f to 0.2f, 0.72f to 0.36f, 0.64f to 0.6f, 0.36f to 0.6f, 0.28f to 0.36f).forEach { (x, y) -> drawCircle(color, s * 0.15f, p(x, y)) }
        drawCircle(Color(0xFFFFD36E), s * 0.12f, p(0.5f, 0.42f))
    }
    when (item % FINDS.size) {
        0 -> flower(Color(0xFFE8697A))
        1 -> {
            listOf(0.3f to 0.38f, 0.7f to 0.38f).forEach { (x, y) -> drawCircle(Color(0xFFB98CE8), s * 0.2f, p(x, y)) }
            listOf(0.36f to 0.66f, 0.64f to 0.66f).forEach { (x, y) -> drawCircle(Color(0xFFD9B8F5), s * 0.14f, p(x, y)) }
            drawLine(Color(0xFF2B2745), p(0.5f, 0.28f), p(0.5f, 0.76f), s * 0.07f, StrokeCap.Round)
        }
        2 -> flower(Color(0xFFF4B942))
        3 -> {
            drawRoundRect(Color(0xFFF3E6D0), p(0.4f, 0.55f), Size(s * 0.2f, s * 0.4f), CornerRadius(s * 0.08f))
            drawArc(Color(0xFFD9604C), 180f, 180f, true, p(0.15f, 0.25f), Size(s * 0.7f, s * 0.64f))
            listOf(0.36f to 0.44f, 0.6f to 0.36f).forEach { (x, y) -> drawCircle(Color.White, s * 0.05f, p(x, y)) }
        }
        4 -> flower(Color(0xFF5B8DEF))
        5 -> {
            drawRoundRect(Color(0xFFC9B48A), p(0.1f, 0.72f), Size(s * 0.82f, s * 0.2f), CornerRadius(s * 0.1f))
            drawCircle(Color(0xFFB9775B), s * 0.28f, p(0.42f, 0.54f))
            drawCircle(Color(0xFFD99A78), s * 0.15f, p(0.42f, 0.54f))
            drawLine(Color(0xFFC9B48A), p(0.84f, 0.76f), p(0.92f, 0.5f), s * 0.07f, StrokeCap.Round)
        }
        6 -> {
            drawOval(Color(0xFFE8697A), p(0.26f, 0.05f), Size(s * 0.48f, s * 0.6f))
            drawLine(Color(0xFF8A86A8), p(0.5f, 0.65f), p(0.44f, 1f), s * 0.03f)
        }
        else -> listOf(0xFFE8697A, 0xFFF4B942, 0xFF7FBF8F, 0xFF5B8DEF).forEachIndexed { i, c ->
            val r = 0.48f - i * 0.09f
            drawArc(Color(c), 180f, 180f, false, p(0.5f - r, 0.72f - r), Size(s * 2 * r, s * 2 * r), style = androidx.compose.ui.graphics.drawscope.Stroke(s * 0.08f))
        }
    }
}

private const val SCRATCH_ENOUGH = 0.5f
private const val ACROSS = 8

/** Scratched with a finger until half of it is free, the card shows what was found. */
@Composable
internal fun ScratchCard(isDark: Boolean, item: Int, onFound: () -> Unit) {
    val strokes = remember(item) { mutableStateListOf<Offset>() }
    val cells = remember(item) { mutableSetOf<Int>() }
    var found by remember(item) { mutableStateOf(false) }
    val touch = LocalHapticFeedback.current
    val cover = sunColor(isDark)
    val inside = fieldColor(isDark)
    val tell by rememberUpdatedState(onFound)
    Box(Modifier.fillMaxWidth().height(150.dp).clip(TileShape)) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(inside)
            find(item, Offset(size.width / 2 - size.height * 0.35f, size.height * 0.15f), size.height * 0.7f)
        }
        if (!found) Canvas(
            Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.semantics { contentDescription = "Scratch card" }.pointerInput(item) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val at = change.position
                    strokes += at
                    val wide = size.width / ACROSS.toFloat()
                    val tall = size.height / (ACROSS / 2f)
                    if (at.x in 0f..size.width - 1f && at.y in 0f..size.height - 1f && cells.add((at.y / tall).toInt() * ACROSS + (at.x / wide).toInt())) {
                        touch.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (!found && cells.size >= ACROSS * ACROSS / 2 * SCRATCH_ENOUGH) {
                        found = true
                        tell()
                    }
                }
            }
        ) {
            drawRect(cover)
            strokes.forEach { drawCircle(Color.Black, 26.dp.toPx(), it, blendMode = BlendMode.Clear) }
        }
    }
}

/** The card on Today for what finished blocks have earned. */
@Composable
internal fun ScratchSection(isDark: Boolean, seen: Int, onChanged: () -> Unit) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    val found = remember(seen, round) { Rewards.opened(context) }
    val waiting = remember(seen, round) { Rewards.earned(context).blocks - found.size }
    var shown by remember { mutableStateOf<Int?>(null) } // the one just scratched stays in sight
    TimerCard(isDark) {
        CardTitle(isDark, "Scratch cards", Lucide.Star, Tone.Amber)
        val item = shown ?: found.size.takeIf { waiting > 0 }
        Note(isDark, when {
            shown != null -> "You found: ${FINDS[shown!! % FINDS.size]}. It is on your hill now."
            waiting > 0 -> if (waiting == 1) "1 card to scratch." else "$waiting cards to scratch."
            else -> "Finish a block to earn a card. Found so far: ${found.size}."
        })
        if (item != null) Box(Modifier.padding(top = 10.dp)) {
            key(item) {
                ScratchCard(isDark, item) {
                    Rewards.open(context, item)
                    shown = item
                    round++
                    onChanged()
                }
            }
        }
        if (shown != null) OneButton(isDark, if (waiting > 0) "Next card" else "Close", ButtonKind.Secondary, Modifier.padding(top = 8.dp).fillMaxWidth()) { shown = null }
    }
}

private fun DrawScope.carrot() {
    val s = size.width
    drawPath(Path().apply { moveTo(s * 0.3f, s * 0.35f); lineTo(s * 0.7f, s * 0.35f); lineTo(s * 0.5f, s * 0.98f); close() }, Color(0xFFF08A3C))
    listOf(0.28f, 0.5f, 0.72f).forEach { drawLine(Color(0xFF5FA870), Offset(s * 0.5f, s * 0.34f), Offset(s * it, s * 0.06f), s * 0.09f, StrokeCap.Round) }
}

/** A carrot for every focused hour. It is dragged to the rabbit, which stands up and to the left of it. */
@Composable
internal fun Carrot(isDark: Boolean, left: Int, onFed: () -> Unit, modifier: Modifier = Modifier) {
    if (left <= 0) return
    val drag = remember { Animatable(Offset.Zero, androidx.compose.ui.geometry.Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val tell by rememberUpdatedState(onFed)
    Canvas(
        modifier.offset { IntOffset(drag.value.x.roundToInt(), drag.value.y.roundToInt()) }.size(44.dp)
            .semantics { contentDescription = "Carrot, $left to give" }.pointerInput(Unit) {
                detectDragGestures(
                    onDragEnd = {
                        scope.launch {
                            // Far enough towards the rabbit on the left.
                            if (drag.value.x < -120.dp.toPx()) { tell(); drag.snapTo(Offset.Zero) } else drag.animateTo(Offset.Zero, tween(220))
                        }
                    }
                ) { change, by -> change.consume(); scope.launch { drag.snapTo(drag.value + by) } }
            }
    ) { carrot() }
}

/** A stone for every five focused minutes, stacked by hand. It wobbles when a blocked app was tried during a block. */
@Composable
internal fun TowerCard(isDark: Boolean, seen: Int, minute: Long, wobbles: Boolean) {
    val context = LocalContext.current
    var round by remember { mutableIntStateOf(0) }
    val tower = remember(seen, minute, round) { Rewards.tower(context) }
    val waiting = remember(seen, minute, round) { (Rewards.earned(context).today / 5 - tower.size).coerceAtLeast(0) }
    val sway = remember { Animatable(0f) }
    val touch = LocalHapticFeedback.current
    var held by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(wobbles, seen) {
        if (!wobbles) return@LaunchedEffect
        for (to in listOf(1f, -0.8f, 0.6f, -0.4f, 0.2f, 0f)) sway.animateTo(to, tween(160))
    }
    fun place(at: Float) {
        if (waiting <= 0) return
        Rewards.place(context, at)
        touch.performHapticFeedback(HapticFeedbackType.LongPress)
        round++
    }
    TimerCard(isDark) {
        CardTitle(isDark, "Stone tower", Lucide.ShieldCheck, Tone.Teal)
        Note(isDark, "${tower.size} placed. " + if (waiting == 1) "1 stone is waiting: slide it where you want it." else if (waiting > 1) "$waiting stones are waiting: slide the top one." else "A new stone comes every 5 focused minutes.")
        val ground = fieldColor(isDark)
        val stone = toneColor(isDark, Tone.Teal)
        val shown = tower.takeLast(16)
        // Nothing to show before the first stone.
        if (tower.isNotEmpty() || waiting > 0) Canvas(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(230.dp).clip(TileShape).semantics { contentDescription = "Tower of ${tower.size} stones" }
                .pointerInput(waiting, round) {
                    if (waiting <= 0) return@pointerInput
                    detectHorizontalDragGestures( // up and down scrolls the page
                        onDragStart = { held = it.x / size.width * 2f - 1f },
                        onDragEnd = { place(held * 2f); held = 0f }
                    ) { change, _ -> change.consume(); held = change.position.x / size.width * 2f - 1f }
                }
        ) {
            drawRect(ground)
            val w = 64.dp.toPx()
            val h = 12.dp.toPx()
            shown.forEachIndexed { i, x ->
                val lean = sway.value * (i + 1) * 2.dp.toPx()
                drawRoundRect(stone, Offset(size.width / 2 - w / 2 + x * w / 4 + lean, size.height - (i + 1) * h - 6.dp.toPx()), Size(w - (i % 3) * 6.dp.toPx(), h - 2.dp.toPx()), CornerRadius(h / 2), alpha = if (i % 2 == 0) 1f else 0.75f)
            }
            if (waiting > 0) drawRoundRect(stone, Offset((held + 1f) / 2f * size.width - w / 2, 10.dp.toPx()), Size(w, h), CornerRadius(h / 2))
        }
        if (waiting > 0) OneButton(isDark, "Place in the middle", ButtonKind.Secondary, Modifier.padding(top = 8.dp).fillMaxWidth()) { place(0f) }
    }
}
