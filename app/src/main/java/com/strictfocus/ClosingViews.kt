package com.strictfocus

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun minuteText(left: Long) = timerSeconds(left).let { "%d:%02d".format(java.util.Locale.ROOT, it / 60, it % 60) }

/** How much of the last part is left, from 1 down to 0. */
private fun partOf(shown: Countdown) = (shown.left.toFloat() / if (shown.stage == Stage.Final) FINAL_MS else SMALL_MS).coerceIn(0f, 1f)

private fun duskOf(part: Float) = if (part > 0.6f) Hour.Morning else if (part > 0.3f) Hour.Evening else Hour.Dusk

@Composable
internal fun ClosingPopup(context: Context, onDrag: (Float, Float) -> Unit) {
    val shown = Closing.now ?: return
    val isDark = remember { Look.isDark(context) }
    val drag = Modifier.pointerInput(Unit) {
        detectDragGestures { change, by ->
            change.consume()
            onDrag(by.x, by.y)
        }
    }
    when (shown.stage) {
        Stage.Banner -> Banner(isDark, shown)
        Stage.Small -> when (shown.style) {
            CountdownStyle.Line -> EdgeLine(isDark, shown)
            CountdownStyle.Ring -> Box(drag.padding(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(surfaceColor(isDark))) { Ring(isDark, shown, 64.dp, 18) }
            CountdownStyle.Word -> Card(isDark, drag.padding(8.dp).width(140.dp)) { WordPart(isDark, shown, small = true) }
            CountdownStyle.Rabbit -> Card(isDark, drag.padding(8.dp).width(170.dp)) {
                Art(isDark, shown, Modifier.fillMaxWidth().height(70.dp))
                Count(isDark, "Home in ${minuteText(shown.left)}", 13)
            }
            else -> Card(isDark, drag.padding(8.dp).width(96.dp)) {
                Art(isDark, shown, Modifier.fillMaxWidth().height(70.dp))
                Count(isDark, minuteText(shown.left), 18)
            }
        }
        Stage.Final -> Box(
            Modifier.fillMaxSize().background(Color(0x8C262A50)).clickable(interactionSource = null, indication = null) { }.safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            Card(isDark, Modifier.padding(vertical = 8.dp).width(260.dp).verticalScroll(rememberScrollState())) {
                when (shown.style) {
                    CountdownStyle.Ring -> Box(Modifier.padding(top = 18.dp)) { Ring(isDark, shown, 110.dp, 40) }
                    CountdownStyle.Word -> WordPart(isDark, shown, small = false)
                    CountdownStyle.Line -> Unit
                    else -> Art(isDark, shown, Modifier.fillMaxWidth().height(if (LocalConfiguration.current.screenHeightDp < 600) 70.dp else 130.dp))
                }
                if (shown.style != CountdownStyle.Ring && shown.style != CountdownStyle.Word)
                    Count(isDark, timerSeconds(shown.left).toString(), 56)
                Text(
                    "${shown.name} closes", color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 8.dp)
                )
                Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OneButton(isDark, "Close now", ButtonKind.Primary, Modifier.fillMaxWidth()) { Closing.closeNow(context) }
                    if (shown.canExtend) {
                        OneButton(isDark, "1 more minute", ButtonKind.Secondary, Modifier.fillMaxWidth()) { Closing.oneMore(context) }
                        Text("1 left today", color = faintColor(isDark), fontSize = 12.sp, fontFamily = UiFont, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun Card(isDark: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.clip(ButtonShape).background(surfaceColor(isDark)).border(1.dp, strongLineColor(isDark), ButtonShape),
    horizontalAlignment = Alignment.CenterHorizontally, content = content
)

@Composable
private fun Count(isDark: Boolean, text: String, size: Int) = Text(
    text, color = mainTextColor(isDark), fontSize = size.sp, fontWeight = LabelWeight, fontFamily = UiFont, maxLines = 1,
    textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = 4.dp)
)

@Composable
private fun Banner(isDark: Boolean, shown: Countdown) = Card(isDark, Modifier.padding(start = 12.dp, end = 12.dp, top = 40.dp, bottom = 8.dp).widthIn(max = 360.dp)) {
    Row(Modifier.padding(12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val sky = skyOf(isDark, Hour.Morning)
        val ground = surfaceColor(isDark)
        Canvas(Modifier.size(42.dp).clip(ButtonShape)) {
            air(sky)
            drawCircle(sky.sun, size.width * 0.24f, Offset(size.width * 0.5f, size.height * 0.45f))
            land(sky, ground, size.height * 0.98f, size.width / 140f)
        }
        Column {
            val minutes = (shown.left + 59_999L) / 60_000L
            Text(if (minutes == 1L) "1 minute left" else "$minutes minutes left", color = mainTextColor(isDark), fontSize = 15.sp, fontWeight = LabelWeight, fontFamily = UiFont)
            Text("${shown.name} closes soon", color = mutedColor(isDark), fontSize = 13.sp, fontFamily = UiFont, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun EdgeLine(isDark: Boolean, shown: Countdown) = Column(Modifier.fillMaxWidth()) {
    Box(Modifier.fillMaxWidth().height(6.dp).background(lineColor(isDark))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(partOf(shown)).background(sunColor(isDark)))
    }
    Card(isDark, Modifier.align(Alignment.End).padding(top = 6.dp, end = 10.dp)) {
        Box(Modifier.padding(horizontal = 10.dp)) { Count(isDark, minuteText(shown.left), 13) }
    }
}

@Composable
private fun Ring(isDark: Boolean, shown: Countdown, size: Dp, text: Int) = Box(Modifier.size(size), contentAlignment = Alignment.Center) {
    val part = partOf(shown)
    val track = lineColor(isDark)
    val color = toneColor(isDark, Tone.Blue)
    Canvas(Modifier.fillMaxSize()) {
        val thick = this.size.width * 0.09f
        val area = Size(this.size.width - 2 * thick, this.size.height - 2 * thick)
        drawArc(track, 0f, 360f, false, Offset(thick, thick), area, style = Stroke(thick))
        drawArc(color, -90f, 360f * part, false, Offset(thick, thick), area, style = Stroke(thick, cap = StrokeCap.Round))
    }
    Count(isDark, timerSeconds(shown.left).toString(), text)
}

@Composable
private fun WordPart(isDark: Boolean, shown: Countdown, small: Boolean) {
    val word = shown.word ?: return
    var open by remember(word.id) { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().clickable { open = !open }.padding(horizontal = 10.dp, vertical = if (small) 8.dp else 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Closes in ${minuteText(shown.left)}", color = mutedColor(isDark), fontSize = 12.sp, fontFamily = UiFont)
        Text(
            germanWord(word), color = mainTextColor(isDark), fontSize = if (small) 18.sp else 26.sp, fontWeight = LabelWeight, fontFamily = UiFont,
            textAlign = TextAlign.Center, modifier = Modifier.padding(vertical = if (small) 4.dp else 10.dp)
        )
        Text(
            if (open) word.front else "Tap for meaning", color = if (open) mainTextColor(isDark) else faintColor(isDark),
            fontSize = 13.sp, fontFamily = UiFont, textAlign = TextAlign.Center
        )
    }
}

/** The sun going down, or the rabbit going home. */
@Composable
private fun Art(isDark: Boolean, shown: Countdown, modifier: Modifier) {
    val part = partOf(shown)
    val rabbit = shown.style == CountdownStyle.Rabbit
    val sky = skyOf(isDark, duskOf(part))
    val ground = surfaceColor(isDark)
    val coat = if (isDark) Color(0xFFE8E4F4) else Color.White
    Canvas(modifier.clipToBounds()) {
        air(sky)
        if (rabbit) home(sky, ground, coat, part, timerSeconds(shown.left) % 2 == 0L)
        else {
            val r = size.height * 0.2f
            drawCircle(sky.sun, r, Offset(size.width * 0.5f, size.height * (0.3f + 0.55f * (1f - part))))
            land(sky, ground, size.height * 0.98f, size.height / 110f)
        }
    }
}

private fun DrawScope.home(sky: Sky, ground: Color, coat: Color, part: Float, up: Boolean) {
    drawCircle(sky.sun, size.height * 0.1f, Offset(size.width * 0.14f, size.height * 0.22f))
    drawOval(sky.hill, Offset(-size.width * 0.2f, size.height * 0.68f), Size(size.width * 1.4f, size.height))
    val burrow = Size(size.height * 0.34f, size.height * 0.28f)
    drawOval(Color(0xFF3A3357), Offset(size.width - burrow.width - size.width * 0.04f, size.height * 0.62f), burrow)
    val side = size.height * 0.5f
    val left = size.width * 0.04f + (size.width - side - burrow.width) * (1f - part)
    val top = size.height * 0.4f - if (up) size.height * 0.08f else 0f
    inset(left, top, size.width - left - side, size.height - top - side) { rabbit(coat, Color(0xFF2B2745), asleep = false, jump = if (up) 1f else 0f) }
}
