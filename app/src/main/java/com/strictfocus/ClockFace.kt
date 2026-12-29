package com.strictfocus

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min

/** The digital clocks to choose from. */
enum class ClockLook(val label: String) {
    /** The sun over the hills, with the time in it. */
    Sky("Day sky"),
    Daybook("Classic"),
    Midnight("Midnight"),
    Blue("Blue"),
    Ring("Ring"),
    Flip("Flip"),
    Led("LED"),
    Lcd("LCD"),
    Dots("Dots"),
    Own("Your own");

    /** Only Day sky, Classic, Ring and Flip change with the light and dark theme; the others are what they are. */
    fun background(isDark: Boolean, own: ClockStyle) = when (this) {
        Sky -> skyOf(isDark, Hour.Morning).air
        Daybook, Ring -> surfaceColor(isDark)
        Flip -> if (isDark) Color(0xFF0D1220) else raisedColor(false)
        Midnight -> Color(0xFF0D1220)
        Blue -> Color(0xFF2F55D4)
        Led -> Color(0xFF05070D)
        Lcd -> Color(0xFFC9D6CC)
        Dots -> Color(0xFF141A2A)
        Own -> Color(own.background)
    }

    fun digits(isDark: Boolean, own: ClockStyle) = when (this) {
        Sky -> onSunColor(isDark)
        Daybook, Ring -> mainTextColor(isDark)
        Flip -> Color(0xFFF7F8FA)
        Midnight -> Color(0xFFA9B9FB)
        Blue -> Color(0xFFFFFFFF)
        Led -> Color(0xFF5C8BFF)
        Lcd -> Color(0xFF1E2B26)
        Dots -> Color(0xFF7F97F8)
        Own -> Color(own.digits)
    }

    /** For small texts and buttons on the clock's background. The numbers of Day sky are in the sun and those of Flip on cards. */
    fun ink(isDark: Boolean, own: ClockStyle) = if (this == Flip || this == Sky) mutedColor(isDark) else digits(isDark, own)

    fun font(own: ClockStyle) = when (this) {
        Sky -> ClockFont.Thin
        Daybook -> ClockFont.Classic
        Midnight -> ClockFont.Light
        Blue, Ring -> ClockFont.Modern
        Flip -> ClockFont.Flip
        Led, Lcd -> ClockFont.Segments
        Dots -> ClockFont.Dots
        Own -> own.font
    }
}

/** How a clock's numbers are drawn. The last three have no letters, only shapes. */
enum class ClockFont(val label: String, val family: FontFamily = Figtree, val weight: FontWeight = FontWeight.Normal) {
    Classic("Classic", SerifFont, FontWeight(560)),
    Modern("Modern", Figtree, FontWeight.SemiBold),
    Light("Light", Figtree, FontWeight.Normal),
    Thin("Thin", Figtree, NumberWeight),
    Mono("Typewriter", FontFamily.Monospace, FontWeight.Normal),
    Narrow("Narrow", FontFamily(androidx.compose.ui.text.font.Font(androidx.compose.ui.text.font.DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold)), FontWeight.Bold),
    Script("Handwritten", FontFamily.Cursive, FontWeight.Bold),
    Segments("LED"),
    Dots("Dots"),
    Flip("Flip")
}

/** Draws [text] ("25:00" or "1:05:00") as large as fits. [progress] is the part that is left, [own] the user's clock while it is changed, [says] is for a screen reader. */
@Composable
fun ClockFace(
    look: ClockLook, isDark: Boolean, text: String, progress: Float, modifier: Modifier = Modifier, own: ClockStyle? = null, says: String = "$text left"
) {
    val saved by FocusTimer.ownClock.collectAsState()
    val mine = own ?: saved
    val font = look.font(mine)
    val back = look.background(isDark, mine)
    BoxWithConstraints(
        modifier = modifier
            .background(back)
            .clearAndSetSemantics { contentDescription = says },
        contentAlignment = Alignment.Center
    ) {
        val color = look.digits(isDark, mine)
        val ring = look == ClockLook.Ring
        val sun = look == ClockLook.Sky
        val round = ring || sun
        // Moves on between two seconds instead of jumping.
        val left by animateFloatAsState(progress, tween(if (round) 900 else 0, easing = LinearEasing), label = "left")
        val side = min(maxWidth, maxHeight) * 0.9f
        val width = if (sun) side * 0.62f else if (ring) side * 0.72f else maxWidth * 0.86f
        val height = if (round) side * 0.5f else maxHeight * 0.62f
        // Widths in digit heights, so every look fits whatever is shown.
        val digits = text.count { it != ':' }
        val colons = text.length - digits
        val digitWidth = if (font == ClockFont.Flip) 0.74f else 0.64f
        val colonWidth = 0.32f
        val digit = min(height, width / (digits * digitWidth + colons * colonWidth))

        if (sun) {
            val sky = skyOf(isDark, Hour.Morning)
            val ground = backgroundColor(isDark)
            Canvas(Modifier.fillMaxSize()) {
                air(sky)
                land(sky, ground, size.height * 0.98f, minOf(size.width / 204f, size.height / 190f))
                sunClock(sky, center, side.toPx() * 0.4f, left)
            }
        }
        if (ring) Canvas(Modifier.size(side)) {
            val stroke = Stroke(size.minDimension * 0.05f, cap = StrokeCap.Round)
            val corner = Offset(stroke.width / 2, stroke.width / 2)
            val arc = Size(size.width - stroke.width, size.height - stroke.width)
            drawArc(raisedColor(isDark), -90f, 360f, false, corner, arc, style = stroke)
            if (left > 0f) drawArc(accentColor(isDark), -90f, 360f * left, false, corner, arc, style = stroke)
        }
        ClockDigits(text, digit, font, color, if (look == ClockLook.Flip) null else back)
    }
}

/** The numbers, each in a cell of its own, [digit] high. [back] is what is behind them; null for the Flip clock with its own cards. */
@Composable
internal fun ClockDigits(text: String, digit: Dp, font: ClockFont, color: Color, back: Color?) = Row(verticalAlignment = Alignment.CenterVertically) {
    text.forEach { char ->
        val cell = Modifier.size(digit * (if (char == ':') 0.32f else if (font == ClockFont.Flip) 0.74f else 0.64f), digit)
        when {
            char == ':' -> Colon(font, if (back == null) Color(0xFF6F88A8) else color, cell)
            font == ClockFont.Segments -> Canvas(cell) { segments(char, color) }
            font == ClockFont.Dots -> Canvas(cell) { dots(char, color) }
            font == ClockFont.Flip -> FlipCard(char, digit, color, if (back == null) FlipCards.Blue else FlipCards.of(back, color), cell)
            else -> Digit(char, digit, color, font.family, font.weight, cell.roll(char, digit))
        }
    }
}

@Composable
private fun Colon(font: ClockFont, color: Color, modifier: Modifier) = Canvas(modifier) {
    val dot = size.height * 0.1f
    for (y in listOf(0.34f, 0.66f)) {
        val center = Offset(size.width / 2, size.height * y)
        if (font == ClockFont.Segments) {
            drawRect(color, center - Offset(dot / 2, dot / 2), Size(dot, dot))
        } else drawCircle(color, dot * 0.58f, center)
    }
}

/** A new number drops in from just above. */
@Composable
private fun Modifier.roll(char: Char, height: Dp): Modifier {
    val change = rememberChange(char, 260)
    return graphicsLayer {
        alpha = 0.2f + 0.8f * change.value
        translationY = (change.value - 1f) * height.toPx() * 0.1f
    }
}

/** One character in a cell of a fixed width, so the clock doesn't shake while it counts. */
@Composable
private fun Digit(char: Char, height: Dp, color: Color, font: FontFamily, weight: FontWeight, modifier: Modifier) {
    val size = with(LocalDensity.current) { (height * 0.98f).toSp() }
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            char.toString(), color = color, softWrap = false, maxLines = 1,
            modifier = Modifier.wrapContentSize(unbounded = true),
            style = TextStyle(
                fontFamily = font, fontWeight = weight, fontSize = size, lineHeight = size,
                fontFeatureSettings = "lnum, tnum",
                platformStyle = PlatformTextStyle(includeFontPadding = false),
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
            )
        )
    }
}

/** The two halves of a card and the gap between them. */
private class FlipCards(val top: Color, val bottom: Color, val gap: Color) {
    companion object {
        val Blue = FlipCards(Color(0xFF2E3B60), Color(0xFF263150), Color(0xFF141A2A))
        /** Cards that stand out a little from the user's background. */
        fun of(back: Color, digits: Color) = FlipCards(lerp(back, digits, 0.2f), lerp(back, digits, 0.13f), back)
    }
}

@Composable
private fun FlipCard(char: Char, height: Dp, color: Color, cards: FlipCards, modifier: Modifier) {
    val shown = remember { charArrayOf(char, char) }
    val old = remember(char) { shown[0] = shown[1]; shown[1] = char; shown[0] }
    val flip = rememberChange(char, 420)
    val turn = flip.value
    Box(modifier) {
        if (turn >= 1f || old == char) return@Box FlipFace(char, height, color, cards, Modifier.fillMaxSize())
        // Behind: the new top and the old bottom. In front: the old top falls, then the new bottom lands.
        FlipFace(char, height, color, cards, Modifier.fillMaxSize().half(top = true))
        FlipFace(old, height, color, cards, Modifier.fillMaxSize().half(top = false))
        val falling = turn < 0.5f
        FlipFace(if (falling) old else char, height, color, cards, Modifier.fillMaxSize().graphicsLayer {
            rotationX = if (falling) -180f * turn else 180f * (1f - turn)
            cameraDistance = 16f * density
            transformOrigin = TransformOrigin.Center
        }.half(top = falling))
    }
}

/** Only the upper or the lower half. */
private fun Modifier.half(top: Boolean) = drawWithContent {
    val middle = size.height / 2
    clipRect(top = if (top) 0f else middle, bottom = if (top) middle else size.height) { this@drawWithContent.drawContent() }
}

@Composable
private fun FlipFace(char: Char, height: Dp, color: Color, cards: FlipCards, modifier: Modifier) {
    Box(modifier.padding(horizontal = height * 0.025f).clip(RoundedCornerShape(height * 0.1f)).background(cards.bottom)) {
        Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f).background(cards.top))
        Digit(char, height * 0.82f, color, UiFont, FontWeight.SemiBold, Modifier.fillMaxSize())
        // The gap between the two halves of the card
        Box(Modifier.align(Alignment.Center).fillMaxWidth().height((height * 0.018f).coerceAtLeast(1.dp)).background(cards.gap))
    }
}

// Which of the seven segments are lit: top, top right, bottom right, bottom, bottom left, top left, middle.
private val SEGMENTS = listOf("1111110", "0110000", "1101101", "1111001", "0110011", "1011011", "1011111", "1110000", "1111111", "1111011")

private fun DrawScope.segments(char: Char, color: Color) {
    val lit = SEGMENTS[char.digitToInt()]
    val thick = size.height * 0.115f
    val left = size.width * 0.14f
    val right = size.width * 0.86f
    val top = size.height * 0.04f
    val bottom = size.height * 0.96f
    val middle = size.height / 2
    val half = thick / 2
    val gap = thick * 0.12f

    /** A bar with pointed ends between two corners. */
    fun bar(from: Offset, to: Offset) = Path().apply {
        if (from.y == to.y) {
            moveTo(from.x + gap, from.y)
            lineTo(from.x + gap + half, from.y - half); lineTo(to.x - gap - half, from.y - half)
            lineTo(to.x - gap, from.y)
            lineTo(to.x - gap - half, from.y + half); lineTo(from.x + gap + half, from.y + half)
        } else {
            moveTo(from.x, from.y + gap)
            lineTo(from.x + half, from.y + gap + half); lineTo(from.x + half, to.y - gap - half)
            lineTo(from.x, to.y - gap)
            lineTo(from.x - half, to.y - gap - half); lineTo(from.x - half, from.y + gap + half)
        }
        close()
    }

    val a = Offset(left + half, top + half)
    val b = Offset(right - half, top + half)
    val c = Offset(right - half, middle)
    val d = Offset(right - half, bottom - half)
    val e = Offset(left + half, bottom - half)
    val f = Offset(left + half, middle)
    listOf(a to b, b to c, c to d, e to d, f to e, a to f, f to c).forEachIndexed { i, (from, to) ->
        // Segments that are off stay faintly visible, like on a real display.
        drawPath(bar(from, to), if (lit[i] == '1') color else color.copy(alpha = 0.09f))
    }
}

// Five dots wide, seven high.
private val DOTS = listOf(
    "01110 10001 10011 10101 11001 10001 01110", "00100 01100 00100 00100 00100 00100 01110",
    "01110 10001 00001 00110 01000 10000 11111", "11111 00010 00100 00010 00001 10001 01110",
    "00010 00110 01010 10010 11111 00010 00010", "11111 10000 11110 00001 00001 10001 01110",
    "00110 01000 10000 11110 10001 10001 01110", "11111 00001 00010 00100 01000 01000 01000",
    "01110 10001 10001 01110 10001 10001 01110", "01110 10001 10001 01111 00001 00010 01100"
).map { it.split(" ") }

private fun DrawScope.dots(char: Char, color: Color) {
    val step = minOf(size.height / 7.2f, size.width / 6.2f)
    val start = Offset((size.width - step * 4) / 2, (size.height - step * 6) / 2)
    DOTS[char.digitToInt()].forEachIndexed { y, row ->
        row.forEachIndexed { x, on ->
            val dot = step * 0.8f
            drawRoundRect(
                if (on == '1') color else color.copy(alpha = 0.1f),
                start + Offset(x * step - dot / 2, y * step - dot / 2), Size(dot, dot), CornerRadius(dot * 0.3f)
            )
        }
    }
}
